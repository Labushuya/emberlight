package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.run.HotspotFailedCard
import io.github.labushuya.emberlight.share.network.HotspotFailure
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): eigener Hotspot, Paket 4.2. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp")
class SpaceHotspotFailedEnPhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({
            HotspotFailedCard(HotspotFailure.UNSUPPORTED, onRetry = {
            }, onUseWifi = {})
        }, "src/test/screenshots/SpaceHotspotFailed_phone_en.png")
    }
}
