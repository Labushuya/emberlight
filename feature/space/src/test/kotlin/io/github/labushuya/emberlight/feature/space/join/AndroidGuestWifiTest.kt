package io.github.labushuya.emberlight.feature.space.join

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.WifiEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/** Der Rand zu Android: genau eine Anfrage, die beim Schließen wieder gelöst ist. */
@RunWith(RobolectricTestRunner::class)
class AndroidGuestWifiTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val shadow = Shadows.shadowOf(context.getSystemService(ConnectivityManager::class.java))

    @Test
    fun closingReleasesTheNetworkRequest() {
        val events = mutableListOf<WifiEvent>()
        val wifi = AndroidGuestWifi(context)

        for (wpa3 in listOf(false, true)) {
            val request = wifi.request("netz", "passwort123", wpa3, 60_000) { events += it }
            assertEquals(1, shadow.networkCallbacks.size)
            shadow.networkCallbacks.single().onUnavailable()
            request.close()
            assertTrue(shadow.networkCallbacks.isEmpty())
        }

        assertEquals(listOf<WifiEvent>(WifiEvent.Unavailable, WifiEvent.Unavailable), events)
    }

    @Test
    fun unusableAccessDataEndsAsUnavailableWithoutARequest() {
        val events = mutableListOf<WifiEvent>()

        AndroidGuestWifi(context).request("", "kurz", false, 60_000) { events += it }.close()

        assertEquals(listOf<WifiEvent>(WifiEvent.Unavailable), events)
        assertTrue(shadow.networkCallbacks.isEmpty())
    }
}
