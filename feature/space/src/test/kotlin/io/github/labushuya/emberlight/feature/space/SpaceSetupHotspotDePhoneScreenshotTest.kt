package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.share.server.HostMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ein Golden je Klasse (ADR 0006): Netzwahl in der Einrichtung, Paket 4.2. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceSetupHotspotDePhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun golden() {
        capture(
            { SetupContent(setupItems(localNetworkOpen = false), blocked = false, mode = HostMode.HOTSPOT) },
            "src/test/screenshots/SpaceSetupHotspot_phone_de.png",
        )
    }
}
