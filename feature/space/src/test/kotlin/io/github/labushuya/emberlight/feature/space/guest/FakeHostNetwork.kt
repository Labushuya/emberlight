package io.github.labushuya.emberlight.feature.space.guest

import io.github.labushuya.emberlight.share.client.BoundNetwork
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.cert.Certificate
import java.util.zip.CRC32
import javax.net.ssl.HttpsURLConnection

/**
 * Gastgeber auf der Ebene der HTTP-Anfragen, hinter dem echten Client: hält fest, was wirklich gesendet wird
 * (Upload in Stücken, ADR 0026), ohne Netz.
 */
internal class FakeHostNetwork(
    private val chunkSize: Int = 1 shl 20,
) : BoundNetwork {
    class Partial(
        val size: Long,
        val fingerprint: String,
    ) {
        val bytes = ByteArrayOutputStream()
    }

    val requests = mutableListOf<String>()
    val chunks = mutableListOf<ByteArray>()
    val partials = LinkedHashMap<String, Partial>()
    val completed = mutableListOf<ByteArray>()
    val keptLocation = mutableListOf<Boolean>()

    /** Größe und Fingerprint, die der Gast beim Anlegen eines Uploads angekündigt hat. */
    val offers = mutableListOf<Pair<Long, String>>()

    /** Läuft nach jedem angenommenen Stück. */
    var afterChunk: (Int) -> Unit = {}

    override fun open(url: URL) = Connection(url)

    private fun answer(
        method: String,
        url: URL,
        body: ByteArray,
    ): Pair<Int, String> {
        val path = url.path.removePrefix("/api/v1/uploads")
        val text = body.toString(Charsets.UTF_8)

        fun field(name: String) = Regex("\"$name\":\"?([^\",}]+)").find(text)!!.groupValues[1]
        synchronized(this) {
            requests += "$method ${url.file}"
            return when {
                method == "POST" && path.isEmpty() -> {
                    val size = field("size").toLong()
                    val fingerprint = field("fingerprint")
                    offers += size to fingerprint
                    val id =
                        partials.entries
                            .firstOrNull {
                                it.value.size == size && it.value.fingerprint == fingerprint
                            }?.key
                            ?: "upload-${partials.size + 1}".also { partials[it] = Partial(size, fingerprint) }
                    val offset = partials.getValue(id).bytes.size()
                    200 to """{"uploadId":"$id","offset":$offset,"chunkSize":$chunkSize}"""
                }

                method == "PUT" -> {
                    val partial = partials.getValue(path.removePrefix("/"))
                    check(url.query == "offset=${partial.bytes.size()}")
                    chunks += body
                    partial.bytes.write(body)
                    200 to """{"offset":${partial.bytes.size()}}"""
                }

                method == "DELETE" -> {
                    partials.remove(path.removePrefix("/"))
                    204 to ""
                }

                else -> {
                    val id = path.removePrefix("/").removeSuffix("/complete")
                    val bytes = partials.getValue(id).bytes.toByteArray()
                    val crc = CRC32().apply { update(bytes) }.value
                    if (field("crc32").toLong(16) != crc) {
                        422 to """{"error":"checksum_mismatch"}"""
                    } else {
                        completed += bytes
                        keptLocation += field("keepLocation").toBoolean()
                        201 to """{"id":"m${completed.size}","type":"video/mp4","size":${bytes.size}}"""
                    }
                }
            }
        }
    }

    inner class Connection(
        url: URL,
    ) : HttpsURLConnection(url) {
        private val body = ByteArrayOutputStream()
        private var response: Pair<Int, String>? = null

        private fun response(): Pair<Int, String> =
            response ?: answer(requestMethod, url, body.toByteArray()).also {
                response = it
                if (requestMethod == "PUT") afterChunk(chunks.size)
            }

        override fun getOutputStream(): OutputStream = body

        override fun getResponseCode(): Int = response().first

        override fun getInputStream(): InputStream = ByteArrayInputStream(response().second.toByteArray())

        override fun getErrorStream(): InputStream = getInputStream()

        override fun connect() = Unit

        override fun disconnect() = Unit

        override fun usingProxy() = false

        override fun getCipherSuite() = ""

        override fun getLocalCertificates(): Array<Certificate> = emptyArray()

        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }
}
