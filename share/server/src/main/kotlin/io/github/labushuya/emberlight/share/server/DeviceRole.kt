package io.github.labushuya.emberlight.share.server

import android.content.Context
import io.github.labushuya.emberlight.share.space.guest.GuestAccessStore

/**
 * Die eine Stelle für „entweder Gastgeber oder Gast, nie beides“. Jeder Weg in einen der beiden Zustände geht hier durch:
 * Anlegen des Laufs ([beginHostStart], Oberfläche und Dienst) und Beitritt ([claimGuest]). Beide prüfen und belegen unter
 * derselben Sperre, ein Wettlauf hat deshalb genau einen Gewinner.
 *
 * Gast ist das Handy, solange ein Beitritt läuft oder ein Zugang gespeichert ist, auch nach dem Ende des Prozesses.
 * Gastgeber ist es, solange der Betrieb nicht ruht, ein Start wartet oder ein Space in der Datenbank aktiv ist
 * (pausiert und unterbrochen eingeschlossen). Nichts wird selbsttätig beendet.
 */
object DeviceRole {
    private var guestClaimed = false
    private var hostStarts = 0

    /** Vor jedem Start eines Laufs. `false`: Das Handy ist Gast. Bei `true` folgt immer [endHostStart]. */
    @Synchronized
    fun beginHostStart(context: Context): Boolean {
        if (guestClaimed || GuestAccessStore.of(context).spaceName() != null) return false
        hostStarts++
        return true
    }

    /** Der Start ist angestoßen. Ab hier zeigen Datenbank und Betrieb, dass ein Space läuft. */
    @Synchronized
    fun endHostStart() {
        if (hostStarts > 0) hostStarts--
    }

    /**
     * Vor jedem Beitritt. `false`: Ein eigener Space läuft, startet, ist pausiert, unterbrochen oder im Nachlauf.
     * [activeSpace] fragt die Datenbank. Bei `true` folgt immer [releaseGuest].
     */
    suspend fun claimGuest(activeSpace: suspend () -> Boolean): Boolean {
        if (!reserveGuest()) return false
        var free = false
        try {
            free = !activeSpace()
        } finally {
            if (!free) releaseGuest()
        }
        return free
    }

    @Synchronized
    fun releaseGuest() {
        guestClaimed = false
    }

    /** Ob gerade ein eigener Betrieb läuft oder startet, ohne Datenbank. */
    @Synchronized
    fun serverBusy(): Boolean =
        hostStarts > 0 ||
            SpaceServerService.runState.value !is RunState.Idle ||
            SpaceServerService.startQueued.value ||
            SpaceServerService.closing.value

    @Synchronized
    private fun reserveGuest(): Boolean {
        if (serverBusy()) return false
        guestClaimed = true
        return true
    }
}
