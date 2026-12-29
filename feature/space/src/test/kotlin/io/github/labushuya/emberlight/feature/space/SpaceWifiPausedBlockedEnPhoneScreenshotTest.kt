package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.run.NetworkChangedCard
import io.github.labushuya.emberlight.share.server.WifiVerdict
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): pausiert in einem WLAN ohne Passwort. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp")
class SpaceWifiPausedBlockedEnPhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({
            NetworkChangedCard(onConfirm = {}, verdict = WifiVerdict.Blocked)
        }, "src/test/screenshots/SpaceWifiPausedBlocked_phone_en.png")
    }
}
