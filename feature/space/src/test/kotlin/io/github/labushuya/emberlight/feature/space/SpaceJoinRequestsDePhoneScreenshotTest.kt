package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.share.server.PendingJoin
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden der wartenden Beitrittsanfragen über dem laufenden Space (ADR 0031). Eigene Klasse je Aufnahme (ADR 0006). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceJoinRequestsDePhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun joinRequestsPhoneGerman() {
        val state =
            hostState().copy(
                requests = listOf(PendingJoin("a", "Anna"), PendingJoin("b", "Ben")),
                requestsFull = false,
            )
        capture({ Running(state) }, "src/test/screenshots/SpaceJoinRequests_phone_de.png")
    }
}
