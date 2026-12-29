package io.github.labushuya.emberlight.feature.space.run

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.labushuya.emberlight.share.server.HostMode
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.space.SpaceId
import javax.inject.Inject

/**
 * Befehle der Oberfläche an den laufenden Dienst: Ende und Bestätigung eines neuen WLAN. Das Ende aus der
 * Benachrichtigung geht nie direkt, sondern über die App mit Bestätigung (Paket 3.3).
 */
class SpaceRunController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /** Beendet den laufenden oder unterbrochenen Space. Die Bestätigung hat die Oberfläche schon eingeholt. */
        fun end() {
            context.startService(SpaceServerService.stopIntent(context))
        }

        /**
         * Bricht den wartenden Start im Nachlauf ab (ADR 0017, Nachtrag 22.10.2026). Der Auftrag ist derselbe wie beim Beenden.
         * Der Dienst unterscheidet am Zustand: Wartet ein Start, wird er abgebrochen. Läuft inzwischen ein Space oder ist er
         * unterbrochen, wird er beendet.
         */
        fun cancelQueuedStart() {
            context.startService(SpaceServerService.stopIntent(context))
        }

        /** Die beim letzten Start gewählte Netzart. */
        fun savedMode(spaceId: SpaceId): HostMode = SpaceServerService.savedMode(context, spaceId)

        /** Startet den verlorenen Hotspot neu. */
        fun restartHotspot() {
            context.startService(SpaceServerService.restartHotspotIntent(context))
        }

        /** Führt den Space ohne Hotspot im vorhandenen WLAN weiter. */
        fun switchToWifi() {
            context.startService(SpaceServerService.switchToWifiIntent(context))
        }

        /** Führt den im WLAN pausierten Space im eigenen Hotspot weiter. */
        fun switchToHotspot() {
            context.startService(SpaceServerService.switchToHotspotIntent(context))
        }

        /** Bricht den laufenden Hotspot-Start ab. */
        fun cancelHotspotStart() {
            context.startService(SpaceServerService.cancelStartIntent(context))
        }

        /** Bestätigt den Wechsel in ein neues WLAN. Der Server bindet dann an die neue Adresse. */
        fun confirmNetwork() {
            context.startService(SpaceServerService.confirmNetworkIntent(context))
        }

        /** Quittiert den Hinweis zur automatisch erneuerten Einladung. Nur aufrufen, solange ein Server läuft. */
        fun acknowledgeInvite() {
            context.startService(SpaceServerService.inviteSettledIntent(context))
        }

        /** Verlängert den laufenden Space auf eine neue Endzeit. Die Prüfung und das Speichern macht der Dienst (Paket 3.6a). */
        fun extend(
            spaceId: SpaceId,
            endsAtMillis: Long,
        ) {
            context.startService(SpaceServerService.extendIntent(context, spaceId, endsAtMillis))
        }

        /**
         * Schließt einen Space ab, dessen Frist um ist, während kein Server läuft. Die Oberfläche ruft das nur, wenn die Frist
         * nach der Uhr schon erreicht ist. Der Dienst prüft die Frist selbst noch einmal.
         */
        fun expire() {
            context.startService(SpaceServerService.expireIntent(context))
        }
    }
