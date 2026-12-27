package io.github.labushuya.emberlight.netlab

import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Looper
import io.github.labushuya.emberlight.netlab.android.GuestClient
import io.github.labushuya.emberlight.netlab.guest.ConnectPlan
import io.github.labushuya.emberlight.netlab.guest.SecurityChoice
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.report.ErrorKind
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuestViewModelTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val payload = JoinPayload("Testnetz", "testpasswort", "192.168.43.1", 8787, "a".repeat(16))
    private val connectivity get() = context.getSystemService(ConnectivityManager::class.java)

    @Test
    @Suppress("DEPRECATION")
    fun wifiOffRequestsNothingAndClearsWhenWifiReturns() {
        val wifi = context.getSystemService(WifiManager::class.java)
        wifi.isWifiEnabled = false
        val model = NetlabViewModel(context)
        model.acceptJoinText(payload.encode())

        model.connectGuest()

        assertEquals(
            ErrorKind.WIFI_OFF,
            model.state.value.guestConnect
                ?.error,
        )
        assertFalse(model.state.value.busy)
        assertTrue(shadowOf(connectivity).networkCallbacks.isEmpty())

        wifi.isWifiEnabled = true
        model.recheckWifi()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(model.state.value.guestConnect)
    }

    @Test
    fun lossOfTheConnectedNetworkIsReportedOnce() =
        runBlocking {
            val client = GuestClient(context)
            var lost = 0
            val plan = ConnectPlan.of(SecurityChoice.WPA2, 60, null, null, 34)
            val result =
                async(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                    client.connect(payload, plan, onLost = { lost++ }) {}
                }
            val callback = shadowOf(connectivity).networkCallbacks.single()
            val network = ShadowNetwork.newInstance(7)

            callback.onAvailable(network)
            assertTrue(result.await().ok)
            callback.onLost(ShadowNetwork.newInstance(8))
            callback.onLost(network)
            callback.onLost(network)

            assertEquals(1, lost)
            assertNull(client.network)
        }
}
