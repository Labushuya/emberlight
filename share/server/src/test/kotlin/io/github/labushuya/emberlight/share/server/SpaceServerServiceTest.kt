package io.github.labushuya.emberlight.share.server

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.network.Hotspot
import io.github.labushuya.emberlight.share.network.HotspotAddress
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotEncryption
import io.github.labushuya.emberlight.share.network.HotspotState
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.run.MemoryRunBeatStore
import io.github.labushuya.emberlight.share.space.run.RunBeat
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.SystemRunClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ServiceController

/**
 * Integration des Dienstes unter Robolectric (ADR 0017): Intents, Vordergrund und Übergang in den Betrieb. Server, Sperren
 * und Hotspot sind Fakes. Die Logik des Betriebs prüft [SpaceRunnerTest], hier geht es um die Verdrahtung.
 */
@RunWith(RobolectricTestRunner::class)
class SpaceServerServiceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val spaceId = SpaceId.generate()
    private val locks = ServerLocks(FakeServerLock(), FakeServerLock())
    private var serverStarts = 0
    private val originalSetup = SpaceServerService.serverSetupProvider
    private val originalServer = SpaceServerService.serverFactory
    private val originalHotspot = SpaceServerService.hotspotFactory
    private val originalLocks = SpaceServerService.locksFactory
    private val originalForeground = SpaceServerService.foregroundStarter
    private val originalBeats = SpaceServerService.beatStoreFactory
    private val originalCipher = SpaceServerService.inviteCipherFactory
    private val originalGrace = SpaceServerService.closeGraceMillis
    private var controller: ServiceController<SpaceServerService>? = null

    @Before
    fun setUp() {
        // Ab API 37 mit targetSdk 37 braucht der Start diese Berechtigung. Der Test erteilt sie, wie der Benutzer es täte.
        Shadows
            .shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(LOCAL_NETWORK_PERMISSION)
        SpaceServerService.serverSetupProvider =
            { ServerSetup(spaceId = spaceId, spaceName = "Test", debugLogging = false) }
        SpaceServerService.inviteCipherFactory = { InviteSecretCipherFake() }
        SpaceServerService.serverFactory = { _, _, _ ->
            serverStarts++
            FakeLocalServer()
        }
        SpaceServerService.hotspotFactory = { _ -> OwnHotspot() }
        SpaceServerService.locksFactory = { _ -> locks }
        SpaceServerService.beatStoreFactory = { MemoryRunBeatStore() }
        SpaceServerService.closeGraceMillis = SHORT_GRACE_MILLIS
    }

    @After
    fun tearDown() {
        controller?.destroy()
        // Der Space dieses Tests endet, damit die geteilte Datenbank nach dem Test keinen aktiven Space mehr hat.
        runBlocking {
            SpaceRunRepository(SpacesDatabase.shared(context), SystemRunClock).end(spaceId, System.currentTimeMillis())
        }
        SpaceServerService.serverSetupProvider = originalSetup
        SpaceServerService.serverFactory = originalServer
        SpaceServerService.inviteCipherFactory = originalCipher
        SpaceServerService.hotspotFactory = originalHotspot
        SpaceServerService.locksFactory = originalLocks
        SpaceServerService.foregroundStarter = originalForeground
        SpaceServerService.closeGraceMillis = originalGrace
        SpaceServerService.beatStoreFactory = originalBeats
    }

    @Test
    fun aStartRunsTheServerAndAStopEndsItAndReleasesTheLocks() =
        runBlocking {
            val service = create()

            service.onStartCommand(SpaceServerService.startIntent(context, spaceId, port = 0), 0, 1)
            awaitState<RunState.Running>()
            assertEquals(1, serverStarts)
            assertTrue((locks.cpuHeld && locks.wifiHeld))

            service.onStartCommand(SpaceServerService.stopIntent(context), 0, 2)
            awaitState<RunState.Idle>()
            // Der Nachlauf hält die Sperren, bis er vorbei ist (ADR 0017, Nachtrag 21.10.2026).
            awaitLocksReleased()
            assertTrue(!locks.cpuHeld && !locks.wifiHeld)
        }

    @Test
    fun aWaitingGuestIsAnnouncedWithoutNameAndWithoutActions() =
        runBlocking {
            Shadows
                .shadowOf(ApplicationProvider.getApplicationContext<Application>())
                .grantPermissions("android.permission.POST_NOTIFICATIONS")
            val service = create()
            service.onStartCommand(SpaceServerService.startIntent(context, spaceId, port = 0), 0, 1)
            awaitState<RunState.Running>()
            val requests = checkNotNull(ActiveSpaces.current()).joinRequests
            val notifications = Shadows.shadowOf(context.getSystemService(NotificationManager::class.java))

            requests.open("10.0.0.2", "Vertraulich")
            awaitTrue { notifications.getNotification(JOIN_NOTIFICATION_ID) != null }

            val posted = notifications.getNotification(JOIN_NOTIFICATION_ID)
            val shown =
                listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT).joinToString { key ->
                    posted.extras.getCharSequence(key).toString()
                }
            assertTrue(shown, "Vertraulich" !in shown && "Test" !in shown)
            assertNull(posted.actions)

            requests.discardOpen()
            awaitTrue { notifications.getNotification(JOIN_NOTIFICATION_ID) == null }
        }

    /**
     * Ohne eigene Gruppe bündelt das System ab vier Meldungen selbst. Die Sammelmeldung erbt den Kanal der auslösenden
     * Meldung und bliebe nach dem Zulassen im Anfragen-Kanal stehen.
     */
    @Test
    fun theJoinNoticeHasItsOwnGroupSoTheSystemNeverBundlesIt() =
        runBlocking {
            Shadows
                .shadowOf(ApplicationProvider.getApplicationContext<Application>())
                .grantPermissions("android.permission.POST_NOTIFICATIONS")
            val service = create()
            service.onStartCommand(SpaceServerService.startIntent(context, spaceId, port = 0), 0, 1)
            awaitState<RunState.Running>()
            val notifications = Shadows.shadowOf(context.getSystemService(NotificationManager::class.java))

            checkNotNull(ActiveSpaces.current()).joinRequests.open("10.0.0.2", "Anna")
            awaitTrue { notifications.getNotification(JOIN_NOTIFICATION_ID) != null }

            assertNotNull(notifications.getNotification(JOIN_NOTIFICATION_ID).group)
        }

    @Test
    fun theOngoingNoticeKeepsItsTextOffTheLockScreen() {
        val service = create()

        service.onStartCommand(SpaceServerService.startIntent(context, spaceId, port = 0), 0, 1)

        val notice = checkNotNull(Shadows.shadowOf(service).lastForegroundNotification)
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        val public = notice.publicVersion.extras
        assertEquals("emberlight space", public.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(public.getCharSequence(Notification.EXTRA_TEXT))
        runBlocking { awaitState<RunState.Running>() }
    }

    @Test
    fun aRefusedForegroundStartNeverRunsTheServer() =
        runBlocking {
            SpaceServerService.foregroundStarter =
                SpaceServerService.ForegroundStarter { _, _, _ ->
                    throw SecurityException("verweigert")
                }
            val service = create()

            service.onStartCommand(SpaceServerService.startIntent(context, spaceId, port = 0), 0, 1)

            assertEquals(RunState.Idle, SpaceServerService.runState.value)
            assertEquals(0, serverStarts)
        }

    @Test
    fun aGuestNeverStartsAServerNotEvenByIntent() =
        runBlocking {
            assertTrue(DeviceRole.claimGuest { false })
            try {
                val service = create()

                service.onStartCommand(SpaceServerService.startIntent(context, spaceId, port = 0), 0, 1)

                assertEquals(RunState.Idle, SpaceServerService.runState.value)
                assertEquals(0, serverStarts)
                assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
            } finally {
                DeviceRole.releaseGuest()
            }
        }

    @Test
    fun aRunningAndAClosingSpaceBlockTheJoin() =
        runBlocking {
            SpaceServerService.closeGraceMillis = LONG_GRACE_MILLIS
            val service = create()
            service.onStartCommand(SpaceServerService.startIntent(context, spaceId, port = 0), 0, 1)
            awaitState<RunState.Running>()

            assertFalse(DeviceRole.claimGuest { false })

            service.onStartCommand(SpaceServerService.stopIntent(context), 0, 2)
            awaitState<RunState.Idle>()

            // Nachlauf: „Idle“, aber Server und Hotspot sind noch an.
            assertFalse(DeviceRole.claimGuest { false })
            awaitTrue { !SpaceServerService.closing.value }
            assertTrue(DeviceRole.claimGuest { false })
            DeviceRole.releaseGuest()
        }

    @Test
    fun aStopWhileIdleDoesNotStartAnything() =
        runBlocking {
            val service = create()

            service.onStartCommand(SpaceServerService.stopIntent(context), 0, 1)

            assertEquals(RunState.Idle, SpaceServerService.runState.value)
            assertEquals(0, serverStarts)
        }

    @Test
    fun aStopOfAnInterruptedSpaceEndsItInTheDatabase() =
        runBlocking {
            val now = System.currentTimeMillis()
            seedActive(startedAt = now - 10 * MINUTE, expiresAt = now + HOUR)
            val service = create()

            service.onStartCommand(SpaceServerService.stopIntent(context), 0, 1)

            awaitTrue { Shadows.shadowOf(service).isStoppedBySelf }
            assertEquals(
                SpaceStatus.ENDED.name,
                SpacesDatabase
                    .shared(context)
                    .spaces()
                    .find(spaceId.value)
                    ?.status,
            )
            assertEquals(0, serverStarts)
        }

    @Test
    fun aRestartWithoutAStoredRunNeverEntersTheForeground() =
        runBlocking {
            var foregroundCalls = 0
            SpaceServerService.foregroundStarter =
                SpaceServerService.ForegroundStarter { _, _, _ -> foregroundCalls++ }
            val service = create()

            service.onStartCommand(null, 0, 1)

            assertEquals(0, foregroundCalls)
            assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
            assertEquals(0, serverStarts)
        }

    @Test
    fun aResumeFromTheScreenOpensTheHotspotAndRecordsTheInterruption() =
        runBlocking {
            val now = System.currentTimeMillis()
            val elapsed = SystemClock.elapsedRealtime()
            seedActive(startedAt = now - 10 * MINUTE, expiresAt = now + HOUR)
            storeBeat(now - 10 * MINUTE, elapsed - 10 * MINUTE, now - 9 * MINUTE, elapsed - 9 * MINUTE)
            SpaceServerService.serverSetupProvider = { null }
            val service = create()

            service.onStartCommand(SpaceServerService.startIntent(context, spaceId, resume = true), 0, 1)

            awaitState<RunState.Running>()
            assertEquals(1, serverStarts)
            assertEquals(HOTSPOT_IP, (SpaceServerService.runState.value as RunState.Running).address.ipv4)
            val pause =
                SpacesDatabase
                    .shared(context)
                    .pauses()
                    .observeOf(spaceId.value)
                    .first()
                    .single()
            assertTrue(
                "Die Unterbrechung reicht vom letzten Herzschlag bis zum Fortsetzen.",
                pause.durationMs >= 9 * MINUTE,
            )
            service.onStartCommand(SpaceServerService.stopIntent(context), 0, 2)
            awaitState<RunState.Idle>()
            awaitLocksReleased()
        }

    /** Geräterunde 17: Eine alte Einladung gilt nach „Fortsetzen“ und nach „Hotspot neu starten“ nicht mehr (403). */
    @Test
    fun neitherResumingNorRestartingTheHotspotKeepsTheOldInvitation() =
        runBlocking {
            val now = System.currentTimeMillis()
            seedActive(startedAt = now - 10 * MINUTE, expiresAt = now + HOUR)
            SpaceServerService.serverSetupProvider = { null }
            val cipher = InviteSecretCipherFake()
            SpaceServerService.inviteCipherFactory = { cipher }
            val hotspot = OwnHotspot()
            SpaceServerService.hotspotFactory = { _ -> hotspot }
            // Die Einladung aus der Zeit vor der Unterbrechung, gespeichert und lesbar.
            val before = SpaceRuntime.open(context, ServerSetup(spaceId, "Test"), cipher).access.inviteSecret
            val service = create()

            service.onStartCommand(SpaceServerService.startIntent(context, spaceId, resume = true), 0, 1)
            awaitState<RunState.Running>()
            val resumed = checkNotNull(ActiveSpaces.current())
            val afterResume = resumed.inviteSecret
            assertFalse("Die alte Einladung gilt nach Fortsetzen weiter.", resumed.inviteMatches(before))
            assertTrue(resumed.inviteMatches(afterResume))

            hotspot.lose()
            awaitState<RunState.Paused>()
            service.onStartCommand(SpaceServerService.restartHotspotIntent(context), 0, 2)
            awaitState<RunState.Running>()

            assertFalse("Die alte Einladung gilt nach dem Neustart weiter.", resumed.inviteMatches(afterResume))
            assertTrue(resumed.inviteMatches(resumed.inviteSecret))
            service.onStartCommand(SpaceServerService.stopIntent(context), 0, 3)
            awaitState<RunState.Idle>()
            awaitLocksReleased()
        }

    @Test
    fun aRestartAfterAProcessDeathStaysIdleAndKeepsTheSpaceActive() =
        runBlocking {
            val now = System.currentTimeMillis()
            val elapsed = SystemClock.elapsedRealtime()
            seedActive(startedAt = now - 10 * MINUTE, expiresAt = now + HOUR)
            storeBeat(now - 10 * MINUTE, elapsed - 10 * MINUTE, now - 9 * MINUTE, elapsed - 9 * MINUTE)
            SpaceServerService.serverSetupProvider = { null }
            val service = create()

            service.onStartCommand(null, 0, 1)

            awaitTrue { Shadows.shadowOf(service).isStoppedBySelf }
            assertEquals(RunState.Idle, SpaceServerService.runState.value)
            assertEquals(0, serverStarts)
            assertEquals(
                SpaceStatus.ACTIVE.name,
                SpacesDatabase
                    .shared(context)
                    .spaces()
                    .find(spaceId.value)
                    ?.status,
            )
        }

    @Test
    fun aRestartOfAnExpiredRunEndsTheSpaceAtItsPlannedEnd() =
        runBlocking {
            val now = System.currentTimeMillis()
            val elapsed = SystemClock.elapsedRealtime()
            seedActive(startedAt = now - 2 * HOUR, expiresAt = now - HOUR)
            storeBeat(now - 2 * HOUR, elapsed - 2 * HOUR, now - 90 * MINUTE, elapsed - 90 * MINUTE)
            SpaceServerService.serverSetupProvider = { null }
            val service = create()

            service.onStartCommand(null, 0, 1)

            awaitTrue {
                SpacesDatabase
                    .shared(context)
                    .spaces()
                    .find(spaceId.value)
                    ?.status == SpaceStatus.ENDED.name
            }
            assertEquals(
                now - HOUR,
                SpacesDatabase
                    .shared(context)
                    .spaces()
                    .find(spaceId.value)
                    ?.endedAt,
            )
            assertEquals(0, serverStarts)
        }

    @Test
    fun removingTheTaskOrUnbindingDoesNotEndTheSpace() =
        runBlocking {
            val service = create()
            service.onStartCommand(SpaceServerService.startIntent(context, spaceId), 0, 1)
            awaitState<RunState.Running>()

            service.onTaskRemoved(null)
            service.onUnbind(null)

            assertTrue(SpaceServerService.runState.value is RunState.Running)
            assertTrue(locks.cpuHeld)
            // Der Zustand gilt prozessweit: Der Space endet, damit die folgenden Tests frei starten.
            service.onStartCommand(SpaceServerService.stopIntent(context), 0, 2)
            awaitState<RunState.Idle>()
            awaitLocksReleased()
        }

    /** Ein aktiver Space in der Datenbank, wie ihn der Start über die Oberfläche hinterlässt. */
    private fun seedActive(
        startedAt: Long,
        expiresAt: Long,
    ) {
        runBlocking {
            SpacesDatabase.shared(context).spaces().upsert(
                SpaceEntity(
                    id = spaceId.value,
                    name = "Test",
                    colorIndex = 0,
                    coverSha256 = null,
                    lifetimePreset = null,
                    lifetimeUntil = expiresAt,
                    retentionDays = 7,
                    storageLimitBytes = 1L,
                    status = SpaceStatus.ACTIVE.name,
                    createdAt = startedAt,
                    updatedAt = startedAt,
                    startedAt = startedAt,
                    expiresAt = expiresAt,
                ),
            )
        }
    }

    /** Legt den letzten Herzschlag in den Speicher, den der Dienst beim Neustart liest. */
    private fun storeBeat(
        startedWall: Long,
        startedElapsed: Long,
        lastWall: Long,
        lastElapsed: Long,
    ) {
        val store = MemoryRunBeatStore()
        store.save(RunBeat(spaceId, startedWall, startedElapsed, lastWall, lastElapsed, port = 0))
        SpaceServerService.beatStoreFactory = { store }
    }

    /** Wartet, bis die Bedingung gilt. Die Zeitgrenze fängt einen ausbleibenden Schritt ab, statt zu hängen. */
    private suspend fun awaitTrue(condition: suspend () -> Boolean) {
        withTimeout(TIMEOUT_MS) {
            while (!condition()) delay(POLL_MS)
        }
    }

    private fun create(): SpaceServerService {
        val controller = Robolectric.buildService(SpaceServerService::class.java).create()
        this.controller = controller
        return controller.get()
    }

    // Wartet, bis der Nachlauf vorbei ist und die Sperren frei sind.
    private suspend fun awaitLocksReleased() {
        withTimeout(TIMEOUT_MS) {
            while (locks.cpuHeld || locks.wifiHeld) delay(POLL_MS)
        }
    }

    /** Wartet, bis der Zustand den Typ [T] hat. Die Zeitgrenze fängt einen Fehler ab, statt zu hängen. */
    private suspend inline fun <reified T : RunState> awaitState() {
        withTimeout(TIMEOUT_MS) { SpaceServerService.runState.first { it is T } }
    }

    /** Ein Hotspot, der sofort läuft. */
    private class OwnHotspot : Hotspot {
        private val mutable = MutableStateFlow<HotspotState>(HotspotState.Off)
        override val state: StateFlow<HotspotState> = mutable

        override suspend fun start(): HotspotState =
            HotspotState
                .Running(
                    HotspotCredentials("Testnetz", "geheim123", HotspotEncryption.WPA2),
                    HotspotAddress("ap0", HOTSPOT_IP, 24),
                ).also { mutable.value = it }

        override fun stop() {
            mutable.value = HotspotState.Off
        }

        /** Der Hotspot geht ohne eigenen Stopp aus. */
        fun lose() {
            mutable.value = HotspotState.Lost
        }
    }

    private companion object {
        const val HOTSPOT_IP = "192.168.43.1"
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
        const val JOIN_NOTIFICATION_ID = 4_717
        const val SHORT_GRACE_MILLIS = 50L
        const val LONG_GRACE_MILLIS = 2_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}
