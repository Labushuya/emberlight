package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.DownloadTarget
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.GuestEnd
import io.github.labushuya.emberlight.share.client.GuestMembership
import io.github.labushuya.emberlight.share.client.GuestRole
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.GuestTiming
import io.github.labushuya.emberlight.share.client.GuestTransfers
import io.github.labushuya.emberlight.share.client.GuestVault
import io.github.labushuya.emberlight.share.client.GuestWifi
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.PinnedGuestLinks
import io.github.labushuya.emberlight.share.client.SpaceApiException
import io.github.labushuya.emberlight.share.client.SpaceClient
import io.github.labushuya.emberlight.share.client.Transfer
import io.github.labushuya.emberlight.share.client.TransferProblem
import io.github.labushuya.emberlight.share.client.TransferStatus
import io.github.labushuya.emberlight.share.client.UploadSource
import io.github.labushuya.emberlight.share.client.WifiEvent
import io.github.labushuya.emberlight.share.client.WifiSecurity
import io.github.labushuya.emberlight.share.server.TlsTestIdentity.fingerprint
import io.github.labushuya.emberlight.share.space.ChunkedUploads
import io.github.labushuya.emberlight.share.space.MediaId
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.participants.JoinOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Proxy
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

private const val MIB = 1024 * 1024

/**
 * Die Sitzung der Gast-App gegen den echten Server über TLS (ADR 0029, ADR 0031, ADR 0032). Nur das WLAN ist
 * nachgestellt: Das Netz ist der Loopback.
 */
@RunWith(RobolectricTestRunner::class)
class GuestSessionServerTest {
    @get:Rule
    val folder = TemporaryFolder()

    @get:Rule
    val testName = TestName()

    private val identity = TlsTestIdentity.default
    private val spaceId = SpaceId.generate()
    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private lateinit var access: SpaceAccess
    private lateinit var server: KtorLocalServer
    private var tlsPort = 0
    private var gates = ServerGates()
    private var now = 0L
    private val closure = FlagClosure()

    private val opened = AtomicInteger()
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val wifi =
        object : GuestWifi {
            override val wpa3Supported = true
            override val enabled = MutableStateFlow(true)

            @Volatile
            var emit: (WifiEvent) -> Unit = {}
            val requests = AtomicInteger()

            override fun request(
                ssid: String,
                passphrase: String,
                wpa3: Boolean,
                timeoutMillis: Int,
                onEvent: (WifiEvent) -> Unit,
            ): AutoCloseable {
                emit = onEvent
                requests.incrementAndGet()
                onEvent(
                    WifiEvent.Available(
                        BoundNetwork { url ->
                            opened.incrementAndGet()
                            url.openConnection(Proxy.NO_PROXY)
                        },
                    ),
                )
                return AutoCloseable {}
            }
        }

    private val stored =
        object : GuestVault {
            @Volatile
            var membership: GuestMembership? = null

            override fun load() = membership

            override fun save(membership: GuestMembership) {
                this.membership = membership
            }

            override fun extend(endsAtEpochSeconds: Long) = Unit

            override fun clear() {
                membership = null
            }
        }

    private val session by lazy {
        GuestSession(
            scope = scope,
            wifi = wifi,
            links = PinnedGuestLinks(pollMillis = 20),
            vault = stored,
            role =
                object : GuestRole {
                    override suspend fun claim() = true

                    override fun release() = Unit
                },
            sdk = 34,
            elapsedMillis = { 0L },
            timing =
                GuestTiming(
                    heartbeatMillis = 50,
                    reconnectPausesMillis = listOf(20L),
                    busyPauseMillis = 100,
                    retryPauseMillis = 20,
                ),
        )
    }

