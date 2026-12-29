package io.github.labushuya.emberlight.feature.space.run

import android.content.Context
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.labushuya.emberlight.share.server.HostMode
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.server.WifiAddress
import io.github.labushuya.emberlight.share.server.WifiNetworkProvider
import io.github.labushuya.emberlight.share.server.WifiTrust
import io.github.labushuya.emberlight.share.server.WifiVerdict
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.StartProblem
import io.github.labushuya.emberlight.share.space.run.StartResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Ergebnis des Startversuchs. Die Oberfläche zeigt je Fall einen eigenen Text. */
sealed interface StartOutcome {
    /** Der Space läuft, der Dienst ist gestartet. */
    data object Started : StartOutcome

    /** Kein WLAN mit IPv4-Adresse. Der Server kann nicht binden. */
    data object NoWifi : StartOutcome

    /** Das WLAN ist ohne Passwort oder noch nicht bestätigt (ADR 0028). Es ist nichts gestartet. */
    data class WifiCheck(
        val address: WifiAddress,
        val verdict: WifiVerdict,
    ) : StartOutcome

    /** Eine Vorbedingung im Betrieb ist verletzt (zweiter aktiver Space, Speicher, Ende in der Vergangenheit, …). */
    data class Refused(
        val problem: StartProblem,
    ) : StartOutcome

    /** Android hat den Dienst nicht in den Vordergrund gelassen. Der Space ist wieder Entwurf. */
    data object ServiceRefused : StartOutcome
}

/**
 * Startet einen Entwurf (Paket 3.3). Prüft WLAN und Betrieb, setzt den Space auf aktiv und startet den Dienst. Die
 * Einrichtung (Berechtigungen, Akku, Hersteller) prüft die Oberfläche davor. Die Anforderungen an den Dienst prüft er selbst.
 */
class SpaceStarter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val runs: SpaceRunRepository,
        private val storage: StorageProbe,
        private val wifi: WifiNetworkProvider,
        private val trust: WifiTrust,
    ) {
        /**
         * Grund, im vorhandenen WLAN nicht zu starten, sonst `null`. Das erspart den Umweg über den Dienst. Verbindlich prüft
         * der Dienst selbst.
         */
        fun wifiProblem(): StartOutcome? {
            val address = wifi.currentAddress() ?: return StartOutcome.NoWifi
            val verdict = trust.verdict(address)
            return if (verdict == WifiVerdict.Allowed) null else StartOutcome.WifiCheck(address, verdict)
        }

        /** „Ja, mein WLAN“ für das gefragte WLAN. Trifft das Router-Merkmal erst jetzt ein, zählt es mit. */
        fun approveWifi(asked: WifiAddress) {
            val now = wifi.currentAddress()
            val same = now != null && now.connection == asked.connection && now.gateway == asked.gateway
            trust.approve(if (same) checkNotNull(now) else asked)
        }

        fun hasRememberedWifi(): Boolean = trust.hasRemembered()

        fun forgetWifi() = trust.forgetAll()

        suspend fun start(
            id: SpaceId,
            mode: HostMode = HostMode.EXISTING_WIFI,
        ): StartOutcome =
            withContext(Dispatchers.IO) {
                // Der eigene Hotspot braucht kein verbundenes WLAN.
                if (mode == HostMode.EXISTING_WIFI) wifiProblem()?.let { return@withContext it }
                when (val result = runs.start(id, storage.usableBytes())) {
                    is StartResult.Refused -> StartOutcome.Refused(result.problem)
                    is StartResult.Started -> launch(id, resume = false, mode = mode)
                }
            }

        /**
         * Setzt einen aktiven, unterbrochenen Space fort (Paket 3.3, ADR 0017). Der Space bleibt aktiv, auch wenn der Start
         * scheitert. Der Aufruf kommt aus der sichtbaren Oberfläche, deshalb darf der Dienst in den Vordergrund.
         */
        suspend fun resume(
            id: SpaceId,
            mode: HostMode = HostMode.EXISTING_WIFI,
        ): StartOutcome =
            withContext(Dispatchers.IO) {
                if (mode == HostMode.EXISTING_WIFI) wifiProblem()?.let { return@withContext it }
                launch(id, resume = true, mode = mode)
            }

        /** Startet den Dienst. Scheitert er, geht ein frischer Start zurück auf Entwurf, eine Wiederaufnahme bleibt aktiv. */
        private suspend fun launch(
            id: SpaceId,
            resume: Boolean,
            mode: HostMode,
        ): StartOutcome =
            try {
                ContextCompat.startForegroundService(
                    context,
                    SpaceServerService.startIntent(context, id, resume = resume, mode = mode),
                )
                StartOutcome.Started
            } catch (failure: IllegalStateException) {
                if (!resume) runs.abortStart(id)
                StartOutcome.ServiceRefused
            } catch (failure: SecurityException) {
                if (!resume) runs.abortStart(id)
                StartOutcome.ServiceRefused
            }
    }
