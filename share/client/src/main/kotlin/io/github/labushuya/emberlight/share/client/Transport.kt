package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

private val IPV4 = Regex("((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)")

private const val MAX_PORT = 65_535

/** Obergrenze für JSON-Antworten. Der Gastgeber ist fremde Software auf der anderen Seite. */
private const val MAX_JSON_BYTES = 1 shl 20

/** Trägt die Anfragen aus [Transport.request]. Ein abgebrochener Aufrufer wartet nicht auf ihr blockierendes Ende. */
private val detached = CoroutineScope(SupervisorJob() + Dispatchers.IO)

internal val json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

/**
 * Verbindung zu genau einem Gastgeber: [host] (IPv4 aus dem QR-Code, keine Namensauflösung) und [port] über TLS mit dem
 * Schlüssel zu [hostFingerprint], nur über [network]. Mit [token] als Zugangsschlüssel, ohne ihn nur für den Beitritt.
 */
internal class Transport(
    private val network: BoundNetwork,
    private val host: String,
    private val port: Int,
    hostFingerprint: String,
    private val token: String?,
    private val connectTimeoutMillis: Int,
    private val readTimeoutMillis: Int,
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
    }

    override fun close() {
        closed = true
        active.forEach { it.disconnect() }
    }

    suspend inline fun <reified T> get(path: String): T =
        json.decodeFromString(
            request(path, "GET") {
                it.expect(200)
                it.readJson()
            },
        )

    suspend inline fun <reified B, reified T> post(
        path: String,
        body: B,
        vararg expected: Int,
    ): T = json.decodeFromString(send(path, body, *expected))

    /** POST mit JSON-Körper. Liefert den Antworttext, bei `204` leer. */
    suspend inline fun <reified B> send(
        path: String,
        body: B,
        vararg expected: Int,
    ): String {
        val bytes = json.encodeToString(body).toByteArray(Charsets.UTF_8)
        return request(path, "POST") { connection ->
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.sendBody { it.write(bytes) }
            connection.expect(*expected)
            if (connection.responseCode == 204) "" else connection.readJson()
        }
    }

    private fun open(
        path: String,
        method: String,
    ): HttpsURLConnection {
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
        // Fest statt der Kennung des Geräts: Der Gastgeber nimmt nur ASCII an (ADR 0013), und das Modell geht ihn nichts an.
        connection.setRequestProperty("User-Agent", "emberlight")
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        return connection
    }

    /**
     * Ein Datenstrom ab [offset] für den Videoplayer, blockierend. Er zählt zu den laufenden Anfragen: [close] trennt ihn.
     */
    fun stream(
        path: String,
        offset: Long,
    ): MediaStream {
        val connection = open(path, "GET")
        active.add(connection)
        val release = {
            active.remove(connection)
            connection.disconnect()
        }
        var handedOut = false
        try {
            if (closed) throw IOException("Client geschlossen.")
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            connection.expect(if (offset > 0) 206 else 200)
            val length =
                connection.getHeaderField("Content-Length")?.toLongOrNull()
                    ?: throw IOException("Antwort ohne Länge.")
            val stream = MediaStream(connection.inputStream, length, release)
            handedOut = true
            return stream
        } finally {
            if (!handedOut) release()
        }
    }

    /**
     * Wie [exchange], aber ein Abbruch kehrt sofort zurück: Trennen beendet nicht jede blockierende Anfrage, etwa
     * während des Verbindens. Sie läuft dann für sich zu Ende. Nur für Anfragen, deren [block] nichts vom Aufrufer
     * liest oder beschreibt, sonst griffe er nach dem Abbruch noch darauf zu.
     */
    suspend fun <T> request(
        path: String,
        method: String,
        block: (HttpsURLConnection) -> T,
    ): T {
        val call = detached.async { exchange(path, method, block) }
        try {
            return call.await()
        } finally {
            call.cancel()
        }
    }

    /** Eine Anfrage. Ein Abbruch der Coroutine oder [close] trennt die Verbindung, auch mitten im Lesen. */
    suspend fun <T> exchange(
        path: String,
        method: String,
        block: (HttpsURLConnection) -> T,
    ): T =
        withContext(Dispatchers.IO) {
            val connection = open(path, method)
            active.add(connection)
            val done = AtomicBoolean(false)
            try {
                coroutineScope {
                    // Sofort anlaufen: Ein Abbruch vor dem Start ließe den Block sonst aus, und nichts würde getrennt.
                    val watcher =
                        launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) {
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
                    } catch (failure: RuntimeException) {
                        // Das JDK wirft beim Trennen aus einem anderen Thread auch NullPointerException statt
                        // IOException (auf dem CI-Runner gemessen). Ungefangen beendete sie die Sitzung.
                        ensureActive()
                        if (closed) throw IOException("Client geschlossen.", failure)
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
}

/**
 * Schreibt den Körper. Lehnt der Gastgeber früh ab, scheitert das Schreiben; dann zählt seine Antwort, sofern eine
 * ankam.
 */
internal fun HttpsURLConnection.sendBody(write: (OutputStream) -> Unit) {
    // Handshake vor dem Schreiben: Ein fremder Schlüssel bricht hier ab, ohne dass etwas gesendet wurde.
    connect()
    try {
        outputStream.use(write)
    } catch (failure: IOException) {
        val status = runCatching { responseCode }.getOrDefault(-1)
        if (status < 400) throw failure
    }
}

/** Prüft den Status. Alles andere, auch eine Weiterleitung, ist ein Fehler mit dem Code des Gastgebers. */
internal fun HttpsURLConnection.expect(vararg allowed: Int) {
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

internal fun HttpsURLConnection.readJson(): String = inputStream.use { it.readLimited() }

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
