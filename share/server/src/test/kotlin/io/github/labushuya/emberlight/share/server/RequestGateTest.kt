package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.server.RequestGate.Refusal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** Der strenge Leser vor CIO (ADR 0013). Jeder Fall läuft am Stück und in Einzelbytes. */
class RequestGateTest {
    private class Run(
        val forwarded: String,
        val refusal: Refusal?,
        val requests: Int,
        val headPending: Boolean,
    )

    private fun feed(
        input: ByteArray,
        chunk: () -> Int,
    ): Run {
        val gate = RequestGate()
        val out = ByteArrayOutputStream()
        var position = 0
        while (position < input.size) {
            val count = minOf(chunk(), input.size - position)
            gate.feed(input, position, count, out::write)
            position += count
        }
        return Run(out.toString("ISO-8859-1"), gate.refusal, gate.requests, gate.headPending)
    }

    private fun both(input: String): Run {
        val bytes = input.toByteArray(Charsets.ISO_8859_1)
        val whole = feed(bytes) { bytes.size.coerceAtLeast(1) }
        val single = feed(bytes) { 1 }
        assertEquals(whole.forwarded, single.forwarded)
        assertEquals(whole.refusal, single.refusal)
        assertEquals(whole.requests, single.requests)
        return whole
    }

    private fun assertPasses(
        input: String,
        requests: Int = 1,
    ) {
        val run = both(input)
        assertNull(input.take(200), run.refusal)
        assertEquals(requests, run.requests)
        assertEquals(input, run.forwarded)
    }

    private fun assertRefused(
        input: String,
        refusal: Refusal = Refusal.MALFORMED,
    ) {
        val run = both(input)
        assertEquals(input.take(200), refusal, run.refusal)
        assertEquals("Ein abgelehnter Kopf erreicht CIO nie.", "", run.forwarded)
    }

    private fun get(vararg headers: String) = "GET /a HTTP/1.1\r\n" + headers.joinToString("") { "$it\r\n" } + "\r\n"

    private fun post(
        body: String,
        vararg headers: String,
    ) = "POST /a HTTP/1.1\r\nContent-Length: ${body.length}\r\n" + headers.joinToString("") { "$it\r\n" } +
        "\r\n" + body

    /** Kopf mit genau [size] Bytes, in Zeilen unter der Zeilengrenze von CIO. */
    private fun headOfSize(size: Int): String {
        val start = "GET /a HTTP/1.1\r\n"
        var rest = size - start.length - 2
        val lines = StringBuilder()
        while (rest > 0) {
            // Nie ein Rest, der für eine weitere Zeile (mindestens 5 Byte) zu klein ist.
            val line = if (rest > 4_100) 4_000 else rest
            lines.append("X: ").append("a".repeat(line - 5)).append("\r\n")
            rest -= line
        }
        return "$start$lines\r\n"
    }

    @Test
    fun theHeadIsLimitedTo32KiB() {
        val limit = RequestGate.MAX_HEAD_BYTES
        assertEquals(limit, headOfSize(limit).length)
        assertPasses(headOfSize(limit - 1))
        assertPasses(headOfSize(limit))
        assertRefused(headOfSize(limit + 1), Refusal.TOO_LARGE)
    }

    @Test
    fun aHeadWithoutEndIsRefusedAtTheLimit() {
        assertRefused("GET /" + "a".repeat(RequestGate.MAX_HEAD_BYTES), Refusal.TOO_LARGE)
    }

    @Test
    fun theLimitCountsEveryHeadOfItsOwn() {
        assertPasses(headOfSize(RequestGate.MAX_HEAD_BYTES).repeat(3), requests = 3)
    }

    @Test
    fun thereAreAtMost100HeaderLines() {
        fun lines(count: Int) = get(*Array(count) { "X-$it: 1" })
        assertPasses(lines(99))
        assertPasses(lines(100))
        assertRefused(lines(101), Refusal.TOO_LARGE)
    }

    @Test
    fun contentLengthIsDigitsOnlyAndCannotOverflow() {
        fun with(value: String) = "PUT /a HTTP/1.1\r\nContent-Length:$value\r\n\r\n"
        for (value in listOf("0", " 0", "\t0 ", "000000000000000000")) assertPasses(with(value))
        val large = both(with(" 999999999999999999"))
        assertNull(large.refusal)
        assertEquals(1, large.requests)
        for (value in listOf("", " ", "-1", "+1", "0x1", "1a", "1 2", "1,1", "1000000000000000000", "1".repeat(40))) {
            assertRefused(with(value))
        }
    }

