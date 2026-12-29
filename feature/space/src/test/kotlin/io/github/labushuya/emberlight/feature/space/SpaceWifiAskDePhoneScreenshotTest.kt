package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.setup.WifiPromptContent
import io.github.labushuya.emberlight.share.server.WifiVerdict
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): Frage nach dem eigenen WLAN. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceWifiAskDePhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({
            WifiPromptContent(WifiVerdict.Ask(securityUnknown = false), onConfirm = {}, onHotspot = {}, onDismiss = {})
        }, "src/test/screenshots/SpaceWifiAsk_phone_de.png")
    }
}
