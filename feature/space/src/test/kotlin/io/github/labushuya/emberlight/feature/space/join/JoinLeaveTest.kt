package io.github.labushuya.emberlight.feature.space.join

import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.guest.GuestHarness
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceViewModel
import io.github.labushuya.emberlight.feature.space.guest.TEST_TARGET
import io.github.labushuya.emberlight.share.client.GuestState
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

/** Nach „Verlassen“ geht es zur Übersicht, nicht in den Scanner mit seiner Kamera-Frage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp")
class JoinLeaveTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val harness = GuestHarness()
    private var database: SpacesDatabase? = null

    @After
    fun tearDown() {
        harness.close()
        database?.close()
    }

    private fun pass(seconds: Long = 1) {
        harness.idle(seconds)
        composeRule.waitForIdle()
    }

    private fun waitFor(done: () -> Boolean) {
        var rounds = 0
        while (!done() && rounds++ < 100) {
            Thread.sleep(20)
            pass()
        }
    }

    private fun finishedAfter(leave: (JoinViewModel) -> Unit): Int {
        val context = harness.context
        val opened = SpacesDatabase.open(context, folder.newFolder("spaces")).also { database = it }
        val viewModel =
            JoinViewModel(
                harness.session,
                GuestInbox(),
                GuestAccessStore.of(context),
                SpaceRunRepository(opened, SystemRunClock),
                harness.runtime,
            )
        var finished = 0
        val space = GuestSpaceViewModel(harness.runtime)
        composeRule.setContent {
            EmberlightTheme {
                // Ohne Beitritt zeigte die Seite den Scanner; die Vorschau braucht keine Kamera.
                JoinScreen(
                    onBack = {},
                    onFinish = { finished++ },
                    viewModel = viewModel,
                    spaceViewModel = { space },
                )
            }
        }
        composeRule.runOnUiThread { harness.session.join(TEST_TARGET, "Anna") }
        pass(12)
        // Die Seite wartet auf die Datenbank (eigener Thread), erst dann steht sie.
        waitFor { viewModel.page.value is JoinPage.Session }
        assertEquals(GuestState.Joined("Grillabend"), harness.session.state.value)
        composeRule.runOnUiThread { leave(viewModel) }
        waitFor { finished > 0 }
        pass(2)
        return finished
    }

    @Test
    fun leavingFromTheNotificationClosesTheScreen() {
        assertEquals(1, finishedAfter { harness.session.leave() })
    }

    @Test
    fun leavingFromTheScreenClosesIt() {
        assertEquals(1, finishedAfter { it.leave() })
    }
}
