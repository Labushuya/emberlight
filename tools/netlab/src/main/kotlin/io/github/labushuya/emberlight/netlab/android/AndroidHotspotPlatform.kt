package io.github.labushuya.emberlight.netlab.android

import android.content.Context
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.util.size
import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.report.HotspotFailure
import java.util.concurrent.ConcurrentLinkedQueue

/** [HotspotPlatform] über `WifiManager.startLocalOnlyHotspot`. */
internal class AndroidHotspotPlatform(
    context: Context,
) : HotspotPlatform {
    private val wifi: WifiManager? = context.getSystemService(WifiManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    override fun start(callback: HotspotCallback) {
        val manager = wifi ?: return callback.onFailed(HotspotFailure.GENERIC)
        try {
            manager.startLocalOnlyHotspot(systemCallback(callback), handler)
        } catch (_: SecurityException) {
            callback.onFailed(HotspotFailure.GENERIC)
        } catch (_: IllegalStateException) {
            callback.onFailed(HotspotFailure.GENERIC)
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
                        override fun config() = configOf(started)

                        override fun close() = started.close()
                    },
                )
            }

            override fun onFailed(reason: Int) = callback.onFailed(failureOf(reason))

            override fun onStopped() = callback.onStopped()
        }

    @Suppress("DEPRECATION")
    private fun configOf(started: WifiManager.LocalOnlyHotspotReservation): HotspotConfig =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val soft = started.softApConfiguration
            HotspotConfig(
                ssid = soft.ssid,
                passphrase = soft.passphrase,
                securityType = securityName(soft.securityType),
                bands = bandNames(soft),
                security = payloadSecurityOf(soft.securityType),
            )
        } else {
            val legacy = started.wifiConfiguration
            HotspotConfig(
                ssid = legacy?.SSID?.removeSurrounding("\""),
                passphrase = legacy?.preSharedKey?.removeSurrounding("\""),
                securityType = null,
                bands = null,
                security = null,
            )
        }

    /** Sicherheitsart für den Code. Unbekannte Typen ergeben `null`, damit nichts geraten wird. */
    private fun payloadSecurityOf(type: Int): PayloadSecurity? =
        when (type) {
            SoftApConfiguration.SECURITY_TYPE_WPA2_PSK -> PayloadSecurity.WPA2
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION -> PayloadSecurity.TRANSITION
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> PayloadSecurity.WPA3
            else -> null
        }

    private fun securityName(type: Int): String =
        when (type) {
            SoftApConfiguration.SECURITY_TYPE_OPEN -> "offen"
            SoftApConfiguration.SECURITY_TYPE_WPA2_PSK -> "WPA2-PSK"
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION -> "WPA2/WPA3-Übergang"
            SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> "WPA3-SAE"
            else -> "Typ $type"
        }

    /** Bänder aus den Kanalangaben des Hotspots. `null`, wenn Android keine liefert. */
    private fun bandNames(config: SoftApConfiguration): List<String>? {
        // Kanalangaben gibt es ab API 36. Darunter bleibt das Band unbekannt, statt zu raten.
        if (Build.VERSION.SDK_INT < BAND_INFO_API) return null
        val channels = config.channels
        return (0 until channels.size).map { index ->
            when (channels.keyAt(index)) {
                SoftApConfiguration.BAND_2GHZ -> "2,4 GHz"
                SoftApConfiguration.BAND_5GHZ -> "5 GHz"
                SoftApConfiguration.BAND_6GHZ -> "6 GHz"
                SoftApConfiguration.BAND_60GHZ -> "60 GHz"
                else -> "unbekannt"
            }
        }
    }

    private fun failureOf(reason: Int): HotspotFailure =
        when (reason) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_GENERIC -> HotspotFailure.GENERIC
            WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> HotspotFailure.NO_CHANNEL
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE -> HotspotFailure.INCOMPATIBLE_MODE
            WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED -> HotspotFailure.TETHERING_DISALLOWED
            else -> HotspotFailure.UNKNOWN
        }

    internal companion object {
        private const val BAND_INFO_API = 36

        /**
         * Jede je erhaltene Reservierung, so lange der Prozess lebt. Unter Android 10 ruft `finalize()` einer schon
         * geschlossenen Reservierung erneut `close()` auf und beendet damit den inzwischen neu gestarteten Hotspot
         * desselben Prozesses. Was erreichbar bleibt, wird nie finalisiert.
         */
        val retained = ConcurrentLinkedQueue<WifiManager.LocalOnlyHotspotReservation>()
    }
}
