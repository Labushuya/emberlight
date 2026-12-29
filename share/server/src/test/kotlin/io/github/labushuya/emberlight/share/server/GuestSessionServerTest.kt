package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.GuestEnd
import io.github.labushuya.emberlight.share.client.GuestMembership
import io.github.labushuya.emberlight.share.client.GuestRole
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.GuestTiming
import io.github.labushuya.emberlight.share.client.GuestVault
import io.github.labushuya.emberlight.share.client.GuestWifi
import io.github.labushuya.emberlight.share.client.PinnedGuestLinks
import io.github.labushuya.emberlight.share.client.WifiEvent
import io.github.labushuya.emberlight.share.client.WifiSecurity
import io.github.labushuya.emberlight.share.server.TlsTestIdentity.fingerprint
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.Proxy
import java.util.concurrent.atomic.AtomicInteger

/**
 * Die Sitzung der Gast-App gegen den echten Server über TLS (ADR 0029, ADR 0031, ADR 0032). Nur das WLAN ist
 * nachgestellt: Das Netz ist der Loopback.
 */
@RunWith(RobolectricTestRunner::class)
class GuestSessionServerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val identity = TlsTestIdentity.default
    private val spaceId = SpaceId.generate()
    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private lateinit var access: SpaceAccess
    private lateinit var server: KtorLocalServer
    private var tlsPort = 0
    private var now = 0L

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
                SpaceLimits(minDeviceReserveBytes = 0),
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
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
                    hostToken = null,
                    joinRequests = JoinRequests(nowMillis = { now }),
                )
            val gates = ServerGates()
            server =
                KtorLocalServer(
                    routes = spaceRoutes(access, gates),
                    authorizer = access.live,
                    gates = gates,
                    signedMedia = access.mediaAccess,
                    tlsIdentity = { identity },
                    onStop = { access.joinRequests.discardOpen() },
                )
            server.start(ServerConfig(subnet = Ipv4Subnet("127.0.0.1", 8)))
        }
        tlsPort = checkNotNull((server.state.value as ServerState.Running).tlsPort)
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
    fun whileTheGuestScreenIsHiddenNothingReachesTheHost() {
        admitted()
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
}
