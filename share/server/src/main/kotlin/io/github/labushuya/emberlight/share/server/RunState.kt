package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.network.HotspotAddress
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.space.SpaceId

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
        /** Adresse des Gastgebers in seinem eigenen Netz. Nur daran lauscht der Server (ADR 0028). */
        val address: HotspotAddress,
        val startedAtMillis: Long,
        /** Geplantes Ende in UTC-Millisekunden, `null` ohne Ende (Debug-Einstieg). */
        val expiresAtMillis: Long?,
        /** `true`, wenn der feste Port belegt war und der Server auf einem neuen läuft. Gäste brauchen dann den neuen QR-Code (Paket 3.4). */
        val addressChanged: Boolean = false,
        /** `true`, wenn die Einladung nach einem Neustart neu entstand, weil das Geheimnis nicht lesbar war (ADR 0018). */
        val inviteRenewed: Boolean = false,
        /** Zugangsdaten des eigenen Hotspots. Geheim. */
        val hotspot: HotspotCredentials,
        /** `true` nach einem Neustart des Hotspots: Alle Gäste müssen neu scannen. */
        val hotspotRestarted: Boolean = false,
        /** Port der TLS-Front für die Gast-App (ADR 0029). `null`: kein sicherer Zugang, also kein Code. */
        val tlsPort: Int? = null,
    ) : RunState

    /**
     * Der eigene Hotspot ist aus: Der Server nimmt keine Anfragen an, der Space bleibt aktiv. Der Gastgeber startet den
     * Hotspot selbst neu. Ein anderes Netz nimmt der Server nie (ADR 0028).
     */
    data class Paused(
        val spaceId: SpaceId,
        val spaceName: String,
        val expiresAtMillis: Long?,
        /** Der letzte Versuch, den Hotspot neu zu starten, ist gescheitert. */
        val hotspotFailure: HotspotFailure? = null,
    ) : RunState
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
