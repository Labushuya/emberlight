package io.github.labushuya.emberlight.feature.space.run

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.labushuya.emberlight.feature.space.setup.CheckKind
import io.github.labushuya.emberlight.feature.space.setup.SetupChecks
import io.github.labushuya.emberlight.feature.space.setup.SetupEnvironment
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.server.AdmitResult
import io.github.labushuya.emberlight.share.server.HotspotStartFailure
import io.github.labushuya.emberlight.share.server.PendingJoin
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceRepository
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.participants.ParticipantInfo
import io.github.labushuya.emberlight.share.space.run.ExtendProblem
import io.github.labushuya.emberlight.share.space.run.PauseEvent
import io.github.labushuya.emberlight.share.space.run.RunClock
import io.github.labushuya.emberlight.share.space.run.SpaceRunPolicy
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Zustand des laufenden Space. [nowMillis] ist die Wand-Uhr für „noch X“, sie tickt regelmäßig. */
data class SpaceRunningUiState(
    val record: SpaceRecord? = null,
    val loaded: Boolean = false,
    val usedBytes: Long = 0L,
    val runState: RunState = RunState.Idle,
    /** Die neueste Pause, die der Gastgeber noch nicht gesehen hat. */
    val pause: PauseEvent? = null,
    val nowMillis: Long = 0L,
    /** Ergebnis des letzten Fortsetzen-Versuchs, wenn er scheiterte. `null` sonst. */
    val resumeFailure: StartOutcome? = null,
    /** Aktive Teilnehmer, Gastgeber zuerst (ADR 0018). */
    val participants: List<ParticipantInfo> = emptyList(),
    /** Inhalt des QR-Codes (`#e2=`), nur solange der Server läuft. Geheim. */
    val invite: String? = null,
    /** Der Start dieses Space wartet auf den Nachlauf des vorigen (bis zu 60 s). Der Server läuft dann noch nicht. */
    val startQueued: Boolean = false,
    /** Der Hotspot ließ sich für diesen Space nicht öffnen. */
    val hotspotFailure: HotspotFailure? = null,
    /** Wartende Beitrittsanfragen, älteste zuerst (ADR 0031). */
    val requests: List<PendingJoin> = emptyList(),
    /** Das letzte „Zulassen“ ging nicht, weil der Space voll ist. */
    val requestsFull: Boolean = false,
    /** Mehrere Ablehnungen kurz hintereinander: An der Anfragekarte steht dann „Einladung erneuern“. */
    val repeatedRejections: Boolean = false,
    /** Gäste, die gerade nicht verbunden sind. */
    val absent: Set<ParticipantId> = emptySet(),
    /** „Space starten“ ist ausgelöst, der Dienst hat den Start noch nicht übernommen. */
    val startPending: Boolean = false,
) {
    /** Die Adresse hat sich geändert, weil der feste Port belegt war (Paket 3.4). */
    val addressChanged: Boolean get() = (runState as? RunState.Running)?.addressChanged == true

    /** Die Einladung entstand neu, weil das gespeicherte Geheimnis nicht lesbar war. Der QR-Code muss neu geteilt werden (ADR 0018). */
    val inviteRenewed: Boolean get() = (runState as? RunState.Running)?.inviteRenewed == true

    /** Speicher in Prozent des Limits, am Ende bei 100. Ohne Limit `0`. */
    val usedPercent: Int
        get() {
            val limit = record?.settings?.storageLimitBytes ?: return 0
            if (limit <= 0L) return 0
            return ((usedBytes * PERCENT) / limit).coerceIn(0L, PERCENT).toInt()
        }

    /** Ab 80 % erscheint die Warnung (KONZEPT, Speicher). */
    val storageWarning: Boolean get() = usedPercent >= WARNING_PERCENT

    /**
     * Aktiv, nicht abgelaufen, aber kein Server läuft: der Lauf ist unterbrochen (ADR 0017). Die Oberfläche bietet dann
     * „Fortsetzen“ an. Ein abgelaufener Space gilt nicht als unterbrochen, er endet.
     */
    val interrupted: Boolean
        get() {
            val current = record ?: return false
            // Ein wartender Start ist kein unterbrochener Lauf, er startet von selbst.
            if (current.status != SpaceStatus.ACTIVE || runState !is RunState.Idle || startQueued) return false
            // Ein gerade ausgelöster Start ist es auch nicht.
            if (startPending) return false
            val expires = current.expiresAt ?: return true
            return nowMillis < expires
        }

    private companion object {
        const val PERCENT = 100L
        const val WARNING_PERCENT = 80
    }
}

