package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.util.zip.CRC32
import javax.net.ssl.SSLException

private val TOKEN = Regex("[A-Za-z0-9._~+/=-]{1,512}")
private val ID = Regex("[A-Za-z0-9_-]{1,64}")

private const val BUFFER_BYTES = 64 * 1024
private const val NANOS_PER_MILLI = 1_000_000L

private const val MAX_CHUNK_BYTES = 16L shl 20
private const val HTTP_NOT_FOUND = 404

/** Fehlschläge in Folge, nach denen ein Upload aufgibt. Jeder Fortschritt setzt die Zählung zurück. */
private const val UPLOAD_ATTEMPTS = 5

private val RETRYABLE = setOf("wrong_offset", "upload_busy", "incomplete_upload", "service_busy", "too_many_uploads")

/** Antworten auf den Abschluss, die nur heißen: später noch einmal. */
private val COMPLETION_PENDING = setOf("upload_busy", "service_busy", "too_many_uploads")

/** Die Pause zwischen zwei Nachfragen zum Abschluss wächst bis zu diesem Vielfachen der ersten (500 ms auf 3 s). */
private const val COMPLETION_PAUSE_FACTOR = 6

@Serializable
private data class BeginBody(
    val name: String,
    val size: Long,
    val fingerprint: String,
)

@Serializable
private data class BeginAnswer(
    val uploadId: String,
    val offset: Long,
    val chunkSize: Long,
)

@Serializable
private data class CompleteBody(
    val crc32: String,
    val keepLocation: Boolean,
)

/**
 * Client eines Gasts (ADR 0029). Spricht genau ein Ziel: [host] (IPv4 aus dem QR-Code, keine Namensauflösung) und [port]
 * über TLS mit dem Schlüssel zu [hostFingerprint], nur über [network]. Kein HTTP, keine Weiterleitungen.
 *
 * [close] bricht laufende Anfragen ab, etwa wenn das Netz verloren geht. Danach ist der Client unbrauchbar.
 */
