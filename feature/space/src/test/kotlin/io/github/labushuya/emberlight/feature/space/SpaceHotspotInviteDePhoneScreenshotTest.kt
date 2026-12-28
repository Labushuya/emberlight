package io.github.labushuya.emberlight.feature.space

import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.feature.space.run.HotspotInviteSection
import io.github.labushuya.emberlight.feature.space.run.HotspotStep
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotEncryption
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): eigener Hotspot, Paket 4.2. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceHotspotInviteDePhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture({ Section(HotspotStep.INVITE) }, "src/test/screenshots/SpaceHotspotInvite_phone_de.png")
    }

    @Composable
    private fun Section(step: HotspotStep) {
        HotspotInviteSection(
            credentials = HotspotCredentials("AndroidShare_1234", "beispiel;pass", HotspotEncryption.WPA2),
            link = "http://192.168.43.1:8787/#i=abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ",
            restarted = step == HotspotStep.WIFI,
            addressChanged = false,
            inviteRenewed = false,
            onRotate = {},
            onAcknowledgeInvite = {},
            initialStep = step,
        )
    }
}