    @Test
    fun ambiguousOrForeignHeadsAreRefused() {
        val cases =
            listOf(
                // Anfragezeile
                "\r\nGET /a HTTP/1.1\r\n\r\n",
                "GET /a HTTP/1.0\r\n\r\n",
                "GET /a HTTP/1.1 \r\n\r\n",
                "GET  /a HTTP/1.1\r\n\r\n",
                "GET /a\r\n\r\n",
                "GET a HTTP/1.1\r\n\r\n",
                "GET http://x/a HTTP/1.1\r\n\r\n",
                "GET /a\tb HTTP/1.1\r\n\r\n",
                "get /a HTTP/1.1\r\n\r\n",
                "HEAD /a HTTP/1.1\r\n\r\n",
                "CONNECT x:443 HTTP/1.1\r\n\r\n",
                // Zeilenenden
                "GET /a HTTP/1.1\n\n",
                "GET /a HTTP/1.1\r\nX: 1\n\r\n",
                "GET /a HTTP/1.1\r\nX: 1\rY: 2\r\n\r\n",
                "GET /a HTTP/1.1\r\nX: 1\r\r\n\r\n",
                // Header
                get("X: 1", " folded"),
                get("X: 1", "\tfolded"),
                get(" X: 1"),
                get("X : 1"),
                get("X\t: 1"),
                get(": 1"),
                get("kein Doppelpunkt"),
                get("X(: 1"),
                get("X: a\u0000b"),
                get("X: a\u0007b"),
                get("X: a\u007Fb"),
                get("X: a\u00E4b"),
                get("X\u0000: 1"),
                // Rahmen der Anfrage
                get("Transfer-Encoding: chunked"),
                get("transfer-encoding: identity"),
                "POST /a HTTP/1.1\r\nContent-Length: 1\r\nTransfer-Encoding: chunked\r\n\r\n",
                "POST /a HTTP/1.1\r\n\r\n",
                "PUT /a HTTP/1.1\r\nConnection: close\r\n\r\n",
                "POST /a HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 1\r\n\r\n",
                "POST /a HTTP/1.1\r\nContent-Length: 1\r\ncontent-length: 2\r\n\r\n",
                get("Content-Length: 1"),
                "DELETE /a HTTP/1.1\r\nContent-Length: 5\r\n\r\n",
                get("Expect: 100-continue"),
                get("Upgrade: websocket", "Connection: keep-alive"),
                get("Connection: Upgrade"),
                get("Connection: keep-alive, close"),
                get("Connection: close", "Connection: close"),
                get("Host: a", "Host: b"),
            )
        for (case in cases) assertRefused(case)
    }

    @Test
    fun whatTheClientSendsPasses() {
        assertPasses(get("Host: 192.168.49.1:8080", "Authorization: Bearer a.b~c+d/e=", "Connection: Keep-Alive"))
        assertPasses(get("User-Agent: Dalvik/2.1.0 (Linux; U; Android 14)", "Range: bytes=1-2", "X-Empty:"))
        assertPasses("DELETE /a?b=%C3%A4+c HTTP/1.1\r\n\r\n")
        assertPasses(get("Content-Length: 0"))
        assertPasses(post("{}", "Content-Type: application/json"))
    }

    @Test
    fun bodiesAreCountedAcrossSeveralAndPipelinedRequests() {
        // Der Körper sieht aus wie ein Kopf und wie ein verbotener Kopf: Er wird nicht gelesen, nur gezählt.
        val tricky = "\r\n\r\nGET /x HTTP/1.0\nTransfer-Encoding: chunked\r\n\u0000\u00FF"
        assertPasses(post(tricky) + get() + post("") + post(tricky) + get(), requests = 5)
    }

    @Test
    fun aRefusedPipelinedRequestLeavesTheEarlierOnesAlone() {
        val good = get() + post("abc")
        val run = both(good + get("Expect: x") + get())
        assertEquals(Refusal.MALFORMED, run.refusal)
        assertEquals(good, run.forwarded)
        assertEquals(2, run.requests)
    }

    @Test
    fun nothingFollowsConnectionClose() {
        for (first in listOf(get("Connection: close"), post("abc", "Connection: Close"))) {
            val run = both(first + get() + "Unsinn")
            assertNull(run.refusal)
            assertEquals(first, run.forwarded)
            assertEquals(1, run.requests)
        }
    }

    @Test
    fun anIncompleteHeadIsHeldBack() {
        val run = both("GET /a HTTP/1.1\r\nX: 1\r\n\r")
        assertTrue(run.headPending)
        assertEquals("", run.forwarded)
    }

    @Test
    fun randomValidSequencesPassUnchangedInAnySlicing() {
        val random = Random(SEED)
        repeat(500) {
            val count = random.nextInt(1, 6)
            val input =
                (1..count).joinToString("") {
                    val body = String(CharArray(random.nextInt(0, 2_000)) { random.nextInt(0, 256).toChar() })
                    val extra = Array(random.nextInt(0, 5)) { "X-$it: ${"v".repeat(random.nextInt(0, 500))}" }
                    if (random.nextBoolean()) post(body, *extra) else get(*extra)
                }
            val run = feed(input.toByteArray(Charsets.ISO_8859_1)) { random.nextInt(1, 700) }
            assertNull(run.refusal)
            assertEquals(count, run.requests)
            assertEquals(input, run.forwarded)
        }
    }

    @Test
    fun randomDamageNeverForwardsAnythingButAPrefixOfTheInput() {
        val random = Random(SEED)
        val dirt = "\r\n :\t\u00000123456789aZ-\u00E4"
        repeat(3_000) {
            val damaged = StringBuilder(get("Host: a", "X: y") + post("hallo", "Connection: keep-alive") + get())
            repeat(random.nextInt(1, 5)) {
                val at = random.nextInt(damaged.length)
                val char = dirt[random.nextInt(dirt.length)]
                if (random.nextBoolean()) damaged.insert(at, char) else damaged.setCharAt(at, char)
            }
            val run = both(damaged.toString())
            assertTrue(damaged.toString().startsWith(run.forwarded))
        }
    }

    private companion object {
        const val SEED = 20261230L
    }
}
