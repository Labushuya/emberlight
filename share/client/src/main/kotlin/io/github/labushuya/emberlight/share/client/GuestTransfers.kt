package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class TransferKind { UPLOAD, DOWNLOAD }

enum class TransferStatus { WAITING, RUNNING, DONE, FAILED, CANCELLED }

enum class TransferProblem {
    /** Das Speicherlimit des Space ist erreicht. */
    STORAGE_FULL,

    /** Dem Handy des Gastgebers fehlt Speicher. */
    HOST_DEVICE_FULL,
    TOO_LARGE,
    UNSUPPORTED,

    /** Der Gastgeber kann den Standort nicht entfernen. Senden nur nach Einwilligung. */
    LOCATION,

    /** Auf diesem Handy ließ sich der Standort nicht entfernen. Nichts wurde gesendet. */
    LOCATION_UNSENT,

    /** Die ausgewählte Datei ist nicht mehr lesbar. */
    SOURCE_UNREADABLE,

    /** Die Kopie ließ sich nicht in die Galerie schreiben. */
    LOCAL_WRITE,

    /** Der Download ist größer als angekündigt oder erlaubt. */
    SIZE_MISMATCH,

    /** Das Medium gibt es nicht mehr. */
    GONE,
    ENDED,
    FAILED,
}

/** Eine Übertragung, wie die Oberfläche sie zeigt. */
data class Transfer(
    val id: Long,
    val kind: TransferKind,
    val name: String,
    val total: Long,
    val done: Long = 0,
    val status: TransferStatus = TransferStatus.WAITING,
    val problem: TransferProblem? = null,
    /** Die Datei lag schon im Space. */
    val duplicate: Boolean = false,
    /** Bei Uploads die ID beim Gastgeber, sobald fertig. Bei Downloads die ID des Mediums. */
    val mediaId: String? = null,
    /** Zeit vom letzten gesendeten Byte bis zur Bestätigung des Gastgebers. */
    val completionMillis: Long? = null,
    /** Die Datei wird vor dem Senden geprüft und bereinigt. Gilt nur, solange sie läuft. */
    val preparing: Boolean = false,
) {
    val active: Boolean get() = status == TransferStatus.WAITING || status == TransferStatus.RUNNING
}

/**
 * Eine ausgewählte Datei. [open] liefert sie jedes Mal von vorn. [prepare] läuft vor dem Senden ohne Einwilligung
 * und entscheidet, welche Bytes hinausgehen. Ohne [prepare] gehen die von [open].
 */
class UploadSource(
    val name: String,
    val size: Long,
    val fingerprint: String,
    val prepare: (suspend () -> Preparation)? = null,
    val open: () -> InputStream,
)

/** Ergebnis der Vorbereitung. */
sealed interface Preparation {
    /** Die Datei kann gehen, wie sie ist. */
    data object Unchanged : Preparation

    /**
     * Gesendet wird [source], eine eigene Kopie: Größe und Wiedererkennung gelten für sie. [changed]: Ihre Bytes weichen
     * vom Original ab. [isPresent] ist `false`, wenn die Kopie fehlt und neu entstehen muss. [discard] löscht sie, auch
     * mehrfach.
     */
    class Copy(
        val source: UploadSource,
        val changed: Boolean,
        val isPresent: () -> Boolean,
        val discard: () -> Unit,
    ) : Preparation

    /** Nichts wird gesendet. */
    class Refused(
        val problem: TransferProblem,
    ) : Preparation
}

/** Ziel eines Downloads. Erst [commit] macht die Kopie sichtbar. */
interface DownloadTarget {
    suspend fun open(): OutputStream

    suspend fun commit()

    /** Verwirft die unfertige Kopie. Mehrfacher Aufruf ist erlaubt. */
    suspend fun discard()
}

/** Die Datei ließ sich nicht öffnen. Keine [IOException]: Der Client soll nicht wiederholen. */
private class SourceUnreadable : RuntimeException()

private class LocalWriteFailed : RuntimeException()

