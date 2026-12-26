package io.github.labushuya.emberlight.netlab.guest

import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.report.AbortReason

/** Auswahl der Verschlüsselung auf dem Gast. [AUTO] richtet sich nach dem Feld `sec` aus dem Code. */
enum class SecurityChoice { AUTO, WPA2, WPA3 }

/** Tatsächlich angefragte Verschlüsselung für den `WifiNetworkSpecifier`. */
enum class RequestedSecurity { WPA2, WPA3 }

/**
 * Gewählte Verbindungsoptionen eines Laufs. [codeSecurity] ist die Angabe aus dem Code, `null` bei älteren Codes.
 * Reine Daten, damit Auswahl und Text testbar bleiben.
 */
data class ConnectPlan(
    val choice: SecurityChoice,
    val requested: RequestedSecurity,
    val codeSecurity: PayloadSecurity?,
    val timeoutSeconds: Int,
) {
    /** Ein Satz für Log und Bericht, ohne Namen und ohne Passwort. */
    fun describe(): String =
        "Verschlüsselung $choiceLabel, angefragt ${requested.name}, " +
            "Angabe im Code ${codeLabel(codeSecurity)}, Zeitlimit $timeoutSeconds s"

    private val choiceLabel: String
        get() =
            when (choice) {
                SecurityChoice.AUTO -> "Automatisch"
                SecurityChoice.WPA2 -> "WPA2"
                SecurityChoice.WPA3 -> "WPA3"
            }

    private fun codeLabel(security: PayloadSecurity?): String =
        when (security) {
            null -> "fehlt"
            PayloadSecurity.WPA2 -> "WPA2"
            PayloadSecurity.TRANSITION -> "WPA2/WPA3-Übergang"
            PayloadSecurity.WPA3 -> "WPA3"
        }

    companion object {
        /** Baut die Optionen. Bei [SecurityChoice.AUTO] gilt: WPA3 nur, wenn der Code WPA3 angibt. Sonst WPA2. */
        fun of(
            choice: SecurityChoice,
            timeoutSeconds: Int,
            codeSecurity: PayloadSecurity?,
        ): ConnectPlan =
            ConnectPlan(
                choice = choice,
                requested = requestedFor(choice, codeSecurity),
                codeSecurity = codeSecurity,
                timeoutSeconds = timeoutSeconds,
            )

        /**
         * Übergang (WPA2/WPA3) bleibt vorerst bei WPA2, so ist es vorgegeben. Ob das Netz damit verbindet, zeigt erst die
         * Messung.
         */
        fun requestedFor(
            choice: SecurityChoice,
            codeSecurity: PayloadSecurity?,
        ): RequestedSecurity =
            when (choice) {
                SecurityChoice.WPA2 -> {
                    RequestedSecurity.WPA2
                }

                SecurityChoice.WPA3 -> {
                    RequestedSecurity.WPA3
                }

                SecurityChoice.AUTO -> {
                    if (codeSecurity == PayloadSecurity.WPA3) RequestedSecurity.WPA3 else RequestedSecurity.WPA2
                }
            }
    }
}

/** Auswahl des Zeitlimits und Regeln für den Abbruch. */
object GuestOptions {
    /** Zulässige Zeitlimits für den Verbindungsaufbau in Sekunden. */
    val TIMEOUT_OPTIONS_SECONDS: List<Int> = listOf(30, 60, 120)

    const val DEFAULT_TIMEOUT_SECONDS = 30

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
