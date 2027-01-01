package io.github.labushuya.emberlight.feature.space.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden: Einstellungen auf dem Telefon, deutsch (ADR 0035). Ein Golden je Klasse (ADR 0006). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SettingsPhoneDeScreenshotTest : SettingsScreenshotSupport() {
    @Test
    fun settingsPhoneGerman() {
        capturePage("src/test/screenshots/Settings_phone_de.png")
    }
}
