package io.github.labushuya.emberlight.share.server

import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager

/** Schlüssel und Zertifikat, mit denen sich der Gastgeber im TLS-Handshake ausweist (ADR 0023, ADR 0029). */
class TlsIdentity(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
)

/**
 * Zahl der Anfrageköpfe, die die Front seit Prozessstart mit `400` oder `431` abgelehnt hat, ohne Inhalte. Die Front
 * beantwortet sie selbst, sie erreichen weder Server noch Protokoll. Gelesen wird die Zahl nur vom Debug-Einstieg
 * (`src/devtools`, `DEBUG_GUEST_DIAG`), im Release liest sie niemand.
 */
object RefusedHeads {
    private val counter = AtomicInteger()

    val count: Int get() = counter.get()

    fun reset() = counter.set(0)

    internal fun record() {
        counter.incrementAndGet()
    }
}

/** Grenzen der TLS-Front (ADR 0029). Ein Gerät ist eine Absenderadresse. */
internal data class TlsFrontLimits(
    /** Ab dem Annehmen der Verbindung bis zum Ende des Handshakes. */
    val handshakeTimeoutMillis: Long = 10_000,
    val maxConnections: Int = 64,
    /** Mehr als die Anfrage-Plätze des Servers ([ServerGates]), damit dessen Grenzen zuerst greifen. */
    val maxConnectionsPerAddress: Int = 24,
    val maxHandshakes: Int = 16,
    val maxHandshakesPerAddress: Int = 8,
    /** So lange darf in keiner Richtung ein Byte fließen. Trifft auch Gäste, die eine Antwort nicht abholen. */
    val idleTimeoutMillis: Long = 60_000,
    /**
     * Ab dem ersten Byte eines Anfragekopfs bis zu seinem Ende. Die Front hält den Kopf zurück, bis er vollständig ist;
     * ruhende Verbindungen zwischen zwei Anfragen zählt die Frist nicht. Gleich lang wie der Leerlauf von CIO.
     */
    val headTimeoutMillis: Long = 15_000,
    /** Nachlauf, nachdem der innere Server geschlossen hat. So lange liest die Front den Rest des Gasts weg. */
    val lingerMillis: Long = 2_000,
    /** Höchstens so viel wird noch weggelesen, wenn der innere Server nichts mehr annimmt. */
    val lingerMaxBytes: Long = 16L shl 20,
)

/**
 * Nimmt TLS an der Adresse des Hotspots an und reicht die Bytes an den inneren Server auf [innerPort] (Loopback) weiter.
 * CIO selbst kann kein TLS (ADR 0023). Vom Gast zum Server geht nur, was [RequestGate] durchlässt (ADR 0013).
 *
 * Der innere Port ist für andere Apps desselben Handys erreichbar. Deshalb merkt sich die Front je eigener Verbindung deren
 * Quellport und den echten Absender ([senderOf]). Der Server weist jede Anfrage ohne Eintrag ab. Eingetragen wird erst
 * nach dem Verbinden: Dann ist das Paar aus Quelle und Ziel vergeben, kein anderer Prozess kann es gleichzeitig haben.
 *
 * [senderAllowed] wirkt vor dem Handshake. Je Verbindung laufen zwei Threads, mehr als [TlsFrontLimits.maxConnections]
 * Verbindungen gibt es nicht. [close] gibt Port und Threads frei.
 */
