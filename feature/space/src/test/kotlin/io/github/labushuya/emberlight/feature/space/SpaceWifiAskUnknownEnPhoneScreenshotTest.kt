package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.setup.WifiPromptContent
import io.github.labushuya.emberlight.share.server.WifiVerdict
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): Frage, wenn die Sicherheitsart unbekannt ist. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp")
class SpaceWifiAskUnknownEnPhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({
            WifiPromptContent(WifiVerdict.Ask(securityUnknown = true), onConfirm = {}, onHotspot = {}, onDismiss = {})
        }, "src/test/screenshots/SpaceWifiAskUnknown_phone_en.png")
    }
}
