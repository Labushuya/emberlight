package io.github.labushuya.emberlight.feature.space.join

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verlässt man die Gast-Ansicht, etwa in die Galerie, wird nichts übertragen: Es bleibt nur die seltene Nachfrage, ob
 * der Space noch läuft (ADR 0033).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp")
class JoinScreenVisibilityTest {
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

    private fun pass(seconds: Long) {
        harness.idle(seconds)
        composeRule.waitForIdle()
    }

    @Test
    fun onlyTheVisibleGuestScreenLoadsFromTheHost() {
        val context = harness.context
        val opened = SpacesDatabase.open(context, folder.newFolder("spaces")).also { database = it }
        val runtime = harness.runtime
        val viewModel =
            JoinViewModel(
                harness.session,
                GuestInbox(),
                GuestAccessStore.of(context),
                SpaceRunRepository(opened, SystemRunClock),
                runtime,
            )
        val space = GuestSpaceViewModel(runtime)
        var onGuestScreen by mutableStateOf(true)
        composeRule.setContent {
            EmberlightTheme {
                if (onGuestScreen) {
                    JoinScreen(onBack = {}, viewModel = viewModel, spaceViewModel = { space })
                } else {
                    Text("Galerie")
                }
            }
        }
        composeRule.runOnUiThread { harness.session.join(TEST_TARGET, "Anna") }
        pass(12)
        // Die Seite wartet auf die Datenbank (eigener Thread), erst dann erscheint die Ansicht des Space und lädt.
        var rounds = 0
        while (harness.links.content.lists == 0 && rounds++ < 100) {
            Thread.sleep(20)
            pass(1)
        }
        repeat(6) { pass(2) }
        assertEquals(GuestState.Joined("Grillabend"), harness.session.state.value)
        val content = harness.links.content
        assertTrue("sichtbar wird geladen", content.lists >= 1)
        assertTrue("sichtbar wird nachgefragt: ${harness.links.heartbeats}", harness.links.heartbeats >= 3)

        composeRule.runOnUiThread { onGuestScreen = false }
        pass(6)
        val lists = content.lists
        val previews = content.previews
        val heartbeats = harness.links.heartbeats
        pass(600)

        assertEquals(lists, content.lists)
        assertEquals(previews, content.previews)
        assertEquals(0, content.transfers)
        assertTrue("höchstens alle 10 s", harness.links.heartbeats - heartbeats <= 61)
    }
}
