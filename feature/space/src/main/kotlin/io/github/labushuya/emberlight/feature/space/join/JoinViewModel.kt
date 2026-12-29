package io.github.labushuya.emberlight.feature.space.join

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.labushuya.emberlight.feature.space.guest.GuestRuntime
import io.github.labushuya.emberlight.share.client.GuestEnd
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.server.DeviceRole
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.space.guest.GuestAccessStore
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Was der Beitritts-Bildschirm zeigt. */
sealed interface JoinPage {
    /** Noch nichts entschieden, die Sitzung wird gelesen. */
    data object Loading : JoinPage

    data object Scanner : JoinPage

    class Preview(
        val invitation: ScanResult.Invitation,
    ) : JoinPage

    data class Problem(
        val result: ScanResult,
    ) : JoinPage

    /** Ein eigener Space läuft noch. */
    data object HostActive : JoinPage

    data class Session(
        val state: GuestState,
    ) : JoinPage
}

/** Die Entscheidung, welche Seite gilt, ohne Android. */
fun joinPage(
    session: GuestState,
    scan: ScanResult?,
    wantsScan: Boolean,
    hostBusy: Boolean,
): JoinPage =
    when {
        session.busy || session is GuestState.Ended -> JoinPage.Session(session)
        hostBusy -> JoinPage.HostActive
        scan is ScanResult.Invitation -> JoinPage.Preview(scan)
        scan != null -> JoinPage.Problem(scan)
        session is GuestState.Failed && !wantsScan -> JoinPage.Session(session)
        else -> JoinPage.Scanner
    }

@HiltViewModel
class JoinViewModel
    @Inject
    constructor(
        private val session: GuestSession,
        private val inbox: GuestInbox,
        private val store: GuestAccessStore,
        runs: SpaceRunRepository,
        // Mit dem Beitritt entstehen auch Übertragungen, Zwischenspeicher und Dienst.
        @Suppress("unused") private val runtime: GuestRuntime,
    ) : ViewModel() {
        private val wantsScan = MutableStateFlow(false)
        private var lastInvitation: ScanResult.Invitation? = null

        private val hostBusy =
            combine(
                SpaceServerService.runState,
                SpaceServerService.startQueued,
                SpaceServerService.closing,
                runs.observeActive(),
            ) { _, _, _, active ->
                DeviceRole.serverBusy() || active != null
            }

        val page: StateFlow<JoinPage> =
            combine(session.state, inbox.scan, wantsScan, hostBusy, ::joinPage)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), JoinPage.Loading)

        /** Vorbelegung für das Namensfeld. */
        val lastName: String get() = store.displayName

        fun scanned(text: String) {
            wantsScan.value = false
            inbox.offer(text)
        }

        fun scanAgain() {
            // Während der Rückkehr heißt „Neu scannen“: die Versuche beenden.
            if (session.state.value is GuestState.Reconnecting) session.cancel()
            wantsScan.value = true
            inbox.put(null)
        }

        fun discardScan() {
            inbox.put(null)
            wantsScan.value = false
        }

        fun join(
            invitation: ScanResult.Invitation,
            name: String,
        ) {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return
            store.displayName = trimmed
            lastInvitation = invitation
            wantsScan.value = false
            session.join(invitation.target, trimmed)
            inbox.put(null)
        }

        fun retry() = session.retry()

        fun cancel() = session.cancel()

        fun leave() {
            wantsScan.value = false
            session.leave()
        }

        fun acknowledge() {
            val ended = session.state.value as? GuestState.Ended
            session.acknowledge()
            // Nur der Name war falsch: zurück zur Vorschau, ohne neuen Scan.
            if (ended?.reason == GuestEnd.NAME_INVALID) inbox.put(lastInvitation)
        }

        fun setVisible(visible: Boolean) = session.setVisible(visible)

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
