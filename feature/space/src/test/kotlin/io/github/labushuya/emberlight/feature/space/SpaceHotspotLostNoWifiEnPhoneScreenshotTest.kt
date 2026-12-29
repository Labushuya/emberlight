package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.run.HotspotLostCard
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): Hotspot verloren, Wechsel ins WLAN ohne verbundenes WLAN. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp")
class SpaceHotspotLostNoWifiEnPhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({
            HotspotLostCard(failure = null, onRestart = {}, wifiMissing = true)
        }, "src/test/screenshots/SpaceHotspotLostNoWifi_phone_en.png")
    }
}