/**
 * Gastgeber-Ansicht des laufenden Space (Mockup Abschnitt 4, Abschnitt 5 Pausiert). Live aktualisiert: Speicher, Medien,
 * Pausen und der Betriebszustand. Das Ende geht über [end], die Oberfläche bestätigt vorher. Eine Unterbrechung setzt
 * [resume] fort.
 */
@HiltViewModel
class SpaceRunningViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val spaces: SpaceRepository,
        private val runs: SpaceRunRepository,
        private val controller: SpaceRunController,
        private val starter: SpaceStarter,
        private val clock: RunClock,
        private val hostActions: SpaceHostActions,
    ) : ViewModel() {
        private val spaceId: SpaceId? = savedStateHandle.get<String>(ARG_ID)?.let { SpaceId.parse(it) }
        private val resumeFailure = MutableStateFlow<StartOutcome?>(null)
        private val requestsFull = MutableStateFlow(false)
        private val startPending = MutableStateFlow(false)
        private val settled = MutableStateFlow(SettledPermission(null, null))

        /**
         * Die Fehlschläge wegen fehlender Berechtigung, die beim Zurückkehren erledigt waren. Verglichen wird das Objekt: Ein
         * neuer Fehlschlag zeigt seine Meldung wieder. Bewusst ohne `equals`.
         */
        private class SettledPermission(
            val start: HotspotStartFailure?,
            val run: RunState?,
        )

        /**
         * Ohne Kennung (Route aus der Benachrichtigung) folgt der Zustand dem aktiven Space. Gibt es keinen, ist die Anzeige
         * leer und sagt es.
         */
        val state: StateFlow<SpaceRunningUiState> =
            (spaceId?.let { observeSpace(it) } ?: followActive())
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SpaceRunningUiState())

        /**
         * Ohne Kennung folgt die Ansicht dem aktiven Space. Nach dem Beenden ist er nicht mehr aktiv. Die Ansicht bleibt dann bei
         * ihm, damit die Navigation nach dem Beenden (Detail oder Liste) ihn noch kennt. Leer ist sie erst, wenn nie ein Space
         * aktiv war.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        private fun followActive(): Flow<SpaceRunningUiState> {
            var lastActive: SpaceId? = null
            return runs.observeActive().flatMapLatest { active ->
                active?.let { lastActive = it.id }
                lastActive?.let { observeSpace(it) } ?: flowOf(SpaceRunningUiState(loaded = true))
            }
        }

        init {
            viewModelScope.launch { closeIfExpired() }
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        private fun observeSpace(id: SpaceId): Flow<SpaceRunningUiState> {
            val server =
                combine(SpaceServerService.runState, SpaceServerService.startQueued, settled) { run, queued, done ->
                    val stale =
                        run === done.run &&
                            run is RunState.Paused &&
                            run.hotspotFailure == HotspotFailure.PERMISSION_DENIED
                    (if (stale) run.copy(hotspotFailure = null) else run) to queued
                }
            val base =
                combine(
                    combine(spaces.observe(id), runs.observeUsedBytes(id)) { record, used -> record to used },
                    runs.observePauses(id),
                    server,
                    ticker(),
                    resumeFailure,
                ) { (record, used), pauses, (runState, queued), now, failure ->
                    SpaceRunningUiState(
                        record = record,
                        loaded = true,
                        usedBytes = used,
                        runState = runState,
                        pause = pauses.firstOrNull { !it.acknowledged },
                        nowMillis = now,
                        resumeFailure = failure,
                        startQueued = queued,
                    )
                }
            val failures =
                combine(SpaceServerService.hotspotFailure, settled) { failure, done ->
                    failure
                        ?.takeUnless { it === done.start && it.failure == HotspotFailure.PERMISSION_DENIED }
                        ?.takeIf { it.spaceId == id }
                        ?.failure
                }
            // Teilnehmer kommen live aus dem Index, damit ein Beitritt über den Server sofort erscheint (ADR 0018, ADR 0019).
            // Die Einladung folgt dem Betriebszustand und einer Erneuerung ([SpaceHostActions.changes]).
            val session =
                combine(
                    base,
                    runs.observeParticipants(id),
                    hostActions.changes(),
                    failures,
                ) { state, participants, _, failure ->
                    state.copy(
                        participants = participants,
                        invite =
                            (state.runState as? RunState.Running)
                                ?.takeIf { it.spaceId == id }
                                ?.let { hostActions.inviteLink(it, participants) },
                        hotspotFailure = failure,
                        // Der Takt in `base` hält die Angabe aktuell.
                        absent = hostActions.absentGuests(id, participants),
                    )
                }
            return combine(
                session,
                hostActions.joinRequests(id),
                requestsFull,
                startPending,
                hostActions.repeatedRejections(id),
            ) { state, requests, full, pending, repeated ->
                state.copy(
                    requests = requests,
                    requestsFull = full && requests.isNotEmpty(),
                    startPending = pending,
                    repeatedRejections = repeated,
                )
            }
        }

        /** Lässt eine Anfrage zu (ADR 0031). */
        fun admit(request: PendingJoin) {
            val id = state.value.record?.id ?: spaceId ?: return
            viewModelScope.launch { requestsFull.value = hostActions.admit(id, request.key) == AdmitResult.FULL }
        }

        fun reject(request: PendingJoin) {
            val id = state.value.record?.id ?: spaceId ?: return
            hostActions.reject(id, request.key)
        }

        /** Entfernt einen Gast. Mit [deleteUploads] verschwinden auch seine Medien (ADR 0018). */
        fun removeGuest(
            participant: ParticipantInfo,
            deleteUploads: Boolean,
            newInvite: Boolean = false,
        ) {
            val id = state.value.record?.id ?: spaceId ?: return
            viewModelScope.launch {
                hostActions.removeGuest(id, participant.id, deleteUploads)
                if (newInvite) rotateInvite()
            }
        }

        /** Erneuert die Einladung. Alte QR-Codes sind danach ungültig, Beigetretene bleiben. */
        fun rotateInvite() {
            val id = state.value.record?.id ?: spaceId ?: return
            viewModelScope.launch {
                hostActions.rotateInvite(id)
                // Eine manuelle Erneuerung beantwortet den Hinweis zur automatischen Erneuerung gleich mit.
                if (state.value.inviteRenewed) controller.acknowledgeInvite()
            }
        }

        /** Der Gastgeber bestätigt den Hinweis zur automatisch erneuerten Einladung. */
        fun acknowledgeInvite() {
            controller.acknowledgeInvite()
        }

        /**
         * Ein Space, dessen Frist um ist, aber ohne Server, endet beim Öffnen der Ansicht. Der Dienst hält die Unterbrechung
         * als Pause fest (ADR 0017, Neustart). Läuft ein Server, entscheidet der Dienst selbst.
         */
        private suspend fun closeIfExpired() {
            val active = runs.findActive() ?: return
            val expires = active.expiresAt ?: return
            if (SpaceServerService.runState.value !is RunState.Idle) return
            if (clock.wallMillis() >= expires) controller.expire()
        }

        /**
         * Beendet den Space. Die Oberfläche hat die Bestätigung eingeholt. Bei der Frist „sofort“ (0 Tage) löscht der Betrieb
         * den Space nach dem Nachlauf, weil der Dialog genau das angekündigt hat.
         */
        fun end() {
            val sofort =
                state.value.record
                    ?.settings
                    ?.retentionDays == 0
            controller.end(purgeSofort = sofort)
        }

        /**
         * Bricht den Hotspot-Start oder den wartenden Start ab. Ohne Bestätigung: Es ist dabei noch nichts gelaufen.
         */
        fun cancelStart() {
            if (state.value.runState is RunState.Starting) {
                controller.cancelHotspotStart()
            } else {
                controller.cancelQueuedStart()
            }
        }

        /**
         * Verlängert den laufenden Space (Paket 3.6a). Liefert den Grund, wenn die Regel nicht gilt (30 Tage ab Start, Ende in der
         * Zukunft, nach dem bisherigen Ende, aktiver Space). Sonst `null`: der Dienst speichert die neue Endzeit.
         */
        fun extend(choice: ExtendChoice): ExtendProblem? {
            val record = state.value.record ?: return ExtendProblem.NOT_ACTIVE
            val current = record.expiresAt ?: return ExtendProblem.NOT_ACTIVE
            val newEnd =
                when (choice) {
                    ExtendChoice.PlusHour -> current + HOUR_MILLIS
                    ExtendChoice.PlusDay -> current + DAY_MILLIS
                    is ExtendChoice.Until -> choice.endsAtMillis
                }
            val problem =
                SpaceRunPolicy.extendProblem(
                    status = record.status,
                    startedAtMillis = record.startedAt,
                    currentEndsAtMillis = current,
                    newEndsAtMillis = newEnd,
                    nowWallMillis = clock.wallMillis(),
                )
            if (problem == null) controller.extend(record.id, newEnd)
            return problem
        }

        /** Setzt einen unterbrochenen Space fort. Scheitert der Start, bleibt der Space aktiv und die Oberfläche sagt es. */
        fun resume() {
            val id = state.value.record?.id ?: spaceId ?: return
            viewModelScope.launch {
                resumeFailure.value = starter.resume(id).takeUnless { it == StartOutcome.Started }
            }
        }

        /**
         * Startet den Entwurf nach einem gescheiterten oder abgebrochenen Start neu. Bis der Dienst
         * übernimmt, gilt der Start als ausgelöst: kein zweiter Auftrag, keine Anzeige „unterbrochen“.
         */
        fun startAgain() {
            val id = state.value.record?.id ?: spaceId ?: return
            if (!startPending.compareAndSet(expect = false, update = true)) return
            resumeFailure.value = null
            viewModelScope.launch {
                try {
                    val outcome = starter.start(id)
                    resumeFailure.value = outcome.takeUnless { it == StartOutcome.Started }
                    if (outcome == StartOutcome.Started) awaitTakeover(id)
                } finally {
                    startPending.value = false
                }
            }
        }

        /**
         * Wartet, bis der Dienst den Start übernommen hat oder der Space wieder Entwurf ist. Die Frist
         * verhindert, dass ein ausbleibender Dienst „Fortsetzen“ dauerhaft verdeckt.
         */
        private suspend fun awaitTakeover(id: SpaceId) {
            withTimeoutOrNull(TAKEOVER_TIMEOUT_MILLIS) {
                val space = spaces.observe(id)
                combine(SpaceServerService.runState, SpaceServerService.startQueued, space) { run, queued, record ->
                    run !is RunState.Idle || queued || record?.status != SpaceStatus.ACTIVE
                }.first { it }
            }
        }

        fun restartHotspot() {
            controller.restartHotspot()
        }

        /**
         * Die Ansicht ist wieder da, etwa aus der Einrichtung. [shownMissing] ist, was die Meldung beim Zeigen als fehlend
         * nannte. Nur wenn das nicht leer war und jetzt nichts mehr fehlt, ist die Meldung erledigt. Andere Meldungen und
         * Meldungen ohne fehlende Voraussetzung bleiben stehen. Gestartet wird dadurch nichts.
         */
        fun recheckHotspotSetup(
            env: SetupEnvironment,
            shownMissing: Set<CheckKind>,
        ) {
            if (shownMissing.isEmpty() || SetupChecks.missingForHotspot(env).isNotEmpty()) return
            settled.value =
                SettledPermission(SpaceServerService.hotspotFailure.value, SpaceServerService.runState.value)
        }

        /** Der Hinweis zur Pause ist gesehen. */
        fun acknowledgePauses() {
            val id = spaceId ?: return
            viewModelScope.launch { runs.acknowledgePauses(id) }
        }

        /** Wand-Uhr in festen Abständen. Die Anzeige rechnet „noch X“ daraus. */
        private fun ticker(): Flow<Long> =
            flow {
                while (true) {
                    emit(clock.wallMillis())
                    delay(TICK_MILLIS)
                }
            }

        private companion object {
            const val ARG_ID = "id"
            const val TICK_MILLIS = 15_000L
            const val HOUR_MILLIS = 3_600_000L
            const val DAY_MILLIS = 86_400_000L
            const val STOP_TIMEOUT_MILLIS = 5_000L
            const val TAKEOVER_TIMEOUT_MILLIS = 10_000L
        }
    }
