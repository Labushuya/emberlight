package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningContent
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningUiState
import io.github.labushuya.emberlight.feature.space.run.StartOutcome
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.Lifetime
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceSettings
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.run.StartProblem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** Entwurf in der Gastgeber-Ansicht, etwa nach „Start abbrechen“: Von dort lässt sich der Space wieder starten. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-w412dp-h915dp")
class SpaceRunningDraftTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun aDraftWithoutAFailureOffersToStartAgain() {
        var started = 0
        show(draft()) { started++ }

        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        composeRule
            .onNodeWithText(context.getString(R.string.space_detail_start))
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, started)
    }

    @Test
    fun aStartInProgressDisablesTheButton() {
        show(draft().copy(startPending = true))

        composeRule.onNodeWithText(context.getString(R.string.space_detail_start)).assertIsNotEnabled()
    }

    @Test
    fun aDraftWhoseStartIsStillShownAsStartingHasNoButton() {
        val space = draft()
        show(space.copy(runState = RunState.Starting(checkNotNull(space.record).id)))

        composeRule.onNodeWithText(context.getString(R.string.space_detail_start)).assertDoesNotExist()
    }

    @Test
    fun aRefusedStartOfADraftNamesTheReason() {
        show(draft().copy(resumeFailure = StartOutcome.Refused(StartProblem.END_IN_PAST)))

        composeRule.onNodeWithText(context.getString(R.string.space_setup_error_end_past)).assertIsDisplayed()
    }

    @Test
    fun aGuestIsToldToLeaveTheOtherSpaceFirst() {
        show(draft().copy(resumeFailure = StartOutcome.GuestActive))

        composeRule.onNodeWithText(context.getString(R.string.space_setup_error_guest)).assertIsDisplayed()
    }

    @Test
    fun aStartThatTheServiceHasNotTakenOverIsNeitherInterruptedNorEndable() {
        val space = draft()
        val record = checkNotNull(space.record).copy(status = SpaceStatus.ACTIVE, expiresAt = NOW + HOUR)
        show(space.copy(record = record, startPending = true))

        composeRule
            .onNodeWithText(context.getString(R.string.space_running_status_starting_hotspot))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.space_interrupted_resume)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.space_running_end)).assertDoesNotExist()
    }

    private fun show(
        state: SpaceRunningUiState,
        onStartAgain: () -> Unit = {},
    ) {
        composeRule.setContent {
            EmberlightTheme {
                SpaceRunningContent(
                    state = state,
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
                    onStartAgain = onStartAgain,
                )
            }
        }
    }

    private fun draft(): SpaceRunningUiState =
        SpaceRunningUiState(
            record =
                SpaceRecord(
                    id = SpaceId.generate(),
                    settings =
                        SpaceSettings(
                            name = "Test",
                            colorIndex = 0,
                            lifetime = Lifetime.Until(NOW + HOUR),
                            retentionDays = 7,
                            storageLimitBytes = GIB,
                        ),
                    coverSha256 = null,
                    status = SpaceStatus.DRAFT,
                    createdAt = NOW - HOUR,
                    updatedAt = NOW - HOUR,
                    startedAt = null,
                    expiresAt = null,
                ),
            loaded = true,
            nowMillis = NOW,
        )

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val HOUR = 60 * 60_000L
        const val GIB = 1024L * 1024L * 1024L
    }
}