class SpaceClient(
    network: BoundNetwork,
    host: String,
    port: Int,
    hostFingerprint: String,
    token: String,
    connectTimeoutMillis: Int = 10_000,
    readTimeoutMillis: Int = 30_000,
    private val retryDelayMillis: Long = 500,
    /** So lange wartet ein Upload höchstens darauf, dass der Gastgeber den Abschluss fertig geprüft hat. */
    private val completionTimeoutMillis: Long = 600_000,
) : Closeable,
    GuestContent {
    private val transport =
        Transport(network, host, port, hostFingerprint, token, connectTimeoutMillis, readTimeoutMillis)

    @Volatile
    private var closed = false

    init {
        require(TOKEN.matches(token)) { "Ungültiger Token." }
    }

    override fun close() {
        closed = true
        transport.close()
    }

    suspend fun space(): SpaceInfo = transport.get("/api/v1/space")

    suspend fun me(): Member = transport.get("/api/v1/me")

    /** Meldet den Gast ab. Der Token ist danach ungültig, die Uploads bleiben. */
    suspend fun leave() {
        transport.request("/api/v1/me", "DELETE") { it.expect(204) }
    }

    override suspend fun media(
        cursor: String?,
        limit: Int?,
    ): MediaList {
        val query =
            listOfNotNull(
                cursor?.let { "cursor=" + URLEncoder.encode(it, "UTF-8") },
                limit?.let { "limit=$it" },
            ).joinToString("&")
        return transport.get(if (query.isEmpty()) "/api/v1/media" else "/api/v1/media?$query")
    }

    /** Schreibt die JPEG-Vorschau nach [sink]. `404 preview_unavailable`, solange es keine gibt. */
    override suspend fun preview(
        id: String,
        sink: OutputStream,
    ) {
        require(ID.matches(id)) { "Ungültige ID." }
        transport.exchange("/api/v1/media/$id/preview", "GET") { connection ->
            connection.expect(200)
            connection.inputStream.use { it.copyTo(sink, BUFFER_BYTES) }
        }
    }

    /**
     * Schreibt den Inhalt ab [offset] nach [sink], höchstens [length] Bytes, und liefert die Zahl der Bytes. Ein
     * Abbruch wirft [IOException]; der Aufrufer setzt mit neuem [offset] fort.
     */
    override suspend fun download(
        id: String,
        sink: OutputStream,
        offset: Long,
        length: Long?,
    ): Long {
        require(ID.matches(id)) { "Ungültige ID." }
        require(offset >= 0 && (length == null || length > 0)) { "Ungültiger Bereich." }
        val range =
            if (offset == 0L && length == null) {
                null
            } else {
                "bytes=$offset-" + (length?.let { (offset + it - 1).toString() } ?: "")
            }
        return transport.exchange("/api/v1/media/$id/content", "GET") { connection ->
            range?.let { connection.setRequestProperty("Range", it) }
            // Ohne 206 hätte der Gastgeber den Bereich ignoriert, das Angehängte wäre Datenmüll.
            connection.expect(if (range == null) 200 else 206)
            val expected = connection.getHeaderField("Content-Length")?.toLongOrNull()
            val copied = connection.inputStream.use { it.copyTo(sink, BUFFER_BYTES) }
            if (expected != null && copied != expected) throw IOException("Antwort abgeschnitten.")
            copied
        }
    }

    override suspend fun remove(id: String) {
        require(ID.matches(id)) { "Ungültige ID." }
        try {
            transport.request("/api/v1/media/$id", "DELETE") { it.expect(204) }
        } catch (refused: SpaceApiException) {
            if (refused.status != HTTP_NOT_FOUND) throw refused
        }
    }

    override fun openMedia(
        id: String,
        offset: Long,
    ): MediaStream {
        require(ID.matches(id)) { "Ungültige ID." }
        require(offset >= 0) { "Ungültiger Bereich." }
        return transport.stream("/api/v1/media/$id/content", offset)
    }

    override suspend fun cancelUpload(uploadId: String) {
        require(ID.matches(uploadId)) { "Ungültige ID." }
        transport.exchange("/api/v1/uploads/$uploadId", "DELETE") { it.expect(204) }
    }

    /**
     * Sendet in Stücken (ADR 0026). [open] liefert die Datei jedes Mal von vorn; nach einem Abbruch liest der Client bis
     * zum Stand des Gastgebers nur für die Prüfsumme und sendet ab dort weiter. [fingerprint] erkennt die Datei beim
     * Fortsetzen wieder (acht Hex-Zeichen, Bindestrich, acht Hex-Zeichen), auch über neue Client-Instanzen hinweg.
     */
    override suspend fun upload(
        name: String,
        size: Long,
        fingerprint: String,
        keepLocation: Boolean,
        onStarted: (String) -> Unit,
        onProgress: (Long) -> Unit,
        open: () -> InputStream,
    ): Uploaded {
        require(size > 0) { "Leere Datei." }
        var failures = 0
        var reached = 0L
        while (true) {
            try {
                val begin: BeginAnswer =
                    transport.post("/api/v1/uploads", BeginBody(name, size, fingerprint), 200, 201)
                if (!ID.matches(begin.uploadId) || begin.offset !in 0..size || begin.chunkSize !in 1..MAX_CHUNK_BYTES) {
                    throw IOException("Unplausible Antwort des Gastgebers.")
                }
                if (begin.offset > reached) {
                    reached = begin.offset
                    failures = 0
                }
                onStarted(begin.uploadId)
                // Liegt schon alles beim Gastgeber, fehlt nur der Abschluss.
                if (begin.offset == size) onProgress(size)
                val crc = sendFrom(begin, size, onProgress, open)
                val body = CompleteBody(crc.toString(16).padStart(8, '0'), keepLocation)
                return complete(begin.uploadId, body)
            } catch (failure: IOException) {
                // Ein fremder Schlüssel oder eine klare Absage wird durch Wiederholen nicht besser.
                val permanent = failure is SSLException || (failure is SpaceApiException && failure.code !in RETRYABLE)
                if (closed || permanent || ++failures >= UPLOAD_ATTEMPTS) throw failure
                delay(retryDelayMillis)
            }
        }
    }

    /**
     * Schließt den Upload ab. Der Gastgeber prüft dabei die ganze Datei, bei großen Videos länger als das Lesezeitlimit
     * oder der Leerlauf der TLS-Front, und arbeitet weiter, wenn die Verbindung abreißt. Deshalb fragt der Client
     * denselben Upload erneut ab: Solange er belegt ist, wartet er mit wachsender Pause ([COMPLETION_PAUSE_FACTOR]),
     * danach liefert der Gastgeber das Ergebnis. Ein neues
     * `begin` gäbe nach wenigen `upload_busy` auf oder sendete die fertige Datei noch einmal.
     */
    private suspend fun complete(
        uploadId: String,
        body: CompleteBody,
    ): Uploaded {
        val started = System.nanoTime()
        var lost = 0
        var answerLost = false
        var pause = retryDelayMillis
        while (true) {
            try {
                return transport.post("/api/v1/uploads/$uploadId/complete", body, 200, 201)
            } catch (failure: SpaceApiException) {
                // Nach einer verlorenen Antwort kennt der Gastgeber den Upload nicht immer: dann von vorn.
                if (answerLost && failure.code == "not_found") throw IOException("Abschluss unbestätigt.", failure)
                if (failure.code !in COMPLETION_PENDING) throw failure
                // Nicht wiederholbar, sonst begänne die Wartezeit von vorn.
                if (System.nanoTime() - started >= completionTimeoutMillis * NANOS_PER_MILLI) {
                    throw SpaceApiException(failure.status, "completion_timeout")
                }
                // Der Gastgeber antwortet: Die Zählung verlorener Antworten beginnt neu.
                lost = 0
            } catch (failure: IOException) {
                if (closed || failure is SSLException || ++lost >= UPLOAD_ATTEMPTS) throw failure
                answerLost = true
                // Nach einer verlorenen Antwort kann das Ergebnis schon vorliegen.
                pause = retryDelayMillis
            }
            delay(pause)
            pause = minOf(pause * 3 / 2, retryDelayMillis * COMPLETION_PAUSE_FACTOR)
        }
    }

    /** Sendet ab dem Stand aus [begin] und liefert die CRC-32 der ganzen Datei. */
    private suspend fun sendFrom(
        begin: BeginAnswer,
        size: Long,
        onProgress: (Long) -> Unit,
        open: () -> InputStream,
    ): Long =
        withContext(Dispatchers.IO) {
            val crc = CRC32()
            open().use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                input.pump(begin.offset, buffer, crc, null)
                var position = begin.offset
                while (position < size) {
                    ensureActive()
                    val length = minOf(begin.chunkSize, size - position)
                    transport.exchange("/api/v1/uploads/${begin.uploadId}?offset=$position", "PUT") { connection ->
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/octet-stream")
                        connection.setFixedLengthStreamingMode(length)
                        connection.sendBody { out -> input.pump(length, buffer, crc, out) }
                        connection.expect(200)
                        connection.readJson()
                    }
                    position += length
                    onProgress(position)
                }
            }
            crc.value
        }

    /** Liest genau [count] Bytes, rechnet sie in [crc] ein und schreibt sie nach [out], falls vorhanden. */
    private fun InputStream.pump(
        count: Long,
        buffer: ByteArray,
        crc: CRC32,
        out: OutputStream?,
    ) {
        var left = count
        while (left > 0) {
            val read = read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            // Keine IOException: Eine zu kurze Quelle wird durch Wiederholen nicht länger.
            check(read >= 0) { "Die Datei ist kürzer als angegeben." }
            crc.update(buffer, 0, read)
            out?.write(buffer, 0, read)
            left -= read
        }
    }
}
