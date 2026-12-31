package io.github.labushuya.emberlight.feature.space.setup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.labushuya.emberlight.feature.space.run.SpaceStarter
import io.github.labushuya.emberlight.feature.space.run.StartOutcome
import io.github.labushuya.emberlight.share.space.SpaceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Zustand der Einrichtung. [outcome] ist ein Fehler des letzten Startversuchs, bis die Oberfläche ihn zeigt. */
data class SpaceSetupUiState(
    val items: List<SetupItem> = emptyList(),
    val gate: StartGate = StartGate(blocked = true, recommendedOpen = emptyList()),
    val starting: Boolean = false,
    val outcome: StartOutcome? = null,
    /** `false`: Das Handy kann keinen eigenen Hotspot öffnen, Spaces gehen darauf nicht (ADR 0028). */
    val hotspotSupported: Boolean = true,
)

/**
 * Einrichtung eines Space (Mockup Abschnitt 3). Die Punkte werden bei jedem Zurückkehren neu geprüft ([refresh]). Der Start
 * prüft die Vorbedingungen des Betriebs, die Einrichtung hat die Oberfläche vorher geprüft.
 */
@HiltViewModel
class SpaceSetupViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val starter: SpaceStarter,
        /** Speicher der Einrichtung. Die Oberfläche baut daraus die Umgebung für [refresh]. */
        val store: SetupStore,
    ) : ViewModel() {
        /** Der Entwurf, zu dem die Einrichtung gehört. Ungültige Kennungen gelten als nicht gesetzt. */
        val spaceId: SpaceId? = savedStateHandle.get<String>(ARG_ID)?.let { SpaceId.parse(it) }

        /** `true`, wenn die Einrichtung vor dem Start steht und der Start-Knopf erscheint. */
        val startMode: Boolean = savedStateHandle.get<Boolean>(ARG_START) ?: false

        private val mutableState = MutableStateFlow(SpaceSetupUiState())
        val state: StateFlow<SpaceSetupUiState> = mutableState.asStateFlow()

        /** Prüft alle Punkte neu. Die Oberfläche ruft das bei jedem Zurückkehren in den Bildschirm auf. */
        fun refresh(env: SetupEnvironment) {
            forgetDenialsOfGrantedPermissions(env)
            val supported = env.hotspotSupported
            val items = if (supported) SetupChecks.items(env) else emptyList()
            val gate = SetupChecks.gate(items)
            mutableState.update {
                it.copy(
                    items = items,
                    gate = gate.copy(blocked = gate.blocked || !supported),
                    hotspotSupported = supported,
                )
            }
        }

        /** Speichert die Selbstbestätigung der Hersteller-Freigabe. Danach ist [refresh] nötig. */
        fun confirmOem(confirmed: Boolean) {
            store.setOemConfirmed(confirmed)
        }

        /**
         * Hält die Antwort des Systems auf eine Anfrage fest, erst nach dem Rückruf der Anfrage.
         * Erteilt löscht eine frühere Ablehnung, abgelehnt merkt sie sich. Der Start des Dialogs zählt nicht.
         */
        fun recordResult(
            permission: String,
            granted: Boolean,
        ) {
            if (granted) store.clearDenied(permission) else store.markDenied(permission)
        }

        /** Erteilte Berechtigungen haben keine gültige Ablehnung mehr, etwa nach Erteilung in den Einstellungen. */
        private fun forgetDenialsOfGrantedPermissions(env: SetupEnvironment) {
            if (env.notificationsGranted) store.clearDenied(SetupPermissions.NOTIFICATIONS)
            if (env.localNetworkGranted) store.clearDenied(SetupPermissions.LOCAL_NETWORK)
            if (env.hotspotPermissionGranted) store.clearDenied(SetupPermissions.hotspot(env.sdkInt).first())
        }

        /** Startet den Space. Bei Erfolg ruft [onStarted] auf, bei Fehlern bleibt der Grund im Zustand. */
        fun start(onStarted: () -> Unit) {
            val id = spaceId ?: return
            if (mutableState.value.starting) return
            viewModelScope.launch {
                mutableState.update { it.copy(starting = true, outcome = null) }
                val outcome = starter.start(id)
                mutableState.update {
                    it.copy(
                        starting = false,
                        outcome = outcome.takeUnless { it is StartOutcome.Started },
                    )
                }
                if (outcome is StartOutcome.Started) onStarted()
            }
        }

        /** Die Oberfläche hat den Fehler gezeigt. */
        fun dismissOutcome() {
            mutableState.update { it.copy(outcome = null) }
        }

        private companion object {
            const val ARG_ID = "id"
            const val ARG_START = "startMode"
        }
    }
