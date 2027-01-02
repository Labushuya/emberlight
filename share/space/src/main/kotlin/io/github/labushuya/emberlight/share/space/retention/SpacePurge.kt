package io.github.labushuya.emberlight.share.space.retention

import androidx.room.withTransaction
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.export.SpaceExportGate
import io.github.labushuya.emberlight.share.space.management.SpaceCoverStore
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Ergebnis einer Löschung. */
sealed interface PurgeResult {
    /** Der Space ist ganz gelöscht (Eintrag, Medien, Verzeichnis), oder es gab ihn schon nicht mehr. */
    data object Purged : PurgeResult

    /** Nur beendete Spaces werden gelöscht. Ein aktiver oder entworfener Space bleibt unberührt. */
    data object NotEnded : PurgeResult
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

    /** Kennungen der Löschungen, die in diesem Prozess gerade laufen. Ein `purging`-Space, der hier fehlt, ist unterbrochen. */
    val runningIds: StateFlow<Set<String>> = running.asStateFlow()

    suspend fun purge(id: SpaceId): PurgeResult {
        val row = spaces.find(id.value) ?: return PurgeResult.Purged
        // `DELETED` ist nur ein Zwischenzustand. Ein solcher Rest (Altbestand oder Abbruch) wird jetzt ganz entfernt.
        if (row.status == SpaceStatus.DELETED.name) {
            running.update { it + id.value }
            try {
                discard(id)
            } finally {
                running.update { it - id.value }
            }
            return PurgeResult.Purged
        }
        if (!row.purging && row.status != SpaceStatus.ENDED.name) return PurgeResult.NotEnded
        if (!row.purging) spaces.markPurging(id.value)
        running.update { it + id.value }
        try {
            // Eine laufende Übernahme sieht `purging` vor der nächsten Datei und bricht ab. Hier wird auf sie gewartet,
            // damit nie eine Kopie mitten im Schreiben aus dem Space fällt (Paket 3.7, ADR 0022).
            exportGate.exclusive(id) {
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
        } finally {
            running.update { it - id.value }
        }
        return PurgeResult.Purged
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
                purge(id)
                RetentionLog.purgeSucceeded(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                RetentionLog.purgeFailed(id, failed)
            }
        }
        return pending.size
    }
}
