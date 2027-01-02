package io.github.labushuya.emberlight.share.space.retention

import android.content.Context
import androidx.room.withTransaction
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.export.SpaceExportGate
import io.github.labushuya.emberlight.share.space.management.SpaceCoverStore
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Ergebnis einer Löschung. */
sealed interface PurgeResult {
    /** Der Space ist ganz gelöscht (Eintrag, Medien, Verzeichnis), oder es gab ihn schon nicht mehr. */
    data object Purged : PurgeResult

    /** Nur beendete Spaces werden gelöscht. Ein aktiver oder entworfener Space bleibt unberührt. */
    data object NotEnded : PurgeResult

    /** Eine Übernahme dieses Space läuft. Die automatische Löschung überspringt ihn, der nächste Lauf versucht es erneut. */
    data object Busy : PurgeResult
}

/**
 * Die eine Lösch-Funktion für beendete Spaces (Paket 3.6b, ADR 0021; ADR 0021, Nachtrag 02.01.2027: gelöscht heißt ganz weg). „Jetzt löschen“,
 * die automatische Löschung nach Fristende und das Fortsetzen nach einem Abbruch rufen sie gleichermaßen auf.
 *
 * Reihenfolge, damit ein Abbruch nichts verliert:
 * 1. Merkmal `purging` setzen. Der Space ist dann in der Liste als „Löschung unterbrochen“ erkennbar, falls der Lauf abbricht.
 * 2. Vault freigeben, Medien und Vorschauen entfernen. Das Titelbild bleibt.
 * 3. In einer Transaktion Medien, Teilnehmer, Pausen und Exporte löschen und den Übergang nach `DELETED` setzen. `DELETED` ist
 *    nur noch ein kurzer Zwischenzustand: Er hat keine Medien mehr und wird nie angezeigt.
 * 4. Verzeichnis samt Titelbild entfernen, dann die Zeile. Erst danach ist der Space aus der Liste verschwunden.
 *
 * Bricht der Prozess vorher ab, bleibt der Space mit `purging` (Liste: „Löschung unterbrochen“, erneut versuchbar) oder als
 * `DELETED` stehen. [resumeAll] setzt beides beim nächsten Start fort.
 *
 * Der Schlüssel der Einladung liegt im Android-Keystore und ist für alle Spaces gemeinsam. Mit dem Übergang verschwindet
 * das verschlüsselte Geheimnis aus der Zeile (ADR 0018).
 */
