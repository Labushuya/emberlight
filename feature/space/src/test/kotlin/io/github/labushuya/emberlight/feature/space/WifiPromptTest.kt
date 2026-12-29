package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.setup.WifiPromptContent
import io.github.labushuya.emberlight.share.server.WifiVerdict
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Frage und Sperre zum WLAN (ADR 0028): Texte und Antworten. */
@RunWith(AndroidJUnit4::class)
class WifiPromptTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val answers = mutableListOf<String>()

    private fun show(verdict: WifiVerdict) {
        composeRule.setContent {
            EmberlightTheme {
                WifiPromptContent(
                    verdict = verdict,
                    onConfirm = { answers += "yes" },
                    onHotspot = { answers += "hotspot" },
                    onDismiss = { answers += "dismiss" },
                )
            }
        }
    }

    @Test
    fun theQuestionOffersBothAnswers() {
        show(WifiVerdict.Ask(securityUnknown = false))

        composeRule.onNodeWithText("Is this your own Wi-Fi?").assertIsDisplayed()
        composeRule.onNodeWithText("It could not be checked", substring = true).assertDoesNotExist()
        composeRule
            .onNodeWithText("Yes, my Wi-Fi")
            .performScrollTo()
            .assertHasClickAction()
            .performClick()
        composeRule.onNodeWithText("No, use my own hotspot").performScrollTo().performClick()
        composeRule.onNodeWithText("Cancel").performScrollTo().performClick()

        assertEquals(listOf("yes", "hotspot", "dismiss"), answers)
    }

    @Test
    fun anUnknownSecurityAddsTheHint() {
        show(WifiVerdict.Ask(securityUnknown = true))

        composeRule.onNodeWithText("Do not use a Wi-Fi without a password", substring = true).assertExists()
    }

    @Test
    fun aWifiWithoutPasswordOffersNoYes() {
        show(WifiVerdict.Blocked)

        composeRule.onNodeWithText("Yes, my Wi-Fi").assertDoesNotExist()
        composeRule.onNodeWithText("Use my own hotspot").performScrollTo().performClick()

        assertEquals(listOf("hotspot"), answers)
    }
}
