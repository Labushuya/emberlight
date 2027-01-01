package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.run.JoinRequestsSection
import io.github.labushuya.emberlight.share.server.PendingJoin
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** Anfragen beim Gastgeber (ADR 0031): Jede hat ihre eigenen Knöpfe, mit Namen für Vorlesegeräte. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceJoinRequestsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun eachRequestAnswersForItself() {
        val answered = mutableListOf<String>()
        composeRule.setContent {
            EmberlightTheme {
                JoinRequestsSection(
                    requests = listOf(PendingJoin("a", "Anna"), PendingJoin("b", "Ben")),
                    full = false,
                    onAdmit = { answered += "admit ${it.key}" },
                    onReject = { answered += "reject ${it.key}" },
                )
            }
        }

        composeRule.onNodeWithText("Anna möchte beitreten").assertIsDisplayed()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        composeRule.onNodeWithContentDescription("Ben zulassen").performClick()
        composeRule.onNodeWithContentDescription("Anna ablehnen").performClick()

        assertEquals(listOf("admit b", "reject a"), answered)
    }

    @Test
    fun theInvitationCanBeRenewedAtTheCardWhenOffered() {
        var renewals = 0
        composeRule.setContent {
            EmberlightTheme {
                JoinRequestsSection(
                    requests = listOf(PendingJoin("a", "Anna")),
                    full = false,
                    onAdmit = {},
                    onReject = {},
                    onRotate = { renewals++ },
                )
            }
        }

        composeRule.onNodeWithText("Einladung erneuern").performClick()

        assertEquals(1, renewals)
    }
}
