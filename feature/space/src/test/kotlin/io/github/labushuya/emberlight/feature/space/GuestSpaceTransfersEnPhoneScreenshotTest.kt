package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp")
class GuestSpaceTransfersEnPhoneScreenshotTest : JoinScreenshotSupport() {
    @Test
    fun golden() {
        captureSpace(transferringSpace(), "src/test/screenshots/GuestSpaceTransfers_phone_en.png")
    }
}
