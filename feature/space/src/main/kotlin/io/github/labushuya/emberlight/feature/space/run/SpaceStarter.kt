package io.github.labushuya.emberlight.feature.space.run

import android.content.Context
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.labushuya.emberlight.share.server.DeviceRole
import io.github.labushuya.emberlight.share.server.SpaceServerService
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

    /** Eine Vorbedingung im Betrieb ist verletzt (zweiter aktiver Space, Speicher, Ende in der Vergangenheit, …). */
    data class Refused(
        val problem: StartProblem,
    ) : StartOutcome

    /** Das Handy ist Gast in einem anderen Space. Nichts wurde geändert. */
    data object GuestActive : StartOutcome

    /** Android hat den Dienst nicht in den Vordergrund gelassen. Der Space ist wieder Entwurf. */
    data object ServiceRefused : StartOutcome
}

/**
 * Startet einen Entwurf (Paket 3.3). Prüft den Betrieb, setzt den Space auf aktiv und startet den Dienst, der den eigenen
 * Hotspot öffnet (ADR 0028). Die Einrichtung (Berechtigungen, Akku, Hersteller) prüft die Oberfläche davor. Die
 * Anforderungen an den Dienst prüft er selbst.
 */
class SpaceStarter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val runs: SpaceRunRepository,
        private val storage: StorageProbe,
    ) {
        suspend fun start(id: SpaceId): StartOutcome =
            asHost {
                when (val result = runs.start(id, storage.usableBytes())) {
                    is StartResult.Refused -> StartOutcome.Refused(result.problem)
                    is StartResult.Started -> launch(id, resume = false)
                }
            }

        /**
         * Setzt einen aktiven, unterbrochenen Space fort (Paket 3.3, ADR 0017). Der Space bleibt aktiv, auch wenn der Start
         * scheitert. Der Aufruf kommt aus der sichtbaren Oberfläche, deshalb darf der Dienst in den Vordergrund.
         */
        suspend fun resume(id: SpaceId): StartOutcome = asHost { launch(id, resume = true) }

        /** Jeder Start geht durch die Sperre Gastgeber oder Gast ([DeviceRole]). */
        private suspend fun asHost(start: suspend () -> StartOutcome): StartOutcome =
            withContext(Dispatchers.IO) {
                if (!DeviceRole.beginHostStart(context)) {
                    StartOutcome.GuestActive
                } else {
                    try {
                        start()
                    } finally {
                        DeviceRole.endHostStart()
                    }
                }
            }

        /** Startet den Dienst. Scheitert er, geht ein frischer Start zurück auf Entwurf, eine Wiederaufnahme bleibt aktiv. */
        private suspend fun launch(
            id: SpaceId,
            resume: Boolean,
        ): StartOutcome =
            try {
                ContextCompat.startForegroundService(
                    context,
                    SpaceServerService.startIntent(context, id, resume = resume),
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
