package io.github.labushuya.emberlight.share.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import java.util.concurrent.ConcurrentLinkedQueue

/** Der eine Hotspot des Prozesses. */
object Hotspots {
    @Volatile
    private var instance: Hotspot? = null

    fun shared(context: Context): Hotspot =
        instance ?: synchronized(this) {
            instance ?: HotspotController(
                platform = AndroidHotspotPlatform(context.applicationContext),
                interfaces = AndroidInterfaceSource(context.applicationContext),
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            ).also { instance = it }
        }
}

/** [HotspotPlatform] über `WifiManager.startLocalOnlyHotspot`. Die Berechtigungen fragt die Oberfläche vorher an. */
class AndroidHotspotPlatform(
    context: Context,
) : HotspotPlatform {
    private val wifi: WifiManager? = context.getSystemService(WifiManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    // Die Berechtigung hängt von der API ab und wird vor dem Start geprüft. Ohne sie fängt der Aufruf die Ausnahme.
    @SuppressLint("MissingPermission")
    override fun start(callback: HotspotCallback) {
        val manager = wifi ?: return callback.onFailed(HotspotFailure.UNSUPPORTED)
        try {
            manager.startLocalOnlyHotspot(systemCallback(callback), handler)
        } catch (_: SecurityException) {
            callback.onFailed(HotspotFailure.PERMISSION_DENIED)
        } catch (_: IllegalStateException) {
            callback.onFailed(HotspotFailure.ALREADY_ACTIVE)
        } catch (_: UnsupportedOperationException) {
            callback.onFailed(HotspotFailure.UNSUPPORTED)
        }
    }

    /** Rückruf für Android. Als eigene Funktion, damit das Halten der Reservierungen testbar ist. */
    internal fun systemCallback(callback: HotspotCallback): WifiManager.LocalOnlyHotspotCallback =
        object : WifiManager.LocalOnlyHotspotCallback() {
            override fun onStarted(started: WifiManager.LocalOnlyHotspotReservation) {
                // Vor dem Weiterreichen halten: auch eine zu spät eintreffende, sofort geschlossene Reservierung.
                retained.add(started)
                callback.onStarted(
                    object : HotspotReservation {
                        override fun credentials() = credentialsOf(started)

                        override fun close() = started.close()
                    },
                )
            }

            override fun onFailed(reason: Int) = callback.onFailed(failureOf(reason))

            override fun onStopped() = callback.onStopped()
        }

    @Suppress("DEPRECATION")
    private fun credentialsOf(started: WifiManager.LocalOnlyHotspotReservation): HotspotCredentials? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val config = started.softApConfiguration
            credentials(config.ssid, config.passphrase, encryptionOf(config.securityType))
        } else {
            val config = started.wifiConfiguration
            credentials(
                config?.SSID?.removeSurrounding("\""),
                config?.preSharedKey?.removeSurrounding("\""),
                HotspotEncryption.UNKNOWN,
            )
        }

    /** Ein Netz ohne Passwort wird nicht angeboten. */
    private fun credentials(
        ssid: String?,
        passphrase: String?,
        encryption: HotspotEncryption,
    ): HotspotCredentials? =
        if (ssid.isNullOrEmpty() || passphrase.isNullOrEmpty()) {
            null
        } else {
            HotspotCredentials(ssid, passphrase, encryption)
        }

    private fun encryptionOf(type: Int): HotspotEncryption =
        when (type) {
            SoftApConfiguration.SECURITY_TYPE_WPA2_PSK -> HotspotEncryption.WPA2
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION -> HotspotEncryption.WPA2_WPA3
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> HotspotEncryption.WPA3
            else -> HotspotEncryption.UNKNOWN
        }

    private fun failureOf(reason: Int): HotspotFailure =
        when (reason) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> HotspotFailure.NO_CHANNEL
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE -> HotspotFailure.INCOMPATIBLE_MODE
            WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED -> HotspotFailure.TETHERING_DISALLOWED
            else -> HotspotFailure.GENERIC
        }

    internal companion object {
        /**
         * Jede je erhaltene Reservierung, so lange der Prozess lebt. Bis Android 10 ruft `finalize()` einer schon
         * geschlossenen Reservierung erneut `close()` auf und beendet damit den inzwischen neu gestarteten Hotspot
         * desselben Prozesses (gemessen, MESSUNG-M4). Was erreichbar bleibt, wird nie finalisiert.
         */
        val retained = ConcurrentLinkedQueue<WifiManager.LocalOnlyHotspotReservation>()
    }
}

/** Schnittstellen über [NetworkInterface], Netze mit Internet über [ConnectivityManager]. */
class AndroidInterfaceSource(
    context: Context,
) : InterfaceSource {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    override fun addresses(): List<InterfaceAddress4>? =
        try {
            NetworkInterface
                .getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { device ->
                    device.interfaceAddresses.mapNotNull { entry ->
                        val address = entry.address as? Inet4Address ?: return@mapNotNull null
                        InterfaceAddress4(
                            device.name,
                            address.hostAddress.orEmpty(),
                            entry.networkPrefixLength.toInt().coerceIn(0, IPV4_BITS),
                        )
                    }
                }
        } catch (_: SocketException) {
            null
        }

    // allNetworks ist seit API 31 veraltet, liefert aber als einziger Weg synchron auch die Nicht-Standard-Netze.
    @Suppress("DEPRECATION")
    override fun internetAddresses(): Set<String> =
        connectivity.allNetworks
            .filter {
                connectivity
                    .getNetworkCapabilities(it)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }.flatMap { connectivity.getLinkProperties(it)?.linkAddresses.orEmpty() }
            .mapNotNull { it.address?.hostAddress }
            .toSet()

    private companion object {
        const val IPV4_BITS = 32
    }
}