class SpacePurge(
    private val database: SpacesDatabase,
    private val covers: SpaceCoverStore,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val exportGate: SpaceExportGate = SpaceExportGate.shared,
    private val forgetVault: suspend (SpaceId) -> Unit,
) {
    private val spaces = database.spaces()
    private val running = MutableStateFlow<Set<String>>(emptySet())

    /** Nur eine Löschung je Space zur Zeit. Ein zweiter Aufruf wartet und findet danach den Space schon weg. */
    private val lock = Mutex()

    /** Kennungen der Löschungen, die in diesem Prozess gerade laufen. Ein `purging`-Space, der hier fehlt, ist unterbrochen. */
    val runningIds: StateFlow<Set<String>> = running.asStateFlow()

    /** Löscht den Space aus der Oberfläche. Wartet auf eine laufende Übernahme, bevor Dateien gehen. */
    suspend fun purge(id: SpaceId): PurgeResult = purgeAs(id, waitForExport = true)

    /**
     * Löscht den Space für die automatische Löschung (Fristende, Start, Lauf). Ist eine Übernahme aktiv, wartet es nicht und
     * liefert [PurgeResult.Busy] (ADR 0021, Nachtrag S2).
     */
    suspend fun purgeWhenNotExporting(id: SpaceId): PurgeResult = purgeAs(id, waitForExport = false)

    /**
     * Löscht einen beendeten Space sofort nach dem Ende, weil der Gastgeber „Sofort löschen“ beim Beenden bestätigt hat. Der
     * Aufrufer wartet, bis Server und Hotspot aus sind. Gilt nur für einen beendeten Space mit der Frist „sofort“ (0 Tage, ohne
     * geänderte Frist). Jeder andere Space bleibt unberührt und liefert [PurgeResult.NotEnded] (ADR 0021, Nachtrag 02.01.2027 (4)).
     */
    suspend fun purgeSofortAfterEnd(id: SpaceId): PurgeResult = purgeAs(id, waitForExport = true, sofortOnly = true)

    private suspend fun purgeAs(
        id: SpaceId,
        waitForExport: Boolean,
        sofortOnly: Boolean = false,
    ): PurgeResult =
        lock.withLock {
            // Der Zustand wird erst unter der Sperre gelesen, damit eine Änderung der Frist davor gilt.
            val row = spaces.find(id.value) ?: return@withLock PurgeResult.Purged
            // `DELETED` ist nur ein Zwischenzustand. Ein solcher Rest (Altbestand oder Abbruch) wird jetzt ganz entfernt.
            if (row.status == SpaceStatus.DELETED.name) {
                running.update { it + id.value }
                try {
                    discard(id)
                } finally {
                    running.update { it - id.value }
                }
                return@withLock PurgeResult.Purged
            }
            if (!row.purging && row.status != SpaceStatus.ENDED.name) return@withLock PurgeResult.NotEnded
            if (sofortOnly &&
                (row.retentionDays != 0 || row.retentionUntil != null)
            ) {
                return@withLock PurgeResult.NotEnded
            }
            if (waitForExport) {
                // Eine laufende Übernahme sieht `purging` vor der nächsten Datei und bricht ab. Hier wird auf sie gewartet,
                // damit nie eine Kopie mitten im Schreiben aus dem Space fällt (Paket 3.7, ADR 0022).
                if (!row.purging) spaces.markPurging(id.value)
                running.update { it + id.value }
                try {
                    exportGate.exclusive(id) { removeSpace(id) }
                } finally {
                    running.update { it - id.value }
                }
                return@withLock PurgeResult.Purged
            }
            exportGate.tryExclusive(id) {
                if (!row.purging) spaces.markPurging(id.value)
                running.update { it + id.value }
                try {
                    removeSpace(id)
                } finally {
                    running.update { it - id.value }
                }
                PurgeResult.Purged
            } ?: PurgeResult.Busy
        }

    /** Die Löschung selbst. Nur aufrufen, während die Übernahme-Sperre des Space gehalten wird. */
    private suspend fun removeSpace(id: SpaceId) {
        // Eine offene Vorschau-Vault darf danach nichts mehr schreiben. Ihr Eintrag wird vergessen, bevor Dateien gehen.
        forgetVault(id)
        covers.deleteMediaOf(id)
        database.withTransaction {
            spaces.deleteMediaOf(id.value)
            database.participants().deleteOf(id.value)
            database.pauses().deleteOf(id.value)
            database.exports().deleteExportedOf(id.value)
            database.exports().deleteFolderOf(id.value)
            spaces.markDeleted(id.value, nowMillis())
        }
        discard(id)
    }

    /**
     * Entfernt Verzeichnis samt Titelbild und danach die Zeile. Fehlt das Verzeichnis schon, ist das kein Fehler. Scheitert
     * das Entfernen, bleibt die Zeile als `DELETED` stehen und der nächste Start räumt sie weg.
     */
    private suspend fun discard(id: SpaceId) {
        covers.deleteSpace(id)
        spaces.delete(id.value)
    }

    /**
     * Setzt alle unterbrochenen Löschungen fort. Gibt die Zahl der fortgesetzten Spaces zurück. Zuerst werden alle
     * `DELETED`-Reste ganz entfernt (Verzeichnis samt Titelbild, dann die Zeile). Ein Fehler bei einem Space hält die übrigen
     * nicht auf.
     */
    suspend fun resumeAll(): Int {
        spaces.allDeleted().forEach { row ->
            val id = SpaceId(row.id)
            try {
                discard(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                RetentionLog.removalFailed(id, failed)
            }
        }
        val pending = spaces.allPurging()
        pending.forEach { row ->
            val id = SpaceId(row.id)
            try {
                if (purgeWhenNotExporting(id) == PurgeResult.Purged) RetentionLog.purgeSucceeded(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                RetentionLog.purgeFailed(id, failed)
            }
        }
        return pending.size
    }

    companion object {
        @Volatile
        private var sharedInstance: SpacePurge? = null

        /** Läuft im Prozess zu Ende, auch wenn der Dienst oder die Ansicht schon beendet sind (ADR 0021, Nachtrag 02.01.2027 (4)). */
        private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Die eine Löschung des Prozesses. Oberfläche und Dienst teilen sie, damit „wird gerade gelöscht“ überall stimmt und nie
         * zwei Löschungen je Space laufen.
         */
        fun shared(context: Context): SpacePurge =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: create(context.applicationContext).also { sharedInstance = it }
            }

        private fun create(context: Context): SpacePurge {
            val vaults = SpaceVaults.shared(context)
            return SpacePurge(
                database = SpacesDatabase.shared(context),
                covers = SpaceCoverStore(SpacesDatabase.spacesDirectory(context)),
                forgetVault = { id -> vaults.forget(id) },
            )
        }

        /**
         * Startet die Sofort-Löschung nach dem Ende im Prozess. Ein Fehler wird protokolliert, der Space bleibt `purging` und
         * der nächste Lauf oder Start setzt ihn fort.
         */
        fun launchSofortAfterEnd(
            context: Context,
            id: SpaceId,
        ) {
            processScope.launch {
                try {
                    shared(context).purgeSofortAfterEnd(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: Exception) {
                    RetentionLog.purgeFailed(id, failed)
                }
            }
        }
    }
}
