@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.labushuya.emberlight.feature.space.setup

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.feature.space.TestViewModels
import io.github.labushuya.emberlight.feature.space.run.SpaceStarter
import io.github.labushuya.emberlight.feature.space.run.StartOutcome
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.StartProblem
import io.github.labushuya.emberlight.share.space.run.SystemRunClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Einrichtung eines Entwurfs (Paket 3.3): Prüfung der Punkte, Selbstbestätigung, Berechtigungs-Merkmal und der Start mit
 * seinen Fehlern. Die Datenbank ist echt, der Start geht über den echten [SpaceStarter].
 */
@RunWith(RobolectricTestRunner::class)
class SpaceSetupViewModelTest {
    private val viewModels = TestViewModels()

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val id = SpaceId.generate()
    private lateinit var database: SpacesDatabase
    private lateinit var store: SetupStore

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        database = SpacesDatabase.open(context, folder.newFolder("spaces"))
        store = SetupStore(context)
        store.setOemConfirmed(false)
    }

    @After
    fun tearDown() {
        viewModels.finish()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun theChecklistIsBlockedUntilTheLocalNetworkPermissionIsGranted() {
        val vm = viewModel(id)

        vm.refresh(FakeEnvironment(sdkInt = 37, targetSdk = 37, localNetworkGranted = false))
        assertTrue(vm.state.value.gate.blocked)

        vm.refresh(FakeEnvironment(sdkInt = 37, targetSdk = 37, localNetworkGranted = true))
        assertFalse(vm.state.value.gate.blocked)
    }

    @Test
    fun onAnOlderSystemTheLocalNetworkItemDoesNotBlockTheStart() {
        val vm = viewModel(id)

        vm.refresh(FakeEnvironment(sdkInt = 36, targetSdk = 36, localNetworkGranted = false))

        assertFalse(vm.state.value.gate.blocked)
        assertTrue(
            vm.state.value.items
                .isNotEmpty(),
        )
    }

    @Test
    fun confirmingTheOemSettingIsStoredAndAskedAgainLater() {
        val vm = viewModel(id)

        vm.confirmOem(true)

        assertTrue(store.oemConfirmed())
        vm.confirmOem(false)
        assertFalse(store.oemConfirmed())
    }

    @Test
    fun aDeniedAnswerOfTheSystemIsRememberedForTheNextCheck() {
        val vm = viewModel(id)

        vm.recordResult("android.permission.POST_NOTIFICATIONS", granted = false)

        assertTrue(store.wasDenied("android.permission.POST_NOTIFICATIONS"))
    }

    @Test
    fun aGrantedAnswerForgetsAnEarlierDenial() {
        val vm = viewModel(id)
        vm.recordResult("android.permission.POST_NOTIFICATIONS", granted = false)

        vm.recordResult("android.permission.POST_NOTIFICATIONS", granted = true)

        assertFalse(store.wasDenied("android.permission.POST_NOTIFICATIONS"))
    }

    @Test
    fun aRefreshThatSeesAGrantForgetsTheDenial() {
        val vm = viewModel(id)
        store.markDenied(SetupPermissions.NOTIFICATIONS)

        vm.refresh(
            FakeEnvironment(sdkInt = 37, targetSdk = 37, localNetworkGranted = true, notificationsGranted = true),
        )

        assertFalse(store.wasDenied(SetupPermissions.NOTIFICATIONS))
    }

    @Test
    fun startWithoutAValidSpaceDoesNothing() {
        var started = false

        viewModel(null).start { started = true }

        assertFalse(started)
    }

    @Test
    fun aRefusedStartShowsTheReasonAndDoesNotCallBack() =
        runBlocking {
            seed(storageLimitBytes = FREE_BYTES)
            val vm = viewModel(id)
            var started = false

            vm.start { started = true }
            awaitTrue { !vm.state.value.starting && vm.state.value.outcome != null }

            assertEquals(StartOutcome.Refused(StartProblem.STORAGE_ABOVE_FREE), vm.state.value.outcome)
            assertFalse(started)
            assertEquals(SpaceStatus.DRAFT.name, database.spaces().find(id.value)?.status)
        }

    @Test
    fun aSuccessfulStartCallsBackAndLeavesNoError() =
        runBlocking {
            seed()
            val vm = viewModel(id)
            var started = false

            vm.start { started = true }
            awaitTrue { started }

            assertNull(vm.state.value.outcome)
            assertFalse(vm.state.value.starting)
        }

    @Test
    fun dismissingTheErrorClearsIt() =
        runBlocking {
            seed(storageLimitBytes = FREE_BYTES)
            val vm = viewModel(id)
            vm.start {}
            awaitTrue { vm.state.value.outcome != null }

            vm.dismissOutcome()

            assertNull(vm.state.value.outcome)
        }

    @Test
    fun aDeniedHotspotPermissionBlocksTheStart() {
        val vm = viewModel(id, startMode = true)

        vm.refresh(
            FakeEnvironment(sdkInt = 34, targetSdk = 34, localNetworkGranted = true, hotspotPermissionGranted = false),
        )

        assertTrue(vm.state.value.gate.blocked)
    }

    @Test
    fun aDeviceWithoutAHotspotIsBlockedAndAsksForNothing() {
        val vm = viewModel(id, startMode = true)

        vm.refresh(
            FakeEnvironment(sdkInt = 34, targetSdk = 34, localNetworkGranted = true, hotspotSupported = false),
        )

        assertFalse(vm.state.value.hotspotSupported)
        assertTrue(vm.state.value.gate.blocked)
        assertTrue(
            vm.state.value.items
                .isEmpty(),
        )
    }

    @Test
    fun aDialogClosedWithoutChoiceIsNotShownAsPermanentlyDenied() {
        // Zurück oder Tippen daneben: das System speichert keine Ablehnung, die App sieht aber „nicht erteilt“ und
        // keine Begründung. Das ist nicht von zweimal Ablehnen zu unterscheiden, also nicht als dauerhaft ausgeben.
        val vm = viewModel(id)
        vm.recordResult(SetupPermissions.LOCAL_NETWORK, granted = false)

        vm.refresh(SystemView(store, localNetwork = false, rationale = false))

        assertNotEquals(CheckStatus.PERMANENTLY_DENIED, statusOf(vm, CheckKind.LOCAL_NETWORK))
    }

    @Test
    fun aDenialWithRationaleStaysDeniedAndAsksAgain() {
        val vm = viewModel(id)
        vm.recordResult(SetupPermissions.LOCAL_NETWORK, granted = false)

        vm.refresh(SystemView(store, localNetwork = false, rationale = true))

        assertEquals(CheckStatus.DENIED, statusOf(vm, CheckKind.LOCAL_NETWORK))
    }

    @Test
    fun twoDenialsWithoutRationaleAreNotShownAsPermanentlyDenied() {
        val vm = viewModel(id)
        vm.recordResult(SetupPermissions.LOCAL_NETWORK, granted = false)
        vm.recordResult(SetupPermissions.LOCAL_NETWORK, granted = false)

        vm.refresh(SystemView(store, localNetwork = false, rationale = false))

        assertNotEquals(CheckStatus.PERMANENTLY_DENIED, statusOf(vm, CheckKind.LOCAL_NETWORK))
    }

    @Test
    fun aGrantThatIsRevokedLaterIsOpenAgain() {
        val vm = viewModel(id)
        vm.recordResult(SetupPermissions.LOCAL_NETWORK, granted = false)
        vm.refresh(SystemView(store, localNetwork = true, rationale = false))
        vm.recordResult(SetupPermissions.LOCAL_NETWORK, granted = true)

        vm.refresh(SystemView(store, localNetwork = false, rationale = false))

        assertEquals(CheckStatus.OPEN, statusOf(vm, CheckKind.LOCAL_NETWORK))
        assertFalse(store.wasDenied(SetupPermissions.LOCAL_NETWORK))
    }

    @Test
    fun aStoredAskedMarkerFromTheOldBuildCountsAsOpen() {
        store.markAsked(SetupPermissions.LOCAL_NETWORK)
        val vm = viewModel(id)

        vm.refresh(SystemView(store, localNetwork = false, rationale = false))

        assertEquals(CheckStatus.OPEN, statusOf(vm, CheckKind.LOCAL_NETWORK))
    }

    private fun statusOf(
        vm: SpaceSetupViewModel,
        kind: CheckKind,
    ): CheckStatus? = vm.state.value.items.firstOrNull { it.kind == kind }?.status

    private fun viewModel(
        spaceId: SpaceId?,
        startMode: Boolean = false,
    ): SpaceSetupViewModel {
        val handle =
            SavedStateHandle(
                listOfNotNull(spaceId?.let { "id" to it.value }, "startMode" to startMode).toMap(),
            )
        val starter =
            SpaceStarter(
                context = context,
                runs = SpaceRunRepository(database, SystemRunClock),
                storage = StorageProbe { FREE_BYTES },
            )
        return viewModels.add(SpaceSetupViewModel(savedStateHandle = handle, starter = starter, store = store))
    }

    private suspend fun seed(storageLimitBytes: Long = GIB) {
        database.spaces().upsert(
            SpaceEntity(
                id = id.value,
                name = "Test",
                colorIndex = 0,
                coverSha256 = null,
                lifetimePreset = "ONE_DAY",
                lifetimeUntil = null,
                retentionDays = 7,
                storageLimitBytes = storageLimitBytes,
                status = SpaceStatus.DRAFT.name,
                createdAt = NOW,
                updatedAt = NOW,
            ),
        )
    }

    /** Wartet, bis die Bedingung gilt. Die Zeitgrenze fängt einen ausbleibenden Schritt ab. */
    private suspend fun awaitTrue(condition: () -> Boolean) {
        withTimeout(TIMEOUT_MS) {
            while (!condition()) delay(POLL_MS)
        }
    }

    /** Die Prüfungen eines Geräts, wie sie die Einrichtung braucht. Felder einzeln einstellbar. */
    /** Das System aus Sicht der Einrichtung: Erteilung und Begründung einstellbar, Merker aus dem Speicher. */
    private class SystemView(
        private val store: SetupStore,
        localNetwork: Boolean,
        private val rationale: Boolean,
    ) : SetupEnvironment by FakeEnvironment(sdkInt = 37, targetSdk = 37, localNetworkGranted = localNetwork) {
        override fun wasDenied(permission: String): Boolean = store.wasDenied(permission)

        override fun canAskAgain(permission: String): Boolean = rationale
    }

    private class FakeEnvironment(
        override val sdkInt: Int,
        override val targetSdk: Int,
        override val localNetworkGranted: Boolean,
        override val notificationsGranted: Boolean = true,
        override val batteryIgnored: Boolean = true,
        override val backgroundRestricted: Boolean = false,
        override val standbyRestricted: Boolean = false,
        override val oemConfirmed: Boolean = false,
        override val hotspotSupported: Boolean = true,
        override val hotspotPermissionGranted: Boolean = true,
    ) : SetupEnvironment {
        override fun wasDenied(permission: String): Boolean = false

        override fun canAskAgain(permission: String): Boolean = true
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val GIB = 1024L * 1024L * 1024L
        const val FREE_BYTES = 100 * GIB
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
