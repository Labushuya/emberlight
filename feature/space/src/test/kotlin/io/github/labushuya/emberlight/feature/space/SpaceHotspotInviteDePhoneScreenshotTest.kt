package io.github.labushuya.emberlight.feature.space

import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.run.HotspotInviteSection
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): der eine QR-Code nach einem Neustart des Hotspots. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceHotspotInviteDePhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({ Section() }, "src/test/screenshots/SpaceHotspotInvite_phone_de.png")
    }

    @Composable
    private fun Section() {
        HotspotInviteSection(
            link = "http://192.168.43.1:8787/#e2=" + "abcdefghijklmnopqrstuvwxyz0123456789".repeat(9),
            restarted = true,
            addressChanged = false,
            inviteRenewed = false,
            onRotate = {},
            onAcknowledgeInvite = {},
        )
    }
}
