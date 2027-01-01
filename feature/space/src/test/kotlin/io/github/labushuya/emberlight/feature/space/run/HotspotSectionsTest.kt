package io.github.labushuya.emberlight.feature.space.run

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val LINK = "http://192.168.43.1:8787/#e2=abc"

@RunWith(AndroidJUnit4::class)
class HotspotSectionsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun thereIsExactlyOneQrCodeAndNothingToTypeShareOrCopy() {
        composeRule.setContent {
            EmberlightTheme {
                HotspotInviteSection(
                    link = LINK,
                    restarted = false,
                    addressChanged = false,
                    inviteRenewed = false,
                    onRotate = {},
                    onAcknowledgeInvite = {},
                )
            }
        }

        composeRule.onAllNodesWithContentDescription("QR code to join the space").assertCountEquals(1)
        composeRule.onAllNodesWithContentDescription("Wi-Fi", substring = true).assertCountEquals(0)
        for (text in listOf("http", "Password", "Network name", "Share", "Copy", "browser")) {
            composeRule.onAllNodesWithText(text, substring = true).assertCountEquals(0)
        }
        composeRule.onNodeWithText("Renew invitation").assertExists()
    }
}
