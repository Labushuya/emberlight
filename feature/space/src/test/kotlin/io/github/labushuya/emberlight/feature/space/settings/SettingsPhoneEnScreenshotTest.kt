package io.github.labushuya.emberlight.feature.space.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden: Einstellungen auf dem Telefon, englisch (ADR 0035). Ein Golden je Klasse (ADR 0006). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp")
class SettingsPhoneEnScreenshotTest : SettingsScreenshotSupport() {
    @Test
    fun settingsPhoneEnglish() {
        capturePage("src/test/screenshots/Settings_phone_en.png")
    }
}
