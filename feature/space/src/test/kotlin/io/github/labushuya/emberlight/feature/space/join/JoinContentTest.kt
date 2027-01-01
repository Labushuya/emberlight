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
        sdk: Int = 34,
    ) = composeRule.setContent {
        EmberlightTheme { JoinContent(page = page, actions = actions, sdk = sdk, initialName = "Anna") }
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

    @Test
    fun onAndroidTenTheReturnSaysTheWindowComesAndTheNetworkIsTapped() {
        showReconnecting(sdk = 29)

        composeRule.onNodeWithText("Android zeigt gleich ein Fenster zum Verbinden", substring = true).assertExists()
        composeRule.onNodeWithText("Tippe dort auf das angezeigte Netz", substring = true).assertExists()
    }

    @Test
    fun fromAndroidElevenTheReturnKeepsTheTextWithoutAWindow() {
        showReconnecting(sdk = 34)

        composeRule.onNodeWithText("Android zeigt", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Verbindung verloren. emberlight verbindet neu", substring = true).assertExists()
    }

    @Test
    fun afterAFailedReturnOnAndroidTenTheWindowIsClosedBeforeRetrying() {
        showLost(sdk = 29)

        composeRule.onNodeWithText("Schließe das Android-Fenster", substring = true).assertExists()
        composeRule.onNodeWithText("Tippe dann hier auf „Erneut versuchen“", substring = true).assertExists()
    }

    @Test
    fun afterAFailedReturnOnAndroidElevenTheTextIsUnchanged() {
        showLost(sdk = 34)

        composeRule.onNodeWithText("Schließe das Android-Fenster", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Tippe auf „Erneut versuchen“", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp")
    fun onAndroidTenTheReturnSaysTheWindowComesInEnglish() {
        showReconnecting(sdk = 29)

        composeRule.onNodeWithText("Android shows a window to connect", substring = true).assertExists()
        composeRule.onNodeWithText("Tap the network shown there", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp")
    fun afterAFailedReturnOnAndroidTenTheWindowIsClosedInEnglish() {
        showLost(sdk = 29)

        composeRule.onNodeWithText("Close the Android window", substring = true).assertExists()
        composeRule.onNodeWithText("tap “Try again” here", substring = true).assertExists()
    }

    private fun showReconnecting(sdk: Int) =
        show(
            JoinPage.Session(GuestState.Reconnecting("Grillabend", wifiOff = false, admitted = true, waiting = false)),
            sdk = sdk,
        )

    private fun showLost(sdk: Int) =
        show(
            JoinPage.Session(
                GuestState.Failed("Grillabend", GuestProblem.CONNECTION_LOST, admitted = true, canRetry = true),
            ),
            sdk = sdk,
        )

    private fun showRefused() =
        show(
            JoinPage.Session(
                GuestState.Failed("Grillabend", GuestProblem.WIFI_REFUSED, admitted = false, canRetry = true),
            ),
        )
}
