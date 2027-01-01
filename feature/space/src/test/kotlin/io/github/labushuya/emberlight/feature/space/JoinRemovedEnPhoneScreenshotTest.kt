package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.join.JoinPage
import io.github.labushuya.emberlight.share.client.GuestEnd
import io.github.labushuya.emberlight.share.client.GuestState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h915dp")
class JoinRemovedEnPhoneScreenshotTest : JoinScreenshotSupport() {
    @Test
    fun golden() {
        capture(
            JoinPage.Session(GuestState.Ended("Wanderung am Sonntag", GuestEnd.REMOVED)),
            34,
            "src/test/screenshots/JoinRemoved_phone_en.png",
        )
    }
}
