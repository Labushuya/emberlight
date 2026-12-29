package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningContent
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningUiState
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.Lifetime
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceSettings
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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

        composeRule.onNodeWithText(context.getString(R.string.space_detail_start)).assertIsDisplayed().performClick()

        assertEquals(1, started)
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
