package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.join.JoinPage
import io.github.labushuya.emberlight.share.client.GuestState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class JoinJoinedDePhoneScreenshotTest : JoinScreenshotSupport() {
    @Test
    fun golden() {
        capture(
            JoinPage.Session(GuestState.Joined("Wanderung am Sonntag")),
            34,
            "src/test/screenshots/JoinJoined_phone_de.png",
        )
    }
}
