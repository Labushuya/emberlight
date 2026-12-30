package io.github.labushuya.emberlight.share.server

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.InputStream

/**
 * Grenzen für den Anfragekopf, durch die echte TLS-Front (ADR 0013): CIO selbst begrenzt die Gesamtgröße nicht
 * (`KtorLocalServerTest.totalHeaderSizeIsLimitedByTheTlsFront`), die Front lehnt vorher ab.
 */
class RequestLimitSocketTest {
    private lateinit var server: KtorLocalServer
    private var port = 0

    @Before
    fun start() {
        server = KtorLocalServer(routes = {}, tlsIdentity = testIdentity)
        port = server.startForTest()
    }

    @After
    fun stop() {
        runBlocking { server.stop() }
    }

    private val host get() = "Host" to "127.0.0.1:$port"

    private fun huge() = (1..1_000).map { "X-Pad-$it" to "b".repeat(1_000) }

    private fun answered(headers: List<Pair<String, String>>): RawResponse {
        val request = RawHttp.request("GET", "/health", listOf(host) + headers)
        return checkNotNull(RawHttp.sendAnsweringEarly(port, request)) { "Keine Antwort." }
    }

    /** Der Server bedient danach andere weiter: Ohne Zugangsschlüssel ist `401` die normale Antwort. */
    private fun assertStillServing() = assertEquals(401, RawHttp.get(port, "/health", host).status)

    @Test
    fun aHugeHeadIsRefusedWith431AndTheServerKeepsServing() {
        val response = answered(huge())

        assertEquals(431, response.status)
        assertEquals("close", response.headers["connection"])
        assertStillServing()
    }

    @Test
    fun moreThanHundredHeaderLinesAreRefused() {
        // Mit `Host` und `Connection` sind es 101 Zeilen.
        assertEquals(431, answered((1..99).map { "X-$it" to "1" }).status)
        assertEquals(401, answered((1..98).map { "X-$it" to "1" }).status)
        assertStillServing()
    }

    @Test
    fun aHugeSecondHeadOnTheSameConnectionIsRefused() {
        TlsWire.connect(port).use { socket ->
            socket.soTimeout = 10_000
            val out = socket.getOutputStream()
            val input = socket.getInputStream()
            out.write("GET /health HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n".toByteArray())
            out.flush()
            val first = readResponseHead(input)
            assertTrue(first, first.startsWith("HTTP/1.1 401"))
            val length =
                checkNotNull(Regex("(?i)\r\nContent-Length: (\\d+)").find(first)).groupValues[1].toInt()
            repeat(length) { input.read() }

            val head =
                "GET /health HTTP/1.1\r\n" + huge().joinToString("") { "${it.first}: ${it.second}\r\n" } + "\r\n"
            val writer =
                kotlin.concurrent.thread(isDaemon = true) {
                    runCatching {
                        out.write(head.toByteArray())
                        out.flush()
                    }
                }
            val second = readResponseHead(input)
            writer.join(10_000)

            assertTrue(second, second.startsWith("HTTP/1.1 431"))
        }
        assertStillServing()
    }

    @Test
    fun refusedHeadsAreCounted() {
        val before = RefusedHeads.count

        assertEquals(431, answered(huge()).status)
        assertEquals(400, answered(listOf("Expect" to "100-continue")).status)
        assertStillServing()

        assertEquals(before + 2, RefusedHeads.count)
    }

    @Test
    fun framingThatOurClientNeverSendsIsRefused() {
        val cases =
            listOf(
                "Transfer-Encoding" to "chunked",
                "Expect" to "100-continue",
                "Upgrade" to "websocket",
            )
        for (header in cases) {
            val response = answered(listOf(header))
            assertEquals(header.first, 400, response.status)
            assertEquals("close", response.headers["connection"])
        }
        assertStillServing()
    }

    private fun readResponseHead(input: InputStream): String {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0) break
            head.append(next.toChar())
        }
        return head.toString()
    }
}
