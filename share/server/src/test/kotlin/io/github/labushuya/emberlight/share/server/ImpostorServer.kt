package io.github.labushuya.emberlight.share.server

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.Collections
import kotlin.concurrent.thread

/**
 * Falsche Gegenstelle unter der Adresse des Gastgebers (ADR 0027). Sie nimmt jede Anfrage an, merkt sich Kopf und Körper
 * und antwortet mit `200` und einem falschen Nachweis. So zeigt der Test, was die Seite ihr gesendet hat.
 */
internal class ImpostorServer(
    host: String,
    port: Int,
) : AutoCloseable {
    private val socket = ServerSocket(port, BACKLOG, InetAddress.getByName(host))

    /** Jede Anfrage: Kopfzeilen und Körper als Text. */
    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    thread(isDaemon = true) {
                        client.use {
                            it.soTimeout = READ_TIMEOUT_MS
                            requests += read(it.getInputStream())
                            val body = """{"proof":"${"0".repeat(PROOF_CHARS)}"}"""
                            it.getOutputStream().write(
                                (
                                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n" +
                                        "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                                ).toByteArray(Charsets.US_ASCII),
                            )
                        }
                    }
                } catch (closed: SocketException) {
                    break
                }
            }
        }
    }

    private fun read(input: InputStream): String {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val byte = input.read()
            if (byte < 0) return head.toString()
            head.append(byte.toChar())
        }
        val length =
            Regex("(?i)content-length: *(\\d+)")
                .find(head)
                ?.groupValues
                ?.get(1)
                ?.toInt() ?: 0
        val body = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val count = input.read(body, filled, length - filled)
            if (count < 0) break
            filled += count
        }
        return head.toString() + String(body, 0, filled, Charsets.ISO_8859_1)
    }

    override fun close() = socket.close()

    private companion object {
        const val BACKLOG = 16
        const val READ_TIMEOUT_MS = 5_000
        const val PROOF_CHARS = 64
    }
}
