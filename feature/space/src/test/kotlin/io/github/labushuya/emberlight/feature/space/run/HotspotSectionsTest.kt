package io.github.labushuya.emberlight.feature.space.run

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotEncryption
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HotspotSectionsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onlyOneQrCodeIsShownAndTheWifiComesFirst() {
        composeRule.setContent {
            EmberlightTheme {
                HotspotInviteSection(
                    credentials = HotspotCredentials("Testnetz", "geheim123", HotspotEncryption.WPA2),
                    link = "http://192.168.43.1:8787/#i=abc",
                    restarted = false,
                    addressChanged = false,
                    inviteRenewed = false,
                    onRotate = {},
                    onAcknowledgeInvite = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("QR code to connect to the host’s Wi-Fi").assertIsDisplayed()
        composeRule.onNodeWithText("Password: geheim123").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("QR code to join the space").assertDoesNotExist()

        composeRule.onNodeWithText("2. Invitation").performClick()

        composeRule.onNodeWithContentDescription("QR code to join the space").assertExists()
        composeRule.onNodeWithContentDescription("QR code to connect to the host’s Wi-Fi").assertDoesNotExist()
    }
}
