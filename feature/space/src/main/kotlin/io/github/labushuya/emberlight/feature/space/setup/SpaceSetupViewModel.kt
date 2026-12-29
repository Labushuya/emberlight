package io.github.labushuya.emberlight.feature.space.setup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.labushuya.emberlight.feature.space.run.SpaceStarter
import io.github.labushuya.emberlight.feature.space.run.StartOutcome
import io.github.labushuya.emberlight.share.server.HostMode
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
    /** Gewählte Netzart. Der Hotspot ist der Standard (PLAN-M4). */
    val mode: HostMode = HostMode.HOTSPOT,
    val hotspotSupported: Boolean = true,
    /** Es gibt bestätigte WLANs, die sich wieder vergessen lassen. */
    val rememberedWifi: Boolean = false,
    /** Gerade vergessen, für die Rückmeldung. */
    val wifiForgotten: Boolean = false,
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

        private var environment: SetupEnvironment? = null

        /** Die ausdrückliche Wahl des Gastgebers, `null` solange er nicht gewählt hat. */
        private var chosen: HostMode? = null

        /** Prüft alle Punkte neu. Die Oberfläche ruft das bei jedem Zurückkehren in den Bildschirm auf. */
        fun refresh(env: SetupEnvironment) {
            environment = env
            val supported = env.hotspotSupported
            val mode =
                if (supported) chosen ?: HostMode.HOTSPOT else HostMode.EXISTING_WIFI
            // Ohne Start-Knopf geht es nur um die Einrichtung eines laufenden Space, ohne Netzwahl.
            val items = SetupChecks.items(env, if (startMode) mode else HostMode.EXISTING_WIFI)
            mutableState.update {
                it.copy(
                    items = items,
                    gate = SetupChecks.gate(items),
                    mode = mode,
                    hotspotSupported = supported,
                    rememberedWifi = starter.hasRememberedWifi(),
                )
            }
        }

        fun selectMode(mode: HostMode) {
            chosen = mode
            mutableState.update { it.copy(mode = mode) }
            environment?.let(::refresh)
        }

        /** Speichert die Selbstbestätigung der Hersteller-Freigabe. Danach ist [refresh] nötig. */
        fun confirmOem(confirmed: Boolean) {
            store.setOemConfirmed(confirmed)
        }

        /** Merkt, dass eine Berechtigung angefragt wurde. Ohne das ließe sich „dauerhaft abgelehnt“ nicht erkennen. */
        fun markAsked(permission: String) {
            store.markAsked(permission)
        }

        /** Startet den Space. Bei Erfolg ruft [onStarted] auf, bei Fehlern bleibt der Grund im Zustand. */
        fun start(onStarted: () -> Unit) {
            val id = spaceId ?: return
            if (mutableState.value.starting) return
            viewModelScope.launch {
                mutableState.update { it.copy(starting = true, outcome = null) }
                val outcome = starter.start(id, mutableState.value.mode)
                mutableState.update {
                    it.copy(
                        starting = false,
                        outcome = outcome.takeUnless { it is StartOutcome.Started },
                    )
                }
                if (outcome is StartOutcome.Started) onStarted()
            }
        }

        /** „Ja, mein WLAN“: merken und starten. */
        fun confirmWifi(onStarted: () -> Unit) {
            val check = mutableState.value.outcome as? StartOutcome.WifiCheck ?: return
            starter.approveWifi(check.address)
            mutableState.update { it.copy(outcome = null) }
            start(onStarted)
        }

        /** „Eigenen Hotspot nutzen“: umschalten und, wenn die Einrichtung dafür vollständig ist, gleich starten. */
        fun useHotspot(onStarted: () -> Unit) {
            mutableState.update { it.copy(outcome = null) }
            selectMode(HostMode.HOTSPOT)
            if (!mutableState.value.gate.blocked) start(onStarted)
        }

        fun forgetWifi() {
            starter.forgetWifi()
            mutableState.update { it.copy(rememberedWifi = false, wifiForgotten = true) }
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
