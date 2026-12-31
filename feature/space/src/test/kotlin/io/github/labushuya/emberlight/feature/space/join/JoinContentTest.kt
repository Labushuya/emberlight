package io.github.labushuya.emberlight.feature.space.join

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.share.client.GuestProblem
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Namensfeld nach der Regel des Gastgebers, „Erneut versuchen“ während der langen Pausen und der Hinweis auf den neuen
 * QR-Code, wenn das Netz nicht zustande kommt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w412dp-h915dp")
class JoinContentTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(
        page: JoinPage,
        actions: JoinActions = JoinActions(),
    ) = composeRule.setContent {
        EmberlightTheme { JoinContent(page = page, actions = actions, sdk = 34, initialName = "Anna") }
    }

    @Test
    fun aNameTheHostWouldRefuseIsStoppedAtTheField() {
        val target = GuestTarget("n", "p", WifiSecurity.WPA2, "192.168.43.1", 1, "ab", "g", "Grillabend")
        show(JoinPage.Preview(ScanResult.Invitation(target, 0)))
        val join = composeRule.onNodeWithText("Beitreten")
        val field = composeRule.onNodeWithText("Dein Name")

        field.performTextReplacement("a".repeat(25))
        composeRule.onNodeWithText("Höchstens 24 Zeichen.").assertExists()
        join.assertIsNotEnabled()

        field.performTextReplacement("Anna!")
        composeRule.onNodeWithText("Nur Buchstaben, Ziffern, Leerzeichen und - _ . '").assertExists()
        join.assertIsNotEnabled()

        field.performTextReplacement("a".repeat(24))
        join.assertIsEnabled()
    }

    @Test
    fun duringALongPauseTheRetryButtonIsOffered() {
        var retries = 0
        show(
            JoinPage.Session(GuestState.Reconnecting("Grillabend", wifiOff = false, admitted = true, waiting = true)),
            JoinActions(onRetry = { retries++ }),
        )

        composeRule.onNodeWithText("Erneut versuchen").performScrollTo().performClick()

        assertEquals(1, retries)
    }

    @Test
    fun aRefusedNetworkPointsToTheNewCodeInGerman() {
        showRefused()

        composeRule.onNodeWithText("scanne den neuen QR-Code", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp")
    fun aRefusedNetworkPointsToTheNewCodeInEnglish() {
        showRefused()

        composeRule.onNodeWithText("scan the new QR code", substring = true).assertExists()
    }

    private fun showRefused() =
        show(
            JoinPage.Session(
                GuestState.Failed("Grillabend", GuestProblem.WIFI_REFUSED, admitted = false, canRetry = true),
            ),
        )
}
