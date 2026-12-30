package io.github.labushuya.emberlight.share.space

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.CRC32
import kotlin.math.max
import kotlin.math.min

/** Stand eines angefangenen Uploads. [offset] ist die Zahl der gespeicherten Bytes. */
data class UploadState(
    val id: String,
    val offset: Long,
    val size: Long,
)

sealed interface UploadBegin {
    data class Ready(
        val state: UploadState,
    ) : UploadBegin

    data class Rejected(
        val reason: RejectReason,
    ) : UploadBegin

    /** Die Obergrenze offener Uploads ist erreicht, und der Teilnehmer hat keinen eigenen, der weichen kann. */
    data object TooMany : UploadBegin

    /** Der Teilnehmer ist inzwischen entfernt. Nichts wurde angelegt. */
    data object Revoked : UploadBegin
}

sealed interface UploadAppend {
    data class Stored(
        val offset: Long,
    ) : UploadAppend

    /** Das Stück beginnt nicht am gespeicherten Stand [offset]. Nichts wurde geschrieben. */
    data class WrongOffset(
        val offset: Long,
    ) : UploadAppend

    /** An diesem Upload schreibt oder prüft gerade eine andere Anfrage. */
    data object Busy : UploadAppend

    data object NotFound : UploadAppend

    /** Der Inhalt ist nicht erlaubt. Der Teilstand ist gelöscht. */
    data class Rejected(
        val reason: RejectReason,
    ) : UploadAppend
}

sealed interface UploadComplete {
    data class Done(
        val result: IngestResult,
    ) : UploadComplete

    data class Incomplete(
        val offset: Long,
    ) : UploadComplete

    /** Die Prüfsumme passt nicht zum Gespeicherten. Der Teilstand ist gelöscht. */
    data object ChecksumMismatch : UploadComplete

    data object Busy : UploadComplete

    data object NotFound : UploadComplete
}

/**
 * Speicher, den offene Uploads belegen: [total] empfangene Bytes samt der laufenden Stücke, [unwritten] davon noch nicht
 * auf dem Gerät. Angekündigte, aber nicht gesendete Bytes zählen nicht.
 */
internal class Reservation(
    val total: Long,
    val unwritten: Long,
)

/**
 * Senden in Stücken mit Fortsetzen (ADR 0026). Je Upload liegen im Space-Ordner `upload-<id>.part` (Bytes, die Länge ist
 * der Stand) und `upload-<id>.meta` (Besitzer, Name, angekündigte Größe, Wiedererkennung). Beide überleben einen
 * Neustart der App. Lehnt die Prüfung eine Datei wegen des Standorts ab, bleibt der Teilstand nur
 * [LOCATION_HOLD_MILLIS] liegen, für die Einwilligung ohne zweites Senden. Ein Teilstand gehört genau einem Teilnehmer, für alle anderen gibt es ihn nicht. Die fertige Datei
 * durchläuft dieselben Prüfungen wie beim Upload in einem Stück.
 */
