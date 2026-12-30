package io.github.labushuya.emberlight.feature.space.run

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Die Suchleiste des Videos im Space, dieselbe Zeitleiste wie in der Galerie. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w412dp-h915dp")
class VideoTimelineTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun theTimelineShowsTheTimeAndSeeks() {
        val sought = mutableListOf<Long>()
        composeRule.setContent {
            EmberlightTheme {
                VideoDetailContent(
                    state = HostVideoState(),
                    surface = {},
                    onPlay = {},
                    onPause = {},
                    positionMs = 30_000,
                    durationMs = 120_000,
                    onSeek = { sought += it },
                )
            }
        }

        composeRule.onNodeWithText("0:30 / 2:00").assertExists()
        composeRule
            .onNodeWithContentDescription("Position im Video")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }

        assertEquals(listOf(60_000L), sought)
    }

    @Test
    fun withoutADurationThereIsNoTimeline() {
        composeRule.setContent {
            EmberlightTheme { VideoDetailContent(HostVideoState(), surface = {}, onPlay = {}, onPause = {}) }
        }

        composeRule.onNodeWithContentDescription("Position im Video").assertDoesNotExist()
    }

    @Test
    fun afterSeekingAnEndedVideoPlaysFromThereAndNotFromTheStart() {
        val ended = HostVideoState(ended = true)

        assertEquals(false, HostVideoPlayback.reduce(ended, HostVideoEvent.Sought).ended)
    }
}
