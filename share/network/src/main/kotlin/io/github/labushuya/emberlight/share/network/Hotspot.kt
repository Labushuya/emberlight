package io.github.labushuya.emberlight.share.network

import kotlinx.coroutines.flow.StateFlow

/** Verschlüsselung des Hotspots, so wie Android sie meldet. [UNKNOWN]: Das Gerät verrät das Verfahren nicht. */
enum class HotspotEncryption {
    UNKNOWN,
    WPA2,
    WPA3,
    WPA2_WPA3,
}

/**
 * Zugangsdaten des laufenden Hotspots. Sie sind geheim: nie loggen, nie in Benachrichtigungen, nie speichern.
 * [toString] nennt deshalb keine Werte.
 */
class HotspotCredentials(
    val ssid: String,
    val passphrase: String,
    val encryption: HotspotEncryption,
) {
    override fun toString(): String = "HotspotCredentials(***)"
}

/** Adresse des Gastgebers in seinem Hotspot. */
data class HotspotAddress(
    val interfaceName: String,
    val ipv4: String,
    val prefixLength: Int,
)

/** Warum der Hotspot nicht läuft. Die Texte dazu stehen in `strings.xml`. */
enum class HotspotFailure {
    NO_CHANNEL,
    INCOMPATIBLE_MODE,
    TETHERING_DISALLOWED,
    PERMISSION_DENIED,
    ALREADY_ACTIVE,
    UNSUPPORTED,
    NO_ADDRESS,
    TIMEOUT,
    GENERIC,
}

/** Zustand des Hotspots. */
sealed interface HotspotState {
    data object Off : HotspotState

    data object Starting : HotspotState

    data class Running(
        val credentials: HotspotCredentials,
        val address: HotspotAddress,
    ) : HotspotState

    data class Failed(
        val failure: HotspotFailure,
    ) : HotspotState

    /** Der Hotspot lief und ist ohne eigenen Stopp verschwunden. */
    data object Lost : HotspotState
}

/** Der Hotspot für den Betrieb. */
interface Hotspot {
    val state: StateFlow<HotspotState>

    /**
     * Startet den Hotspot (ein laufender wird vorher beendet) und wartet begrenzt auf Zugangsdaten und Adresse. Liefert
     * [HotspotState.Running] oder [HotspotState.Failed]. Ein Abbruch beendet den Hotspot und wird weitergereicht.
     */
    suspend fun start(): HotspotState

    /** Beendet den Hotspot. Ohne laufenden Hotspot ohne Wirkung. */
    fun stop()
}
