package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

private val IPV4 = Regex("((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)")
private val TOKEN = Regex("[A-Za-z0-9._~+/=-]{1,512}")
private val ID = Regex("[A-Za-z0-9_-]{1,64}")

private const val MAX_PORT = 65_535
private const val NANOS_PER_MILLI = 1_000_000L
private const val BUFFER_BYTES = 64 * 1024

/** Obergrenze für JSON-Antworten. Der Gastgeber ist fremde Software auf der anderen Seite. */
private const val MAX_JSON_BYTES = 1 shl 20
private const val MAX_CHUNK_BYTES = 16L shl 20

/** Fehlschläge in Folge, nach denen ein Upload aufgibt. Jeder Fortschritt setzt die Zählung zurück. */
private const val UPLOAD_ATTEMPTS = 5

private val RETRYABLE = setOf("wrong_offset", "upload_busy", "incomplete_upload", "service_busy", "too_many_uploads")

/** Antworten auf den Abschluss, die nur heißen: später noch einmal. */
private val COMPLETION_PENDING = setOf("upload_busy", "service_busy", "too_many_uploads")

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

private val json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

/**
 * Client eines Gasts (ADR 0029). Spricht genau ein Ziel: [host] (IPv4 aus dem QR-Code, keine Namensauflösung) und [port]
 * über TLS mit dem Schlüssel zu [hostFingerprint], nur über [network]. Kein HTTP, keine Weiterleitungen.
 *
 * [close] bricht laufende Anfragen ab, etwa wenn das Netz verloren geht. Danach ist der Client unbrauchbar.
 */
