package io.github.labushuya.emberlight.netlab.automat

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * HTTPS-Probe gegen Androids üblichen Prüfendpunkt (aus der Honor-Probe übernommen). Erfolg nur bei HTTP 204. Es wird
 * kein Inhalt gelesen.
 */
internal object InternetProbe {
    private const val CHECK_URL = "https://connectivitycheck.gstatic.com/generate_204"
    private const val TIMEOUT_MS = 5_000
    private const val CELL_WAIT_MS = 8_000L

    /** Normales HTTPS ohne Netzbindung, Android wählt das Standardnetz. */
    fun viaDefault(): Boolean =
        try {
            fetch(URL(CHECK_URL).openConnection())
        } catch (_: Exception) {
            false
        }

    /** HTTPS über ein ausdrücklich angefordertes Mobilfunknetz. `null`, wenn Android keines liefert. */
    fun viaCellular(cm: ConnectivityManager): Boolean? {
        val available = CountDownLatch(1)
        val network = AtomicReference<Network?>(null)
        val request =
            NetworkRequest
                .Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(net: Network) {
                    network.compareAndSet(null, net)
                    available.countDown()
                }

                override fun onUnavailable() {
                    available.countDown()
                }
            }
        return try {
            cm.requestNetwork(request, callback, CELL_WAIT_MS.toInt())
            available.await(CELL_WAIT_MS, TimeUnit.MILLISECONDS)
            network.get()?.let { fetch(it.openConnection(URL(CHECK_URL))) }
        } catch (_: SecurityException) {
            null
        } finally {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }

    private fun fetch(connection: URLConnection): Boolean {
        val http = connection as? HttpURLConnection ?: return false
        return try {
            http.connectTimeout = TIMEOUT_MS
            http.readTimeout = TIMEOUT_MS
            http.instanceFollowRedirects = false
            http.useCaches = false
            http.setRequestProperty("User-Agent", "netlab-probe")
            http.responseCode == HttpURLConnection.HTTP_NO_CONTENT
        } catch (_: Exception) {
            false
        } finally {
            http.disconnect()
        }
    }
}
