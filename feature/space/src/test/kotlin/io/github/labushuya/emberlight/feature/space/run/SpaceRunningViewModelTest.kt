@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.labushuya.emberlight.feature.space.run

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.feature.space.TestViewModels
import io.github.labushuya.emberlight.feature.space.setup.CheckKind
import io.github.labushuya.emberlight.feature.space.setup.SetupEnvironment
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.server.DeviceRole
import io.github.labushuya.emberlight.share.server.HotspotStartFailure
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.management.SpaceCoverStore
import io.github.labushuya.emberlight.share.space.management.SpaceRepository
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.run.ExtendProblem
import io.github.labushuya.emberlight.share.space.run.PauseEvent
import io.github.labushuya.emberlight.share.space.run.RunClock
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.StartProblem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.io.File

/**
 * Gastgeber-Ansicht des laufenden Space (Paket 3.3, ADR 0017): Unterbrechung, Fortsetzen, Ende, Netzwechsel, Pausen und das
 * Beenden eines abgelaufenen Space beim Öffnen. Der Dienst ist nicht gestartet, deshalb prüfen die Tests die Aufträge an ihn.
 */
@RunWith(RobolectricTestRunner::class)
class SpaceRunningViewModelTest {
    private val viewModels = TestViewModels()

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FixedClock(NOW)
    private val id = SpaceId.generate()
    private lateinit var database: SpacesDatabase
    private lateinit var runs: SpaceRunRepository
    private lateinit var collector: Job
    private var latest: SpaceRunningUiState = SpaceRunningUiState()
    private lateinit var spacesDir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(context, spacesDir)
        runs = SpaceRunRepository(database, clock)
    }

    @After
    fun tearDown() {
        collector.cancel()
        viewModels.finish()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun anActiveSpaceWithoutAServerIsShownAsInterrupted() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            val vm = viewModel()

            awaitState { it.loaded }

            assertTrue(vm.state.value.interrupted)
            assertEquals(
                SpaceStatus.ACTIVE,
                vm.state.value.record
                    ?.status,
            )
            assertNull(Shadows.shadowOf(context as Application).nextStartedService)
        }

    @Test
    fun anEndedSpaceIsNotShownAsInterrupted() =
        runBlocking {
            seed(SpaceStatus.ENDED, expiresAt = NOW + HOUR)
            viewModel()

            awaitState { it.loaded }

            assertFalse(latest.interrupted)
        }

    @Test
    fun anExpiredSpaceOnOpenIsHandedToTheServiceToEnd() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW - 1)
            viewModel()

            val started = nextStartedService { it.action == SpaceServerService.ACTION_EXPIRE }

            assertEquals(SpaceServerService.ACTION_EXPIRE, started.action)
        }

    @Test
    fun aSpaceThatIsNotExpiredIsLeftAloneOnOpen() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            viewModel()

            awaitState { it.loaded }

            assertNull(Shadows.shadowOf(context as Application).nextStartedService)
        }

    @Test
    fun endingForwardsTheStopCommandToTheService() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            val vm = viewModel()
            awaitState { it.loaded }

            vm.end()

            assertEquals(SpaceServerService.ACTION_STOP, nextStartedService().action)
        }

    @Test
    fun endingWithSofortLoeschenForwardsTheConfirmedPurgeToTheService() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR, retentionDays = 0)
            val vm = viewModel()
            awaitState { it.loaded }

            vm.end()

            assertTrue(nextStartedService().getBooleanExtra(SpaceServerService.EXTRA_PURGE_SOFORT, false))
        }

    @Test
    fun endingWithAFristOfDaysForwardsNoPurge() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR, retentionDays = 7)
            val vm = viewModel()
            awaitState { it.loaded }

            vm.end()

            assertFalse(nextStartedService().getBooleanExtra(SpaceServerService.EXTRA_PURGE_SOFORT, false))
        }

    /** Geräterunde 17: Die Meldung zur fehlenden Berechtigung blieb nach dem Erteilen stehen. */
    @Test
    fun thePermissionMessageDisappearsOnReturnOnceNothingIsMissingAndNothingStarts() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            SpaceServerService.reportHotspotFailureForTest(HotspotStartFailure(id, HotspotFailure.PERMISSION_DENIED))
            try {
                val vm = viewModel()
                awaitState { it.hotspotFailure == HotspotFailure.PERMISSION_DENIED }

                // Zurück, aber der Standort ist noch aus: Die Meldung bleibt.
                vm.recheckHotspotSetup(
                    HotspotEnvironment(location = false),
                    shownMissing = setOf(CheckKind.LOCATION_SERVICE),
                )
                assertEquals(HotspotFailure.PERMISSION_DENIED, latest.hotspotFailure)

                vm.recheckHotspotSetup(
                    HotspotEnvironment(location = true),
                    shownMissing = setOf(CheckKind.LOCATION_SERVICE),
                )
                awaitState { it.hotspotFailure == null }
                assertTrue("„Fortsetzen“ bleibt angeboten.", latest.interrupted)
                assertNull(Shadows.shadowOf(context as Application).nextStartedService)

                // Ein neuer Fehlschlag zeigt seine Meldung wieder. Wie der Dienst: beim Start leeren, dann melden.
                SpaceServerService.reportHotspotFailureForTest(null)
                SpaceServerService.reportHotspotFailureForTest(
                    HotspotStartFailure(id, HotspotFailure.PERMISSION_DENIED),
                )
                awaitState { it.hotspotFailure == HotspotFailure.PERMISSION_DENIED }
            } finally {
                SpaceServerService.reportHotspotFailureForTest(null)
            }
        }

    /** Gegenprobe: Eine Berechtigungsmeldung, die nichts Fehlendes nannte, bleibt bei der Rückkehr stehen. */
    @Test
    fun thePermissionMessageThatNamedNothingMissingStaysOnReturn() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            SpaceServerService.reportHotspotFailureForTest(HotspotStartFailure(id, HotspotFailure.PERMISSION_DENIED))
            try {
                val vm = viewModel()
                awaitState { it.hotspotFailure == HotspotFailure.PERMISSION_DENIED }

                vm.recheckHotspotSetup(HotspotEnvironment(location = true), shownMissing = emptySet())
                delay(50)
                assertEquals(HotspotFailure.PERMISSION_DENIED, latest.hotspotFailure)
            } finally {
                SpaceServerService.reportHotspotFailureForTest(null)
            }
        }

    /** Gegenprobe: Eine andere Meldung bleibt stehen, auch wenn jetzt nichts fehlt. */
    @Test
    fun anotherHotspotMessageStaysOnReturnEvenWhenNothingIsMissing() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            SpaceServerService.reportHotspotFailureForTest(HotspotStartFailure(id, HotspotFailure.GENERIC))
            try {
                val vm = viewModel()
                awaitState { it.hotspotFailure == HotspotFailure.GENERIC }

                vm.recheckHotspotSetup(
                    HotspotEnvironment(location = true),
                    shownMissing = setOf(CheckKind.LOCATION_SERVICE),
                )
                delay(50)
                assertEquals(HotspotFailure.GENERIC, latest.hotspotFailure)
            } finally {
                SpaceServerService.reportHotspotFailureForTest(null)
            }
        }

    private class HotspotEnvironment(
        private val location: Boolean,
    ) : SetupEnvironment {
        override val sdkInt = 31
        override val targetSdk = 36
        override val notificationsGranted = true
        override val localNetworkGranted = true
        override val batteryIgnored = true
        override val backgroundRestricted = false
        override val standbyRestricted = false
        override val oemConfirmed = true
        override val locationEnabled get() = location

        override fun wasDenied(permission: String) = false

        override fun canAskAgain(permission: String) = false
    }

    @Test
    fun resumingStartsTheServiceInResumeMode() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            val vm = viewModel()
            awaitState { it.loaded }

            vm.resume()
            val started = nextStartedService { it.action == SpaceServerService.ACTION_START }

            assertTrue(started.getBooleanExtra(SpaceServerService.EXTRA_RESUME, false))
            assertEquals(id.value, started.getStringExtra(SpaceServerService.EXTRA_SPACE_ID))
            assertNull(latest.resumeFailure)
        }

    @Test
    fun startingADraftTwiceSendsOneStartAndNeverShowsItAsInterrupted() =
        runBlocking {
            seed(SpaceStatus.DRAFT, expiresAt = null)
            val vm = viewModel()
            awaitState { it.loaded }

            vm.startAgain()
            vm.startAgain()
            val started = nextStartedService { it.action == SpaceServerService.ACTION_START }
            awaitState { it.record?.status == SpaceStatus.ACTIVE }

            assertFalse(started.getBooleanExtra(SpaceServerService.EXTRA_RESUME, false))
            // Der Dienst läuft im Test nicht: Der Start bleibt ausgelöst.
            assertTrue(latest.startPending)
            assertFalse(latest.interrupted)
            assertNull(latest.resumeFailure)
            assertNull(Shadows.shadowOf(context as Application).nextStartedService)

            // Setzt der Betrieb den Space zurück auf Entwurf, ist der Start erledigt und der Knopf wieder frei.
            runs.abortStart(id)
            awaitState { !it.startPending && it.record?.status == SpaceStatus.DRAFT }
        }

    /** Startsperre gegen Doppeltippen und „entweder Gastgeber oder Gast“ wirken zusammen. */
    @Test
    fun asAGuestADraftDoesNotStartAndAfterLeavingExactlyOneStartGoesOut() =
        runBlocking {
            seed(SpaceStatus.DRAFT, expiresAt = null)
            val vm = viewModel()
            awaitState { it.loaded }
            assertTrue(DeviceRole.claimGuest { false })
            try {
                vm.startAgain()
                vm.startAgain()
                awaitState { it.resumeFailure == StartOutcome.GuestActive && !it.startPending }

                assertEquals(SpaceStatus.DRAFT, latest.record?.status)
                assertNull(Shadows.shadowOf(context as Application).nextStartedService)
            } finally {
                DeviceRole.releaseGuest()
            }

            vm.startAgain()
            vm.startAgain()
            nextStartedService { it.action == SpaceServerService.ACTION_START }
            awaitState { it.record?.status == SpaceStatus.ACTIVE }

            assertNull(latest.resumeFailure)
            assertNull(Shadows.shadowOf(context).nextStartedService)
        }

    @Test
    fun aRefusedStartOfADraftReportsTheReasonAndCanBeRepeated() =
        runBlocking {
            seed(SpaceStatus.DRAFT, expiresAt = null, lifetimeUntil = NOW - MINUTE)
            val vm = viewModel()
            awaitState { it.loaded }

            vm.startAgain()
            awaitState { it.resumeFailure != null && !it.startPending }

            assertEquals(StartOutcome.Refused(StartProblem.END_IN_PAST), latest.resumeFailure)
            assertNull(Shadows.shadowOf(context as Application).nextStartedService)
        }

    @Test
    fun aPauseIsShownUntilTheHostAcknowledgesIt() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            runs.recordPause(
                id,
                PauseEvent(startedAtMillis = NOW - MINUTE, durationMillis = 10 * MINUTE, deepSleepMillis = 0),
            )
            val vm = viewModel()

            awaitState { it.pause != null }
            vm.acknowledgePauses()
            awaitState { it.pause == null }

            assertTrue(
                database
                    .pauses()
                    .observeOf(id.value)
                    .first()
                    .all { it.acknowledged },
            )
        }

    private fun viewModel(): SpaceRunningViewModel {
        val vm =
            viewModels.add(
                SpaceRunningViewModel(
                    savedStateHandle = SavedStateHandle(mapOf("id" to id.value)),
                    spaces =
                        SpaceRepository(database, SpaceCoverStore(spacesDir), spacesDir, StorageProbe { FREE_BYTES }),
                    runs = runs,
                    controller = SpaceRunController(context),
                    starter = SpaceStarter(context, runs, StorageProbe { FREE_BYTES }),
                    clock = clock,
                    hostActions =
                        SpaceHostActions(
                            SpaceVaults.create(database, spacesDir),
                            FakeInviteSecretCipher(),
                            TestHostKeys,
                        ),
                ),
            )
        collector = CoroutineScope(Dispatchers.Unconfined).launch { vm.state.collect { latest = it } }
        return vm
    }

    @Test
    fun aPlusHourExtensionStartsTheExtendCommandWithTheNewEnd() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            val vm = viewModel()
            awaitState { it.loaded }

            assertNull(vm.extend(ExtendChoice.PlusHour))

            val intent = nextStartedService { it.action == SpaceServerService.ACTION_EXTEND }
            assertEquals(NOW + 2 * HOUR, intent.getLongExtra(SpaceServerService.EXTRA_ENDS_AT, -1L))
        }

    @Test
    fun anExtensionBeyondThirtyDaysFromTheStartIsRefusedWithoutAnyCommand() =
        runBlocking {
            seed(SpaceStatus.ACTIVE, expiresAt = NOW + 29 * DAY + 23 * HOUR)
            val vm = viewModel()
            awaitState { it.loaded }

            assertEquals(ExtendProblem.TOO_LONG, vm.extend(ExtendChoice.PlusHour))

            assertNull(Shadows.shadowOf(context as Application).nextStartedService)
        }

    @Test
    fun anEndedSpaceCannotBeExtendedAndAnEndInThePastIsRefused() =
        runBlocking {
            seed(SpaceStatus.ENDED, expiresAt = NOW + HOUR)
            val vm = viewModel()
            awaitState { it.loaded }
            assertEquals(ExtendProblem.NOT_ACTIVE, vm.extend(ExtendChoice.PlusDay))

            seed(SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
            awaitState { it.record?.status == SpaceStatus.ACTIVE }
            assertEquals(ExtendProblem.NOT_IN_FUTURE, vm.extend(ExtendChoice.Until(NOW - MINUTE)))
        }

    private suspend fun seed(
        status: SpaceStatus,
        expiresAt: Long?,
        lifetimeUntil: Long = expiresAt ?: (NOW + HOUR),
        retentionDays: Int = 7,
    ) {
        database.spaces().upsert(
            SpaceEntity(
                id = id.value,
                name = "Test",
                colorIndex = 0,
                coverSha256 = null,
                lifetimePreset = null,
                lifetimeUntil = lifetimeUntil,
                retentionDays = retentionDays,
                storageLimitBytes = GIB,
                status = status.name,
                createdAt = NOW - DAY,
                updatedAt = NOW - DAY,
                startedAt = NOW - MINUTE,
                expiresAt = expiresAt,
            ),
        )
    }

    /** Wartet, bis der letzte Zustand die Bedingung erfüllt. Die Zeitgrenze fängt einen ausbleibenden Schritt ab. */
    private suspend fun awaitState(condition: (SpaceRunningUiState) -> Boolean) {
        withTimeout(TIMEOUT_MS) {
            while (!condition(latest)) delay(POLL_MS)
        }
    }

    /** Der nächste Auftrag an den Dienst, der die Bedingung erfüllt. Ohne Treffer scheitert der Test nach der Zeitgrenze. */
    private suspend fun nextStartedService(matches: (Intent) -> Boolean = { true }): Intent {
        val shadow = Shadows.shadowOf(context as Application)
        var found: Intent? = null
        withTimeout(TIMEOUT_MS) {
            while (found == null) {
                val intent = shadow.nextStartedService
                if (intent == null) {
                    delay(POLL_MS)
                } else if (matches(intent)) {
                    found = intent
                }
            }
        }
        return checkNotNull(found)
    }

    private class FixedClock(
        private val wall: Long,
    ) : RunClock {
        override fun wallMillis(): Long = wall

        override fun elapsedMillis(): Long = wall

        override fun uptimeMillis(): Long = wall
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
        const val GIB = 1024L * 1024L * 1024L
        const val FREE_BYTES = 100 * GIB
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
