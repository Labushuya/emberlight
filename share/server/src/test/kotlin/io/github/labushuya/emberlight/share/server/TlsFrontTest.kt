package io.github.labushuya.emberlight.share.server

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** Die TLS-Front allein, vor einem inneren Echo-Server: Grenzen, Abbrüche, Klartext und das Aufräumen (ADR 0029). */
class TlsFrontTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val identity = TlsTestIdentity.default
    private val echo = EchoServer()
    private val opened = CopyOnWriteArrayList<Socket>()
    private var front: TlsFront? = null

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        front?.close()
        echo.close()
    }

    private fun front(
        limits: TlsFrontLimits = TlsFrontLimits(),
        allowed: (String) -> Boolean = { true },
    ): TlsFront = TlsFront(identity, loopback, 0, echo.port, allowed, limits).also { front = it }

    private fun stalled(
        port: Int,
        from: String = "127.0.0.1",
    ): Socket =
        Socket().also {
            it.bind(InetSocketAddress(InetAddress.getByName(from), 0))
            it.connect(InetSocketAddress(loopback, port), 2_000)
            opened.add(it)
        }

    private fun tls(
        port: Int,
        from: String = "127.0.0.1",
    ): SSLSocket = TlsWire.tls(port, identity, from).also { opened.add(it) }

    /** `true`, wenn die Gegenseite innerhalb von [millis] geschlossen hat. */
    private fun closedWithin(
        socket: Socket,
        millis: Int,
    ): Boolean {
        socket.soTimeout = millis
        return try {
            val input = socket.getInputStream()
            while (input.read() >= 0) {
                // Ein TLS-Alert vor dem Schließen zählt nicht als Antwort.
            }
            true
        } catch (timeout: SocketTimeoutException) {
            false
        } catch (reset: SocketException) {
            true
        }
    }

    private fun roundTrip(socket: Socket) {
        // Vom Gast zum Server geht nur eine zulässige Anfrage (ADR 0013). Das Echo schickt sie unverändert zurück.
        val message = "GET /hallo HTTP/1.1\r\n\r\n".toByteArray()
        socket.getOutputStream().write(message)
        socket.getOutputStream().flush()
        socket.soTimeout = 5_000
        val answer = ByteArray(message.size)
        java.io.DataInputStream(socket.getInputStream()).readFully(answer)
        assertArrayEquals(message, answer)
    }

    @Test
    fun bytesPassBothWaysWithTls13AndTheSenderIsRecorded() {
        val front = front()

        val socket = tls(front.port, from = "127.0.0.2")
        roundTrip(socket)

        assertEquals("TLSv1.3", socket.session.protocol)
        assertEquals("127.0.0.2", front.senderOf(echo.peers.single()))
    }

    @Test
    fun aClosedConnectionForgetsItsSender() {
        val front = front()
        val socket = tls(front.port)
        roundTrip(socket)
        val source = echo.peers.single()

        socket.close()

        awaitTrue("Eintrag bleibt stehen") { front.senderOf(source) == null }
    }

    @Test
    fun tls12IsRefused() {
        val front = front()
        val context =
            javax.net.ssl.SSLContext
                .getInstance("TLS")
                .apply { init(null, null, null) }
        val socket = context.socketFactory.createSocket("127.0.0.1", front.port) as SSLSocket
        opened.add(socket)
        socket.enabledProtocols = arrayOf("TLSv1.2")
        socket.soTimeout = 5_000

        val failure = runCatching { socket.startHandshake() }.exceptionOrNull()

        assertTrue("$failure", failure is SSLException || failure is SocketException)
        assertTrue(echo.peers.isEmpty())
    }

    @Test
    fun plainTextGetsNoAnswerAndNeverReachesTheInnerServer() {
        val front = front()
        val socket = stalled(front.port)

        socket.getOutputStream().write("GET /health HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
        socket.soTimeout = 5_000
        val answer =
            try {
                socket.getInputStream().readBytes()
            } catch (reset: SocketException) {
                ByteArray(0)
            }

        assertTrue(String(answer), !String(answer).startsWith("HTTP"))
        assertTrue(echo.peers.isEmpty())
    }

    @Test
    fun aStalledHandshakeIsCutAfterItsDeadline() {
        val front = front(TlsFrontLimits(handshakeTimeoutMillis = 300))
        val socket = stalled(front.port)

        assertTrue(closedWithin(socket, 5_000))
    }

    @Test
    fun aTrickledHandshakeDoesNotExtendTheDeadline() {
        val front = front(TlsFrontLimits(handshakeTimeoutMillis = 500))
        val socket = stalled(front.port)
        val started = System.nanoTime()
        // Kopf eines TLS-Records, der nie fertig wird, Byte für Byte.
        val head = byteArrayOf(22, 3, 1, 1, 0) + ByteArray(100)

        runCatching {
            for (byte in head) {
                socket.getOutputStream().write(byte.toInt())
                Thread.sleep(100)
            }
        }

        assertTrue(closedWithin(socket, 5_000))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 8_000)
    }

    @Test
    fun anAbortInTheMiddleOfTheHandshakeLeavesTheFrontUsable() {
        val front = front(TlsFrontLimits(maxHandshakesPerAddress = 1))
        repeat(5) {
            val socket = stalled(front.port)
            socket.getOutputStream().write(byteArrayOf(22, 3, 1, 1, 0, 1, 2, 3))
            socket.close()
            // Der Platz des Abbruchs muss wieder frei werden.
            awaitTrue("Handshake-Platz bleibt belegt") {
                runCatching { tls(front.port).also(::roundTrip).close() }.isSuccess
            }
        }
    }

    @Test
    fun manyStalledConnectionsFromOneAddressLeaveRoomForOthers() {
        val front = front(TlsFrontLimits(maxHandshakesPerAddress = 4, maxHandshakes = 16))
        val flood = List(40) { stalled(front.port, from = "127.0.0.2") }

        roundTrip(tls(front.port, from = "127.0.0.3"))

        val open = flood.count { !closedWithin(it, 200) }
        assertEquals(4, open)
    }

    @Test
    fun theTotalNumberOfConnectionsIsCapped() {
        val front = front(TlsFrontLimits(maxConnections = 3))
        repeat(3) { roundTrip(tls(front.port, from = "127.0.0.${it + 2}")) }

        assertTrue(runCatching { tls(front.port, from = "127.0.0.9") }.isFailure)
    }

    @Test
    fun aForeignSenderIsDroppedBeforeTheHandshake() {
        val front = front(allowed = { it == "127.0.0.1" })
        val foreign = stalled(front.port, from = "127.0.0.2")

        assertTrue(closedWithin(foreign, 5_000))
        roundTrip(tls(front.port))
    }

    @Test
    fun aSilentConnectionIsClosedAfterTheIdleTimeout() {
        val front = front(TlsFrontLimits(idleTimeoutMillis = 500))
        val socket = tls(front.port)
        roundTrip(socket)

        assertTrue(closedWithin(socket, 5_000))
    }

    @Test
    fun aTrickledHeadIsCutAfterItsDeadline() {
        val front = front(TlsFrontLimits(headTimeoutMillis = 500))
        val socket = tls(front.port)
        val started = System.nanoTime()

        // Jedes Byte zählt als Fortschritt: Ohne die Frist für den Kopf bliebe die Verbindung offen.
        runCatching {
            for (byte in "GET /a HTTP/1.1\r\nX: ${"a".repeat(10)}".toByteArray()) {
                socket.getOutputStream().write(byte.toInt())
                Thread.sleep(100)
            }
        }

        assertTrue(closedWithin(socket, 1_000))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 6_000)
    }

    @Test
    fun theHeadDeadlineSparesIdleAndReusedConnections() {
        val front = front(TlsFrontLimits(headTimeoutMillis = 300))
        val socket = tls(front.port)
        roundTrip(socket)

        Thread.sleep(900)

        roundTrip(socket)
    }

    @Test
    fun aHalfCloseIsPassedOnAndTheAnswerStillArrives() {
        val front = front()
        val socket = tls(front.port)
        val message = "POST /a HTTP/1.1\r\nContent-Length: 4\r\n\r\nende"
        socket.getOutputStream().write(message.toByteArray())

        socket.shutdownOutput()
        socket.soTimeout = 5_000

        // Das Echo schließt erst, wenn es das Ende gesehen hat.
        assertEquals(message, String(socket.getInputStream().readBytes()))
    }

    @Test
    fun closeFreesThePortAndAllThreads() {
        val before = frontThreads()
        val front = front()
        val busy = tls(front.port)
        roundTrip(busy)
        val pending = stalled(front.port)
        val port = front.port

        front.close()

        assertTrue(closedWithin(busy, 5_000))
        assertTrue(closedWithin(pending, 5_000))
        awaitTrue("Threads bleiben") { frontThreads() <= before }
        assertNull(front.senderOf(echo.peers.single()))
        try {
            ServerSocket().use { it.bind(InetSocketAddress(loopback, port)) }
        } catch (stillBound: BindException) {
            throw AssertionError("Port $port ist noch belegt.", stillBound)
        }
    }

    private fun frontThreads(): Int =
        Thread.getAllStackTraces().keys.count { it.name == TlsFront.THREAD_NAME && it.isAlive }

    private fun awaitTrue(
        message: String,
        condition: () -> Boolean,
    ) {
        repeat(500) {
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError(message)
    }

    /** Schreibt alles zurück und merkt sich die Quellports. */
    private class EchoServer {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val peers = CopyOnWriteArrayList<Int>()

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val client =
                        try {
                            server.accept()
                        } catch (closed: IOException) {
                            break
                        }
                    peers.add(client.port)
                    thread(isDaemon = true) {
                        runCatching { client.use { it.getInputStream().copyTo(it.getOutputStream()) } }
                    }
                }
            }
        }

        fun close() = server.close()
    }
}
