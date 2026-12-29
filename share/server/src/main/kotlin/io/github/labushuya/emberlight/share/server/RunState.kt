package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.space.SpaceId

/** Über welches Netz der Gastgeber den Space anbietet. Die Wahl trifft er beim Start, nie die App von sich aus. */
enum class HostMode {
    EXISTING_WIFI,
    HOTSPOT,
}

/** Der Hotspot ließ sich beim Start nicht öffnen. */
data class HotspotStartFailure(
    val spaceId: SpaceId,
    val failure: HotspotFailure,
)

/** Was der Betrieb gerade tut. Die Oberfläche liest den Stand über [SpaceServerService.runState]. */
sealed interface RunState {
    /** Kein Space läuft. Der Dienst ist beendet oder wartet nicht. */
    data object Idle : RunState

    /** Der Hotspot wird geöffnet, der Server läuft noch nicht. */
    data class Starting(
        val spaceId: SpaceId,
    ) : RunState

    /** Der Server nimmt Anfragen an. */
    data class Running(
        val spaceId: SpaceId,
        val spaceName: String,
        val port: Int,
        val address: WifiAddress,
        val startedAtMillis: Long,
        /** Geplantes Ende in UTC-Millisekunden, `null` ohne Ende (Debug-Einstieg). */
        val expiresAtMillis: Long?,
        /** `true`, wenn der feste Port belegt war und der Server auf einem neuen läuft. Gäste brauchen dann den neuen QR-Code (Paket 3.4). */
        val addressChanged: Boolean = false,
        /** `true`, wenn die Einladung nach einem Neustart neu entstand, weil das Geheimnis nicht lesbar war (ADR 0018). */
        val inviteRenewed: Boolean = false,
        /** Zugangsdaten des eigenen Hotspots, `null` im vorhandenen WLAN. Geheim. */
        val hotspot: HotspotCredentials? = null,
        /** `true` nach einem Neustart des Hotspots: Alle Gäste müssen neu scannen. */
        val hotspotRestarted: Boolean = false,
        /** Der Gastgeber hat beim Hosten im Hotspot sein eigenes WLAN verloren. Nur ein Hinweis. */
        val ownWifiLost: Boolean = false,
        /** Nach dem Verlust des Hotspots ins vorhandene WLAN gewechselt: Alle Gäste müssen neu scannen. */
        val switchedToWifi: Boolean = false,
    ) : RunState

    /**
     * Der Server nimmt keine Anfragen an, der Space bleibt aktiv (ADR 0013, Netz). [cause] sagt, warum.
     * [pendingAddress] ist das neue WLAN, wenn der Gastgeber den Wechsel bestätigen muss.
     */
    data class Paused(
        val spaceId: SpaceId,
        val spaceName: String,
        val cause: PauseCause,
        val expiresAtMillis: Long?,
        val pendingAddress: WifiAddress?,
        /** Der letzte Versuch, den Hotspot neu zu starten, ist gescheitert. */
        val hotspotFailure: HotspotFailure? = null,
        /** Der Wechsel ins vorhandene WLAN ging nicht: keines verbunden. */
        val wifiMissing: Boolean = false,
        /** Urteil über [pendingAddress] im Modus „Vorhandenes WLAN“, sonst `null` (ADR 0028). */
        val wifiVerdict: WifiVerdict? = null,
    ) : RunState
}

/** Grund einer Pause durch das Netz. */
enum class PauseCause {
    /** Das WLAN ist weg. Kommt dasselbe Netz zurück, setzt der Server automatisch fort. */
    NETWORK_LOST,

    /** Ein anderes Netz. Der Gastgeber bestätigt den Wechsel in der App, weil sich die Adresse ändert. */
    NETWORK_CHANGED,

    /** Der eigene Hotspot ist aus. Der Gastgeber startet ihn selbst neu. */
    HOTSPOT_LOST,
}

/**
 * Wird vor jeder Anfrage gefragt (ADR 0017, Ablauf). Ist der Space beendet, durch Ablauf oder durch den Gastgeber, antwortet
 * der Server mit `410` (`space_closed`) und meldet das Ende an den Betrieb. Die Zugriffsprüfung bleibt davon unberührt.
 */
interface SpaceClosure {
    /** `true`, wenn der Space abgelaufen ist. Die Abfrage ist billig und blockiert nicht. */
    fun isClosed(): Boolean

    /** Eine Anfrage hat den abgelaufenen Space erreicht. Der Aufruf kehrt sofort zurück. */
    fun onClosedRequest()

    /**
     * Zeitpunkt des Endes in Epoch-Millisekunden (UTC) für die Antwort `410` (`endedAt`, Nachtrag ADR 0014). `null`, wenn
     * er nicht bekannt ist. Die Antwort lässt das Feld dann weg.
     */
    fun endedAtMillis(): Long? = null

    companion object {
        /** Ohne Ende: der Server lehnt nie wegen des Ablaufs ab. */
        val Open: SpaceClosure =
            object : SpaceClosure {
                override fun isClosed(): Boolean = false

                override fun onClosedRequest() {}
            }
    }
}
