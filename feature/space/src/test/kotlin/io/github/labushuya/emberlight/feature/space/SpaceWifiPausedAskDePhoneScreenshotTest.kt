package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.run.NetworkChangedCard
import io.github.labushuya.emberlight.share.server.WifiVerdict
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): pausiert in einem unbestätigten WLAN. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceWifiPausedAskDePhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({
            NetworkChangedCard(onConfirm = {}, verdict = WifiVerdict.Ask(securityUnknown = false))
        }, "src/test/screenshots/SpaceWifiPausedAsk_phone_de.png")
    }
}