/** Zählt, was in der Kopie angekommen ist. Fehler beim Schreiben sind keine Netzfehler. */
private class CountingOutput(
    private val target: OutputStream,
    private val onCount: (Long) -> Unit,
) : OutputStream() {
    var count = 0L
        private set

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

    override fun write(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ) {
        try {
            target.write(buffer, offset, length)
        } catch (failure: IOException) {
            throw LocalWriteFailed()
        }
        count += length
        onCount(count)
    }

    override fun close() {
        try {
            target.close()
        } catch (failure: IOException) {
            throw LocalWriteFailed()
        }
    }
}

private class Work(
    val source: UploadSource? = null,
    val media: MediaItem? = null,
    val target: DownloadTarget? = null,
) {
    var keepLocation = false

    /** Behalten über Unterbrechungen, bis die Übertragung endet. */
    var prepared: Preparation? = null

    /** Beim Gastgeber liegen Bytes, die vom Original abweichen. */
    var sentChanged = false

    fun discardPrepared() {
        (prepared as? Preparation.Copy)?.discard?.invoke()
        prepared = null
    }

    /** Der Space, für den ausgewählt wurde. */
    var owner: String? = null

    @Volatile
    var uploadId: String? = null
    var output: CountingOutput? = null
}

private const val ATTEMPTS = 5
private const val NANOS_PER_MILLI = 1_000_000L
private const val PROGRESS_STEP = 256L * 1024
private val BUSY = setOf("service_busy", "too_many_uploads", "upload_busy", "too_many_open_uploads")

/**
 * Warteschlange für Hoch- und Herunterladen des Gasts. Je Richtung läuft eine Übertragung. Sie läuft nur, solange
 * [content] da ist: Geht die Verbindung verloren, wartet sie und setzt danach fort. Sie gilt nur für den Space, für den
 * sie ausgewählt wurde ([space]): In einem anderen wird sie abgebrochen. Alle Aufrufe kommen von dem Thread, auf dem
 * [scope] läuft. [onPrepared] meldet Dauer und Größe jeder Vorbereitung, für die Diagnose.
 */
