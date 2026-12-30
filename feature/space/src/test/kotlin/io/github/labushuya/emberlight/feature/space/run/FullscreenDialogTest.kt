package io.github.labushuya.emberlight.feature.space.run

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Das Fenster des Vollbilds ist so groß wie der Bildschirm, auch auf Android 10. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class FullscreenDialogTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun theWindowFillsTheScreen() {
        composeRule.setContent { FullscreenDialog(onDismiss = {}) { Text("Inhalt") } }

        composeRule.onNodeWithText("Inhalt").assertExists()
        val window = checkNotNull(ShadowDialog.getLatestDialog().window)
        assertEquals(MATCH_PARENT, window.attributes.width)
        assertEquals(MATCH_PARENT, window.attributes.height)
    }
}