class SpaceClient(
    private val network: BoundNetwork,
    private val host: String,
    private val port: Int,
    hostFingerprint: String,
    private val token: String,
    private val connectTimeoutMillis: Int = 10_000,
    private val readTimeoutMillis: Int = 30_000,
    private val retryDelayMillis: Long = 500,
    /** So lange wartet ein Upload höchstens darauf, dass der Gastgeber den Abschluss fertig geprüft hat. */
    private val completionTimeoutMillis: Long = 600_000,
) : Closeable {
    private val tls = PinnedTls(hostFingerprint)

    /** Eine Instanz für alle Anfragen: Sonst teilt sich die Plattform keine offenen Verbindungen. */
    private val sockets = tls.context.socketFactory
    private val active: MutableSet<HttpsURLConnection> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var closed = false

    init {
        require(IPV4.matches(host)) { "Ziel muss eine IPv4-Adresse sein." }
        require(port in 1..MAX_PORT) { "Ungültiger Port." }
        require(TOKEN.matches(token)) { "Ungültiger Token." }
    }

    override fun close() {
        closed = true
        active.forEach { it.disconnect() }
    }

    suspend fun space(): SpaceInfo = get("/api/v1/space")

    suspend fun me(): Member = get("/api/v1/me")

    /** Meldet den Gast ab. Der Token ist danach ungültig, die Uploads bleiben. */
    suspend fun leave() {
        exchange("/api/v1/me", "DELETE") { it.expect(204) }
    }

    suspend fun media(
        cursor: String? = null,
        limit: Int? = null,
    ): MediaList {
        val query =
            listOfNotNull(
                cursor?.let { "cursor=" + URLEncoder.encode(it, "UTF-8") },
                limit?.let { "limit=$it" },
            ).joinToString("&")
        return get(if (query.isEmpty()) "/api/v1/media" else "/api/v1/media?$query")
    }

    /** Schreibt die JPEG-Vorschau nach [sink]. `404 preview_unavailable`, solange es keine gibt. */
    suspend fun preview(
        id: String,
        sink: OutputStream,
    ) {
        require(ID.matches(id)) { "Ungültige ID." }
        exchange("/api/v1/media/$id/preview", "GET") { connection ->
            connection.expect(200)
            connection.inputStream.use { it.copyTo(sink, BUFFER_BYTES) }
        }
    }

    /**
     * Schreibt den Inhalt ab [offset] nach [sink], höchstens [length] Bytes, und liefert die Zahl der Bytes. Ein
     * Abbruch wirft [IOException]; der Aufrufer setzt mit neuem [offset] fort.
     */
    suspend fun download(
        id: String,
        sink: OutputStream,
        offset: Long = 0,
        length: Long? = null,
    ): Long {
        require(ID.matches(id)) { "Ungültige ID." }
        require(offset >= 0 && (length == null || length > 0)) { "Ungültiger Bereich." }
        val range =
            if (offset == 0L && length == null) {
                null
            } else {
                "bytes=$offset-" + (length?.let { (offset + it - 1).toString() } ?: "")
            }
        return exchange("/api/v1/media/$id/content", "GET") { connection ->
            range?.let { connection.setRequestProperty("Range", it) }
            // Ohne 206 hätte der Gastgeber den Bereich ignoriert, das Angehängte wäre Datenmüll.
            connection.expect(if (range == null) 200 else 206)
            val expected = connection.getHeaderField("Content-Length")?.toLongOrNull()
            val copied = connection.inputStream.use { it.copyTo(sink, BUFFER_BYTES) }
            if (expected != null && copied != expected) throw IOException("Antwort abgeschnitten.")
            copied
        }
    }

    /**
     * Sendet in Stücken (ADR 0026). [open] liefert die Datei jedes Mal von vorn; nach einem Abbruch liest der Client bis
     * zum Stand des Gastgebers nur für die Prüfsumme und sendet ab dort weiter. [fingerprint] erkennt die Datei beim
     * Fortsetzen wieder (acht Hex-Zeichen, Bindestrich, acht Hex-Zeichen), auch über neue Client-Instanzen hinweg.
     */
    suspend fun upload(
        name: String,
        size: Long,
        fingerprint: String,
        keepLocation: Boolean = false,
        onProgress: (Long) -> Unit = {},
        open: () -> InputStream,
    ): Uploaded {
        require(size > 0) { "Leere Datei." }
        var failures = 0
        var reached = 0L
        while (true) {
            try {
                val begin: BeginAnswer =
                    post("/api/v1/uploads", json.encodeToString(BeginBody(name, size, fingerprint)))
                if (!ID.matches(begin.uploadId) || begin.offset !in 0..size || begin.chunkSize !in 1..MAX_CHUNK_BYTES) {
                    throw IOException("Unplausible Antwort des Gastgebers.")
                }
                if (begin.offset > reached) {
                    reached = begin.offset
                    failures = 0
                }
                val crc = sendFrom(begin, size, onProgress, open)
                val body = json.encodeToString(CompleteBody(crc.toString(16).padStart(8, '0'), keepLocation))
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
     * denselben Upload erneut ab: Solange er belegt ist, wartet er, danach liefert der Gastgeber das Ergebnis. Ein neues
     * `begin` gäbe nach wenigen `upload_busy` auf oder sendete die fertige Datei noch einmal.
     */
    private suspend fun complete(
        uploadId: String,
        body: String,
    ): Uploaded {
        val started = System.nanoTime()
        var lost = 0
        var answerLost = false
        while (true) {
            try {
                return post("/api/v1/uploads/$uploadId/complete", body)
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
            }
            delay(retryDelayMillis)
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
                    exchange("/api/v1/uploads/${begin.uploadId}?offset=$position", "PUT") { connection ->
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

    /**
     * Schreibt den Körper. Lehnt der Gastgeber früh ab, scheitert das Schreiben; dann zählt seine Antwort, sofern eine
     * ankam.
     */
    private fun HttpsURLConnection.sendBody(write: (OutputStream) -> Unit) {
        // Handshake vor dem Schreiben: Ein fremder Schlüssel bricht hier ab, ohne dass etwas gesendet wurde.
        connect()
        try {
            outputStream.use(write)
        } catch (failure: IOException) {
            val status = runCatching { responseCode }.getOrDefault(-1)
            if (status < 400) throw failure
        }
    }

    private suspend inline fun <reified T> get(path: String): T =
        json.decodeFromString(
            exchange(path, "GET") {
                it.expect(200)
                it.readJson()
            },
        )

    private suspend inline fun <reified T> post(
        path: String,
        body: String,
    ): T {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val answer =
            exchange(path, "POST") { connection ->
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.sendBody { it.write(bytes) }
                connection.expect(200, 201)
                connection.readJson()
            }
        return json.decodeFromString(answer)
    }

    /** Eine Anfrage. Ein Abbruch der Coroutine oder [close] trennt die Verbindung, auch mitten im Lesen. */
    private suspend fun <T> exchange(
        path: String,
        method: String,
        block: (HttpsURLConnection) -> T,
    ): T =
        withContext(Dispatchers.IO) {
            if (closed) throw IOException("Client geschlossen.")
            val connection =
                network.open(URL("https", host, port, path)) as? HttpsURLConnection
                    ?: throw IOException("Keine TLS-Verbindung.")
            connection.sslSocketFactory = sockets
            connection.hostnameVerifier = tls.hostnames
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.requestMethod = method
            connection.setRequestProperty("Authorization", "Bearer $token")
            active.add(connection)
            val done = AtomicBoolean(false)
            try {
                coroutineScope {
                    val watcher =
                        launch(Dispatchers.IO) {
                            try {
                                awaitCancellation()
                            } finally {
                                if (!done.get()) connection.disconnect()
                            }
                        }
                    try {
                        if (closed) throw IOException("Client geschlossen.")
                        block(connection).also { done.set(true) }
                    } catch (failure: IOException) {
                        // Nach einem Abbruch ist der Fehler die Folge des Trennens: als Abbruch melden.
                        ensureActive()
                        throw failure
                    } finally {
                        watcher.cancel()
                    }
                }
            } finally {
                active.remove(connection)
                // Nach einem Fehler ist die Verbindung in unbekanntem Zustand, nicht wiederverwenden.
                if (!done.get()) connection.disconnect()
            }
        }

    /** Prüft den Status. Alles andere, auch eine Weiterleitung, ist ein Fehler mit dem Code des Gastgebers. */
    private fun HttpsURLConnection.expect(vararg allowed: Int) {
        val status = responseCode
        if (status in allowed) {
            if (status == 204) inputStream.close()
            return
        }
        val code =
            try {
                errorStream?.use {
                    json
                        .parseToJsonElement(it.readLimited())
                        .jsonObject["error"]
                        ?.jsonPrimitive
                        ?.content
                }
            } catch (unreadable: IOException) {
                null
            } catch (notJson: IllegalArgumentException) {
                null
            }
        throw SpaceApiException(status, code ?: "unexpected_status")
    }

    private fun HttpsURLConnection.readJson(): String = inputStream.use { it.readLimited() }

    private fun InputStream.readLimited(): String {
        val collected = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) return collected.toString("UTF-8")
            if (collected.size() + count > MAX_JSON_BYTES) throw IOException("Antwort zu groß.")
            collected.write(buffer, 0, count)
        }
    }
}
