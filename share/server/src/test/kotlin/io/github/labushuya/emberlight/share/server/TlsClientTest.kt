package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.SpaceApiException
import io.github.labushuya.emberlight.share.client.SpaceClient
import io.github.labushuya.emberlight.share.server.TlsTestIdentity.fingerprint
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.participants.Credential
import io.github.labushuya.emberlight.share.space.participants.Secrets
import io.github.labushuya.emberlight.share.space.preview.AndroidPreviewRenderer
import io.github.labushuya.emberlight.share.space.preview.PreviewRenderer
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.get
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.concurrent.thread

/**
 * Client der Gast-App gegen den echten Server über TLS (ADR 0029): Pin, keine Weiterleitung, Upload in Stücken mit
 * Fortsetzen, Bereiche, große Dateien, Grenzen je echtem Absender und der geschützte innere Port.
 */
@RunWith(RobolectricTestRunner::class)
class TlsClientTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var access: SpaceAccess
    private lateinit var server: KtorLocalServer
    private val identity = TlsTestIdentity.default
    private val log = CopyOnWriteArrayList<String>()
    private val clients = mutableListOf<SpaceClient>()
    private var httpPort = 0
    private var tlsPort = 0
    private val spaceId = SpaceId.generate()
    private val guestToken = "tok-guest-tls-0123456789"
    private val guestId = ParticipantId.generate()

    /** Hält den Abschluss eines Video-Uploads an, solange ein Test das will. */
    private val renderer = HoldingRenderer()

    /** Im Test steht die normale Verbindung für das Netz des Gastgebers. */
    private val testNetwork = BoundNetwork { url -> url.openConnection(Proxy.NO_PROXY) }

    @Before
    fun start() {
        val spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext(), spacesDir)
        val vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                LIMITS,
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
                renderer,
            )
        runBlocking { vault.registerParticipant(guestId, "Gast", Role.GUEST, Secrets.hashHex(guestToken)) }
        access = testAccess(vault, spaceId, listOf(Credential(Secrets.hashHex(guestToken), guestId, Role.GUEST)))
        val gates = ServerGates()
        server = start(spaceRoutes(access, gates, UploadTuning(pollMillis = 1)), gates)
    }

    private fun start(
        routes: io.ktor.server.routing.Route.() -> Unit,
        gates: ServerGates = ServerGates(),
        tls: TlsIdentity = identity,
    ): KtorLocalServer {
        val started =
            KtorLocalServer(
                routes = routes,
                authorizer = access.live,
                gates = gates,
                requestLog = { log.add(it) },
                tlsIdentity = { tls },
            )
        runBlocking {
            httpPort = started.start(ServerConfig(subnet = Ipv4Subnet("127.0.0.1", 8), debugLogging = true))
        }
        tlsPort = checkNotNull((started.state.value as ServerState.Running).tlsPort)
        return started
    }

    private fun restart(
        routes: io.ktor.server.routing.Route.() -> Unit,
        tls: TlsIdentity = identity,
    ) {
        runBlocking { server.stop() }
        server = start(routes, tls = tls)
        log.clear()
    }

    @After
    fun stop() {
        clients.forEach { it.close() }
        runBlocking { server.stop() }
        database.close()
    }

    private fun client(
        port: Int = tlsPort,
        fingerprint: String = identity.fingerprint,
        token: String = guestToken,
        readTimeoutMillis: Int = 30_000,
        retryDelayMillis: Long = 20,
        completionTimeoutMillis: Long = 600_000,
    ) = SpaceClient(
        testNetwork,
        "127.0.0.1",
        port,
        fingerprint,
        token,
        readTimeoutMillis = readTimeoutMillis,
        retryDelayMillis = retryDelayMillis,
        completionTimeoutMillis = completionTimeoutMillis,
    ).also { clients.add(it) }

    private fun failureOf(block: suspend () -> Unit): Throwable? =
        runCatching { runBlocking { withTimeout(TIMEOUT_MS) { block() } } }.exceptionOrNull()

    @Test
    fun spaceMemberAndListOverTls() =
        runBlocking {
            val client = client()

            assertEquals("Test", client.space().name)
            assertEquals("Gast", client.me().displayName)
            assertEquals(emptyList<Any>(), client.media().items)
        }

    @Test
    fun aForeignKeyIsRefusedBeforeAnyRequest() {
        val wrong = TlsTestIdentity.create().fingerprint

        val failure = failureOf { client(fingerprint = wrong).space() }

        assertTrue("$failure", failure is SSLException)
        assertTrue("Der Server sah eine Anfrage: $log", log.isEmpty())
    }

    @Test
    fun aForeignKeyNeverReceivesUploadBytes() {
        val wrong = TlsTestIdentity.create().fingerprint
        var opened = 0

        val failure =
            failureOf {
                client(fingerprint = wrong).upload("a.jpg", 10, FINGERPRINT) {
                    opened++
                    ByteArray(10).inputStream()
                }
            }

        assertTrue("$failure", failure is SSLException)
        assertEquals(0, opened)
        assertTrue(log.isEmpty())
    }

    @Test
    fun anExpiredCertificateCountsOnlyByItsKey() {
        val expired = TlsTestIdentity.create(startDate = "-2y", validityDays = 1)
        restart({}, tls = expired)

        // Der Schlüssel passt: Das Ablaufdatum zählt nicht, die Anfrage kommt an (hier ohne Route, also 404).
        val accepted = failureOf { client(fingerprint = expired.fingerprint).space() }
        val refused = failureOf { client(fingerprint = identity.fingerprint).space() }

        assertEquals(404, (accepted as SpaceApiException).status)
        assertTrue("$refused", refused is SSLException)
    }

    @Test
    fun thereIsNoFallbackToHttp() {
        val failure = failureOf { client(port = httpPort).space() }

        assertTrue("$failure", failure is IOException && failure !is SpaceApiException)
        assertTrue(log.isEmpty())
    }

    @Test
    fun redirectsAreNotFollowed() {
        var reached = false
        val other = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            runCatching { other.accept().use { reached = true } }
        }
        restart({
            get("/api/v1/space") { call.respondRedirect("http://127.0.0.1:${other.localPort}/steal") }
        })

        val failure = failureOf { client().space() }

        assertEquals(302, (failure as SpaceApiException).status)
        Thread.sleep(200)
        assertTrue("Die Weiterleitung wurde verfolgt.", !reached)
        other.close()
    }

    @Test
    fun aRemovedGuestGetsUnauthorized() =
        runBlocking {
            val client = client()
            client.leave()

            val failure = runCatching { client.space() }.exceptionOrNull()

            assertEquals(401, (failure as SpaceApiException).status)
        }

    @Test
    fun uploadThenDownloadWholeAndInRanges() =
        runBlocking {
            val client = client()
            val data = MediaFixtures.jpeg(40_000)

            val done = client.upload("bild.jpg", data.size.toLong(), FINGERPRINT) { data.inputStream() }
            val item = client.media().items.single()
            val whole = ByteArrayOutputStream()
            val part = ByteArrayOutputStream()
            client.download(item.id, whole)
            client.download(item.id, part, offset = 1_000, length = 500)
            client.download(item.id, part, offset = 1_500)

            assertEquals(done.id, item.id)
            assertTrue(item.mine)
            assertEquals(whole.size().toLong(), item.size)
            assertArrayEquals(whole.toByteArray().copyOfRange(1_000, whole.size()), part.toByteArray())
        }

    @Test
    fun anUploadResumesAfterABreakAndAlsoWithANewClient() =
        runBlocking {
            val video = SyntheticMp4(10L shl 20)
            var breaks = 0
            val progress = mutableListOf<Long>()
            val broken = client()

            // Jeder Versuch endet an derselben Stelle: Nach einem Fortschritt und fünf Fehlversuchen gibt der Client auf.
            val failure =
                runCatching {
                    broken.upload("v.mp4", video.size, FINGERPRINT, onProgress = { progress.add(it) }) {
                        breaks++
                        FailingStream(video.open(), 6L shl 20)
                    }
                }.exceptionOrNull()

            assertTrue("$failure", failure is IOException)
            assertTrue("Kein neuer Versuch: $breaks", breaks > 1)
            assertEquals(4L shl 20, progress.max())

            progress.clear()
            val done =
                client().upload("v.mp4", video.size, FINGERPRINT, onProgress = { progress.add(it) }) { video.open() }

            assertEquals(video.size, done.size)
            assertTrue("Nicht fortgesetzt: $progress", progress.first() > (4L shl 20))
            val sink = DigestSink()
            client().download(done.id, sink)
            assertArrayEquals(video.sha256(), sink.sha256())
        }

    @Test
    fun aCompletionSlowerThanTheReadTimeoutStillEndsInSuccess() =
        completionHeld(holdMillis = 4_000, retryDelayMillis = 20)

    @Test
    fun aLostAnswerToTheCompletionDoesNotSendTheFileAgain() =
        completionHeld(holdMillis = 1_500, retryDelayMillis = 2_000)

    @Test
    fun aCompletionThatNeverEndsFailsWithAClearError() {
        val video = SyntheticMp4(64L shl 10)
        val release = CountDownLatch(1)
        renderer.hold = release

        val failure =
            failureOf {
                client(readTimeoutMillis = 1_000, completionTimeoutMillis = 2_000)
                    .upload("v.mp4", video.size, FINGERPRINT) { video.open() }
            }
        release.countDown()

        assertEquals("$failure", "completion_timeout", (failure as? SpaceApiException)?.code)
    }

    /**
     * Der Abschluss dauert [holdMillis], länger als das Lesezeitlimit des Clients. Der Gastgeber arbeitet weiter; der
     * Client wartet auf dessen Ergebnis, statt aufzugeben oder die Datei erneut zu senden.
     */
    private fun completionHeld(
        holdMillis: Long,
        retryDelayMillis: Long,
    ) = runBlocking {
        val video = SyntheticMp4(64L shl 10)
        val release = CountDownLatch(1)
        renderer.hold = release
        val releaser =
            launch(Dispatchers.IO) {
                delay(holdMillis)
                release.countDown()
            }

        val done =
            client(readTimeoutMillis = 1_000, retryDelayMillis = retryDelayMillis)
                .upload("v.mp4", video.size, FINGERPRINT) { video.open() }
        releaser.join()

        val sink = DigestSink()
        client().download(done.id, sink)
        assertArrayEquals(video.sha256(), sink.sha256())
        val items = client().media().items
        assertEquals(1, items.size)
        assertEquals("Stücke erneut gesendet: $log", 1, log.count { it.startsWith("req method=PUT") })
    }

    @Test
    fun aLargeFileGoesBothWaysWithoutBeingHeldInMemory() =
        runBlocking {
            val video = SyntheticMp4(LARGE_BYTES)
            val client = client()
            val memory = LiveHeap()

            val started = System.nanoTime()
            val done =
                client.upload(
                    "v.mp4",
                    video.size,
                    FINGERPRINT,
                    onProgress = { memory.sample() },
                ) { video.open() }
            val uploaded = System.nanoTime()
            val sink = DigestSink { memory.sample() }
            client.download(done.id, sink)
            val downloaded = System.nanoTime()
            val plain = downloadPlain(done.id)
            val finished = System.nanoTime()

            assertArrayEquals(video.sha256(), sink.sha256())
            assertEquals(video.size, plain)
            println(
                "TLS-MESSUNG mib=${video.size shr 20} upload_ms=${(uploaded - started) / 1_000_000} " +
                    "download_ms=${(downloaded - uploaded) / 1_000_000} " +
                    "http_download_ms=${(finished - downloaded) / 1_000_000} " +
                    "heap_plus_mib=${memory.growthBytes() shr 20}",
            )
            assertTrue("Zu viel im Speicher: ${memory.growthBytes()}", memory.growthBytes() < LARGE_BYTES / 2)
        }

    /** Derselbe Inhalt ohne TLS, als Vergleichswert. */
    private fun downloadPlain(id: String): Long =
        Socket("127.0.0.1", httpPort).use { socket ->
            socket.getOutputStream().write(
                RawHttp.request(
                    "GET",
                    "/api/v1/media/$id/content",
                    listOf("Host" to "127.0.0.1:$httpPort", "Authorization" to "Bearer $guestToken"),
                ),
            )
            val input = socket.getInputStream()
            var last = 0
            // Kopf bis zur Leerzeile überlesen.
            while (last != END_OF_HEAD) {
                val next = input.read()
                check(next >= 0)
                last = (last shl 8) or next
            }
            input.copyTo(DigestSink())
        }

    @Test
    fun closingTheClientAbortsARunningDownload() {
        restart({
            get("/api/v1/media/{id}/content") {
                call.respondBytesWriter {
                    writeFully(ByteArray(64 * 1024))
                    flush()
                    awaitCancellation()
                }
            }
        })
        val client = client()

        val failure =
            runCatching {
                runBlocking {
                    val download = async(Dispatchers.IO) { client.download("abc", DigestSink()) }
                    delay(500)
                    client.close()
                    withTimeout(TIMEOUT_MS) { download.await() }
                }
            }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
    }

    @Test
    fun cancellingTheCoroutineEndsAHangingRequest() {
        restart({
            get("/api/v1/space") { awaitCancellation() }
        })
        val client = client()
        val started = System.nanoTime()

        runBlocking {
            val request = async(Dispatchers.IO) { client.space() }
            delay(500)
            request.cancel()
            request.join()
        }

        assertTrue((System.nanoTime() - started) / 1_000_000 < TIMEOUT_MS)
    }

    @Test
    fun limitsAndLogSeeTheRealSenderNotTheLoopbackOfTheFront() {
        val statuses = List(JoinLimiter.PER_ADDRESS + 1) { joinFrom("127.0.0.2") }

        assertEquals(429, statuses.last())
        // Ein anderer Gast hinter derselben Front ist davon nicht betroffen.
        assertEquals(403, joinFrom("127.0.0.3"))
        assertTrue(log.toString(), log.any { it.endsWith("from=127.0.0.2") })
        assertTrue(log.toString(), log.none { it.endsWith("from=127.0.0.1") })
    }

    private fun joinFrom(address: String): Int =
        TlsWire.tls(tlsPort, identity, address).use { socket ->
            val body = """{"inviteSecret":"AAAAAAAAAAAAAAAAAAAAAA","displayName":"X"}""".toByteArray()
            val headers = listOf("Host" to "127.0.0.1:$tlsPort", "Content-Type" to "application/json")
            socket.getOutputStream().write(RawHttp.request("POST", "/api/v1/join", headers, body))
            socket.soTimeout = TIMEOUT_MS.toInt()
            val line = socket.getInputStream().bufferedReader().readLine()
            line.split(" ")[1].toInt()
        }

    @Test
    fun theTlsPortExpectsItsOwnHostHeader() {
        val status =
            TlsWire.tls(tlsPort, identity).use { socket ->
                val headers = listOf("Host" to "127.0.0.1:$httpPort", "Authorization" to "Bearer $guestToken")
                socket.getOutputStream().write(RawHttp.request("GET", "/api/v1/space", headers))
                socket.getInputStream().bufferedReader().readLine()
            }

        assertTrue(status, status.contains(" 403 "))
    }

    @Test
    fun theInnerPortServesNobodyButTheFront() {
        val inner = checkNotNull(server.innerPort)

        for (host in listOf(tlsPort, httpPort, inner)) {
            val response =
                RawHttp.get(inner, "/health", "Host" to "127.0.0.1:$host", "Authorization" to "Bearer $guestToken")
            assertEquals(403, response.status)
            assertTrue(response.body, !response.body.contains("apiVersion"))
        }
        // Ein abgewiesener Fremder zählt nirgends und belegt nichts.
        assertEquals(200, RawHttp.get(httpPort, "/health", *auth(httpPort)).status)
    }

    @Test
    fun anotherLoopbackAddressCannotBorrowTheSourcePortOfTheFront() {
        val inner = checkNotNull(server.innerPort)
        TlsWire.tls(tlsPort, identity).use { guest ->
            val headers = listOf("Host" to "127.0.0.1:$tlsPort", "Authorization" to "Bearer $guestToken")
            val keepOpen = "GET /health HTTP/1.1\r\n" + headers.joinToString("") { "${it.first}: ${it.second}\r\n" }
            guest.getOutputStream().write("$keepOpen\r\n".toByteArray())
            assertTrue(
                guest
                    .getInputStream()
                    .bufferedReader()
                    .readLine()
                    .contains(" 200 "),
            )
            val mapped = checkNotNull(server.front).sourcePorts().single()

            // Dieselbe Adresse und derselbe Port sind vergeben.
            val same =
                runCatching {
                    Socket().use {
                        it.bind(InetSocketAddress("127.0.0.1", mapped))
                        it.connect(InetSocketAddress("127.0.0.1", inner), 2_000)
                    }
                }
            assertTrue("Der Port der Front ließ sich doppelt nutzen.", same.isFailure)

            Socket().use { intruder ->
                intruder.bind(InetSocketAddress("127.0.0.2", mapped))
                intruder.connect(InetSocketAddress("127.0.0.1", inner), 2_000)
                intruder.soTimeout = TIMEOUT_MS.toInt()
                intruder.getOutputStream().write(RawHttp.request("GET", "/health", headers))
                val status = intruder.getInputStream().bufferedReader().readLine()
                assertTrue(status, status.contains(" 403 "))
            }
        }
    }

    @Test
    fun stoppingFreesEveryPortAndThread() {
        val inner = checkNotNull(server.innerPort)
        val ports = listOf(httpPort, tlsPort, inner)
        val idle = TlsWire.tls(tlsPort, identity)

        runBlocking { server.stop() }

        assertNull(server.innerPort)
        for (port in ports) {
            try {
                ServerSocket().use { it.bind(InetSocketAddress("127.0.0.1", port)) }
            } catch (stillBound: BindException) {
                // Die eigene, noch offene Verbindung des Tests darf den Port nicht festhalten.
                throw AssertionError("Port $port ist noch belegt.", stillBound)
            }
        }
        assertTrue(Thread.getAllStackTraces().keys.none { it.name == TlsFront.THREAD_NAME && it.isAlive })
        idle.close()
    }

    @Test
    fun withoutAKeyTheServerRunsAsBefore() {
        runBlocking { server.stop() }
        var reported: Exception? = null
        server =
            KtorLocalServer(
                routes = {},
                authorizer = access.live,
                tlsIdentity = { error("Kein Keystore.") },
                tlsFailed = { reported = it },
            )
        httpPort = runBlocking { server.start(ServerConfig(subnet = Ipv4Subnet("127.0.0.1", 8))) }

        assertNull((server.state.value as ServerState.Running).tlsPort)
        assertNull(server.innerPort)
        assertEquals("Kein Keystore.", reported?.message)
        assertEquals(200, RawHttp.get(httpPort, "/health", *auth(httpPort)).status)
    }

    private fun auth(port: Int) = arrayOf("Host" to "127.0.0.1:$port", "Authorization" to "Bearer $guestToken")

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val FINGERPRINT = "0123abcd-4567ef01"
        const val LARGE_BYTES = 256L shl 20
        const val END_OF_HEAD = 0x0D0A0D0A
        val LIMITS =
            SpaceLimits(
                imageMaxBytes = 1L shl 20,
                videoMaxBytes = 1L shl 30,
                storageLimitBytes = 2L shl 30,
                minDeviceReserveBytes = 0,
            )
    }
}

