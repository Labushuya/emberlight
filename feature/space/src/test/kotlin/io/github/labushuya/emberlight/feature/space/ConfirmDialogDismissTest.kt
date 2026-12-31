@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.labushuya.emberlight.feature.space

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentDialog
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.guest.RemoveConfirmDialog
import io.github.labushuya.emberlight.feature.space.run.ExtendDialog
import io.github.labushuya.emberlight.feature.space.run.LocationQuestionDialog
import io.github.labushuya.emberlight.feature.space.run.RotateInviteDialog
import io.github.labushuya.emberlight.feature.space.run.SpaceStarter
import io.github.labushuya.emberlight.feature.space.setup.SetupStore
import io.github.labushuya.emberlight.feature.space.setup.SpaceSetupScreen
import io.github.labushuya.emberlight.feature.space.setup.SpaceSetupViewModel
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.SystemRunClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Rückfragen schließen nicht durch einen Tipp daneben, sonst räumt der zweite Tipp eines Doppeltipps sie wieder ab.
 * Die Tipps gehen an das echte Dialogfenster.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp", sdk = [34])
class ConfirmDialogDismissTest {
    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val viewModels = TestViewModels()
    private lateinit var database: SpacesDatabase

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        database = SpacesDatabase.open(context, folder.newFolder("spaces"))
    }

    @After
    fun tearDown() {
        viewModels.finish()
        database.close()
        Dispatchers.resetMain()
    }

    /** Gegenprobe: Ein Dialog ohne die Einstellung schließt durch denselben Tipp. Sonst prüften die Tests nichts. */
    @Test
    fun theTapReachesADialogWithDefaultProperties() {
        var dismissed = 0
        composeRule.setContent { AlertDialog(onDismissRequest = { dismissed++ }, confirmButton = {}) }
        composeRule.waitForIdle()

        tapBesideDialog()

        assertEquals(1, dismissed)
    }

    @Test
    fun aTapBesideTheStartAnywayQuestionKeepsItOpen() {
        openStartAnywayQuestion()

        tapBesideDialog()

        composeRule.onNodeWithText(text(R.string.space_setup_start_anyway_title)).assertExists()
    }

    @Test
    fun backStillClosesTheStartAnywayQuestion() {
        openStartAnywayQuestion()

        composeRule.runOnUiThread { latestDialog().onBackPressedDispatcher.onBackPressed() }

        composeRule.onNodeWithText(text(R.string.space_setup_start_anyway_title)).assertDoesNotExist()
    }

    @Test
    fun cancelStillClosesTheStartAnywayQuestion() {
        openStartAnywayQuestion()

        composeRule.onNodeWithText(text(R.string.space_cancel)).performClick()

        composeRule.onNodeWithText(text(R.string.space_setup_start_anyway_title)).assertDoesNotExist()
    }

    @Test
    fun aTapBesideTheWithdrawQuestionKeepsItOpen() =
        assertStaysOpen { onDismiss -> RemoveConfirmDialog(count = 1, onConfirm = {}, onDismiss = onDismiss) }

    @Test
    fun aTapBesideTheRenewInviteQuestionKeepsItOpen() =
        assertStaysOpen { onDismiss -> RotateInviteDialog(onConfirm = {}, onDismiss = onDismiss) }

    @Test
    fun aTapBesideTheExtendDialogKeepsItOpen() =
        assertStaysOpen { onDismiss ->
            ExtendDialog(currentEndsAtMillis = 0L, problem = null, onChoose = {}, onDismiss = onDismiss)
        }

    @Test
    fun aTapBesideThePurgeQuestionKeepsItOpen() =
        assertStaysOpen { onDismiss -> RetentionPurgeDialog(name = "Test", onConfirm = {}, onDismiss = onDismiss) }

    @Test
    fun aTapBesideTheRetentionChangeKeepsItOpen() =
        assertStaysOpen { onDismiss -> RetentionChangeDialog(currentDays = 7, onConfirm = {}, onDismiss = onDismiss) }

    @Test
    fun aTapBesideTheLocationQuestionSkipsNothing() =
        assertStaysOpen { onDismiss -> LocationQuestionDialog(fileName = "a.jpg", onKeep = {}, onSkip = onDismiss) }

    @Test
    fun backStillSkipsTheFileOfTheLocationQuestion() {
        var skipped = 0
        composeRule.setContent {
            EmberlightTheme { LocationQuestionDialog(fileName = "a.jpg", onKeep = {}, onSkip = { skipped++ }) }
        }
        composeRule.waitForIdle()

        composeRule.runOnUiThread { latestDialog().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        assertEquals(1, skipped)
    }

    private fun assertStaysOpen(dialog: @Composable (onDismiss: () -> Unit) -> Unit) {
        var dismissed = 0
        composeRule.setContent { EmberlightTheme { dialog { dismissed++ } } }
        composeRule.waitForIdle()

        tapBesideDialog()

        assertEquals(0, dismissed)
    }

    /** Der echte Bildschirm: Pflicht-Punkte erfüllt, Empfehlungen offen, dann „Space starten“. */
    private fun openStartAnywayQuestion() {
        val app = context as Application
        shadowOf(app).grantPermissions(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_WIFI, true)
        val viewModel =
            viewModels.add(
                SpaceSetupViewModel(
                    savedStateHandle =
                        SavedStateHandle(mapOf("id" to SpaceId.generate().value, "startMode" to true)),
                    starter =
                        SpaceStarter(
                            context = context,
                            runs = SpaceRunRepository(database, SystemRunClock),
                            storage = StorageProbe { 0L },
                        ),
                    store = SetupStore(context),
                ),
            )
        composeRule.setContent {
            EmberlightTheme {
                SpaceSetupScreen(onBack = {}, onRunning = {}, onEdit = {}, viewModel = viewModel)
            }
        }
        composeRule.onNodeWithText(text(R.string.space_setup_start)).performScrollTo().performClick()
        composeRule.onNodeWithText(text(R.string.space_setup_start_anyway_title)).assertExists()
    }

    /** Tipp links oberhalb des Dialogfensters. So kommt ein Tipp neben ein modales Fenster an. */
    private fun tapBesideDialog() {
        composeRule.runOnUiThread {
            val dialog = latestDialog()
            val down = SystemClock.uptimeMillis()
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                val event = MotionEvent.obtain(down, down, action, OUTSIDE, OUTSIDE, 0)
                dialog.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        composeRule.waitForIdle()
    }

    private fun latestDialog(): ComponentDialog = ShadowDialog.getLatestDialog() as ComponentDialog

    private fun text(id: Int): String = context.getString(id)

    private companion object {
        const val OUTSIDE = -10f
    }
}
