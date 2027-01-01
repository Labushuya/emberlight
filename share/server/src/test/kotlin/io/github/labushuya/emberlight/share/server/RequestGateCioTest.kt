package io.github.labushuya.emberlight.share.server

import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondText
import io.ktor.utils.io.toByteArray
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.net.SocketException
import kotlin.random.Random

/**
 * Gegenprobe gegen CIO (Request Smuggling, ADR 0013): Was [RequestGate] durchlässt, liest CIO als dieselben Anfragen
 * mit denselben Körperlängen. CIO darf eine davon ablehnen und damit die Verbindung beenden, aber nie mehr Anfragen oder
 * andere Längen sehen.
 */
class RequestGateCioTest {
    private class Forwarded(
        val bytes: ByteArray,
        val bodies: List<Long>,
    )

    /** Speist [input] in Einzelbytes ein und füllt einen offenen Körper auf, damit beide Seiten ihn zu Ende lesen. */
    private fun through(input: ByteArray): Forwarded? {
        val gate = RequestGate()
        val out = ByteArrayOutputStream()
        val bodies = mutableListOf<Long>()

        fun push(byte: Byte) {
            val before = gate.requests
            gate.feed(byteArrayOf(byte), 0, 1, out::write)
            if (gate.requests != before) bodies.add(gate.bodyLength)
        }
        input.forEach(::push)
        if (gate.bodyRemaining > MAX_FILL) return null
        while (gate.bodyRemaining > 0) push('f'.code.toByte())
        return Forwarded(out.toByteArray(), bodies)
    }

    private fun answers(
        port: Int,
        bytes: ByteArray,
    ): List<String> =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 10_000
            socket.getOutputStream().write(bytes)
            socket.shutdownOutput()
            val collected = ByteArrayOutputStream()
            try {
                socket.getInputStream().copyTo(collected)
            } catch (_: SocketException) {
                // Lehnt CIO ab, schließt es womöglich hart. Was bis dahin ankam, zählt.
            }
            val text = collected.toString("ISO-8859-1")
            val starts = Regex("HTTP/1\\.[01] \\d{3} ").findAll(text).map { it.range.first }.toList()
            starts.mapIndexed { index, start -> text.substring(start, starts.getOrElse(index + 1) { text.length }) }
        }

    private fun request(random: Random): String {
        val method = listOf("GET", "POST", "PUT", "DELETE")[random.nextInt(4)]
        val headers = mutableListOf("Host: 127.0.0.1")
        repeat(random.nextInt(0, 4)) { headers.add("X-$it: ${"v".repeat(random.nextInt(0, 200))}") }
        if (random.nextBoolean()) headers.add("Content-Type: application/octet-stream")
        if (random.nextInt(4) == 0) headers.add("Connection: keep-alive")
        if (random.nextInt(10) == 0) headers.add("Connection: close")
        var body = ""
        if (method == "POST" || method == "PUT") {
            body = String(CharArray(random.nextInt(0, 300)) { "ab\r\n :"[random.nextInt(6)] })
            headers.add(random.nextInt(headers.size + 1), "Content-Length: ${body.length}")
        }
        return "$method /p HTTP/1.1\r\n" + headers.joinToString("") { "$it\r\n" } + "\r\n" + body
    }

    private fun damage(
        text: String,
        random: Random,
    ): String {
        val result = StringBuilder(text)
        val pieces =
            listOf(
                "\r",
                "\n",
                "\r\n",
                " ",
                "\t",
                ":",
                "0",
                "9",
                "\u0000",
                "\u00E4",
                "#",
                "%",
                "?",
                "/",
                "Content-Length: 5\r\n",
                "Content-Length: 05\r\n",
                "content-length:40\r\n",
                "Transfer-Encoding: chunked\r\n",
                "Connection: close\r\n",
                "Upgrade: x\r\n",
                "Expect: x\r\n",
                "\r\n\r\n",
                "GET /q HTTP/1.1\r\n\r\n",
            )
        repeat(random.nextInt(1, 4)) {
            val at = random.nextInt(result.length)
            val piece = pieces[random.nextInt(pieces.size)]
            if (random.nextBoolean()) result.insert(at, piece) else result.replace(at, at + 1, piece)
        }
        return result.toString()
    }

    @Test
    fun cioSeesTheSameRequestsAndBodyLengths() {
        val server =
            embeddedServer(CIO, configure = {
                connector {
                    host = "127.0.0.1"
                    port = 0
                }
            }) {
                intercept(ApplicationCallPipeline.Plugins) {
                    val size = call.receiveChannel().toByteArray().size
                    call.respondText("<$size>")
                    finish()
                }
            }
        server.start(wait = false)
        try {
            val port =
                runBlocking {
                    server.engine
                        .resolvedConnectors()
                        .single()
                        .port
                }
            val random = Random(SEED)
            var compared = 0
            var equal = 0
            var pipelined = 0
            repeat(CASES) { case ->
                val valid = (1..random.nextInt(1, 5)).joinToString("") { request(random) }
                val damaged = case % 2 == 1
                val input = if (damaged) damage(valid, random) else valid
                val forwarded = through(input.toByteArray(Charsets.ISO_8859_1)) ?: return@repeat
                if (forwarded.bodies.isEmpty()) return@repeat
                compared++

                val answers = answers(port, forwarded.bytes)

                val context = "Fall $case: ${input.replace("\r", "\\r").replace("\n", "\\n")}"
                assertTrue("CIO sieht mehr. $context $answers", answers.size <= forwarded.bodies.size)
                answers.forEachIndexed { index, answer ->
                    val size =
                        Regex("<(\\d+)>$")
                            .find(answer)
                            ?.groupValues
                            ?.get(1)
                            ?.toLong()
                    if (size != null) {
                        assertEquals(context, forwarded.bodies[index], size)
                    } else {
                        assertTrue("$context $answer", answer.contains(Regex("^HTTP/1\\.[01] 4")))
                        assertTrue("Nur beschädigte Fälle dürfen scheitern. $context $answer", damaged)
                    }
                }
                if (!damaged) assertEquals("$context $answers", forwarded.bodies.size, answers.size)
                if (answers.size == forwarded.bodies.size) equal++
                if (forwarded.bodies.size > 1) pipelined++
            }
            println("Gegenprobe: $compared Fälle verglichen, $equal gleich viele Antworten, $pipelined mit Pipelining.")
            assertTrue("$compared $equal $pipelined", compared > CASES / 2 && equal > compared * 9 / 10)
            assertTrue("$pipelined", pipelined > CASES / 4)
        } finally {
            server.stop(0, 1_000)
        }
    }

    private companion object {
        const val SEED = 20261230L
        const val CASES = 3_000
        const val MAX_FILL = 100_000L
    }
}
