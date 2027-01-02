@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.labushuya.emberlight.feature.space.run

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.feature.space.TestViewModels
import io.github.labushuya.emberlight.feature.space.media.HostMediaStore
import io.github.labushuya.emberlight.feature.space.media.HostMediaViewModel
import io.github.labushuya.emberlight.feature.space.upload.HostUploadPort
import io.github.labushuya.emberlight.feature.space.upload.HostUploadViewModel
import io.github.labushuya.emberlight.feature.space.upload.PickedFile
import io.github.labushuya.emberlight.feature.space.upload.PickedUploadOutcome
import io.github.labushuya.emberlight.feature.space.upload.UploadProgress
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.management.SpaceCoverStore
import io.github.labushuya.emberlight.share.space.management.SpaceRepository
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.retention.SpacePurge
import io.github.labushuya.emberlight.share.space.run.RunClock
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Was nach dem Beenden im laufenden Space passiert (Navigation, Rennfall). Die Ansicht läuft mit echtem ViewModel und echter
 * Datenbank. Der Dienst ist nicht gestartet: Das Ende schreibt der Test direkt, wie der Dienst es tut. Die Ziele der Navigation
 * werden als Aufrufe gezählt.
 *
 * Erwartung: Frist größer 0 führt ins Detail des beendeten Space. „Sofort“ führt in die Liste. Ein Space, der nach dem Beenden
 * gelöscht ist, lässt die Ansicht nicht hängen. „Noch nicht geladen“ löst nichts aus.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp", sdk = [34])
class SpaceRunningAfterEndTest {
    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val viewModels = TestViewModels()
    private val clock = FixedClock(NOW)
    private val id = SpaceId.generate()
    private lateinit var database: SpacesDatabase
    private lateinit var runs: SpaceRunRepository
    private lateinit var spacesDir: File

