package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.flow.StateFlow

/** Verschlüsselung des Hotspots laut QR-Code. [UNKNOWN]: Der Gastgeber kennt sie nicht (Android 10). */
enum class WifiSecurity {
    UNKNOWN,
    WPA2,
    WPA3,
    TRANSITION,
}

/** Meldungen zu einer WLAN-Anfrage. */
sealed interface WifiEvent {
    /** Verbunden. Jeder Zugriff läuft über [network]. */
    class Available(
        val network: BoundNetwork,
    ) : WifiEvent

    /** Die Verbindung ist weg. */
    data object Lost : WifiEvent

    /** Nicht zustande gekommen: Zeit um, abgelehnt oder Netz nicht gefunden. Android nennt keinen Grund. */
    data object Unavailable : WifiEvent
}

/** Der Rand zum WLAN des Geräts. Die App setzt ihn um, Tests ersetzen ihn. */
interface GuestWifi {
    val wpa3Supported: Boolean

    /** Ob das WLAN eingeschaltet ist. */
    val enabled: StateFlow<Boolean>

    /**
     * Fragt genau eine Verbindung an. Die Anfrage gilt, bis das Ergebnis geschlossen wird, das muss immer geschehen.
     * [onEvent] darf von jedem Thread kommen.
     */
    fun request(
        ssid: String,
        passphrase: String,
        wpa3: Boolean,
        timeoutMillis: Int,
        onEvent: (WifiEvent) -> Unit,
    ): AutoCloseable
}

private const val LAST_SDK_WPA3_FIRST = 29

/**
 * Reihenfolge der Versuche, `true` steht für WPA3. Meldet der Gastgeber den Übergang, nimmt Android 10 zuerst WPA3
 * (gemessen), neuere Geräte zuerst WPA2. Leer heißt: Dieses Gerät kann das Netz nicht.
 */
fun wifiAttempts(
    security: WifiSecurity,
    sdk: Int,
    wpa3Supported: Boolean,
): List<Boolean> {
    val order =
        when (security) {
            WifiSecurity.WPA3 -> listOf(true)
            WifiSecurity.TRANSITION -> if (sdk <= LAST_SDK_WPA3_FIRST) listOf(true, false) else listOf(false, true)
            WifiSecurity.WPA2 -> listOf(false)
            WifiSecurity.UNKNOWN -> listOf(false, true)
        }
    return order.filter { wpa3Supported || !it }
}
