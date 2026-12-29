package io.github.labushuya.emberlight.feature.space.join

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import androidx.core.content.ContextCompat
import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.GuestWifi
import io.github.labushuya.emberlight.share.client.WifiEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * WLAN-Verbindung des Gasts über `WifiNetworkSpecifier`. Die App bindet nicht den ganzen Prozess: Nur die Verbindungen
 * zum Gastgeber laufen über das gelieferte Netz, alles andere bleibt unberührt.
 */
class AndroidGuestWifi(
    context: Context,
) : GuestWifi {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val mutableEnabled = MutableStateFlow(wifi.isWifiEnabled)

    override val enabled: StateFlow<Boolean> = mutableEnabled

    override val wpa3Supported: Boolean get() = wifi.isWpa3SaeSupported

    init {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    mutableEnabled.value = wifi.isWifiEnabled
                }
            }
        ContextCompat.registerReceiver(
            context.applicationContext,
            receiver,
            IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun request(
        ssid: String,
        passphrase: String,
        wpa3: Boolean,
        timeoutMillis: Int,
        onEvent: (WifiEvent) -> Unit,
    ): AutoCloseable {
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = onEvent(WifiEvent.Available(BoundNetwork.of(network)))

                override fun onLost(network: Network) = onEvent(WifiEvent.Lost)

                override fun onUnavailable() = onEvent(WifiEvent.Unavailable)
            }
        try {
            val specifier =
                WifiNetworkSpecifier
                    .Builder()
                    .setSsid(ssid)
                    .apply { if (wpa3) setWpa3Passphrase(passphrase) else setWpa2Passphrase(passphrase) }
                    .build()
            val request =
                NetworkRequest
                    .Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    // Der Hotspot hat kein Internet.
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(specifier)
                    .build()
            connectivity.requestNetwork(request, callback, timeoutMillis)
        } catch (refused: SecurityException) {
            onEvent(WifiEvent.Unavailable)
            return AutoCloseable {}
        } catch (invalid: IllegalArgumentException) {
            onEvent(WifiEvent.Unavailable)
            return AutoCloseable {}
        } catch (invalid: IllegalStateException) {
            // Etwa ein leerer Netzname.
            onEvent(WifiEvent.Unavailable)
            return AutoCloseable {}
        }
        return AutoCloseable {
            try {
                connectivity.unregisterNetworkCallback(callback)
            } catch (alreadyGone: IllegalArgumentException) {
                // Android hat die Anfrage nach dem Zeitlimit schon selbst gelöst.
            }
        }
    }
}
