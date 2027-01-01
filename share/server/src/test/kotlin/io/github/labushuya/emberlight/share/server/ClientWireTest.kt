package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.JoinClient
import io.github.labushuya.emberlight.share.client.SpaceClient
import io.github.labushuya.emberlight.share.server.TlsTestIdentity.fingerprint
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Was der echte Client wirklich sendet: Hinter der TLS-Front steht ein Aufzeichner statt CIO. Darauf stützt sich die
 * strenge Prüfung der Anfrage-Köpfe (ADR 0013): kein `Transfer-Encoding`, kein `Expect`, kein `Upgrade`, `POST` und
 * `PUT` immer mit fester Länge.
 */
class ClientWireTest {
    @Test
    fun everyRequestOfTheRealClientIsInsideTheStrictSubset() {
        val recorder = Recorder()
        val identity = TlsTestIdentity.default
        val front = TlsFront(identity, InetAddress.getByName("127.0.0.1"), 0, recorder.port, { true })
        val network = BoundNetwork { url -> url.openConnection(Proxy.NO_PROXY) }
        val join = JoinClient(network, "127.0.0.1", front.port, identity.fingerprint, pollMillis = 10)
        val client = SpaceClient(network, "127.0.0.1", front.port, identity.fingerprint, "tok-0123456789")
        try {
            runBlocking {
                withTimeout(60_000) {
                    // Die Antworten des Aufzeichners sind nur so echt wie nötig: Es zählt, was gesendet wird.
                    runCatching { join.join("AAAAAAAAAAAAAAAAAAAAAA", "Anna") }
                    // Zurückgezogene Anfrage: eigener Client, weil das Zurückziehen an ihm hängen bleibt.
                    JoinClient(network, "127.0.0.1", front.port, identity.fingerprint, pollMillis = 10).use {
                        it.withdraw()
                        it.join("AAAAAAAAAAAAAAAAAAAAAA", "Anna")
                    }
                    runCatching { client.space() }
                    runCatching { client.me() }
                    runCatching { client.media("c 1", 10) }
                    runCatching { client.preview("m1", ByteArrayOutputStream()) }
                    runCatching { client.download("m1", ByteArrayOutputStream()) }
                    runCatching { client.download("m1", ByteArrayOutputStream(), 1, 2) }
                    runCatching { client.openMedia("m1", 1).close() }
                    client.upload(
                        "Ünicode Name.jpg",
                        2_500,
                        "0123abcd-4567ef01",
                        open = { ByteArray(2_500).inputStream() },
                    )
                    runCatching { client.cancelUpload("u1") }
                    runCatching { client.remove("m1") }
                    runCatching { client.leave() }
                }
            }
        } finally {
            client.close()
            join.close()
            front.close()
            recorder.close()
        }

        val heads = recorder.heads.toList()
        val seen = heads.map { it.lineSequence().first().removeSuffix(" HTTP/1.1") }
        assertTrue("$seen", seen.containsAll(EXPECTED))
        for (head in heads) {
            val lines = head.trimEnd().split("\r\n")
            assertTrue(head, lines.first().endsWith(" HTTP/1.1"))
            assertTrue(head, head.all { it == '\r' || it == '\n' || it.code in 0x20..0x7E })
            val headers = lines.drop(1).map { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            val names = headers.map { it.first }
            assertTrue(head, names.none { it in listOf("transfer-encoding", "expect", "upgrade") })
            assertEquals(head, names.size, names.distinct().size)
            headers.filter { it.first == "connection" }.forEach {
                assertTrue(head, it.second.lowercase() in listOf("keep-alive", "close"))
            }
            val method = lines.first().substringBefore(' ')
            if (method == "POST" || method == "PUT") assertTrue(head, "content-length" in names)
            if (method == "GET" || method == "DELETE") {
                assertTrue(head, headers.none { it.first == "content-length" && it.second != "0" })
            }
        }
        // Keep-Alive: Der Client verwendet Verbindungen wieder.
        assertTrue("${recorder.connections.get()} für ${heads.size}", recorder.connections.get() < heads.size)
    }

    private class Recorder {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val heads = CopyOnWriteArrayList<String>()
        val connections = AtomicInteger()

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    connections.incrementAndGet()
                    thread(isDaemon = true) {
                        runCatching {
                            socket.use {
                                val input = it.getInputStream()
                                while (true) {
                                    val head = readHead(input) ?: break
                                    heads.add(head)
                                    val length =
                                        Regex("(?i)\r\nContent-Length: *(\\d+)")
                                            .find(head)
                                            ?.groupValues
                                            ?.get(1)
                                            ?.toInt() ?: 0
                                    repeat(length) { input.read() }
                                    it.getOutputStream().write(answer(head))
                                }
                            }
                        }
                    }
                }
            }
        }

        private fun readHead(input: InputStream): String? {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val next = input.read()
                if (next < 0) return null
                head.append(next.toChar())
            }
            return head.toString()
        }

        private fun answer(head: String): ByteArray {
            val line = head.substringBefore("\r\n")
            val (status, body) =
                when {
                    line.startsWith("DELETE") || line.contains("/join/cancel") -> {
                        "204 No Content" to ""
                    }

                    line.contains("/join/status") -> {
                        "200 OK" to """{"token":"t","participantId":"p","displayName":"Anna","spaceId":"s"}"""
                    }

                    line.contains("/api/v1/join ") -> {
                        "202 Accepted" to """{"requestId":"r1"}"""
                    }

                    line.contains("POST /api/v1/uploads ") -> {
                        "200 OK" to """{"uploadId":"u1","offset":0,"chunkSize":1000}"""
                    }

                    line.contains("/complete") -> {
                        "200 OK" to """{"id":"m1","type":"image/jpeg","size":2500,"duplicate":false}"""
                    }

                    head.contains("\r\nRange:") -> {
                        "206 Partial Content" to "ab"
                    }

                    else -> {
                        "200 OK" to "{}"
                    }
                }
            val length = if (status.startsWith("204")) "" else "Content-Length: ${body.length}\r\n"
            return "HTTP/1.1 $status\r\n$length\r\n$body".toByteArray()
        }

        fun close() = server.close()
    }

    private companion object {
        val EXPECTED =
            listOf(
                "POST /api/v1/join",
                "POST /api/v1/join/status",
                "POST /api/v1/join/cancel",
                "GET /api/v1/space",
                "GET /api/v1/me",
                "GET /api/v1/media?cursor=c+1&limit=10",
                "GET /api/v1/media/m1/preview",
                "GET /api/v1/media/m1/content",
                "POST /api/v1/uploads",
                "PUT /api/v1/uploads/u1?offset=0",
                "PUT /api/v1/uploads/u1?offset=1000",
                "PUT /api/v1/uploads/u1?offset=2000",
                "POST /api/v1/uploads/u1/complete",
                "DELETE /api/v1/uploads/u1",
                "DELETE /api/v1/media/m1",
                "DELETE /api/v1/me",
            )
    }
}
