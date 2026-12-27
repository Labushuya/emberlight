package io.github.labushuya.emberlight.netlab.guest

import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.report.AbortReason

/** Auswahl der Verschlüsselung auf dem Gast. [AUTO] richtet sich nach dem Feld `sec` aus dem Code. */
enum class SecurityChoice { AUTO, WPA2, WPA3 }

/** Tatsächlich angefragte Verschlüsselung für den `WifiNetworkSpecifier`. */
enum class RequestedSecurity { WPA2, WPA3 }

/**
 * Gewählte Verbindungsoptionen eines Laufs. [codeSecurity] ist die Angabe aus dem Code, `null` bei älteren Codes.
 * [scanSecurity] ist die Verschlüsselung aus einem frischen eigenen Scan-Treffer, `null` ohne Treffer. Ein Scan-Treffer
 * hat Vorrang vor der Angabe im Code. Reine Daten, damit Auswahl und Text testbar bleiben.
 */
data class ConnectPlan(
    val choice: SecurityChoice,
    val requested: RequestedSecurity,
    val codeSecurity: PayloadSecurity?,
    val scanSecurity: PayloadSecurity?,
    val timeoutSeconds: Int,
) {
    /** Ein Satz für Log und Bericht, ohne Namen und ohne Passwort. */
    fun describe(): String =
        buildString {
            append("Verschlüsselung $choiceLabel, angefragt ${requested.name}, ")
            append("Angabe im Code ${label(codeSecurity)}")
            if (scanSecurity != null) append(", Scan ${label(scanSecurity)}")
            append(", Zeitlimit $timeoutSeconds s")
        }

    /**
     * Grund, warum die angefragte Verschlüsselung auf diesem Gerät nicht geht. `null`, wenn sie geht. Die Angabe
     * [saeSupported] kommt von `WifiManager.isWpa3SaeSupported()` (seit API 29).
     */
    fun unsupportedReason(saeSupported: Boolean): String? =
        if (requested == RequestedSecurity.WPA3 && !saeSupported) {
            "Dieses Gerät meldet kein WPA3-SAE. Bitte von Hand in den WLAN-Einstellungen verbinden."
        } else {
            null
        }

    private val choiceLabel: String
        get() =
            when (choice) {
                SecurityChoice.AUTO -> "Automatisch"
                SecurityChoice.WPA2 -> "WPA2"
                SecurityChoice.WPA3 -> "WPA3"
            }

    private fun label(security: PayloadSecurity?): String =
        when (security) {
            null -> "fehlt"
            PayloadSecurity.WPA2 -> "WPA2"
            PayloadSecurity.TRANSITION -> "WPA2/WPA3-Übergang"
            PayloadSecurity.WPA3 -> "WPA3"
        }

    companion object {
        /** Android 10. Nur hier wird bei Übergangsnetzen auf SAE gewechselt, weil nur dort WPA2 scheitert. */
        const val API_ANDROID_10 = 29

        /**
         * Baut die Optionen. Die Verschlüsselung für [SecurityChoice.AUTO] richtet sich nach [scanSecurity] vor
         * [codeSecurity], siehe [requestedFor].
         */
        fun of(
            choice: SecurityChoice,
            timeoutSeconds: Int,
            codeSecurity: PayloadSecurity?,
            scanSecurity: PayloadSecurity?,
            sdkInt: Int,
        ): ConnectPlan =
            ConnectPlan(
                choice = choice,
                requested = requestedFor(choice, codeSecurity, scanSecurity, sdkInt),
                codeSecurity = codeSecurity,
                scanSecurity = scanSecurity,
                timeoutSeconds = timeoutSeconds,
            )

        /**
         * Feste Wahl gilt ohne Abwägung. [SecurityChoice.AUTO] bestimmt die Verschlüsselung aus dem Netz, das Android
         * tatsächlich zeigt (Scan), sonst aus dem Code:
         * - reines WPA3 ergibt WPA3, auf jeder API-Stufe,
         * - Übergang (WPA2/WPA3) ergibt WPA3 nur auf Android 10, weil dort WPA2 zu diesem Netz nicht verbindet,
         *   ab Android 11 bleibt es bei WPA2 (dort zeigt die Messung WPA2 als zuverlässig),
         * - alles andere, auch unbekannt, ergibt WPA2.
         */
        fun requestedFor(
            choice: SecurityChoice,
            codeSecurity: PayloadSecurity?,
            scanSecurity: PayloadSecurity?,
            sdkInt: Int,
        ): RequestedSecurity =
            when (choice) {
                SecurityChoice.WPA2 -> {
                    RequestedSecurity.WPA2
                }

                SecurityChoice.WPA3 -> {
                    RequestedSecurity.WPA3
                }

                SecurityChoice.AUTO -> {
                    when (scanSecurity ?: codeSecurity) {
                        PayloadSecurity.WPA3 -> {
                            RequestedSecurity.WPA3
                        }

                        PayloadSecurity.TRANSITION -> {
                            if (sdkInt == API_ANDROID_10) RequestedSecurity.WPA3 else RequestedSecurity.WPA2
                        }

                        PayloadSecurity.WPA2, null -> {
                            RequestedSecurity.WPA2
                        }
                    }
                }
            }
    }
}

/** Auswahl des Zeitlimits und Regeln für den Abbruch. */
object GuestOptions {
    /** Zulässige Zeitlimits für den Verbindungsaufbau in Sekunden. */
    val TIMEOUT_OPTIONS_SECONDS: List<Int> = listOf(30, 60, 120)

    const val DEFAULT_TIMEOUT_SECONDS = 60

    /**
     * Toleranz, ab der ein Abbruch als Ablauf des Zeitlimits gilt. Android meldet den Ablauf selbst, meist genau zum
     * Termin. Kleine Abweichungen durch Scheduling sind erlaubt.
     */
    const val TIMEOUT_TOLERANCE_MS = 1_000L

    /**
     * Ordnet einen Abbruch ohne Erfolg dem Zeitlimit zu. Nur wenn die Zeit nahe am Limit liegt, gilt es als
     * Zeitlimit. Eine frühere Absage ist ausdrücklich nicht als Ablehnung belegt.
     */
    fun abortFor(
        elapsedMs: Long,
        limitMs: Long,
    ): AbortReason =
        if (elapsedMs >= limitMs - TIMEOUT_TOLERANCE_MS) AbortReason.TIMEOUT else AbortReason.EARLY_UNAVAILABLE

    fun isAllowedTimeout(seconds: Int): Boolean = seconds in TIMEOUT_OPTIONS_SECONDS
}
