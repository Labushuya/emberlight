package io.github.labushuya.emberlight.share.server

import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.SpaceClient
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.invite.AndroidKeyStoreHostKey
import io.github.labushuya.emberlight.share.space.invite.hostFingerprint
import io.github.labushuya.emberlight.share.space.participants.InviteSecretCipher
import io.github.labushuya.emberlight.share.space.participants.SealedInvite
import io.github.labushuya.emberlight.share.space.participants.Secrets
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.util.zip.CRC32
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory

/**
 * Geräteprobe zu ADR 0029 auf einem Handy allein: Server (TLS-Front, CIO, Space) und Client im selben Prozess, mit
 * einem Schlüssel aus dem AndroidKeyStore wie in der App. Läuft im eigenen Test-Paket mit eigenem Schlüssel-Alias, der
 * am Ende wieder entfernt wird; die Daten der App bleiben unberührt. Argument `mib`: Größe der Datei (Standard 100).
 *
 * Jede Zeile der Ausgabe ist ein JSON-Objekt, als Instrumentation-Status `tlsprobe` und im Log `TLSPROBE`.
 */
@RunWith(AndroidJUnit4::class)
class TlsKeystoreProbeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var failed = false

    private fun report(
        step: String,
        ok: Boolean,
        vararg values: Pair<String, Any?>,
    ) {
        val line = JSONObject()
        line.put("step", step)
        line.put("ok", ok)
        values.forEach { line.put(it.first, it.second) }
        failed = failed || !ok
        Log.i(TAG, line.toString())
        instrumentation.sendStatus(0, Bundle().apply { putString("tlsprobe", line.toString()) })
    }

    private inline fun step(
        name: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (failure: Throwable) {
            val causes =
                generateSequence(
                    failure,
                ) { it.cause }.joinToString(" <- ") { "${it.javaClass.name}: ${it.message}" }
            report(name, false, "error" to causes)
        }
    }

    @Test
    fun probe() {
        val mib =
            InstrumentationRegistry
                .getArguments()
                .getString("mib")
                ?.toLong() ?: 100L
        report("device", true, "model" to Build.MODEL, "sdk" to Build.VERSION.SDK_INT, "mib" to mib)
        val key = AndroidKeyStoreHostKey(ALIAS)
        try {
            step("key") {
                val started = System.nanoTime()
                val identity = TlsIdentity(key.keyPair().private, key.certificate())
                report("key", true, "ms" to millisSince(started), "keyAlgorithm" to identity.privateKey.algorithm)
                run(identity, mib)
            }
        } finally {
            step("cleanup") {
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                store.deleteEntry(ALIAS)
                report("cleanup", !store.containsAlias(ALIAS), "alias" to ALIAS)
            }
        }
        assertTrue("Mindestens ein Schritt ist fehlgeschlagen, siehe die tlsprobe-Zeilen.", !failed)
    }

    private fun run(
        identity: TlsIdentity,
        mib: Long,
    ) {
        val context = instrumentation.targetContext
        val spaceId = SpaceId.generate()
        val guest = Principal(ParticipantId.generate(), Role.GUEST)
        val token = Secrets.generate()
        val setup =
            ServerSetup(
                spaceId = spaceId,
                spaceName = "Probe",
                participants = listOf(ParticipantSeed(guest, "Probe", Secrets.hashHex(token))),
                limits =
                    SpaceLimits(
                        videoMaxBytes = 2L shl 30,
                        storageLimitBytes = 4L shl 30,
                        minDeviceReserveBytes = 0,
                    ),
            )
        val runtime = runBlocking { SpaceRuntime.open(context, setup, PlainCipher) }
        val gates = ServerGates()
        var frontFailure: Exception? = null
        val server =
            KtorLocalServer(
                routes = spaceRoutes(runtime.access, gates),
                authorizer = runtime.access.live,
                gates = gates,
                tlsIdentity = { identity },
                tlsFailed = { frontFailure = it },
            )
        val httpPort = runBlocking { server.start(ServerConfig(subnet = Ipv4Subnet("127.0.0.1", 8))) }
        try {
            val tlsPort = (server.state.value as ServerState.Running).tlsPort
            report("start", tlsPort != null, "error" to frontFailure?.toString())
            if (tlsPort == null) return
            val fingerprint = hostFingerprint(identity.certificate.publicKey)

            step("handshake") {
                val times = mutableListOf<Long>()
                var protocol = ""
                var cipher = ""
                repeat(HANDSHAKES) {
                    // Jedes Mal ein neuer Kontext: voller Handshake mit Signatur durch den Keystore.
                    val started = System.nanoTime()
                    rawTls(identity, tlsPort).use { socket ->
                        times.add(millisSince(started))
                        protocol = socket.session.protocol
                        cipher = socket.session.cipherSuite
                    }
                }
                report(
                    "handshake",
                    protocol == "TLSv1.3",
                    "protocol" to protocol,
                    "cipher" to cipher,
                    "firstMs" to times.first(),
                    "medianMs" to times.sorted()[times.size / 2],
                    "maxMs" to times.max(),
                )
            }
            if (failed) step("tls12") { tls12(identity) }

            val client = client(tlsPort, fingerprint, token)
            step("rightFingerprint") {
                val name = runBlocking { client.space().name }
                report("rightFingerprint", name == "Probe")
            }
            step("wrongFingerprint") {
                val wrong = (if (fingerprint.first() == '0') "1" else "0") + fingerprint.drop(1)
                val failure = runCatching { runBlocking { client(tlsPort, wrong, token).space() } }.exceptionOrNull()
                report("wrongFingerprint", failure is SSLException, "error" to failure?.javaClass?.name)
            }
            step("innerPort") {
                val inner = checkNotNull(server.innerPort)
                val status = plain(inner, "GET", "/health", tlsPort, token).status
                report("innerPort", status == 403, "status" to status)
            }

            val video = ProbeVideo(mib shl 20)
            val expected = hex(video.open().use { digestOf(it) })
            var tlsId: String? = null
            step("upload") {
                val memory = PssPeak()
                val started = System.nanoTime()
                val done =
                    runBlocking {
                        client.upload("probe.mp4", video.size, "00000001-00000001", onProgress = { memory.sample() }) {
                            video.open()
                        }
                    }
                tlsId = done.id
                transfer("upload", "tls", done.size == video.size, video.size, millisSince(started), memory)
            }
            val id = tlsId ?: return
            step("download") {
                val memory = PssPeak()
                val sink = DigestSink(memory)
                val started = System.nanoTime()
                val bytes = runBlocking { client.download(id, sink) }
                val millis = millisSince(started)
                val sha = hex(sink.digest.digest())
                transfer("download", "tls", sha == expected, bytes, millis, memory)
                report("checksum", sha == expected, "sha256" to sha, "expected" to expected)
            }
            step("httpDownload") {
                val memory = PssPeak()
                val sink = DigestSink(memory)
                val started = System.nanoTime()
                val answer = plain(httpPort, "GET", "/api/v1/media/$id/content", httpPort, token, sink = sink)
                val millis = millisSince(started)
                transfer("download", "http", hex(sink.digest.digest()) == expected, answer.bytes, millis, memory)
            }
            // Für den Vergleich beim Senden muss die Datei weg, sonst meldet der Server nur ein Duplikat.
            step("delete") {
                runBlocking {
                    runtime.access.deleteMedia(
                        guest,
                        checkNotNull(
                            runtime.spaceVault
                                .list(null, 1)
                                .items
                                .first()
                                .id,
                        ),
                    )
                }
            }
            step("httpUpload") {
                val memory = PssPeak()
                val started = System.nanoTime()
                plainUpload(httpPort, token, video, memory)
                transfer("upload", "http", true, video.size, millisSince(started), memory)
            }
            step("deleteAgain") {
                runBlocking {
                    runtime.spaceVault
                        .list(null, 10)
                        .items
                        .forEach { runtime.access.deleteMedia(guest, it.id) }
                }
            }
            client.close()
        } finally {
            runBlocking { server.stop() }
            report("stop", server.state.value == ServerState.Stopped)
        }
    }

    private fun transfer(
        direction: String,
        transport: String,
        ok: Boolean,
        bytes: Long,
        millis: Long,
        memory: PssPeak,
    ) {
        report(
            direction,
            ok,
            "transport" to transport,
            "bytes" to bytes,
            "ms" to millis,
            "mibPerSecond" to Math.round(bytes / 1048.576 / maxOf(1, millis) * 10) / 10.0,
            "pssGrowthKib" to memory.growth(),
        )
    }

    /** Nur zur Diagnose, falls TLS 1.3 scheitert: Ginge 1.2 mit demselben Schlüssel? Zählt nicht als Erfolg. */
    private fun tls12(identity: TlsIdentity) {
        java.net.ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { echo ->
            TlsFront(
                identity,
                InetAddress.getByName("127.0.0.1"),
                0,
                echo.localPort,
                { true },
                protocols = arrayOf("TLSv1.2"),
            ).use { front ->
                rawTls(identity, front.port).use { report("tls12", true, "protocol" to it.session.protocol) }
            }
        }
    }

    private fun client(
        port: Int,
        fingerprint: String,
        token: String,
    ) = SpaceClient(
        BoundNetwork { url -> url.openConnection(Proxy.NO_PROXY) },
        "127.0.0.1",
        port,
        fingerprint,
        token,
    )

    private fun rawTls(
        identity: TlsIdentity,
        port: Int,
    ): SSLSocket {
        val trusted = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        trusted.setCertificateEntry("host", identity.certificate)
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(trusted)
        val context = SSLContext.getInstance("TLS").apply { init(null, factory.trustManagers, null) }
        val socket = context.socketFactory.createSocket("127.0.0.1", port) as SSLSocket
        socket.soTimeout = TIMEOUT_MS
        socket.startHandshake()
        return socket
    }

    private class Answer(
        val status: Int,
        val body: String,
        val bytes: Long,
    )

    /** Klartext-HTTP über einen Socket (Vergleichswert). Der Körper kommt aus [send], die Antwort geht nach [sink]. */
    private fun plain(
        port: Int,
        method: String,
        path: String,
        hostPort: Int,
        token: String,
        contentType: String? = null,
        length: Long = 0,
        send: (OutputStream) -> Unit = {},
        sink: OutputStream? = null,
    ): Answer =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = TIMEOUT_MS
            val head = StringBuilder("$method $path HTTP/1.1\r\nHost: 127.0.0.1:$hostPort\r\nConnection: close\r\n")
            head.append("Authorization: Bearer $token\r\n")
            contentType?.let { head.append("Content-Type: $it\r\nContent-Length: $length\r\n") }
            val out = socket.getOutputStream()
            out.write(head.append("\r\n").toString().toByteArray())
            send(out)
            out.flush()
            val input = socket.getInputStream().buffered()
            val answerHead = StringBuilder()
            while (!answerHead.endsWith("\r\n\r\n")) {
                val next = input.read()
                check(next >= 0) { "Keine Antwort." }
                answerHead.append(next.toChar())
            }
            val status = answerHead.split(" ")[1].toInt()
            if (sink == null) {
                Answer(status, input.readBytes().decodeToString(), 0)
            } else {
                Answer(status, "", input.copyTo(sink, BUFFER))
            }
        }

    /** Upload in Stücken über HTTP, mit denselben Routen wie der Client. */
    private fun plainUpload(
        port: Int,
        token: String,
        video: ProbeVideo,
        memory: PssPeak,
    ) {
        val json = "application/json"
        val begin = """{"name":"probe.mp4","size":${video.size},"fingerprint":"00000002-00000002"}""".toByteArray()
        val started =
            plain(port, "POST", "/api/v1/uploads", port, token, json, begin.size.toLong(), { it.write(begin) })
        val answer = JSONObject(started.body.substring(started.body.indexOf('{'), started.body.lastIndexOf('}') + 1))
        val id = answer.getString("uploadId")
        val chunk = answer.getLong("chunkSize")
        val crc = CRC32()
        val buffer = ByteArray(BUFFER)
        video.open().use { input ->
            var position = 0L
            while (position < video.size) {
                val length = minOf(chunk, video.size - position)
                val path = "/api/v1/uploads/$id?offset=$position"
                val stored =
                    plain(port, "PUT", path, port, token, "application/octet-stream", length, { out ->
                        var left = length
                        while (left > 0) {
                            val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                            check(count > 0)
                            crc.update(buffer, 0, count)
                            out.write(buffer, 0, count)
                            left -= count
                        }
                    })
                check(stored.status == 200) { "Stück abgewiesen: ${stored.status}" }
                position += length
                memory.sample()
            }
        }
        val done = """{"crc32":"${crc.value.toString(16).padStart(8, '0')}","keepLocation":false}""".toByteArray()
        val completed =
            plain(
                port,
                "POST",
                "/api/v1/uploads/$id/complete",
                port,
                token,
                json,
                done.size.toLong(),
                { it.write(done) },
            )
        check(completed.status == 201) { "Abschluss abgewiesen: ${completed.status}" }
    }

    /** Kein Geheimnis im Keystore der Probe: Sie tritt nicht über die Einladung bei. */
    private object PlainCipher : InviteSecretCipher {
        override fun seal(plaintext: String) = SealedInvite(plaintext.toByteArray(), ByteArray(12))

        override fun open(sealed: SealedInvite) = sealed.ciphertext.decodeToString()
    }

    /** MP4 beliebiger Größe: `ftyp`, leeres `moov`, `mdat` mit berechneten Bytes. */
    private class ProbeVideo(
        val size: Long,
    ) {
        private val prefix: ByteArray

        init {
            fun int(value: Long) = ByteArray(4) { (value shr (24 - it * 8)).toByte() }

            fun box(
                type: String,
                payload: ByteArray,
            ) = int(8L + payload.size) + type.toByteArray() + payload
            val head =
                box("ftyp", "isom".toByteArray() + ByteArray(4)) + box("moov", box("free", ByteArray(8)))
            prefix = head + int(size - head.size) + "mdat".toByteArray()
        }

        fun open(): InputStream =
            object : InputStream() {
                private var position = 0L

                override fun read(): Int = if (position >= size) -1 else byteAt(position++).toInt() and 0xFF

                override fun read(
                    target: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    if (position >= size) return -1
                    val count = minOf(length.toLong(), size - position).toInt()
                    repeat(count) { target[offset + it] = byteAt(position + it) }
                    position += count
                    return count
                }
            }

        private fun byteAt(position: Long): Byte =
            if (position < prefix.size) prefix[position.toInt()] else (position * 31 + (position shr 12)).toByte()
    }

    private class PssPeak {
        private val start = Debug.getPss()
        private var peak = start

        fun sample() {
            peak = maxOf(peak, Debug.getPss())
        }

        fun growth(): Long = peak - start
    }

    private class DigestSink(
        private val memory: PssPeak,
    ) : OutputStream() {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        private var since = 0L

        override fun write(value: Int) = digest.update(value.toByte())

        override fun write(
            source: ByteArray,
            offset: Int,
            length: Int,
        ) {
            digest.update(source, offset, length)
            since += length
            if (since >= (16L shl 20)) {
                since = 0
                memory.sample()
            }
        }
    }

    private fun digestOf(input: InputStream): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return digest.digest()
            digest.update(buffer, 0, count)
        }
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun millisSince(start: Long): Long = (System.nanoTime() - start) / 1_000_000

    private companion object {
        const val TAG = "TLSPROBE"
        const val ALIAS = "emberlight.probe.tls"
        const val HANDSHAKES = 10
        const val TIMEOUT_MS = 120_000
        const val BUFFER = 64 * 1024
    }
}