    @Before
    fun start() {
        val spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext(), spacesDir)
        vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                // Der Test zum vollen Space braucht ein kleines Limit.
                when {
                    testName.methodName.startsWith("aFullStorage") -> {
                        SpaceLimits(minDeviceReserveBytes = 0, storageLimitBytes = 6L * MIB)
                    }

                    testName.methodName.startsWith("aTooLarge") -> {
                        SpaceLimits(minDeviceReserveBytes = 0, videoMaxBytes = 100_000)
                    }

                    else -> {
                        SpaceLimits(minDeviceReserveBytes = 0)
                    }
                },
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
                PreviewApiTest.StubRenderer(),
            )
        runBlocking {
            database.spaces().upsert(
                SpaceEntity(
                    id = spaceId.value,
                    name = "Grillabend",
                    colorIndex = 1,
                    coverSha256 = null,
                    lifetimePreset = null,
                    lifetimeUntil = null,
                    retentionDays = 7,
                    storageLimitBytes = 4L shl 30,
                    status = "ACTIVE",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            vault.ensureHost("0".repeat(64))
            access =
                SpaceAccess(
                    vault = vault,
                    spaceId = spaceId,
                    spaceName = "Grillabend",
                    live = LiveAuthorizer(vault.credentials()),
                    uploads = ActiveUploads(),
                    invite = vault.ensureInvite().secret,
                    joinRequests = JoinRequests(nowMillis = { now }),
                )
        }
        startServer()
    }

    private fun startServer() {
        runBlocking {
            gates = ServerGates()
            server =
                KtorLocalServer(
                    routes = spaceRoutes(access, gates),
                    authorizer = access.live,
                    gates = gates,
                    closure = closure,
                    tlsIdentity = { identity },
                    onStop = { access.joinRequests.discardOpen() },
                )
            server.startTls(ServerConfig(subnet = Ipv4Subnet("127.0.0.1", 8)))
        }
        tlsPort = (server.state.value as ServerState.Running).port
    }

    @After
    fun stop() {
        scope.cancel()
        runBlocking { server.stop() }
        database.close()
    }

    private fun target(
        secret: String = access.inviteSecret,
        pin: String = identity.fingerprint,
    ) = GuestTarget("netz", "passwort123", WifiSecurity.WPA2, "127.0.0.1", tlsPort, pin, secret, "Grillabend")

    private fun onSession(block: GuestSession.() -> Unit) = runBlocking { withContext(dispatcher) { session.block() } }

    private fun await(expected: (GuestState) -> Boolean): GuestState =
        runBlocking { withTimeout(20_000) { session.state.first(expected) } }

    private fun awaitEnd(reason: GuestEnd) =
        assertEquals(
            GuestState.Ended("Grillabend", reason),
            await {
                it is GuestState.Ended
            },
        )

    private fun pendingKey(): String =
        runBlocking {
            withTimeout(20_000) {
                access.joinRequests.pending
                    .first { it.isNotEmpty() }
                    .single()
                    .key
            }
        }

    private fun join(target: GuestTarget = target()) = onSession { join(target, "Anna") }

    private fun admitted() {
        join()
        val key = pendingKey()
        assertEquals(AdmitResult.ADMITTED, runBlocking { access.admit(key) })
        await { it is GuestState.Joined }
    }

    private fun guests() = runBlocking { vault.participants().filter { it.role == Role.GUEST } }

    @Test
    fun askingAndBeingAdmitted() {
        admitted()

        assertEquals(1, guests().size)
        assertEquals(spaceId.value, stored.membership?.spaceId)
    }

    @Test
    fun beingRejected() {
        join()
        access.joinRequests.reject(pendingKey())

        awaitEnd(GuestEnd.REJECTED)
        assertTrue(guests().isEmpty())
        assertNull(stored.membership)
    }

    @Test
    fun beingRemovedDropsTheStoredAccess() {
        admitted()
        runBlocking { access.removeGuest(guests().single().id, deleteUploads = false) }

        onSession { setVisible(true) }

        awaitEnd(GuestEnd.REMOVED)
        assertNull(stored.membership)
    }

    @Test
    fun theRequestExpiresWithoutAnAnswer() {
        join()
        pendingKey()

        now += JoinRequests.TTL_MILLIS
        runBlocking { access.tidyJoinRequests() }

        awaitEnd(GuestEnd.REQUEST_EXPIRED)
    }

    @Test
    fun aFullSpaceIsShownToTheWaitingGuest() {
        runBlocking {
            var number = 0
            while (vault.admit("Gast ${number++}") is JoinOutcome.Joined) {
                check(number <= 60)
            }
        }
        join()
        val key = pendingKey()

        assertEquals(AdmitResult.FULL, runBlocking { access.admit(key) })

        await { it == GuestState.Waiting("Grillabend", full = true) }
    }

    @Test
    fun aForeignKeyNeverGetsARequest() {
        join(target(pin = "0".repeat(64)))

        awaitEnd(GuestEnd.WRONG_KEY)
        assertTrue(
            access.joinRequests.pending.value
                .isEmpty(),
        )
    }

    @Test
    fun aNewCodeWithdrawsTheRequestAndInvalidatesTheOldOne() {
        val old = access.inviteSecret
        join()
        pendingKey()

        runBlocking { access.rotateInvite() }
        awaitEnd(GuestEnd.REQUEST_WITHDRAWN)

        onSession { acknowledge() }
        join(target(secret = old))
        awaitEnd(GuestEnd.CODE_INVALID)
    }

    /** Nach „Fortsetzen“ und „Hotspot neu starten“ ist die Einladung neu, der Zugang des Gasts hängt nicht an ihr. */
    @Test
    fun scanningTheRenewedCodeBringsAnAdmittedGuestBackWithoutANewApproval() {
        admitted()
        onSession { cancel() }
        runBlocking { access.rotateInvite() }

        join()
        await { it is GuestState.Joined }

        assertEquals(1, guests().size)
        assertTrue(
            access.joinRequests.pending.value
                .isEmpty(),
        )
    }

    @Test
    fun aRemovedGuestWithTheRenewedCodeStillNeedsTheHost() {
        admitted()
        onSession { cancel() }
        runBlocking {
            access.removeGuest(guests().single().id, deleteUploads = false)
            access.rotateInvite()
        }

        join()
        pendingKey()

        assertTrue(guests().isEmpty())
    }

    @Test
    fun afterALostNetworkTheGuestReturnsWithoutANewApproval() {
        admitted()

        wifi.emit(WifiEvent.Lost)
        runBlocking {
            withTimeout(10_000) {
                while (wifi.requests.get() < 2) delay(20)
            }
        }
        await { it is GuestState.Joined }

        assertEquals(1, guests().size)
        assertTrue(
            access.joinRequests.pending.value
                .isEmpty(),
        )
    }

    @Test
    fun whileTheGuestScreenIsHiddenOnlyTheRareHeartbeatReachesTheHost() {
        admitted()
        // Die erste Auskunft nach dem Zulassen abwarten, dann ist bis zur nächsten (10 s) Ruhe.
        runBlocking { withTimeout(5_000) { session.info.first { it != null } } }
        val before = opened.get()

        // Galerie im Gastzustand: Die Gast-Ansicht ist nicht sichtbar.
        runBlocking { delay(500) }
        assertEquals(before, opened.get())

        onSession { setVisible(true) }
        runBlocking {
            withTimeout(5_000) {
                while (opened.get() == before) delay(20)
            }
        }
    }

    @Test
    fun leavingRemovesTheGuestAtTheHost() {
        admitted()

        onSession { leave() }

        runBlocking {
            withTimeout(10_000) {
                while (vault.participants().any { it.role == Role.GUEST }) delay(20)
            }
        }
        assertNull(stored.membership)
    }

    @Test
    fun aSilentHostEndsAsUnreachable() {
        runBlocking { server.stop() }

        join()

        val failed = await { it is GuestState.Failed } as GuestState.Failed
        assertTrue(failed.canRetry)
    }

    // Der Space aus Sicht des Gasts (ADR 0033).

    private fun content(): GuestContent =
        runBlocking { withTimeout(10_000) { session.content.filterNotNull().first() } }

    private val transfers by lazy { GuestTransfers(scope, session.content, retryPauseMillis = 50) }

    private fun onTransfers(block: GuestTransfers.() -> Unit) =
        runBlocking {
            withContext(dispatcher) { transfers.block() }
        }

    private fun awaitTransfers(expected: (List<Transfer>) -> Boolean): List<Transfer> {
        transfers
        return runBlocking { withTimeout(30_000) { transfers.transfers.first(expected) } }
    }

    private fun mp4(size: Int): ByteArray =
        MediaFixtures.ftyp("isom") +
            MediaFixtures.box("moov", MediaFixtures.box("free", ByteArray(8))) +
            MediaFixtures.box("mdat", Random(size).nextBytes(size))

    /** [atByte] läuft einmal, sobald so viel gelesen ist. */
    private fun source(
        bytes: ByteArray,
        name: String = "video.mp4",
        atByte: Int = Int.MAX_VALUE,
        action: () -> Unit = {},
    ): UploadSource {
        val fired = AtomicBoolean(false)
        return UploadSource(name, bytes.size.toLong(), "0000000a-%08x".format(bytes.size)) {
            object : FilterInputStream(ByteArrayInputStream(bytes)) {
                private var total = 0

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    val read = super.read(buffer, offset, length)
                    if (read > 0) total += read
                    if (total >= atByte && fired.compareAndSet(false, true)) action()
                    return read
                }
            }
        }
    }

    private class MemoryTarget(
        private val atByte: Int = Int.MAX_VALUE,
        private val action: () -> Unit = {},
    ) : DownloadTarget {
        val bytes = ByteArrayOutputStream()

        @Volatile
        var committed = false

        @Volatile
        var discarded = 0
        private var fired = false

        override suspend fun open(): OutputStream {
            bytes.reset()
            return object : OutputStream() {
                override fun write(value: Int) = bytes.write(value)

                override fun write(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ) {
                    bytes.write(buffer, offset, length)
                    if (bytes.size() >= atByte && !fired) {
                        fired = true
                        action()
                    }
                }
            }
        }

        override suspend fun commit() {
            committed = true
        }

        override suspend fun discard() {
            discarded++
        }
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toList()

    private fun uploaded(
        bytes: ByteArray,
        name: String = "video.mp4",
    ): MediaItem {
        val content = content()
        val result =
            runBlocking {
                content.upload(
                    name,
                    bytes.size.toLong(),
                    "0000000b-%08x".format(bytes.size),
                ) { ByteArrayInputStream(bytes) }
            }
        return runBlocking { content.media().items.single { it.id == result.id } }
    }

    private fun loseAndReturn() {
        val before = wifi.requests.get()
        wifi.emit(WifiEvent.Lost)
        runBlocking { withTimeout(10_000) { while (wifi.requests.get() == before) delay(10) } }
    }

    @Test
    fun theListThePreviewTheOriginalAndVideoRangesArrive() {
        admitted()
        val bytes = mp4(300_000)
        val item = uploaded(bytes, "urlaub.mp4")
        assertEquals("urlaub.mp4", item.name)
        assertEquals("Anna", item.uploader)
        assertTrue(item.mine)
        runBlocking { vault.renderPreviews(MediaId(item.id)) }

        val content = content()
        val preview = ByteArrayOutputStream().also { runBlocking { content.preview(item.id, it) } }
        assertTrue(preview.size() > 0)
        val original = ByteArrayOutputStream().also { runBlocking { content.download(item.id, it) } }
        assertEquals(sha256(bytes), sha256(original.toByteArray()))
        // Wie der Videoplayer: ab einer Stelle mitten in der Datei.
        content.openMedia(item.id, 100_000).use { stream ->
            assertEquals(bytes.size - 100_000L, stream.length)
            assertEquals(sha256(bytes.copyOfRange(100_000, bytes.size)), sha256(stream.input.readBytes()))
        }
    }

    @Test
    fun theGuestWithdrawsOwnMediaButNeverForeignOnes() {
        admitted()
        val own = uploaded(mp4(20_000), "meins.mp4")
        // Ein zweiter Gast lädt selbst hoch.
        val other =
            runBlocking {
                val joined = vault.admit("Ben") as JoinOutcome.Joined
                access.live.replace(vault.credentials())
                SpaceClient(
                    { url -> url.openConnection(Proxy.NO_PROXY) },
                    "127.0.0.1",
                    tlsPort,
                    identity.fingerprint,
                    joined.token,
                ).use { client ->
                    val bytes = mp4(30_000)
                    client.upload("seins.mp4", bytes.size.toLong(), "0000000c-0000000c") { ByteArrayInputStream(bytes) }
                }
            }
        val content = content()

        val refused = assertThrows(SpaceApiException::class.java) { runBlocking { content.remove(other.id) } }
        assertEquals(403, refused.status)
        runBlocking {
            content.remove(own.id)
            // Ein zweites Mal ist kein Fehler, es ist schon weg.
            content.remove(own.id)
        }

        assertEquals(listOf(other.id), runBlocking { content.media().items.map { it.id } })
    }

    @Test
    fun aLostNetworkStopsEveryAccessEvenForImagesAndVideo() {
        admitted()
        val item = uploaded(mp4(8 * MIB))
        val old = content()
        val stream = old.openMedia(item.id, 0)
        wifi.enabled.value = false

        wifi.emit(WifiEvent.Lost)
        await { it is GuestState.Reconnecting }
        val before = opened.get()

        assertNull(session.content.value)
        assertThrows(IOException::class.java) { old.openMedia(item.id, 0) }
        assertThrows(IOException::class.java) { runBlocking { old.preview(item.id, ByteArrayOutputStream()) } }
        assertThrows(IOException::class.java) { runBlocking { old.media() } }
        // Auch ein schon offener Strom ist getrennt: Er liefert nicht mehr die ganze Datei.
        val received =
            try {
                stream.input
                    .readBytes()
                    .size
                    .toLong()
            } catch (cut: IOException) {
                -1L
            }
        assertTrue("$received von ${stream.length}", received < stream.length)
        assertEquals(before, opened.get())
    }

    @Test
    fun anUploadContinuesAfterALostConnectionAndArrivesUnchanged() {
        admitted()
        val bytes = mp4(10 * MIB)

        onTransfers { upload(listOf(source(bytes, atByte = 6 * MIB) { loseAndReturn() })) }

        val done = awaitTransfers { list -> list.any { it.status == TransferStatus.DONE } }.single()
        assertEquals(bytes.size.toLong(), done.done)
        assertNotNull(done.completionMillis)
        assertEquals(2, wifi.requests.get())
        val content = content()
        val back = ByteArrayOutputStream().also { runBlocking { content.download(done.mediaId!!, it) } }
        assertEquals(sha256(bytes), sha256(back.toByteArray()))
        assertEquals(1, runBlocking { content.media().items.size })
    }

    @Test
    fun aDownloadContinuesAfterALostConnectionWithTheSameCopy() {
        admitted()
        val bytes = mp4(8 * MIB)
        val item = uploaded(bytes)
        val target = MemoryTarget(atByte = MIB) { loseAndReturn() }

        onTransfers { download(listOf(item to target)) }

        awaitTransfers { list -> list.any { it.status == TransferStatus.DONE } }
        assertTrue(target.committed)
        assertEquals(sha256(bytes), sha256(target.bytes.toByteArray()))
        assertEquals(0, target.discarded)
    }

    /** Lässt alle Teilstände beim Gastgeber verfallen und räumt sie so weg wie der laufende Server. */
    private fun expirePartials() {
        fun partials() =
            folder.root
                .walk()
                .filter { it.name.startsWith("upload-") }
                .toList()
        runBlocking {
            withTimeout(10_000) {
                // Solange noch eine Anfrage an einem Teilstand hängt, lässt das Aufräumen ihn stehen.
                while (partials().isNotEmpty()) {
                    val before = System.currentTimeMillis() - ChunkedUploads.TTL_MILLIS - 60_000
                    partials().forEach { it.setLastModified(before) }
                    access.vault.chunked.sweep()
                    delay(20)
                }
            }
        }
    }

    @Test
    fun anUploadWhosePartialExpiredWhileTheGuestWasAwayStartsOverAndArrivesOnce() {
        admitted()
        val bytes = mp4(10 * MIB)
        val expired = AtomicBoolean(false)

        onTransfers {
            upload(
                listOf(
                    source(bytes, atByte = 6 * MIB) {
                        wifi.enabled.value = false
                        wifi.emit(WifiEvent.Lost)
                        await { it is GuestState.Reconnecting }
                        expirePartials()
                        expired.set(true)
                        wifi.enabled.value = true
                    },
                ),
            )
        }

        val done = awaitTransfers { list -> list.any { it.status == TransferStatus.DONE } }.single()
        assertTrue(expired.get())
        assertFalse(done.duplicate)
        assertEquals(bytes.size.toLong(), done.done)
        val content = content()
        assertEquals(1, runBlocking { content.media().items.size })
        val back = ByteArrayOutputStream().also { runBlocking { content.download(done.mediaId!!, it) } }
        assertEquals(sha256(bytes), sha256(back.toByteArray()))
    }

    @Test
    fun aConsentAfterTheHeldUploadExpiredSendsAgain() {
        admitted()
        onTransfers { upload(listOf(source(MediaFixtures.unremovableHeic(), "foto.heic"))) }
        val refused = finished().single()
        assertEquals(TransferProblem.LOCATION, refused.problem)
        expirePartials()

        onTransfers { retry(refused.id, keepLocation = true) }

        awaitTransfers { it.single().status == TransferStatus.DONE }
        assertEquals(1, runBlocking { content().media().items.size })
    }

    @Test
    fun theAnnouncedSizeIsTheOneAfterCleaningAndTheDownloadCompletes() {
        admitted()
        val clean = MediaFixtures.jpeg(5_000)
        // Ein Anhang hinter dem Bildende wird beim Bereinigen abgeschnitten (ADR 0015).
        val item = uploaded(clean + ByteArray(3_000) { 7 }, "foto.jpg")
        assertEquals(clean.size.toLong(), item.size)
        val target = MemoryTarget()

        onTransfers { download(listOf(item to target)) }

        assertEquals(TransferStatus.DONE, finished().single().status)
        assertEquals(sha256(clean), sha256(target.bytes.toByteArray()))
    }

    @Test
    fun removalDuringAnUploadAndADownloadEndsBoth() {
        admitted()
        // Weit größer als alles, was die Sockets zwischen Gastgeber und Gast puffern: Solange der Gast nicht liest,
        // kann der Gastgeber nicht fertig sein.
        val item = uploaded(mp4(32 * MIB))
        val downloadHeld = CountDownLatch(1)
        val removed = CountDownLatch(1)
        // Der Download hält mitten im Lauf an, bis das Entfernen durch ist.
        val target =
            MemoryTarget(atByte = MIB) {
                downloadHeld.countDown()
                check(removed.await(20, TimeUnit.SECONDS)) { "Nicht entfernt." }
            }
        // Entfernt wird mitten im Upload und erst, wenn der Download angehalten ist.
        val remove = {
            check(downloadHeld.await(20, TimeUnit.SECONDS)) { "Der Download läuft nicht." }
            runBlocking { access.removeGuest(guests().single().id, deleteUploads = false) }
            removed.countDown()
        }

        onTransfers {
            upload(listOf(source(mp4(12 * MIB), atByte = 5 * MIB) { remove() }))
            download(listOf(item to target))
        }

        // Ob eine Übertragung selbst oder die Nachfrage das Entfernen zuerst sieht, ist offen.
        assertTrue(removed.await(30, TimeUnit.SECONDS))
        onSession { setVisible(true) }
        awaitEnd(GuestEnd.REMOVED)
        val list = awaitTransfers { all -> all.none { it.status == TransferStatus.RUNNING } }
        assertTrue(list.toString(), list.none { it.status == TransferStatus.DONE })
        assertFalse(target.committed)
        // Wie die App beim Ende: alles verwerfen.
        onTransfers { reset() }
        runBlocking { withTimeout(10_000) { while (target.discarded == 0) delay(20) } }
        assertNull(session.content.value)
    }

    @Test
    fun cancellingDiscardsTheCopyAndThePartialUpload() {
        admitted()
        val item = uploaded(mp4(8 * MIB))
        val target = MemoryTarget(atByte = MIB) { scope.launch { transfers.cancel(2L) } }

        onTransfers {
            upload(
                listOf(
                    source(mp4(12 * MIB), atByte = 6 * MIB) {
                        scope.launch { this@GuestSessionServerTest.transfers.cancel(1L) }
                    },
                ),
            )
            download(listOf(item to target))
        }

        awaitTransfers { all -> all.size == 2 && all.all { it.status == TransferStatus.CANCELLED } }
        runBlocking {
            withTimeout(10_000) {
                while (folder.root.walk().any { it.name.startsWith("upload-") } || target.discarded == 0) delay(20)
            }
        }
        assertFalse(target.committed)
        assertEquals(1, runBlocking { content().media().items.size })
    }

    @Test
    fun aFullStorageStopsTheWaitingUploadsWithItsOwnReason() {
        admitted()

        onTransfers {
            upload(listOf(source(mp4(8 * MIB), "a.mp4"), source(mp4(MIB), "b.mp4")))
        }

        val list = awaitTransfers { all -> all.size == 2 && all.none { it.active } }
        assertTrue(list.toString(), list.all { it.problem == TransferProblem.STORAGE_FULL })
    }

    @Test
    fun anUnsupportedFileSaysSo() {
        admitted()

        onTransfers { upload(listOf(source(ByteArray(1_000) { 7 }, "text.bin"))) }

        val list = awaitTransfers { all -> all.size == 1 && all.none { it.active } }
        assertEquals(TransferProblem.UNSUPPORTED, list.single().problem)
    }

    // Fälle, die früher nur die Tests der Gäste-Seite geprüft haben (ADR 0034), jetzt mit dem Client der App.

    private fun finished(count: Int = 1) = awaitTransfers { all -> all.size == count && all.none { it.active } }

    @Test
    fun theSameFileAgainIsReportedAsAlreadyInTheSpace() {
        admitted()
        val bytes = mp4(200_000)
        onTransfers { upload(listOf(source(bytes))) }
        finished()

        onTransfers { upload(listOf(source(bytes, "kopie.mp4"))) }

        val second = finished(2).last()
        assertEquals(TransferStatus.DONE, second.status)
        assertTrue(second.duplicate)
        assertEquals(1, runBlocking { content().media().items.size })
    }

    @Test
    fun aTooLargeFileSaysSoAndIsNotStored() {
        admitted()

        onTransfers { upload(listOf(source(mp4(200_000)))) }

        assertEquals(TransferProblem.TOO_LARGE, finished().single().problem)
        assertTrue(runBlocking { content().media().items }.isEmpty())
    }

    @Test
    fun aLocationThatCannotBeRemovedIsSentOnlyAfterConsent() {
        admitted()
        onTransfers { upload(listOf(source(MediaFixtures.unremovableHeic(), "foto.heic"))) }
        val refused = finished().single()
        assertEquals(TransferProblem.LOCATION, refused.problem)
        assertTrue(runBlocking { content().media().items }.isEmpty())

        onTransfers { retry(refused.id, keepLocation = true) }

        awaitTransfers { it.single().status == TransferStatus.DONE }
        assertTrue(
            runBlocking {
                content()
                    .media()
                    .items
                    .single()
                    .locationKept
            },
        )
    }

    @Test
    fun anUploadWaitsWhileTheHostIsBusyAndThenArrives() {
        admitted()
        val id = guests().single().id
        repeat(ServerGates.UPLOADS_PER_PARTICIPANT) { assertTrue(gates.tryEnterUpload(id)) }

        onTransfers { upload(listOf(source(mp4(200_000)))) }
        runBlocking { delay(200) }
        repeat(ServerGates.UPLOADS_PER_PARTICIPANT) { gates.leaveUpload(id) }

        assertEquals(TransferStatus.DONE, finished().single().status)
    }

    @Test
    fun aSpaceThatEndsDuringAnUploadIsReportedAndNothingIsStored() {
        admitted()

        onTransfers {
            upload(listOf(source(mp4(12 * MIB), atByte = 6 * MIB) { closure.markClosed() }))
        }

        awaitEnd(GuestEnd.SPACE_ENDED)
        assertTrue(runBlocking { vault.list(null, 10) }.items.isEmpty())
    }

    @Test
    fun aPausedSpaceReturnsWithANewCodeAndWithoutANewApproval() {
        admitted()
        val item = uploaded(mp4(100_000))
        wifi.enabled.value = false
        wifi.emit(WifiEvent.Lost)
        await { it is GuestState.Reconnecting }
        // Der Gastgeber startet neu: neuer Port, derselbe Space.
        runBlocking { server.stop() }
        startServer()

        wifi.enabled.value = true
        onSession { cancel() }
        join()

        await { it is GuestState.Joined }
        assertEquals(1, guests().size)
        assertTrue(
            access.joinRequests.pending.value
                .isEmpty(),
        )
        assertEquals(
            item.id,
            runBlocking {
                content()
                    .media()
                    .items
                    .single()
                    .id
            },
        )
    }

    @Test
    fun anEndedSpaceIsReportedEvenWhileTheGuestScreenIsHidden() {
        admitted()

        closure.markClosed()

        awaitEnd(GuestEnd.SPACE_ENDED)
        // Der Test liest aus einem anderen Thread: Der Inhalt fällt erst kurz nach dem gemeldeten Ende weg.
        runBlocking { withTimeout(10_000) { session.content.first { it == null } } }
        assertNull(stored.membership)
    }

    @Test
    fun theHostSeesAGuestWhoStoppedAskingAsNotConnected() {
        admitted()
        val guest = guests().single().id
        runBlocking { withTimeout(5_000) { session.info.first { it != null } } }

        assertTrue(access.absent(listOf(guest)).isEmpty())
        assertEquals(setOf(guest), access.live.absent(listOf(guest), now = System.nanoTime() + 60_000_000_000L))
    }
}
