package io.github.labushuya.emberlight.about

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.labushuya.emberlight.R
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens des Bildschirms „Über & Lizenzen“ (ADR 0020, ADR 0006): Telefon und großes Display, Deutsch und Englisch.
 * Der Inhalt kommt aus [AboutFixtures], damit die Aufnahme nicht vom Build oder von der Liste abhängt.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutScreenScreenshotTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "en-w412dp-h915dp")
    fun phoneEnglish() {
        capture("src/test/screenshots/AboutScreen_phone_en.png")
    }

    @Test
    @Config(qualifiers = "de-w412dp-h915dp")
    fun phoneGerman() {
        capture("src/test/screenshots/AboutScreen_phone_de.png")
    }

    @Test
    @Config(qualifiers = "en-w900dp-h600dp")
    fun largeEnglish() {
        capture("src/test/screenshots/AboutScreen_large_en.png")
    }

    @Test
    @Config(qualifiers = "de-w900dp-h600dp")
    fun largeGerman() {
        capture("src/test/screenshots/AboutScreen_large_de.png")
    }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp")
    fun guestPageSectionEnglish() {
        capture("src/test/screenshots/AboutScreen_guest_page_en.png", GUEST_PAGE, scrollToEnd = true)
    }

    @Test
    @Config(qualifiers = "de-w412dp-h915dp")
    fun guestPageSectionGerman() {
        capture("src/test/screenshots/AboutScreen_guest_page_de.png", GUEST_PAGE, scrollToEnd = true)
    }

    private fun capture(
        path: String,
        content: AboutContent = AboutFixtures.CONTENT,
        scrollToEnd: Boolean = false,
    ) {
        composeRule.setContent {
            EmberlightTheme {
                AboutScreen(onBack = {}, content = content)
            }
        }
        if (scrollToEnd) {
            val last = composeRule.activity.getString(R.string.about_gpl_link)
            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(last))
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(path)
    }

    private companion object {
        /** Mit dem Abschnitt „Gäste-Webseite“, der nur mit Einträgen erscheint. */
        val GUEST_PAGE =
            AboutFixtures.CONTENT.copy(
                guestPage = listOf(LicenseDocument(title = "js-sha256 0.11.1", text = "MIT test text")),
            )
    }
}