class GuestTransfers(
    private val scope: CoroutineScope,
    private val content: StateFlow<GuestContent?>,
    private val retryPauseMillis: Long = 2_000,
    private val nanos: () -> Long = System::nanoTime,
    private val space: () -> String? = { null },
    private val onPrepared: (millis: Long, bytes: Long) -> Unit = { _, _ -> },
) {
    private val mutable = MutableStateFlow<List<Transfer>>(emptyList())
    val transfers: StateFlow<List<Transfer>> = mutable.asStateFlow()

    private val works = HashMap<Long, Work>()
    private val running = HashMap<Long, Job>()
    private var nextId = 0L

    init {
        TransferKind.entries.forEach { kind -> scope.launch { serve(kind) } }
    }

    fun upload(sources: List<UploadSource>) {
        sources.forEach { source ->
            add(TransferKind.UPLOAD, source.name, source.size, null, Work(source = source))
        }
    }

    /** Lädt Medien herunter. Was schon wartet oder läuft, kommt nicht doppelt. */
    fun download(items: List<Pair<MediaItem, DownloadTarget>>) {
        items.forEach { (media, target) ->
            val queued = mutable.value.any { it.kind == TransferKind.DOWNLOAD && it.mediaId == media.id && it.active }
            if (!queued) {
                val work = Work(media = media, target = target)
                add(TransferKind.DOWNLOAD, media.name ?: media.id, media.size, media.id, work)
            }
        }
    }

    fun cancel(id: Long) {
        val current = find(id) ?: return
        if (!current.active && current.status != TransferStatus.FAILED) return
        change(id) { it.copy(status = TransferStatus.CANCELLED, problem = null) }
        // Läuft sie, räumt ihr Auftrag auf.
        val job = running[id]
        if (job != null) job.cancel() else scope.launch { cleanUp(id, content.value) }
    }

    /**
     * Neuer Versuch. [keepLocation] ist die Einwilligung, eine Datei samt Standort zu senden. Sie gilt für genau diesen
     * Eintrag, bis er fertig, abgebrochen oder entfernt ist. Ein Versuch ohne Einwilligung nimmt sie nicht zurück.
     */
    fun retry(
        id: Long,
        keepLocation: Boolean = false,
    ) {
        val current = find(id) ?: return
        if (current.status != TransferStatus.FAILED) return
        if (keepLocation) works[id]?.keepLocation = true
        change(id) { it.copy(status = TransferStatus.WAITING, problem = null) }
    }

    /**
     * Entfernt Erledigtes aus der Liste. Ein gescheiterter Upload kann beim Gastgeber noch liegen (etwa samt Standort bis
     * zur Einwilligung), er wird dabei verworfen.
     */
    fun clearFinished() {
        mutable.value.filter { !it.active }.forEach {
            if (it.kind == TransferKind.UPLOAD && it.status == TransferStatus.FAILED) {
                cancel(it.id)
                mutable.update { list -> list.filterNot { entry -> entry.id == it.id } }
            } else {
                remove(it.id)
            }
        }
    }

    /**
     * Vor dem Anfragen der Medienliste aufrufen und das Ergebnis mit den Kennungen der vollständigen Antwort: Fertige
     * Uploads, die darin fehlen, sind nicht mehr im Space. Was erst nach dem Anfragen fertig wird, kann in der Antwort
     * noch fehlen und bleibt.
     */
    fun reconcileUploads(): (Set<String>) -> Unit {
        val known = finishedUploads()
        return { present -> known.filterNot { it.mediaId in present }.forEach { remove(it.id) } }
    }

    /** Nach dem Zurückziehen: Uploads dieser Medien behaupten nicht länger, sie seien im Space. */
    fun forgetUploads(mediaIds: Set<String>) {
        finishedUploads().filter { it.mediaId in mediaIds }.forEach { remove(it.id) }
    }

    private fun finishedUploads(): List<Transfer> =
        mutable.value.filter {
            it.kind == TransferKind.UPLOAD && it.status == TransferStatus.DONE && works[it.id]?.owner == space()
        }

    /** Bricht alles ab und leert die Liste, etwa beim Verlassen. */
    fun reset() {
        mutable.value.forEach { cancel(it.id) }
        mutable.value = emptyList()
    }

    private fun add(
        kind: TransferKind,
        name: String,
        total: Long,
        mediaId: String?,
        work: Work,
    ) {
        val id = ++nextId
        work.owner = space()
        works[id] = work
        mutable.update { it + Transfer(id, kind, name, total, mediaId = mediaId) }
    }

    private fun remove(id: Long) {
        mutable.update { list -> list.filterNot { it.id == id } }
        // Die Kopie eines gescheiterten Downloads ist schon verworfen.
        if (running[id] == null) works.remove(id)
    }

    private fun find(id: Long) = mutable.value.firstOrNull { it.id == id }

    private fun change(
        id: Long,
        transform: (Transfer) -> Transfer,
    ) = mutable.update { list -> list.map { if (it.id == id) transform(it) else it } }

    /** Fortschritt und Ergebnis zählen nur für eine laufende Übertragung: Ein Abbruch bleibt ein Abbruch. */
    private fun report(
        id: Long,
        transform: (Transfer) -> Transfer,
    ) = change(id) { if (it.status == TransferStatus.RUNNING) transform(it) else it }

    private suspend fun serve(kind: TransferKind) {
        while (true) {
            val (next, client) =
                combine(mutable, content) { list, client ->
                    val waiting = list.firstOrNull { it.kind == kind && it.status == TransferStatus.WAITING }
                    if (waiting != null && client != null) waiting to client else null
                }.first { it != null }!!
            run(next.id, client)
        }
    }

    private suspend fun run(
        id: Long,
        client: GuestContent,
    ) {
        val work = works[id] ?: return
        // Nie in einen anderen Space, als ausgewählt wurde.
        if (work.owner != space()) return cancel(id)
        change(id) { it.copy(status = TransferStatus.RUNNING) }
        val job = scope.launch { execute(id, work, client) }
        running[id] = job
        // Verbindung weg: sofort abbrechen, nichts läuft über ein verlorenes Netz weiter.
        val watcher =
            scope.launch {
                content.first { it !== client }
                job.cancel()
            }
        job.join()
        watcher.cancel()
        running.remove(id)
        when (find(id)?.status) {
            TransferStatus.RUNNING -> {
                change(id) { it.copy(status = TransferStatus.WAITING, preparing = false) }
            }

            TransferStatus.CANCELLED, TransferStatus.FAILED, null -> {
                cleanUp(id, client)
            }

            else -> {}
        }
    }

    private suspend fun execute(
        id: Long,
        work: Work,
        client: GuestContent,
    ) {
        var failures = 0
        var reached = -1L
        while (true) {
            try {
                if (work.source != null) send(id, work, work.source, client) else fetch(id, work, client)
                return
            } catch (refused: SpaceApiException) {
                if (refused.code !in BUSY) return fail(id, problemOf(refused.code))
            } catch (lost: IOException) {
                // Verbindung weg: Der Wächter bricht ab. Sonst ein Aussetzer, dann noch einmal.
                if (content.value !== client) return
            } catch (unreadable: SourceUnreadable) {
                return fail(id, TransferProblem.SOURCE_UNREADABLE)
            } catch (local: LocalWriteFailed) {
                return fail(id, TransferProblem.LOCAL_WRITE)
            } catch (oversized: ResponseTooLargeException) {
                return fail(id, TransferProblem.SIZE_MISMATCH)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (short: IllegalStateException) {
                return fail(id, TransferProblem.SOURCE_UNREADABLE)
            } catch (invalid: IllegalArgumentException) {
                return fail(id, TransferProblem.FAILED)
            } catch (denied: SecurityException) {
                return fail(id, TransferProblem.SOURCE_UNREADABLE)
            }
            val done = find(id)?.done ?: 0
            if (done > reached) {
                reached = done
                failures = 0
            }
            if (++failures >= ATTEMPTS) return fail(id, TransferProblem.FAILED)
            delay(retryPauseMillis)
        }
    }

    /** Die Quelle, deren Bytes gesendet werden, oder `null`, wenn nichts gesendet wird. */
    private suspend fun prepared(
        id: Long,
        work: Work,
        source: UploadSource,
        client: GuestContent,
    ): UploadSource? {
        if (work.keepLocation) {
            // Mit Einwilligung geht das Original. Ein Teilstand der bereinigten Bytes passt nicht dazu.
            val stale = work.uploadId
            if (work.sentChanged && stale != null) {
                try {
                    client.cancelUpload(stale)
                } catch (gone: SpaceApiException) {
                    // Schon verfallen.
                }
                work.uploadId = null
                work.sentChanged = false
            }
            work.discardPrepared()
            return source
        }
        val prepare = source.prepare ?: return source
        val kept = work.prepared?.takeUnless { it is Preparation.Copy && !it.isPresent() }
        val preparation =
            kept ?: run {
                report(id) { it.copy(preparing = true) }
                val started = nanos()
                val fresh = prepare()
                val bytes = (fresh as? Preparation.Copy)?.source?.size ?: source.size
                onPrepared((nanos() - started) / NANOS_PER_MILLI, bytes)
                fresh
            }
        return when (preparation) {
            is Preparation.Refused -> {
                fail(id, preparation.problem)
                null
            }

            Preparation.Unchanged -> {
                work.prepared = preparation
                source
            }

            is Preparation.Copy -> {
                work.prepared = preparation
                work.sentChanged = preparation.changed
                preparation.source
            }
        }
    }

    private suspend fun send(
        id: Long,
        work: Work,
        original: UploadSource,
        client: GuestContent,
    ) {
        val source = prepared(id, work, original, client) ?: return
        report(id) { it.copy(preparing = false, total = source.size, done = minOf(it.done, source.size)) }
        var sentAt: Long? = null
        val result =
            client.upload(
                name = source.name,
                size = source.size,
                fingerprint = source.fingerprint,
                keepLocation = work.keepLocation,
                onStarted = { work.uploadId = it },
                onProgress = { position ->
                    if (position >= source.size) sentAt = nanos()
                    report(id) { it.copy(done = position) }
                },
                open = {
                    try {
                        source.open()
                    } catch (missing: FileNotFoundException) {
                        throw SourceUnreadable()
                    } catch (unreadable: IOException) {
                        throw SourceUnreadable()
                    }
                },
            )
        val completion = sentAt?.let { (nanos() - it) / NANOS_PER_MILLI }
        work.discardPrepared()
        report(id) {
            it.copy(
                status = TransferStatus.DONE,
                done = source.size,
                duplicate = result.duplicate,
                mediaId = result.id,
                completionMillis = completion,
            )
        }
    }

    private suspend fun fetch(
        id: Long,
        work: Work,
        client: GuestContent,
    ) {
        val media = checkNotNull(work.media)
        val target = checkNotNull(work.target)
        // Vor dem Anlegen der Kopie: Eine unmögliche Größe belegt keinen Platz.
        if (!MediaBounds.allows(media)) return fail(id, TransferProblem.SIZE_MISMATCH)
        val output =
            work.output ?: run {
                val opened =
                    try {
                        target.open()
                    } catch (failure: IOException) {
                        throw LocalWriteFailed()
                    }
                var shown = 0L
                CountingOutput(opened) { count ->
                    if (count - shown >= PROGRESS_STEP || count >= media.size) {
                        shown = count
                        report(id) { it.copy(done = count) }
                    }
                }.also { work.output = it }
            }
        // Nach einer Unterbrechung geht es ab dem weiter, was schon in der Kopie steht.
        while (output.count < media.size) {
            val before = output.count
            // Höchstens die gemeldete Größe. Ein neuer Strom je Versuch zählt nur den Rest.
            client.download(media.id, BoundedOutputStream(output, media.size - before), offset = before)
            if (output.count == before) throw IOException("Keine weiteren Daten.")
        }
        if (output.count != media.size) return fail(id, TransferProblem.FAILED)
        withContext(NonCancellable) {
            output.close()
            try {
                target.commit()
            } catch (failure: IOException) {
                throw LocalWriteFailed()
            }
            work.output = null
            report(id) { it.copy(status = TransferStatus.DONE, done = media.size) }
        }
    }

    private fun fail(
        id: Long,
        problem: TransferProblem,
    ) {
        report(id) { it.copy(status = TransferStatus.FAILED, problem = problem) }
        // Ist der Speicher voll, scheiterten die wartenden Dateien genauso.
        if (problem == TransferProblem.STORAGE_FULL || problem == TransferProblem.HOST_DEVICE_FULL) {
            mutable.update { list ->
                list.map {
                    if (it.kind == TransferKind.UPLOAD && it.status == TransferStatus.WAITING) {
                        works[it.id]?.discardPrepared()
                        it.copy(status = TransferStatus.FAILED, problem = problem)
                    } else {
                        it
                    }
                }
            }
        }
    }

    /** Nach Abbruch oder Fehler: unfertige Kopie und angefangenen Upload verwerfen. */
    private suspend fun cleanUp(
        id: Long,
        client: GuestContent?,
    ) {
        val work = works[id] ?: return
        val cancelled = find(id)?.status != TransferStatus.FAILED
        // „Erneut versuchen“ erzeugt die Kopie neu, mit denselben Bytes.
        work.discardPrepared()
        withContext(NonCancellable) {
            work.output?.let { output ->
                work.output = null
                try {
                    output.close()
                } catch (ignored: LocalWriteFailed) {
                    // Die Kopie wird ohnehin verworfen.
                }
            }
            try {
                work.target?.discard()
            } catch (ignored: IOException) {
                // Ausstehende Kopien sind unsichtbar und werden beim nächsten Lauf entfernt.
            }
        }
        val uploadId = work.uploadId
        if (cancelled && uploadId != null && client != null) {
            work.uploadId = null
            try {
                client.cancelUpload(uploadId)
            } catch (ignored: IOException) {
                // Der Gastgeber verwirft alte Teilstände selbst.
            }
        }
        // Ein abgebrochener Eintrag lässt sich nicht wiederholen.
        if (cancelled) works.remove(id)
    }

    private fun problemOf(code: String): TransferProblem =
        when (code) {
            "storage_full" -> TransferProblem.STORAGE_FULL
            "device_storage_low" -> TransferProblem.HOST_DEVICE_FULL
            "payload_too_large" -> TransferProblem.TOO_LARGE
            "unsupported_media_type" -> TransferProblem.UNSUPPORTED
            "location_not_removable" -> TransferProblem.LOCATION
            "not_found" -> TransferProblem.GONE
            "space_closed", "unauthorized" -> TransferProblem.ENDED
            else -> TransferProblem.FAILED
        }
}
