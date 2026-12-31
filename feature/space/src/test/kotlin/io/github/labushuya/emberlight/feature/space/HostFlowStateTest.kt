package io.github.labushuya.emberlight.feature.space

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningContent
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningUiState
import io.github.labushuya.emberlight.feature.space.setup.CheckKind
import io.github.labushuya.emberlight.share.network.HotspotAddress
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotEncryption
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.server.RunState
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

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

        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        composeRule.onNodeWithText("Cancel start").performScrollTo().performClick()

        assertEquals(1, cancelled)
        assertAbsent("End space")
    }

    @Test
    fun aLostHotspotOffersOnlyARestart() {
        var restarted = 0
        composeRule.setContent {
            EmberlightTheme {
                Running(
                    SpaceRunningUiState(
                        record = record,
                        loaded = true,
                        runState = RunState.Paused(record.id, "Test", null),
                    ),
                    onRestartHotspot = { restarted++ },
                )
            }
        }

        assertAbsent("Open setup")
        composeRule.onNodeWithText("Restart hotspot").performScrollTo().performClick()

        assertEquals(1, restarted)
    }

    @Test
    fun aRestartThatLacksThePermissionLeadsToTheSetup() {
        var setups = 0
        composeRule.setContent {
            EmberlightTheme {
                Running(
                    SpaceRunningUiState(
                        record = record,
                        loaded = true,
                        runState = RunState.Paused(record.id, "Test", null, HotspotFailure.PERMISSION_DENIED),
                    ),
                    onSetup = { setups++ },
                )
            }
        }

        composeRule.onNodeWithText("Open setup").performScrollTo().performClick()

        assertEquals(1, setups)
    }

    @Test
    fun anInterruptedSpaceWithoutThePermissionLeadsToTheSetup() {
        var setups = 0
        composeRule.setContent {
            EmberlightTheme {
                Running(
                    SpaceRunningUiState(
                        record = record,
                        loaded = true,
                        hotspotFailure = HotspotFailure.PERMISSION_DENIED,
                    ),
                    onSetup = { setups++ },
                )
            }
        }

        composeRule.onNodeWithText("Open setup").performScrollTo().performClick()

        assertEquals(1, setups)
    }

    @Test
    fun theMessageNamesOnlyWhatIsMissing() {
        var missing by mutableStateOf(setOf(CheckKind.HOTSPOT_PERMISSION))
        composeRule.setContent {
            EmberlightTheme {
                Running(
                    SpaceRunningUiState(
                        record = record,
                        loaded = true,
                        hotspotFailure = HotspotFailure.PERMISSION_DENIED,
                    ),
                    missing = missing,
                )
            }
        }

        composeRule.onNodeWithText("You haven’t allowed the hotspot permission yet. Allow it in setup.").assertExists()
        missing = setOf(CheckKind.LOCATION_SERVICE)
        composeRule.onNodeWithText("Your location is turned off. Turn it on in setup.").assertExists()
        assertAbsent("permission")
        missing = setOf(CheckKind.HOTSPOT_PERMISSION, CheckKind.LOCATION_SERVICE)
        composeRule.onNodeWithText("and your location is off", substring = true).assertExists()
    }

    @Test
    fun listAndDetailFollowTheRunningServer() {
        fun live(state: RunState) = LiveRun(state).stateOf(record)
        val running =
            RunState.Running(
                record.id,
                "Test",
                8787,
                HotspotAddress("ap0", "192.168.43.1", 24),
                0L,
                null,
                hotspot = HotspotCredentials("Testnetz", "geheim123", HotspotEncryption.WPA2),
            )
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
        onRestartHotspot: () -> Unit = {},
        onSetup: () -> Unit = {},
        missing: Set<CheckKind> = emptySet(),
    ) {
        SpaceRunningContent(
            state = state,
            onEnd = {},
            onAcknowledgePause = {},
            onSetup = onSetup,
            onResume = {},
            onRemoveRequest = {},
            onRotateRequest = {},
            onAcknowledgeInvite = {},
            onCancelStart = onCancelStart,
            onUploadCancel = {},
            onMediaFilter = {},
            onMediaOpen = {},
            onExtend = {},
            onRestartHotspot = onRestartHotspot,
            missingForHotspot = missing,
        )
    }

    private fun assertAbsent(text: String) {
        assertEquals(0, composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size)
    }
}
