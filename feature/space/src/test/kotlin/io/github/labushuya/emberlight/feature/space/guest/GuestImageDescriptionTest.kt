package io.github.labushuya.emberlight.feature.space.guest

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Die Beschreibung des Fotos im Vollbild, ohne doppeltes „von“. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w412dp-h915dp")
class GuestImageDescriptionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ownAndForeignPhotosReadNaturally() {
        composeRule.setContent {
            Text(guestImageDescription(mediaItem("a", mine = true)))
            Text(guestImageDescription(mediaItem("b", uploader = "Ben")))
            Text(guestImageDescription(mediaItem("c", uploader = "Cem", removed = true)))
        }

        composeRule.onNodeWithText("Bild von dir").assertExists()
        composeRule.onNodeWithText("Bild von Ben").assertExists()
        composeRule.onNodeWithText("Bild von Cem (entfernt)").assertExists()
    }
}
