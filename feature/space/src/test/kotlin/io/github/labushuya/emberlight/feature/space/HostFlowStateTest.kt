package io.github.labushuya.emberlight.feature.space

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningContent
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningUiState
import io.github.labushuya.emberlight.share.server.PauseCause
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.server.WifiAddress
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.run.PauseEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Zustände des Host-Ablaufs nach Prozess-Ende und beim Hotspot-Start (ADR 0024, Nachtrag). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-w412dp-h915dp")
class HostFlowStateTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val record =
        SpaceFixtures.draft(SpaceFixtures.ID_HOCHZEIT, "Hochzeit", status = SpaceStatus.ACTIVE)

    @Test
    fun theDetailOfAnActiveSpaceWithoutServerSaysInterrupted() {
        composeRule.setContent {
            EmberlightTheme {
                SpaceDetailContent(record = record, coverFile = null, onEdit = {}, onDelete = {})
            }
        }

        composeRule.onNodeWithText("Interrupted").assertExists()
        assertAbsent("Running")
        assertAbsent("Open running space")
    }

    @Test
    fun theListOfAnActiveSpaceWithoutServerSaysInterrupted() {
        composeRule.setContent {
            EmberlightTheme {
                SpacesListContent(
                    spaces = listOf(record),
                    selectedId = null,
                    coverFile = { null },
                    onSelect = {},
                    onCreate = {},
                )
            }
        }

        composeRule.onNodeWithText("Interrupted", useUnmergedTree = true).assertExists()
        assertAbsent("Running")
    }

    @Test
    fun aRecordedInterruptionDoesNotClaimThatAndroidPausedTheApp() {
        composeRule.setContent {
            EmberlightTheme {
                Running(SpaceRunningUiState(record = record, loaded = true, pause = PauseEvent(0L, 120_000L, 0L)))
            }
        }

        composeRule.onNodeWithText("was not active for about 2 min", substring = true).assertExists()
        assertAbsent("Android paused")
    }

    @Test
    fun theHotspotStartCanBeCancelled() {
        var cancelled = 0
        composeRule.setContent {
            EmberlightTheme {
                Running(
                    SpaceRunningUiState(record = record, loaded = true, runState = RunState.Starting(record.id)),
                    onCancelStart = { cancelled++ },
                )
            }
        }

        composeRule.onNodeWithText("Cancel start").performScrollTo().performClick()

        assertEquals(1, cancelled)
        assertAbsent("End space")
    }

    @Test
    fun aLostHotspotOffersTheExistingWifiAndExplainsAMissingOne() {
        var switched = 0
        composeRule.setContent {
            EmberlightTheme {
                Running(
                    SpaceRunningUiState(
                        record = record,
                        loaded = true,
                        runState =
                            RunState.Paused(record.id, "Test", PauseCause.HOTSPOT_LOST, null, null, wifiMissing = true),
                    ),
                    onSwitchToWifi = { switched++ },
                )
            }
        }

        composeRule.onNodeWithText("Restart hotspot").assertExists()
        composeRule.onNodeWithText("No Wi-Fi connected", substring = true).assertExists()
        composeRule.onNodeWithText("Continue on existing Wi-Fi").performScrollTo().performClick()

        assertEquals(1, switched)
    }

    @Test
    fun afterTheSwitchTheGuestsAreAskedToScanAgain() {
        composeRule.setContent {
            EmberlightTheme {
                Running(
                    SpaceRunningUiState(
                        record = record,
                        loaded = true,
                        runState =
                            RunState.Running(
                                record.id,
                                "Test",
                                8787,
                                WifiAddress("192.168.1.20", 24),
                                0L,
                                null,
                                switchedToWifi = true,
                            ),
                    ),
                )
            }
        }

        composeRule.onNodeWithText("scan the new invitation QR code", substring = true).assertExists()
    }

    @Test
    fun listAndDetailFollowTheRunningServer() {
        fun live(state: RunState) = LiveRun(state).stateOf(record)
        val running = RunState.Running(record.id, "Test", 8787, WifiAddress("192.168.1.20", 24), 0L, null)
        val other = RunState.Starting(SpaceId.parse(SpaceFixtures.ID_GEBURTSTAG)!!)

        assertEquals(running, live(running))
        assertNull(live(other))
        assertTrue(LiveRun().isInterrupted(record))
        assertFalse(LiveRun(running).isInterrupted(record))
        assertFalse(LiveRun(startQueued = true).isInterrupted(record))
        composeRule.setContent {
            EmberlightTheme {
                SpaceDetailContent(
                    record = record,
                    coverFile = null,
                    onEdit = {},
                    onDelete = {},
                    live = LiveRun(running),
                )
            }
        }
        composeRule.onNodeWithText("Running").assertExists()
        composeRule.onNodeWithText("Open running space").assertExists()
    }

    @Composable
    private fun Running(
        state: SpaceRunningUiState,
        onCancelStart: () -> Unit = {},
        onSwitchToWifi: () -> Unit = {},
    ) {
        SpaceRunningContent(
            state = state,
            onEnd = {},
            onConfirmNetwork = {},
            onAcknowledgePause = {},
            onSetup = {},
            onResume = {},
            onRemoveRequest = {},
            onRotateRequest = {},
            onAcknowledgeInvite = {},
            onCancelStart = onCancelStart,
            onUploadCancel = {},
            onMediaFilter = {},
            onMediaOpen = {},
            onExtend = {},
            onSwitchToWifi = onSwitchToWifi,
        )
    }

    private fun assertAbsent(text: String) {
        assertEquals(0, composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size)
    }
}