    /** Ziele, die die Ansicht aufgerufen hat. */
    private var openedDetail: String? = null
    private var openedList = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(context, spacesDir)
        runs = SpaceRunRepository(database, clock)
    }

    @After
    fun tearDown() {
        viewModels.finish()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun endingAnOpenedSpaceShowsItsDetailAfterwards() {
        seed(retentionDays = 7)
        show(routeId = id.value)
        waitForEndButton()

        endFromDialog()
        finishEndingAsTheService()

        composeRule.waitUntil(TIMEOUT_MS) { openedDetail != null }
        assertEquals(id.value, openedDetail)
        assertEquals(0, openedList)
    }

    @Test
    fun endingFromTheNotificationRouteShowsTheDetailAfterwards() {
        seed(retentionDays = 7)
        show(routeId = null)
        waitForEndButton()

        endFromDialog()
        finishEndingAsTheService()

        composeRule.waitUntil(TIMEOUT_MS) { openedDetail != null }
        assertEquals(id.value, openedDetail)
        assertEquals(0, openedList)
    }

    @Test
    fun immediateRetentionEndingLandsInTheListNotTheDetail() {
        seed(retentionDays = 0)
        show(routeId = id.value)
        waitForEndButton()

        endFromDialog()
        finishEndingAsTheService()

        composeRule.waitUntil(TIMEOUT_MS) { openedList > 0 }
        assertEquals(1, openedList)
        assertNull(openedDetail)
    }

    @Test
    fun aSpaceDeletedRightAfterEndingDoesNotLeaveTheViewStuck() {
        seed(retentionDays = 0)
        show(routeId = id.value)
        waitForEndButton()

        endFromDialog()
        runBlocking {
            runs.end(id, NOW)
            database.spaces().delete(id.value)
        }

        composeRule.waitUntil(TIMEOUT_MS) { openedList > 0 }
        assertEquals(1, openedList)
        assertNull(openedDetail)
    }

    @Test
    fun aSofortEndingWithTheRealPurgeLandsInTheListAndTheSpaceIsGone() {
        // Zusammenspiel mit der echten Löschung (ADR 0021, Nachtrag 02.01.2027 (4)): Nach dem Beenden und der Löschung
        // führt die Ansicht ohne weiteren Tipp in die Liste, und der Space ist aus dem Index verschwunden.
        seed(retentionDays = 0)
        show(routeId = id.value)
        waitForEndButton()

        endFromDialog()
        finishEndingAsTheService()
        runBlocking {
            SpacePurge(database, SpaceCoverStore(spacesDir), forgetVault = {}).purgeSofortAfterEnd(id)
        }

        composeRule.waitUntil(TIMEOUT_MS) { openedList > 0 }
        assertEquals(1, openedList)
        assertNull(openedDetail)
        assertNull(runBlocking { database.spaces().find(id.value) })
    }

    @Test
    fun openingTheViewBeforeTheRecordIsLoadedNavigatesNowhere() {
        seed(retentionDays = 7)
        show(routeId = id.value)
        waitForEndButton()

        composeRule.waitForIdle()
        assertNull(openedDetail)
        assertEquals(0, openedList)
    }

    private fun seed(retentionDays: Int) {
        runBlocking {
            database.spaces().upsert(
                SpaceEntity(
                    id = id.value,
                    name = "Test",
                    colorIndex = 0,
                    coverSha256 = null,
                    lifetimePreset = null,
                    lifetimeUntil = NOW + HOUR,
                    retentionDays = retentionDays,
                    storageLimitBytes = GIB,
                    status = SpaceStatus.ACTIVE.name,
                    createdAt = NOW - DAY,
                    updatedAt = NOW - DAY,
                    startedAt = NOW - MINUTE,
                    expiresAt = NOW + HOUR,
                ),
            )
        }
    }

    /** Setzt die Ansicht. Ohne [routeId] kommt sie wie aus der Benachrichtigung: ohne Kennung. */
    private fun show(routeId: String?) {
        val vm =
            viewModels.add(
                SpaceRunningViewModel(
                    savedStateHandle = SavedStateHandle(routeId?.let { mapOf("id" to it) } ?: emptyMap()),
                    spaces =
                        SpaceRepository(
                            database,
                            SpaceCoverStore(spacesDir),
                            spacesDir,
                            StorageProbe { FREE_BYTES },
                        ),
                    runs = runs,
                    controller = SpaceRunController(context),
                    starter = SpaceStarter(context, runs, StorageProbe { FREE_BYTES }),
                    clock = clock,
                    hostActions = hostActions(),
                ),
            )
        val upload = viewModels.add(HostUploadViewModel(NoUploads))
        val media =
            viewModels.add(
                HostMediaViewModel(
                    runs,
                    hostActions(),
                    HostMediaStore(SpaceVaults.create(database, spacesDir), FakeInviteSecretCipher()),
                ),
            )
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningScreen(
                    id = routeId,
                    confirmEnd = false,
                    onBack = {},
                    onSetup = {},
                    onOpenDetail = { openedDetail = it },
                    onOpenList = { openedList++ },
                    viewModel = vm,
                    uploadViewModel = upload,
                    mediaViewModel = media,
                )
            }
        }
    }

    private fun hostActions() =
        SpaceHostActions(SpaceVaults.create(database, spacesDir), FakeInviteSecretCipher(), TestHostKeys)

    private fun waitForEndButton() {
        composeRule.waitUntil(TIMEOUT_MS) { endButtonShown() }
    }

    private fun endButtonShown(): Boolean =
        runCatching {
            composeRule.onNodeWithText(context.getString(R.string.space_running_end)).assertExists()
        }.isSuccess

    /** „Beenden“ und die Bestätigung. Ein Tipp allein beendet nichts. */
    private fun endFromDialog() {
        composeRule.onNodeWithText(context.getString(R.string.space_running_end)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.space_running_end_confirm)).performClick()
    }

    /** Was der Dienst beim Beenden tut: den Space als beendet schreiben. */
    private fun finishEndingAsTheService() {
        runBlocking { runs.end(id, NOW) }
    }

    /** Fester Takt, damit die Tests reproduzierbar bleiben. */
    private class FixedClock(
        private val wall: Long,
    ) : RunClock {
        override fun wallMillis(): Long = wall

        override fun elapsedMillis(): Long = wall

        override fun uptimeMillis(): Long = wall
    }

    /** Kein Upload in diesen Tests. */
    private object NoUploads : HostUploadPort {
        override suspend fun canUpload(spaceId: SpaceId): Boolean = false

        override suspend fun describe(uri: String): PickedFile = error("Kein Upload in diesem Test")

        override suspend fun upload(
            spaceId: SpaceId,
            uri: String,
            keepLocation: Boolean,
            onProgress: (UploadProgress) -> Unit,
        ): PickedUploadOutcome = error("Kein Upload in diesem Test")
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
        const val GIB = 1024L * 1024L * 1024L
        const val FREE_BYTES = 100 * GIB
        const val TIMEOUT_MS = 5_000L
    }
}
