package io.github.labushuya.emberlight.netlab.android

import android.Manifest
import android.content.Context
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import io.github.labushuya.emberlight.netlab.guest.ScanReading
import io.github.labushuya.emberlight.netlab.guest.TargetScanEntry
import io.github.labushuya.emberlight.netlab.guest.WifiScanRules

/**
 * Liest während der Suche die WLAN-Scan-Ergebnisse aus und filtert auf das Zielnetz (Funktion C4). Nutzt nur Rechte,
 * die schon erteilt sind. Ohne Berechtigung fragt Netlab nicht nach, sondern meldet „nicht auswertbar“.
 *
 * Andere Netze verlassen diese Funktion nicht: Der Filter passiert vor jeder weiteren Verarbeitung.
 */
internal class TargetScanner(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val wifi: WifiManager? = appContext.getSystemService(WifiManager::class.java)
    private val location: LocationManager? = appContext.getSystemService(LocationManager::class.java)
    private var lastScanRequestMs = 0L

    /**
     * Bittet das System um einen neuen Scan. Das ist ab Android 9 gedrosselt, deshalb höchstens alle 30 Sekunden. Das
     * Ergebnis ist unwichtig, geprüft wird später über die Scan-Ergebnisse. `startScan` ist seit API 28 veraltet, bleibt
     * aber bis heute die einzige Möglichkeit für eine Vordergrund-App.
     */
    @Suppress("DEPRECATION")
    fun requestScan() {
        val manager = wifi ?: return
        val now = SystemClock.elapsedRealtime()
        if (lastScanRequestMs != 0L && now - lastScanRequestMs < SCAN_REQUEST_INTERVAL_MS) return
        lastScanRequestMs = now
        runCatching { manager.startScan() }
    }

    /** Eine Abfrage. Der Name des Zielnetzes wird nur zum Filtern benutzt und nirgends gespeichert. */
    @Suppress("DEPRECATION")
    fun read(ssid: String): ScanReading {
        val manager = wifi ?: return ScanReading.NotReadable("WLAN-Dienst fehlt")
        if (!hasScanPermission()) return ScanReading.NotReadable("Berechtigung fehlt")
        if (!manager.isWifiEnabled) return ScanReading.NotReadable("WLAN ist aus")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
            location?.isLocationEnabled == false
        ) {
            return ScanReading.NotReadable("Standortdienst ist aus")
        }
        val results =
            try {
                manager.scanResults
            } catch (_: SecurityException) {
                return ScanReading.NotReadable("Abfrage von Android verweigert")
            }
        val nowUs = SystemClock.elapsedRealtimeNanos() / 1_000L
        val fresh =
            results.filter { result ->
                val ageMs = (nowUs - result.timestamp) / 1_000L
                ageMs in 0..WifiScanRules.MAX_SCAN_AGE_MS
            }
        val targets =
            fresh
                .filter { it.SSID == ssid }
                .map { result ->
                    TargetScanEntry(
                        frequencyMhz = result.frequency,
                        capabilities = result.capabilities.orEmpty(),
                        ageMs = (nowUs - result.timestamp) / 1_000L,
                    )
                }
        return ScanReading.Readable(hasFresh = fresh.isNotEmpty(), targets = targets)
    }

    /** Vorhandene Rechte: Standort bis API 32, ab API 33 zusätzlich WLAN-Geräte in der Nähe. */
    private fun hasScanPermission(): Boolean {
        val fine = DeviceProbe.hasPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = DeviceProbe.hasPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION)
        val nearby =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                DeviceProbe.hasPermission(appContext, NEARBY_WIFI)
        return fine || coarse || nearby
    }

    private companion object {
        const val SCAN_REQUEST_INTERVAL_MS = 30_000L
        const val NEARBY_WIFI = "android.permission.NEARBY_WIFI_DEVICES"
    }
}
