package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.feature.space.setup.OemFamily
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Karte und Knöpfe des Pausenhinweises (ADR 0033, Nachtrag). Die Klicks zählen, was die Karte auslöst. */
@RunWith(AndroidJUnit4::class)
class GuestPauseCardTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun showsTheNoticeAndTheManufacturerHint() {
        composeRule.setContent {
            EmberlightTheme { GuestPauseCard(OemFamily.HONOR, oemFailed = false, onOpen = {}, onClose = {}) }
        }
        composeRule.onNodeWithText(context.getString(R.string.space_guest_pause_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.space_guest_pause_text)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.space_setup_oem_honor)).assertIsDisplayed()
    }

    @Test
    fun openAndCloseCallTheirActionsOnce() {
        var opened = 0
        var closed = 0
        composeRule.setContent {
            EmberlightTheme {
                GuestPauseCard(
                    OemFamily.OTHER,
                    oemFailed = false,
                    onOpen = { opened++ },
                    onClose = { closed++ },
                )
            }
        }
        composeRule.onNodeWithText(context.getString(R.string.space_setup_oem_open)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.space_guest_pause_close)).performClick()
        assertEquals(1, opened)
        assertEquals(1, closed)
    }

    @Test
    fun aFailedOpenSaysSo() {
        composeRule.setContent {
            EmberlightTheme { GuestPauseCard(OemFamily.OTHER, oemFailed = true, onOpen = {}, onClose = {}) }
        }
        composeRule.onNodeWithText(context.getString(R.string.space_setup_oem_failed)).assertIsDisplayed()
    }
}
