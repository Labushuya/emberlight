package io.github.labushuya.emberlight.netlab.guest

import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.report.TargetVisibility
import io.github.labushuya.emberlight.netlab.report.VisibilityState

/**
 * Ein Scan-Eintrag des Zielnetzes. Ohne Name und ohne BSSID: nur die Felder, die die Auswertung braucht. Andere Netze
 * verlassen die Android-Seite gar nicht erst.
 */
data class TargetScanEntry(
    val frequencyMhz: Int,
    val capabilities: String,
    val ageMs: Long,
)

/** Ergebnis einer einzelnen Abfrage der Scan-Ergebnisse. */
sealed interface ScanReading {
    /**
     * Scan-Ergebnisse liegen vor. [hasFresh] sagt, ob überhaupt ein aktueller Eintrag da ist (irgendein Netz). [targets]
     * sind die aktuellen Einträge des Zielnetzes.
     */
    data class Readable(
        val hasFresh: Boolean,
        val targets: List<TargetScanEntry>,
    ) : ScanReading

    /** Nicht auswertbar, mit Grund in Klartext (z. B. fehlende Berechtigung). */
    data class NotReadable(
        val reason: String,
    ) : ScanReading
}

/**
 * Sammelt die Abfragen während der Suche und bildet daraus das Ergebnis. Ein Eintrag zählt nur, wenn er aktuell ist.
 * Veraltete Scan-Ergebnisse dürfen das Netz nicht als sichtbar markieren.
 */
class TargetVisibilityTracker {
    private var firstSeenMs: Long? = null
    private var band: String? = null
    private var security: String? = null
    private var readable = false
    private var lastReason: String? = null

    fun onReading(
        reading: ScanReading,
        elapsedMs: Long,
    ) {
        when (reading) {
            is ScanReading.NotReadable -> {
                lastReason = reading.reason
            }

            is ScanReading.Readable -> {
                if (!reading.hasFresh) {
                    lastReason = WifiScanRules.NO_FRESH_RESULTS
                    return
                }
                readable = true
                // Veraltete Treffer zählen nicht, auch wenn die Android-Seite sie schon ausgefiltert hat.
                val first =
                    reading.targets.firstOrNull { it.ageMs in 0..WifiScanRules.MAX_SCAN_AGE_MS } ?: return
                if (firstSeenMs == null) {
                    firstSeenMs = elapsedMs
                    band = WifiScanRules.bandOf(first.frequencyMhz)
                    security = WifiScanRules.securityOf(first.capabilities)
                }
            }
        }
    }

    /** Ergebnis nach Ende der Suche. [observedMs] ist die Zeit, in der beobachtet wurde. */
    fun result(observedMs: Long): TargetVisibility =
        when {
            firstSeenMs != null -> {
                TargetVisibility(VisibilityState.VISIBLE, firstSeenMs, observedMs, band, security, reason = null)
            }

            readable -> {
                TargetVisibility(VisibilityState.NOT_VISIBLE, null, observedMs, null, null, reason = null)
            }

            else -> {
                TargetVisibility(
                    VisibilityState.NOT_EVALUABLE,
                    null,
                    observedMs,
                    null,
                    null,
                    reason = lastReason ?: WifiScanRules.NO_FRESH_RESULTS,
                )
            }
        }
}

/** Reine Regeln für Scan-Auswertung: Band, Verschlüsselung, Alter und Text für Log und Bericht. */
object WifiScanRules {
    /** Ältere Scan-Ergebnisse gelten nicht als aktuell. */
    const val MAX_SCAN_AGE_MS = 30_000L

    const val NO_FRESH_RESULTS = "keine aktuellen Scan-Ergebnisse"

    /** Band aus der Mittenfrequenz. `null`, wenn sie in kein bekanntes Band fällt. */
    fun bandOf(frequencyMhz: Int): String? =
        when (frequencyMhz) {
            in 2400..2500 -> "2,4 GHz"
            in 4900..5900 -> "5 GHz"
            in 5925..7125 -> "6 GHz"
            else -> null
        }

    /**
     * Verschlüsselung für die Anfrage aus einer frischen Abfrage. `null`, wenn kein aktueller Treffer des Zielnetzes
     * vorliegt oder der Capability-Text keine passende Art zeigt.
     */
    fun freshPayloadSecurity(reading: ScanReading): PayloadSecurity? {
        val readable = reading as? ScanReading.Readable ?: return null
        val fresh = readable.targets.firstOrNull { it.ageMs in 0..MAX_SCAN_AGE_MS } ?: return null
        return payloadSecurityOf(fresh.capabilities)
    }

    /** Art für den Code und die Anfrage. Enterprise (EAP) und unbekannte Texte ergeben `null`, damit nichts geraten wird. */
    fun payloadSecurityOf(capabilities: String): PayloadSecurity? {
        val caps = capabilities.uppercase()
        return when {
            "EAP" in caps -> null
            "SAE" in caps && ("PSK" in caps || "WPA2" in caps) -> PayloadSecurity.TRANSITION
            "SAE" in caps -> PayloadSecurity.WPA3
            "PSK" in caps || "WPA2" in caps || "RSN" in caps -> PayloadSecurity.WPA2
            else -> null
        }
    }

    /**
     * Verschlüsselungsart aus dem Capability-Text eines Scan-Eintrags. Der Übergang (SAE zusammen mit PSK oder WPA2) wird
     * als eigene Art ausgewiesen, damit er nicht als reines WPA3 erscheint.
     */
    fun securityOf(capabilities: String): String {
        val caps = capabilities.uppercase()
        return when {
            "SAE" in caps && ("PSK" in caps || "WPA2" in caps) -> "WPA2/WPA3-Übergang"
            "SAE" in caps -> "WPA3"
            "EAP" in caps -> "Enterprise (EAP)"
            "OWE" in caps -> "OWE"
            "WPA2" in caps || "RSN" in caps -> "WPA2"
            "WPA" in caps -> "WPA"
            "WEP" in caps -> "WEP"
            else -> "offen"
        }
    }

    /**
     * Ein Satz für Log und Bericht. Nennt weder Namen noch BSSID. Die Sekundenangabe ist ganzzahlig.
     */
    fun summary(visibility: TargetVisibility): String =
        when (visibility.state) {
            VisibilityState.VISIBLE -> {
                "ja, nach ${(visibility.firstSeenMs ?: 0L) / 1000} s, Band ${visibility.band ?: "unbekannt"}, " +
                    "Verschlüsselung ${visibility.security ?: "unbekannt"}"
            }

            VisibilityState.NOT_VISIBLE -> {
                "nein, ${visibility.observedMs / 1000} s beobachtet"
            }

            VisibilityState.NOT_EVALUABLE -> {
                "nicht auswertbar, ${visibility.reason ?: "Grund unbekannt"}"
            }
        }
}