class ChunkedUploads internal constructor(
    private val vault: SpaceVault,
    private val storage: SpaceStorage,
    private val limits: SpaceLimits,
    private val probe: StorageProbe,
    private val nowMillis: () -> Long,
) {
    private class Partial(
        val id: String,
        val owner: String,
        val name: String,
        val size: Long,
        val fingerprint: String,
        val written: Long,
        val touched: Long,
    )

    /**
     * Schützt [busy], das Anlegen und jedes Durchsehen der Teilstände: Das Durchsehen löscht Unbrauchbares und darf keinen
     * gerade entstehenden Teilstand treffen. Außerdem werden Obergrenzen und Reservierung so nicht doppelt vergeben.
     */
    private val gate = Mutex()
    private val busy = HashSet<String>()

    /** Laufende Stücke: ID auf den Stand, den das Stück erreichen wird. Schreibzugriff nur unter [gate]. */
    private val running = HashMap<String, Long>()

    /**
     * Fertige Uploads dieses Prozesses: ID des Uploads auf Besitzer und Ergebnis. Geht die Antwort auf den Abschluss
     * verloren, bekommt die Wiederholung dasselbe Medium, statt alles neu zu senden.
     */
    private val finished = LinkedHashMap<String, Pair<String, MediaRecord>>()

    /**
     * Legt einen Upload an oder liefert den offenen Upload desselben Teilnehmers mit gleicher Größe und gleicher
     * Wiedererkennung. [size] ist die angekündigte Größe. Passt sie im Moment nicht, wird sofort abgelehnt. Reserviert
     * wird sie nicht, jedes Stück prüft den Platz erneut ([append]).
     */
    suspend fun begin(
        uploader: Principal,
        rawFileName: String,
        size: Long,
        fingerprint: String,
    ): UploadBegin {
        require(size > 0 && FINGERPRINT.matches(fingerprint)) { "Ungültige Angaben." }
        if (vault.closedForUploads()) return UploadBegin.Rejected(RejectReason.SpaceDeleting)
        if (size > limits.videoMaxBytes) return UploadBegin.Rejected(RejectReason.TooLarge(limits.videoMaxBytes))
        val owner = uploader.participantId.value
        return gate.withLock {
            // Unter der Sperre: Wer jetzt noch dabei ist, dessen Teilstand räumt ein späteres Entfernen weg ([discardOf]).
            if (vault.participant(uploader.participantId) == null) return@withLock UploadBegin.Revoked
            val open = withContext(Dispatchers.IO) { openPartials() }.toMutableList()
            open
                .firstOrNull { it.owner == owner && it.size == size && it.fingerprint == fingerprint }
                ?.let { return@withLock UploadBegin.Ready(UploadState(it.id, it.written, it.size)) }
            val byteCap = max(limits.videoMaxBytes, limits.storageLimitBytes / 2)
            // Eigene, ruhende Teilstände weichen. Sonst blockierten verlassene Uploads einen Tag lang. Keine Grenze über
            // alle Teilnehmer: Sie ließe die Teilstände der einen die anderen aussperren (ADR 0026).
            while (true) {
                val own = open.filter { it.owner == owner }
                val fits =
                    own.size < MAX_OPEN_PER_PARTICIPANT &&
                        own.sumOf { it.size } + size <= byteCap
                if (fits) break
                val oldest =
                    own.filter { it.id !in busy }.minByOrNull { it.touched } ?: return@withLock UploadBegin.TooMany
                withContext(Dispatchers.IO) { delete(oldest.id) }
                open -= oldest
            }
            val budget = vault.budgetWith(reservationLocked())
            if (size > budget.bytes) return@withLock UploadBegin.Rejected(budget.reason)
            val id = OpaqueId.generate()
            withContext(Dispatchers.IO) { create(id, owner, rawFileName, size, fingerprint) }
            UploadBegin.Ready(UploadState(id, 0, size))
        }
    }

    /**
     * Hängt ein Stück an. [offset] muss dem gespeicherten Stand entsprechen, [length] ist die angekündigte Länge des
     * Stücks (höchstens [CHUNK_BYTES] und nicht über das Ende). Bricht [source] ab, bleiben die empfangenen Bytes.
     */
    suspend fun append(
        uploader: Principal,
        id: String,
        offset: Long,
        length: Long,
        source: ChunkSource,
    ): UploadAppend {
        if (!lock(id)) return UploadAppend.Busy
        try {
            val partial = withContext(Dispatchers.IO) { owned(uploader, id) } ?: return UploadAppend.NotFound
            if (vault.closedForUploads()) return UploadAppend.Rejected(RejectReason.SpaceDeleting)
            if (offset != partial.written) return UploadAppend.WrongOffset(partial.written)
            require(length in 1..min(CHUNK_BYTES, partial.size - offset)) { "Stück außerhalb der Grenzen." }
            // Prüfen und Belegen in einem Zug, damit gleichzeitige Stücke denselben Platz nicht zweimal bekommen.
            val refused =
                gate.withLock {
                    val budget = vault.budgetWith(reservationLocked())
                    if (length > budget.bytes) {
                        budget.reason
                    } else {
                        running[id] = offset + length
                        null
                    }
                }
            if (refused != null) return UploadAppend.Rejected(refused)
            val buffer = ByteArray(BUFFER_BYTES)
            var filled = 0
            if (offset == 0L) {
                // Format und Größe der Medienart schon beim ersten Stück prüfen, bevor mehr kommt.
                while (filled < min(ContentInspector.HEAD_BYTES.toLong(), length)) {
                    val read = source.read(buffer, filled, min(ContentInspector.HEAD_BYTES, length.toInt()) - filled)
                    if (read < 0) break
                    filled += read
                }
                val format = ContentInspector.identify(buffer.copyOf(filled))
                if (format == null) {
                    withContext(Dispatchers.IO) { delete(id) }
                    return UploadAppend.Rejected(RejectReason.UnsupportedType)
                }
                val maxBytes = limits.maxBytesFor(format.kind)
                if (partial.size > maxBytes) {
                    withContext(Dispatchers.IO) { delete(id) }
                    return UploadAppend.Rejected(RejectReason.TooLarge(maxBytes))
                }
            }
            val written = write(part(id), source, buffer, filled, length)
            return UploadAppend.Stored(offset + written)
        } finally {
            unlock(id)
        }
    }

    /**
     * Schließt den Upload ab: Vollständigkeit, CRC32 des Gastes, dann die Prüfkette des Uploads in einem Stück. Lehnt sie
     * nur den Standort ab oder fehlt der Platz, bleibt der Teilstand, und ein neuer Abschluss braucht kein zweites Senden.
     */
    suspend fun complete(
        uploader: Principal,
        id: String,
        crc32: Long,
        keepLocation: Boolean,
    ): UploadComplete {
        if (!lock(id)) return UploadComplete.Busy
        try {
            gate
                .withLock { finished[id]?.takeIf { it.first == uploader.participantId.value } }
                ?.let { return UploadComplete.Done(IngestResult.Created(it.second, null)) }
            val partial = withContext(Dispatchers.IO) { owned(uploader, id) } ?: return UploadComplete.NotFound
            if (partial.written != partial.size) return UploadComplete.Incomplete(partial.written)
            val temp = part(id)
            // Während der Prüfkette verfällt der Teilstand nicht, auch nicht nach der kurzen Haltezeit.
            withContext(Dispatchers.IO) { touch(temp, nowMillis()) }
            // Vor der Prüfkette, die die Datei beim Bereinigen ändern darf: Ohne Platz bleibt der Teilstand unberührt.
            val fits = withReservation(temp) { vault.fitsSpace(partial.size, it) }
            if (!fits) return UploadComplete.Done(IngestResult.Rejected(RejectReason.StorageFull))
            val (sha256, actualCrc, head) = withContext(Dispatchers.IO) { digest(temp) }
            if (actualCrc != crc32) {
                withContext(Dispatchers.IO) { delete(id) }
                return UploadComplete.ChecksumMismatch
            }
            val result = vault.finishUpload(uploader, partial.name, head, temp, partial.size, sha256, keepLocation)
            val keep =
                result is IngestResult.Rejected &&
                    (result.reason is RejectReason.LocationNotRemovable || result.reason == RejectReason.StorageFull)
            if (!keep) withContext(Dispatchers.IO) { delete(id) }
            if (result is IngestResult.Rejected && result.reason is RejectReason.LocationNotRemovable) {
                // Der Teilstand enthält den Standort: kürzer halten. Der Verfall zählt ab der letzten Änderung.
                withContext(Dispatchers.IO) { touch(temp, nowMillis() - (TTL_MILLIS - LOCATION_HOLD_MILLIS)) }
            }
            if (result is IngestResult.Created) {
                gate.withLock {
                    finished[id] = uploader.participantId.value to result.record
                    if (finished.size > MAX_FINISHED) finished.remove(finished.keys.first())
                }
            }
            return UploadComplete.Done(result)
        } finally {
            unlock(id)
        }
    }

    /** Der Gast verwirft seinen Upload. `false`, wenn es ihn für ihn nicht gibt. */
    suspend fun cancel(
        uploader: Principal,
        id: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val partial = owned(uploader, id) ?: return@withContext false
            delete(partial.id)
            true
        }

    /** Löscht verfallene und unbrauchbare Teilstände. Läuft regelmäßig, solange der Server läuft. */
    suspend fun sweep() =
        gate.withLock {
            withContext(Dispatchers.IO) {
                storage.partialIds().filter { it !in busy && read(it) == null }.forEach { delete(it) }
            }
        }

    /** Verwirft alle Teilstände eines Teilnehmers (Abmelden, Entfernen). */
    internal suspend fun discardOf(participant: ParticipantId) =
        gate.withLock {
            withContext(Dispatchers.IO) {
                openPartials().filter { it.owner == participant.value }.forEach { delete(it.id) }
            }
        }

    /** Verwirft alle Teilstände (Ende des Space). */
    suspend fun discardAll() =
        gate.withLock {
            withContext(Dispatchers.IO) {
                storage.partialIds().forEach { delete(it) }
            }
        }

    internal suspend fun reservation(): Reservation = gate.withLock { reservationLocked() }

    /**
     * Führt [block] mit der Belegung aller Teilstände außer [except] aus. So lange beginnt kein Stück und kein Upload, die
     * Übernahme einer Datei kann also prüfen und buchen, ohne dass dazwischen Platz vergeben wird.
     */
    internal suspend fun <T> withReservation(
        except: Path,
        block: suspend (Reservation) -> T,
    ): T = gate.withLock { block(reservationLocked(except)) }

    private suspend fun reservationLocked(except: Path? = null): Reservation =
        withContext(Dispatchers.IO) {
            var total = 0L
            var unwritten = 0L
            openPartials().filter { part(it.id) != except }.forEach {
                val end = max(it.written, running[it.id] ?: 0)
                total += end
                unwritten += end - it.written
            }
            Reservation(total, unwritten)
        }

    /**
     * Dateinamen der gültigen Teilstände, damit die Bereinigung beim Start sie behält: lesbar, nicht verfallen, nicht
     * länger als angekündigt und von einem Teilnehmer aus [activeOwners].
     */
    internal suspend fun filesToKeep(activeOwners: Set<String>): Set<String> =
        gate.withLock {
            withContext(Dispatchers.IO) {
                openPartials()
                    .filter { it.owner in activeOwners }
                    .flatMap { listOf(part(it.id).fileName.toString(), meta(it.id).fileName.toString()) }
                    .toSet()
            }
        }

    private suspend fun lock(id: String): Boolean = gate.withLock { busy.add(id) }

    /** Auch nach einem Abbruch der Anfrage, sonst bliebe der Upload belegt. */
    private suspend fun unlock(id: String) {
        withContext(NonCancellable) {
            gate.withLock {
                busy.remove(id)
                running.remove(id)
            }
        }
    }

    private fun part(id: String): Path = storage.partialPath(id)

    private fun meta(id: String): Path = storage.partialMetaPath(id)

    private fun owned(
        uploader: Principal,
        id: String,
    ): Partial? = read(id)?.takeIf { it.owner == uploader.participantId.value }

    /**
     * Alle gültigen Teilstände. Verfallene und unbrauchbare verschwinden dabei. Ein belegter ([busy]) verfällt nicht und
     * bleibt liegen, wie in [sweep]. Aufruf nur unter [gate].
     */
    private fun openPartials(): List<Partial> =
        storage.partialIds().mapNotNull { id ->
            val active = id in busy
            read(id, expires = !active) ?: run {
                if (!active) delete(id)
                null
            }
        }

    /** `null`, wenn der Teilstand fehlt, unlesbar, verfallen (mit [expires]) oder länger als angekündigt ist. */
    private fun read(
        id: String,
        expires: Boolean = true,
    ): Partial? {
        if (!UPLOAD_ID.matches(id)) return null
        return try {
            val values = Properties()
            Files.newInputStream(meta(id)).use { values.load(it) }
            val data = part(id)
            val written = Files.size(data)
            val touched = Files.getLastModifiedTime(data).toMillis()
            val size = values.getProperty(KEY_SIZE)?.toLongOrNull()
            val owner = values.getProperty(KEY_OWNER)
            val name = values.getProperty(KEY_NAME)
            val fingerprint = values.getProperty(KEY_FINGERPRINT)
            if (size == null || owner == null || name == null || fingerprint == null) return null
            if (written > size || (expires && nowMillis() - touched > TTL_MILLIS)) return null
            Partial(id, owner, name, size, fingerprint, written, touched)
        } catch (missing: IOException) {
            null
        } catch (malformed: IllegalArgumentException) {
            null
        }
    }

    private fun touch(
        path: Path,
        millis: Long,
    ) {
        // Verwerfen kann jederzeit dazwischenkommen (Abmelden, Entfernen, Ende). Dann gibt es nichts zu stempeln.
        try {
            Files.setLastModifiedTime(path, FileTime.fromMillis(millis))
        } catch (gone: NoSuchFileException) {
            return
        }
    }

    private fun create(
        id: String,
        owner: String,
        rawFileName: String,
        size: Long,
        fingerprint: String,
    ) {
        val values = Properties()
        values.setProperty(KEY_OWNER, owner)
        values.setProperty(KEY_NAME, rawFileName)
        values.setProperty(KEY_SIZE, size.toString())
        values.setProperty(KEY_FINGERPRINT, fingerprint)
        Files.createFile(part(id))
        Files.setLastModifiedTime(part(id), FileTime.fromMillis(nowMillis()))
        Files.newOutputStream(meta(id)).use { values.store(it, null) }
    }

    private fun delete(id: String) {
        if (!UPLOAD_ID.matches(id)) return
        Files.deleteIfExists(meta(id))
        Files.deleteIfExists(part(id))
    }

    /** Schreibt [filled] schon gelesene Bytes und den Rest aus [source], höchstens [length]. Liefert die Zahl. */
    private suspend fun write(
        target: Path,
        source: ChunkSource,
        buffer: ByteArray,
        filled: Int,
        length: Long,
    ): Long =
        withContext(Dispatchers.IO) {
            var written = 0L
            try {
                // Ohne CREATE: Ein inzwischen verworfener Upload entsteht nicht neu.
                Files.newOutputStream(target, StandardOpenOption.WRITE, StandardOpenOption.APPEND).use { out ->
                    var count = filled
                    while (true) {
                        if (count > 0) {
                            val accepted = min(count.toLong(), length - written).toInt()
                            out.write(buffer, 0, accepted)
                            written += accepted
                        }
                        if (written >= length) break
                        count = source.read(buffer, 0, min(buffer.size.toLong(), length - written).toInt())
                        if (count < 0) break
                    }
                }
            } finally {
                touch(target, nowMillis())
            }
            written
        }

    /** SHA-256, CRC32 und Kopf der Datei in einem Durchgang. */
    private fun digest(path: Path): Triple<String, Long, ByteArray> {
        val sha = MessageDigest.getInstance("SHA-256")
        val crc = CRC32()
        val buffer = ByteArray(BUFFER_BYTES)
        var head = ByteArray(0)
        Files.newInputStream(path).use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (head.size < ContentInspector.HEAD_BYTES) {
                    head += buffer.copyOf(min(count, ContentInspector.HEAD_BYTES - head.size))
                }
                sha.update(buffer, 0, count)
                crc.update(buffer, 0, count)
            }
        }
        return Triple(sha.digest().joinToString("") { "%02x".format(it) }, crc.value, head)
    }

    companion object {
        /** Größe eines Stücks. Der Server nimmt höchstens so viel je Anfrage. */
        const val CHUNK_BYTES = 4L * 1024 * 1024

        /** Verfall nach der letzten Änderung. */
        const val TTL_MILLIS = 24L * 60 * 60 * 1000

        /** Haltezeit eines wegen des Standorts abgelehnten Teilstands. */
        const val LOCATION_HOLD_MILLIS = 15L * 60 * 1000

        const val MAX_OPEN_PER_PARTICIPANT = 8

        /** Wiedererkennung vom Gast: Prüfsummen von Anfang und Ende. */
        val FINGERPRINT = Regex("[0-9a-f]{8}-[0-9a-f]{8}")

        /** Form einer Upload-ID ([OpaqueId]). */
        val UPLOAD_ID = Regex("[A-Za-z0-9_-]{22}")

        private const val MAX_FINISHED = 64
        private const val BUFFER_BYTES = 64 * 1024
        private const val KEY_OWNER = "owner"
        private const val KEY_NAME = "name"
        private const val KEY_SIZE = "size"
        private const val KEY_FINGERPRINT = "fingerprint"
    }
}
