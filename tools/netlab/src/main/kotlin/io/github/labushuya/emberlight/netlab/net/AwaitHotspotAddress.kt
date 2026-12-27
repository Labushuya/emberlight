package io.github.labushuya.emberlight.netlab.net

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** So lange darf die Hotspot-Schnittstelle brauchen, bis sie eine Adresse hat. */
internal const val ADDRESS_TIMEOUT_MS = 10_000L
internal const val ADDRESS_INTERVAL_MS = 250L

/**
 * Liest die Adresse der Hotspot-Schnittstelle, bis [read] eine liefert. Kurz nach `onStarted` hat die Schnittstelle
 * nicht auf jedem Gerät schon eine. `null` nach Ablauf von [timeoutMs]. Ein Abbruch der Coroutine wird weitergereicht.
 */
internal suspend fun awaitHotspotAddress(
    timeoutMs: Long = ADDRESS_TIMEOUT_MS,
    intervalMs: Long = ADDRESS_INTERVAL_MS,
    read: () -> AddressCandidate?,
): AddressCandidate? =
    withTimeoutOrNull(timeoutMs) {
        var found = read()
        while (found == null) {
            delay(intervalMs)
            found = read()
        }
        found
    }
