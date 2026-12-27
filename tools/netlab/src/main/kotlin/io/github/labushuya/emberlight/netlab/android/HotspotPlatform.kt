package io.github.labushuya.emberlight.netlab.android

import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.report.HotspotFailure

/** Zugangsdaten einer Reservation, so wie Android sie meldet. */
internal data class HotspotConfig(
    val ssid: String?,
    val passphrase: String?,
    val securityType: String?,
    val bands: List<String>?,
    val security: PayloadSecurity?,
)

/** Ein laufender Hotspot. [config] liest jedes Mal aus der Reservation. */
internal interface HotspotReservation {
    fun config(): HotspotConfig

    fun close()
}

internal interface HotspotCallback {
    fun onStarted(reservation: HotspotReservation)

    fun onFailed(failure: HotspotFailure)

    fun onStopped()
}

/** Schmale Naht zu `startLocalOnlyHotspot`, damit die Abläufe in [HotspotHost] ohne Gerät testbar bleiben. */
internal fun interface HotspotPlatform {
    fun start(callback: HotspotCallback)
}