/** MP4 beliebiger Größe, im Speicher nur der Kopf: `ftyp`, leeres `moov`, `mdat` mit berechneten Bytes. */
private class SyntheticMp4(
    val size: Long,
) {
    private val head =
        MediaFixtures.ftyp("isom") + MediaFixtures.box("moov", MediaFixtures.box("free", ByteArray(8)))
    private val prefix: ByteArray

    init {
        val mdat = size - head.size
        prefix = head + ByteArray(4) { (mdat shr (24 - it * 8)).toByte() } + MediaFixtures.ascii("mdat")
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

    fun sha256(): ByteArray = DigestSink().also { sink -> open().use { it.copyTo(sink) } }.sha256()
}

private class DigestSink(
    private val onData: () -> Unit = {},
) : OutputStream() {
    private val digest = MessageDigest.getInstance("SHA-256")
    private var sinceSample = 0L

    override fun write(value: Int) = digest.update(value.toByte())

    override fun write(
        source: ByteArray,
        offset: Int,
        length: Int,
    ) {
        digest.update(source, offset, length)
        sinceSample += length
        if (sinceSample >= (16L shl 20)) {
            sinceSample = 0
            onData()
        }
    }

    fun sha256(): ByteArray = (digest.clone() as MessageDigest).digest()
}

private class HoldingRenderer(
    private val delegate: PreviewRenderer = AndroidPreviewRenderer(),
) : PreviewRenderer by delegate {
    @Volatile
    var hold: CountDownLatch? = null

    override fun videoCodec(source: File): String? {
        hold?.await(HOLD_LIMIT_SECONDS, TimeUnit.SECONDS)
        return delegate.videoCodec(source)
    }

    private companion object {
        const val HOLD_LIMIT_SECONDS = 60L
    }
}

/** Bricht nach [limit] Bytes ab, wie ein verlorenes Netz. */
private class FailingStream(
    private val source: InputStream,
    private var limit: Long,
) : InputStream() {
    override fun read(): Int = throw UnsupportedOperationException()

    override fun read(
        target: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (limit <= 0) throw IOException("Netz weg.")
        val count = source.read(target, offset, minOf(length.toLong(), limit).toInt())
        limit -= count
        return count
    }
}

/** Lebende Objekte im Heap, gemessen nach einem GC. */
private class LiveHeap {
    private val start = live()
    private var peak = start

    fun sample() {
        peak = maxOf(peak, live())
    }

    fun growthBytes(): Long = peak - start

    private fun live(): Long {
        System.gc()
        return ManagementFactory
            .getMemoryPoolMXBeans()
            .filter { it.type == MemoryType.HEAP }
            .sumOf { it.collectionUsage?.used ?: 0L }
    }
}
