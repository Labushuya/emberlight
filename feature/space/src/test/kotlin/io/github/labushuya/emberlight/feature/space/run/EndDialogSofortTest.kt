package io.github.labushuya.emberlight.feature.space.run

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Der Beenden-Dialog warnt bei „Sofort löschen“, dass das Beenden alle Medien sofort löscht (ADR 0021). Ohne diese Angabe
 * bleibt der Dialog wie bisher.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "de-w412dp-h915dp")
class EndDialogSofortTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun theSofortWarningIsShownWhenTheSpaceDeletesImmediately() {
        composeRule.setContent {
            EmberlightTheme {
                EndDialogText(sofort = true)
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.space_running_end_sofort)).assertIsDisplayed()
    }
}
