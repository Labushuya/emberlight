package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningContent
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningUiState
import io.github.labushuya.emberlight.feature.space.run.StartOutcome
import io.github.labushuya.emberlight.share.network.HotspotAddress
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotEncryption
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.Lifetime
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceSettings
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * Banner „Space wurde unterbrochen“ in der Gastgeber-Ansicht (ADR 0017): Anzeige nur bei Unterbrechung, „Fortsetzen“ ruft
 * den Befehl auf, und ein gescheiterter Versuch nennt den Grund.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-w412dp-h915dp")
class SpaceRunningBannerTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun anInterruptedSpaceShowsTheBannerAndResumeCallsBack() {
        var resumed = 0
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state = state(runState = RunState.Idle),
                    onEnd = {},
                    onAcknowledgePause = {},
                    onSetup = {},
                    onResume = { resumed++ },
                    onRemoveRequest = {},
                    onRotateRequest = {},
                    onAcknowledgeInvite = {},
                    onCancelStart = {},
                    onUploadCancel = {},
                    onMediaFilter = {},
                    onMediaOpen = {},
                    onExtend = {},
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.space_interrupted_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.space_interrupted_resume)).performClick()

        assertEquals(1, resumed)
    }

    @Test
    fun aRunningServerShowsNoBanner() {
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state = state(runState = running()),
                    onEnd = {},
                    onAcknowledgePause = {},
                    onSetup = {},
                    onResume = {},
                    onRemoveRequest = {},
                    onRotateRequest = {},
                    onAcknowledgeInvite = {},
                    onCancelStart = {},
                    onUploadCancel = {},
                    onMediaFilter = {},
                    onMediaOpen = {},
                    onExtend = {},
                )
            }
        }

        assertAbsent(context.getString(R.string.space_interrupted_title))
        assertAbsent(context.getString(R.string.space_interrupted_resume))
    }

    @Test
    fun aPausedServerIsNotShownAsInterrupted() {
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state =
                        state(
                            runState = RunState.Paused(SPACE_ID, "Test", NOW + HOUR),
                        ),
                    onEnd = {},
                    onAcknowledgePause = {},
                    onSetup = {},
                    onResume = {},
                    onRemoveRequest = {},
                    onRotateRequest = {},
                    onAcknowledgeInvite = {},
                    onCancelStart = {},
                    onUploadCancel = {},
                    onMediaFilter = {},
                    onMediaOpen = {},
                    onExtend = {},
                )
            }
        }

        assertAbsent(context.getString(R.string.space_interrupted_title))
    }

    @Test
    fun aRefusedResumeNamesTheReasonNextToTheButton() {
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state = state(runState = RunState.Idle, resumeFailure = StartOutcome.ServiceRefused),
                    onEnd = {},
                    onAcknowledgePause = {},
                    onSetup = {},
                    onResume = {},
                    onRemoveRequest = {},
                    onRotateRequest = {},
                    onAcknowledgeInvite = {},
                    onCancelStart = {},
                    onUploadCancel = {},
                    onMediaFilter = {},
                    onMediaOpen = {},
                    onExtend = {},
                )
            }
        }

        composeRule
            .onNodeWithText(context.getString(R.string.space_setup_error_service))
            .assertIsDisplayed()
    }

    @Test
    fun aQueuedStartShowsTheHintInsteadOfTheInterruptedBanner() {
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state = state(runState = RunState.Idle, startQueued = true),
                    onEnd = {},
                    onAcknowledgePause = {},
                    onSetup = {},
                    onResume = {},
                    onRemoveRequest = {},
                    onRotateRequest = {},
                    onAcknowledgeInvite = {},
                    onCancelStart = {},
                    onUploadCancel = {},
                    onMediaFilter = {},
                    onMediaOpen = {},
                    onExtend = {},
                )
            }
        }

        val queuedText =
            context.resources.getQuantityString(
                R.plurals.space_running_start_queued,
                SpaceServerService.closeGraceSeconds,
                SpaceServerService.closeGraceSeconds,
            )
        composeRule.onNodeWithText(queuedText).assertIsDisplayed()
        assertAbsent(context.getString(R.string.space_interrupted_title))
        assertAbsent(context.getString(R.string.space_interrupted_resume))
        // Beenden gibt es im Wartezustand nicht. Stattdessen lässt sich der wartende Start abbrechen (ADR 0017, 22.10.2026).
        assertAbsent(context.getString(R.string.space_running_end))
        composeRule
            .onNodeWithText(context.getString(R.string.space_running_cancel_queued))
            .assertIsDisplayed()
            .assertIsEnabled()
    }

    @Test
    fun theWaitingStartCanBeCancelledFromTheButton() {
        var cancelled = 0
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state = state(runState = RunState.Idle, startQueued = true),
                    onEnd = {},
                    onAcknowledgePause = {},
                    onSetup = {},
                    onResume = {},
                    onRemoveRequest = {},
                    onRotateRequest = {},
                    onAcknowledgeInvite = {},
                    onUploadCancel = {},
                    onMediaFilter = {},
                    onMediaOpen = {},
                    onExtend = {},
                    onCancelStart = { cancelled++ },
                )
            }
        }

        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        composeRule.onNodeWithText(context.getString(R.string.space_running_cancel_queued)).performClick()

        assertEquals(1, cancelled)
    }

    @Test
    fun theQueuedHintDisappearsWhenTheServerRuns() {
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state =
                        state(
                            runState = running(),
                            startQueued = true,
                        ),
                    onEnd = {},
                    onAcknowledgePause = {},
                    onSetup = {},
                    onResume = {},
                    onRemoveRequest = {},
                    onRotateRequest = {},
                    onAcknowledgeInvite = {},
                    onCancelStart = {},
                    onUploadCancel = {},
                    onMediaFilter = {},
                    onMediaOpen = {},
                    onExtend = {},
                )
            }
        }

        assertAbsent(
            context.resources.getQuantityString(
                R.plurals.space_running_start_queued,
                SpaceServerService.closeGraceSeconds,
                SpaceServerService.closeGraceSeconds,
            ),
        )
    }

    private fun running() = RunState.Running(SPACE_ID, "Test", 8787, ADDRESS, NOW, NOW + HOUR, hotspot = HOTSPOT)

    /** Der Knoten fehlt im Baum. Ein Knoten mit diesem Text darf nicht da sein. */
    private fun assertAbsent(text: String) {
        assertTrue(composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty())
    }

    private fun state(
        runState: RunState,
        resumeFailure: StartOutcome? = null,
        startQueued: Boolean = false,
    ): SpaceRunningUiState =
        SpaceRunningUiState(
            record =
                SpaceRecord(
                    id = SPACE_ID,
                    settings =
                        SpaceSettings(
                            name = "Test",
                            colorIndex = 0,
                            lifetime = Lifetime.Until(NOW + HOUR),
                            retentionDays = 7,
                            storageLimitBytes = GIB,
                        ),
                    coverSha256 = null,
                    status = SpaceStatus.ACTIVE,
                    createdAt = NOW - DAY,
                    updatedAt = NOW - DAY,
                    startedAt = NOW - HOUR,
                    expiresAt = NOW + HOUR,
                ),
            loaded = true,
            runState = runState,
            nowMillis = NOW,
            resumeFailure = resumeFailure,
            startQueued = startQueued,
        )

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val HOUR = 60 * 60_000L
        const val DAY = 24 * HOUR
        const val GIB = 1024L * 1024L * 1024L
        val SPACE_ID = SpaceId.generate()
        val ADDRESS = HotspotAddress("ap0", "192.168.43.1", 24)
        val HOTSPOT = HotspotCredentials("Testnetz", "geheim123", HotspotEncryption.WPA2)
    }
}
