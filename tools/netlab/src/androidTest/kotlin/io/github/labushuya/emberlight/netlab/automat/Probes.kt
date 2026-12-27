package io.github.labushuya.emberlight.netlab.automat

import android.Manifest
import android.content.pm.PackageManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import io.github.labushuya.emberlight.netlab.payload.JoinPayload

/** Netzzustand zu einem Zeitpunkt. Nur Art und Ja/Nein, keine Namen und keine Adressen. */
internal data class NetSnapshot(
    val defaultTransport: String,
    val wifi: Boolean,
    val wifiValidated: Boolean,
    val cellular: Boolean,
    val cellularValidated: Boolean,
    /** Standardnetz ist validiert. Ersatz für die Internet-Erreichbarkeit, ohne externe Verbindung (siehe README). */
    val defaultValidated: Boolean,
) {
    fun text(): String =
        "Standardnetz=$defaultTransport; WLAN=${Automat.yesNo(
            wifi,
        )}; WLAN validiert=${Automat.yesNo(wifiValidated)}; " +
            "Mobilfunk=${Automat.yesNo(cellular)}; Mobilfunk validiert=${Automat.yesNo(cellularValidated)}; " +
            "Internet ueber Standardnetz=${Automat.yesNo(defaultValidated)}"
}

internal object NetProbe {
    /**
     * Liest den Netzzustand über NetworkCapabilities. Es entstehen keine Verbindungen nach außen, die Erreichbarkeit
     * ist der Validierungsstatus des Systems.
     */
    @Suppress("DEPRECATION")
    fun snapshot(): NetSnapshot {
        val cm = Automat.connectivity()
        val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        var wifi = false
        var wifiValidated = false
        var cellular = false
        var cellularValidated = false
        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                wifi = true
                wifiValidated = wifiValidated || validated
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                cellular = true
                cellularValidated = cellularValidated || validated
            }
        }
        return NetSnapshot(
            defaultTransport = Automat.transportName(activeCaps),
            wifi = wifi,
            wifiValidated = wifiValidated,
            cellular = cellular,
            cellularValidated = cellularValidated,
            defaultValidated = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
        )
    }
}

/** Ergebnis der Sichtbarkeitsprüfung. Keine Namen, nur Kennzahlen. */
internal data class ScanOutcome(
    val visible: Boolean,
    val secondsUntilVisible: Long?,
    val frequencyMhz: Int?,
    val encryption: String?,
    val freshEntries: Int,
    /** Alle Ergebnisse des letzten Scans, auch veraltete. Nur Diagnose. */
    val totalEntries: Int = 0,
    /** Alter des neuesten Ergebnisses in Sekunden, `null` ohne Ergebnis. */
    val newestAgeSec: Long? = null,
    /** Wie oft `startScan()` ein neues Scan-Kommando angenommen hat. Nur Diagnose. */
    val startedScans: Int = 0,
)

internal object ScanProbe {
    /** Eintrag gilt als frisch, wenn er höchstens so alt ist. Ältere Einträge zählen nicht. */
    private const val FRESH_MICROS = 20_000_000L

    /**
     * Sucht das Ziel in den WLAN-Scans dieses Prozesses, bis [timeoutSec] abgelaufen ist. Fehlt die Standortberechtigung,
     * übernimmt der Test die Shell-Identität nur für die Dauer der Messung.
     */
    @Suppress("DEPRECATION")
    fun run(
        join: JoinPayload,
        timeoutSec: Long,
    ): ScanOutcome {
        val context = Automat.context
        val wifi = checkNotNull(context.getSystemService(WifiManager::class.java))
        val automation = Automat.instrumentation.uiAutomation
        val hasLocation =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        val adopted = !hasLocation
        if (adopted) automation.adoptShellPermissionIdentity()
        try {
            val startedAt = SystemClock.elapsedRealtime()
            val end = startedAt + timeoutSec * 1000
            var startedScans = 0
            var outcome =
                ScanOutcome(
                    visible = false,
                    secondsUntilVisible = null,
                    frequencyMhz = null,
                    encryption = null,
                    freshEntries = 0,
                )
            while (true) {
                startedScans += if (wifi.startScan()) 1 else 0
                val nowMicros = SystemClock.elapsedRealtimeNanos() / 1000
                val fresh = wifi.scanResults.filter { nowMicros - it.timestamp <= FRESH_MICROS }
                val hit = fresh.firstOrNull { it.SSID == join.ssid }
                if (hit != null) {
                    return ScanOutcome(
                        visible = true,
                        secondsUntilVisible = (SystemClock.elapsedRealtime() - startedAt) / 1000,
                        frequencyMhz = hit.frequency,
                        encryption = encryptionOf(hit.capabilities),
                        freshEntries = fresh.size,
                        totalEntries = wifi.scanResults.size,
                        startedScans = startedScans,
                    )
                }
                val all = wifi.scanResults
                val newest = all.maxOfOrNull { it.timestamp }
                outcome =
                    outcome.copy(
                        freshEntries = fresh.size,
                        totalEntries = all.size,
                        newestAgeSec = newest?.let { (nowMicros - it) / 1_000_000 },
                        startedScans = startedScans,
                    )
                if (SystemClock.elapsedRealtime() >= end) return outcome
                SystemClock.sleep(1_000)
            }
        } finally {
            if (adopted) automation.dropShellPermissionIdentity()
        }
    }

    /** Verschlüsselungskennung aus den Capabilities. Nur Schlagworte, keine Netzdaten. */
    fun encryptionOf(capabilities: String): String =
        when {
            capabilities.contains("SAE") && capabilities.contains("PSK") -> "WPA2/WPA3-Übergang"
            capabilities.contains("SAE") -> "WPA3-SAE"
            capabilities.contains("PSK") -> "WPA2-PSK"
            capabilities.contains("WEP") -> "WEP"
            else -> "offen"
        }

    fun bandOf(frequencyMhz: Int): String =
        when (frequencyMhz) {
            in 2400..2500 -> "2,4 GHz"
            in 4900..5900 -> "5 GHz"
            in 5925..7125 -> "6 GHz"
            else -> "unbekannt"
        }
}
