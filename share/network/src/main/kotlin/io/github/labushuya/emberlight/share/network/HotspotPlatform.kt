package io.github.labushuya.emberlight.share.network

/** Eine Reservierung des Systems. */
interface HotspotReservation {
    /** Zugangsdaten, `null` wenn Android keine brauchbaren meldet (auch bei einem offenen Netz). */
    fun credentials(): HotspotCredentials?

    fun close()
}

interface HotspotCallback {
    fun onStarted(reservation: HotspotReservation)

    fun onFailed(failure: HotspotFailure)

    fun onStopped()
}

/** Schmale Naht zu `startLocalOnlyHotspot`, damit die Abläufe ohne Gerät testbar bleiben. */
fun interface HotspotPlatform {
    fun start(callback: HotspotCallback)
}

/** Eine IPv4-Adresse einer aktiven Netzschnittstelle. */
data class InterfaceAddress4(
    val interfaceName: String,
    val ipv4: String,
    val prefixLength: Int,
)

/** Blick auf die Netzschnittstellen des Geräts. */
interface InterfaceSource {
    /** Alle IPv4-Adressen aktiver Schnittstellen, `null` wenn sie gerade nicht lesbar sind. */
    fun addresses(): List<InterfaceAddress4>?

    /** Adressen der Netze mit Internet-Fähigkeit (Heim-WLAN, Mobilfunk, VPN). Sie gehören nie zum Hotspot. */
    fun internetAddresses(): Set<String>
}
