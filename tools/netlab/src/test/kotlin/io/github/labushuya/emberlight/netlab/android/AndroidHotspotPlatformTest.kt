package io.github.labushuya.emberlight.netlab.android

import android.content.Context
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.report.HotspotFailure
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class AndroidHotspotPlatformTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val wifi = checkNotNull(context.getSystemService(WifiManager::class.java))

    /** Android gibt den Konstruktor nicht frei. Die Konfiguration wird hier nicht gelesen. */
    private fun reservation(): WifiManager.LocalOnlyHotspotReservation {
        val constructor =
            WifiManager.LocalOnlyHotspotReservation::class.java
                .getDeclaredConstructor(WifiManager::class.java, SoftApConfiguration::class.java)
        constructor.isAccessible = true
        // Auch der Builder der Konfiguration ist nicht öffentlich.
        val builder = Class.forName("android.net.wifi.SoftApConfiguration\$Builder")
        val config = builder.getMethod("build").invoke(builder.getConstructor().newInstance())
        return constructor.newInstance(wifi, config) as WifiManager.LocalOnlyHotspotReservation
    }

    @Test
    fun everyReservationStaysReachableEvenWhenClosedAtOnce() {
        val closingAtOnce =
            object : HotspotCallback {
                override fun onStarted(reservation: HotspotReservation) = reservation.close()

                override fun onFailed(failure: HotspotFailure) = Unit

                override fun onStopped() = Unit
            }
        val first = reservation()
        val late = reservation()

        AndroidHotspotPlatform(context).systemCallback(closingAtOnce).onStarted(first)
        AndroidHotspotPlatform(context).systemCallback(closingAtOnce).onStarted(late)

        assertTrue(AndroidHotspotPlatform.retained.any { it === first })
        assertTrue(AndroidHotspotPlatform.retained.any { it === late })
    }
}
