package io.github.labushuya.emberlight.feature.space.guest

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.setup.OemFamily
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden des Gast-Space mit Pausenhinweis (ADR 0033, Nachtrag). Eigene Klasse, wie bei den übrigen Goldens mit einem
 * Bild je Klasse (ADR 0006). Der Hersteller ist Honor, damit der Hersteller-Hinweis im Bild steht.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuestPauseNoticeScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "de-w412dp-h915dp")
    fun pauseNoticeGermanPhone() {
        composeRule.setContent {
            EmberlightTheme {
                // Wie die Screen-Ebene: Die Fläche in der Hintergrundfarbe des Themas, sonst steht der Text auf Weiß.
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    GuestSpaceContent(
                        state = GuestSpaceUi(spaceName = "Grillabend", pauseNotice = true),
                        actions = GuestSpaceActions(),
                        preview = { _, _ -> },
                        pauseFamily = OemFamily.HONOR,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/GuestPauseNotice_phone_de.png")
    }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp")
    fun pauseNoticeEnglishPhone() {
        composeRule.setContent {
            EmberlightTheme {
                // Wie die Screen-Ebene: Die Fläche in der Hintergrundfarbe des Themas, sonst steht der Text auf Weiß.
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    GuestSpaceContent(
                        state = GuestSpaceUi(spaceName = "Grillabend", pauseNotice = true),
                        actions = GuestSpaceActions(),
                        preview = { _, _ -> },
                        pauseFamily = OemFamily.HONOR,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/GuestPauseNotice_phone_en.png")
    }
}