internal class TlsFront(
    identity: TlsIdentity,
    bindAddress: InetAddress,
    port: Int,
    private val innerPort: Int,
    private val senderAllowed: (String) -> Boolean,
    private val limits: TlsFrontLimits = TlsFrontLimits(),
    private val protocols: Array<String> = arrayOf(TLS_13),
) : Closeable {
    private val context: SSLContext =
        SSLContext.getInstance("TLS").apply { init(arrayOf(FixedKeyManager(identity)), null, null) }

    init {
        // Fehlt TLS 1.3 (ab Android 10 vorhanden), gibt es keine Front, statt still auf 1.2 zu fallen (ADR 0029).
        require(
            context.supportedSSLParameters.protocols
                .toList()
                .containsAll(protocols.toList()),
        ) {
            "TLS-Version wird nicht unterstützt."
        }
    }

    private val server = ServerSocket()
    private val connections = ConcurrentHashMap.newKeySet<Connection>()
    private val senders = ConcurrentHashMap<Int, String>()
    private val workers: ExecutorService = Executors.newCachedThreadPool { Thread(it, THREAD_NAME) }
    private val watchdog: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor {
            Thread(
                it,
                THREAD_NAME,
            )
        }

    @Volatile
    private var closed = false

    /** Tatsächlich gebundener Port. */
    val port: Int

    /** Adresse, an der die Front lauscht. Für Tests. */
    val boundAddress: InetAddress get() = server.inetAddress

    init {
        try {
            server.bind(InetSocketAddress(bindAddress, port), BACKLOG)
        } catch (failure: IOException) {
            workers.shutdown()
            watchdog.shutdown()
            server.close()
            throw failure
        }
        this.port = server.localPort
        val shortest = minOf(limits.handshakeTimeoutMillis, limits.idleTimeoutMillis, limits.headTimeoutMillis)
        val period = (shortest / 4).coerceIn(10, 1_000)
        watchdog.scheduleWithFixedDelay(::expire, period, period, TimeUnit.MILLISECONDS)
        workers.execute(::acceptLoop)
    }

    /** Echter Absender der Verbindung, die vom Loopback mit [sourcePort] kommt. `null`, wenn sie nicht von der Front ist. */
    fun senderOf(sourcePort: Int): String? = senders[sourcePort]

    /** Quellports der offenen Verbindungen zum inneren Server. Für Tests. */
    fun sourcePorts(): Set<Int> = senders.keys.toSet()

    override fun close() {
        closed = true
        closeQuietly(server)
        watchdog.shutdownNow()
        connections.forEach(Connection::abort)
        workers.shutdown()
        workers.awaitTermination(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        watchdog.awaitTermination(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    private fun acceptLoop() {
        while (!closed) {
            val raw =
                try {
                    server.accept()
                } catch (failure: IOException) {
                    if (closed || server.isClosed) return
                    // Etwa keine freien Deskriptoren: kurz warten, statt heiß zu schleifen.
                    Thread.sleep(ACCEPT_RETRY_MS)
                    continue
                }
            val address = raw.inetAddress?.hostAddress
            if (address == null || !senderAllowed(address) || !hasRoom(address)) {
                closeQuietly(raw)
                continue
            }
            val connection = Connection(raw, address)
            connections.add(connection)
            try {
                workers.execute(connection::serve)
            } catch (stopping: RejectedExecutionException) {
                connections.remove(connection)
                closeQuietly(raw)
            }
            // close() kann zwischen accept und add gelaufen sein.
            if (closed) connection.abort()
        }
    }

    /** Nur der Annahme-Thread fügt hinzu, die Zählung kann also nur zu hoch sein. */
    private fun hasRoom(address: String): Boolean {
        var total = 0
        var own = 0
        var handshakes = 0
        var ownHandshakes = 0
        for (connection in connections) {
            total++
            val same = connection.address == address
            if (same) own++
            if (connection.handshaking) {
                handshakes++
                if (same) ownHandshakes++
            }
        }
        return total < limits.maxConnections &&
            own < limits.maxConnectionsPerAddress &&
            handshakes < limits.maxHandshakes &&
            ownHandshakes < limits.maxHandshakesPerAddress
    }

    private fun expire() {
        val now = System.nanoTime()
        connections.forEach { connection ->
            val limit = if (connection.handshaking) limits.handshakeTimeoutMillis else limits.idleTimeoutMillis
            val head = connection.headSince
            val headLimit = TimeUnit.MILLISECONDS.toNanos(limits.headTimeoutMillis)
            if (now - connection.lastProgress > TimeUnit.MILLISECONDS.toNanos(limit) ||
                (head != null && now - head > headLimit)
            ) {
                connection.abort()
            }
        }
    }

    private inner class Connection(
        private val raw: Socket,
        val address: String,
    ) {
        @Volatile
        var handshaking = true

        /** Während des Handshakes der Beginn, danach das letzte übertragene Byte. */
        @Volatile
        var lastProgress = System.nanoTime()

        /** Beginn des Kopfs, der gerade eintrifft, sonst `null`. */
        @Volatile
        var headSince: Long? = null

        /** Gesetzt vom Thread zum Server, beantwortet vom Thread zum Gast, der allein in die TLS-Verbindung schreibt. */
        @Volatile
        private var refusal: RequestGate.Refusal? = null

        private val inner = Socket()
        private val upstreamDone = CountDownLatch(1)

        /** Schließt hart. Beendet auch blockierende Lese- und Schreibaufrufe beider Threads. */
        fun abort() {
            closeQuietly(raw)
            closeQuietly(inner)
        }

        fun serve() {
            var sourcePort = 0
            var tls: SSLSocket? = null
            try {
                val socket = context.socketFactory.createSocket(raw, address, raw.port, true) as SSLSocket
                tls = socket
                socket.useClientMode = false
                socket.enabledProtocols = protocols
                socket.startHandshake()
                lastProgress = System.nanoTime()
                handshaking = false

                inner.connect(InetSocketAddress(LOOPBACK, innerPort), CONNECT_TIMEOUT_MS)
                sourcePort = inner.localPort
                senders[sourcePort] = address
                workers.execute { upstream(socket) }
                downstream(socket)
            } catch (ignored: IOException) {
                // Klartext, Abbruch, falscher Fingerabdruck beim Gast: Die Verbindung endet ohne Antwort.
            } catch (stopping: RejectedExecutionException) {
                // close() läuft.
            } finally {
                // Erst austragen, dann schließen: Danach darf der Quellport an andere gehen.
                if (sourcePort != 0) senders.remove(sourcePort, address)
                closeQuietly(tls)
                abort()
                connections.remove(this)
            }
        }

        /** Gast zum Server. */
        private fun upstream(tls: SSLSocket) {
            try {
                val input = tls.inputStream
                var output: OutputStream? = inner.getOutputStream()
                val gate = RequestGate()
                val sink = RequestGate.Sink { bytes, offset, length -> output?.write(bytes, offset, length) }
                val buffer = ByteArray(BUFFER_BYTES)
                var discarded = 0L
                while (discarded <= limits.lingerMaxBytes) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    lastProgress = System.nanoTime()
                    if (output == null) {
                        discarded += count
                        continue
                    }
                    val before = gate.requests
                    try {
                        gate.feed(buffer, 0, count, sink)
                    } catch (innerClosed: IOException) {
                        // Der Server nimmt nichts mehr an (frühe Ablehnung). Weiterlesen, damit die Antwort ankommt.
                        output = null
                    }
                    headSince =
                        when {
                            output == null || !gate.headPending -> null
                            gate.requests != before -> lastProgress
                            else -> headSince ?: lastProgress
                        }
                    if (gate.refusal != null) {
                        // Der Server sieht das Ende der Anfragen und schließt. Danach antwortet die Front.
                        refusal = gate.refusal
                        RefusedHeads.record()
                        output = null
                        inner.shutdownOutput()
                    }
                }
                headSince = null
                // Nach einer Ablehnung ist die Richtung schon zu, ein zweites Schließen wäre ein Fehler.
                if (refusal == null) inner.shutdownOutput()
            } catch (ignored: IOException) {
                // Abgerissene Verbindung: Der Server soll den unvollständigen Körper sofort sehen.
                closeQuietly(inner)
            } finally {
                upstreamDone.countDown()
            }
        }

        /** Server zum Gast. */
        private fun downstream(tls: SSLSocket) {
            val output = tls.outputStream
            val buffer = ByteArray(BUFFER_BYTES)
            try {
                val input = inner.getInputStream()
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    lastProgress = System.nanoTime()
                }
            } catch (ignored: IOException) {
                // Auch ein Reset nach der Antwort: Was ankam, ist geschrieben. Der Nachlauf folgt.
            }
            try {
                refusal?.let { output.write(answer(it)) }
                output.flush()
                tls.shutdownOutput()
            } catch (ignored: IOException) {
                // Gast ist schon weg.
            } catch (ignored: UnsupportedOperationException) {
                // Android kann TLS nicht halb schließen. Das Ende kommt mit dem Schließen nach dem Nachlauf.
            }
            upstreamDone.await(limits.lingerMillis, TimeUnit.MILLISECONDS)
        }
    }

    /** Reicht genau den Schlüssel des Space in den Handshake. Andere Einträge des Keystores bleiben außen vor. */
    private class FixedKeyManager(
        private val identity: TlsIdentity,
    ) : X509ExtendedKeyManager() {
        private fun aliasFor(keyType: String?): String? = if (keyType?.startsWith("EC") == true) ALIAS else null

        override fun chooseServerAlias(
            keyType: String?,
            issuers: Array<out Principal>?,
            socket: Socket?,
        ): String? = aliasFor(keyType)

        override fun chooseEngineServerAlias(
            keyType: String?,
            issuers: Array<out Principal>?,
            engine: SSLEngine?,
        ): String? = aliasFor(keyType)

        override fun getServerAliases(
            keyType: String?,
            issuers: Array<out Principal>?,
        ): Array<String>? = aliasFor(keyType)?.let { arrayOf(it) }

        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(identity.certificate)

        override fun getPrivateKey(alias: String?): PrivateKey = identity.privateKey

        override fun getClientAliases(
            keyType: String?,
            issuers: Array<out Principal>?,
        ): Array<String>? = null

        override fun chooseClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            socket: Socket?,
        ): String? = null

        private companion object {
            const val ALIAS = "space"
        }
    }

    companion object {
        const val TLS_13 = "TLSv1.3"

        /** Name aller Threads der Front. Die Tests prüfen damit, dass nach [close] keiner übrig ist. */
        const val THREAD_NAME = "emberlight-tls"

        /** Ziel des inneren Übergangs und einzige Quelle, die der Server dort annimmt. */
        const val LOOPBACK = "127.0.0.1"

        private const val BACKLOG = 50
        private const val BUFFER_BYTES = 32 * 1024
        private const val CONNECT_TIMEOUT_MS = 2_000
        private const val STOP_TIMEOUT_MS = 2_000L
        private const val ACCEPT_RETRY_MS = 100L

        /** Feste Antwort auf einen abgelehnten Kopf, ohne Inhalte der Anfrage. */
        private fun answer(refusal: RequestGate.Refusal): ByteArray =
            (
                "HTTP/1.1 ${refusal.status} ${refusal.reason}\r\n" +
                    "Content-Length: 0\r\nConnection: close\r\n\r\n"
            ).toByteArray(Charsets.US_ASCII)

        private fun closeQuietly(closeable: Closeable?) {
            try {
                closeable?.close()
            } catch (ignored: IOException) {
                // Schon geschlossen.
            }
        }
    }
}
