package io.github.labushuya.emberlight.feature.space.join

import android.Manifest
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.guest.GuestHarness
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceScreen
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceViewModel
import io.github.labushuya.emberlight.feature.space.guest.TEST_TARGET
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.guest.GuestAccessStore
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.SystemRunClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Berechtigungsfragen des Gasts: Sie kommen nicht von selbst wieder, auch nicht nach Abbrechen oder Zurück. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp", sdk = [34])
class JoinPermissionTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val harness = GuestHarness()
    private var database: SpacesDatabase? = null

    /** Merkt jede Frage. Beantwortet wird sie erst im Test, mit [deny] wie beim Schließen mit Zurück. */
    private val asked = mutableListOf<Pair<Int, String>>()
    private val registry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                asked += requestCode to input.toString()
            }
        }

    /** Eigener Lebenszyklus: Die Frage pausiert die Ansicht, die Antwort holt sie zurück. */
    private val screen =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }

    @After
    fun tearDown() {
        harness.close()
        database?.close()
    }

    private fun deny() {
        composeRule.runOnUiThread {
            screen.lifecycle.currentState = Lifecycle.State.STARTED
            registry.dispatchResult(asked.last().first, false)
            screen.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        composeRule.waitForIdle()
    }

    private fun times(permission: String) = asked.count { it.second == permission }

    private fun setContent(content: @Composable () -> Unit) {
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        composeRule.runOnUiThread { screen.lifecycle.currentState = Lifecycle.State.RESUMED }
        composeRule.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides owner,
                LocalLifecycleOwner provides screen,
            ) { EmberlightTheme(content = content) }
        }
    }

    @Test
    fun theCameraIsAskedOncePerOpeningOfTheScannerAndThenOfferedAsAButton() {
        val context = harness.context
        val opened = SpacesDatabase.open(context, folder.newFolder("spaces")).also { database = it }
        val inbox = GuestInbox()
        val viewModel =
            JoinViewModel(
                harness.session,
                inbox,
                GuestAccessStore.of(context),
                SpaceRunRepository(opened, SystemRunClock),
                harness.runtime,
            )
        setContent { JoinScreen(onBack = {}, viewModel = viewModel) }
        waitForText("Allow camera")
        assertEquals(1, times(Manifest.permission.CAMERA))
        deny()

        // Vorschau und Abbrechen: zurück im Scanner.
        composeRule.runOnUiThread { inbox.put(ScanResult.Invitation(TEST_TARGET, 0)) }
        waitForText("Cancel")
        composeRule.onNodeWithText("Cancel").performScrollTo().performClick()
        waitForText("Allow camera")

        assertEquals(1, times(Manifest.permission.CAMERA))
        composeRule.onNodeWithText("Open settings").assertExists()
        composeRule.onNodeWithText("Allow camera").performScrollTo().performClick()
        assertEquals(2, times(Manifest.permission.CAMERA))
    }

    @Test
    fun theGuestIsAskedForNotificationsOnlyOnceEver() {
        val viewModel = GuestSpaceViewModel(harness.runtime)
        var shown by mutableStateOf(true)
        setContent {
            if (shown) {
                GuestSpaceScreen(onBack = {}, onLeave = {}, viewModel = viewModel)
            } else {
                Text("Galerie")
            }
        }
        composeRule.waitForIdle()
        assertEquals(1, times(Manifest.permission.POST_NOTIFICATIONS))
        deny()

        composeRule.runOnUiThread { shown = false }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { shown = true }
        composeRule.waitForIdle()

        assertEquals(1, times(Manifest.permission.POST_NOTIFICATIONS))
    }

    /** Die Seite wartet auf die Datenbank (eigener Thread). */
    private fun waitForText(text: String) {
        var rounds = 0
        while (rounds++ < 200) {
            harness.idle()
            composeRule.waitForIdle()
            if (runCatching { composeRule.onNodeWithText(text).assertExists() }.isSuccess) return
            Thread.sleep(20)
        }
        composeRule.onNodeWithText(text).assertExists()
    }
}
