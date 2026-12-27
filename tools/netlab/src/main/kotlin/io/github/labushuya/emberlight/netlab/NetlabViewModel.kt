package io.github.labushuya.emberlight.netlab

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.labushuya.emberlight.netlab.android.CellularProbe
import io.github.labushuya.emberlight.netlab.android.DeviceProbe
import io.github.labushuya.emberlight.netlab.android.GuestClient
import io.github.labushuya.emberlight.netlab.android.HostSession
import io.github.labushuya.emberlight.netlab.android.HotspotHost
import io.github.labushuya.emberlight.netlab.android.TargetScanner
import io.github.labushuya.emberlight.netlab.capability.Capabilities
import io.github.labushuya.emberlight.netlab.capability.CapabilitySummary
import io.github.labushuya.emberlight.netlab.capability.NetworkChanges
import io.github.labushuya.emberlight.netlab.capability.NetworkFact
import io.github.labushuya.emberlight.netlab.capability.Transport
import io.github.labushuya.emberlight.netlab.guest.ConnectPlan
import io.github.labushuya.emberlight.netlab.guest.GuestOptions
import io.github.labushuya.emberlight.netlab.guest.GuestSnapshot
import io.github.labushuya.emberlight.netlab.guest.SecurityChoice
import io.github.labushuya.emberlight.netlab.guest.TargetVisibilityTracker
import io.github.labushuya.emberlight.netlab.guest.WifiScanRules
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.payload.PayloadError
import io.github.labushuya.emberlight.netlab.payload.WifiQr
import io.github.labushuya.emberlight.netlab.report.AbortReason
import io.github.labushuya.emberlight.netlab.report.CellularPhase
import io.github.labushuya.emberlight.netlab.report.CellularReport
import io.github.labushuya.emberlight.netlab.report.CellularRules
import io.github.labushuya.emberlight.netlab.report.CellularSample
import io.github.labushuya.emberlight.netlab.report.ConnectOutcome
import io.github.labushuya.emberlight.netlab.report.ErrorKind
import io.github.labushuya.emberlight.netlab.report.GuestCount
import io.github.labushuya.emberlight.netlab.report.GuestRun
import io.github.labushuya.emberlight.netlab.report.HostRun
import io.github.labushuya.emberlight.netlab.report.HotspotOutcome
import io.github.labushuya.emberlight.netlab.report.ProbeResult
import io.github.labushuya.emberlight.netlab.report.ReportBuilder
import io.github.labushuya.emberlight.netlab.report.ReportMeta
import io.github.labushuya.emberlight.netlab.report.Role
import io.github.labushuya.emberlight.netlab.report.RunSummary
import io.github.labushuya.emberlight.netlab.report.TargetVisibility
import io.github.labushuya.emberlight.netlab.report.TimelineEvent
import io.github.labushuya.emberlight.netlab.report.TransferResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** Zustand der Oberfläche. Texte entstehen erst in der Oberfläche, hier stehen nur Daten und Schlüssel. */
data class NetlabUiState(
    val role: Role = Role.NONE,
    val capabilities: CapabilitySummary? = null,
    val hostActive: Boolean = false,
    /** Android hat den Hotspot beendet. Die Oberfläche zeigt einen Hinweis, bis der Gastgeber neu startet. */
    val hostStoppedBySystem: Boolean = false,
    val hotspot: HotspotOutcome? = null,
    val hostPayload: JoinPayload? = null,
    val hostWifiQr: String? = null,
    val hostBrowserUrl: String? = null,
    val hostTimeline: List<TimelineEvent> = emptyList(),
    val hostCellular: CellularReport? = null,
    val guests: GuestSnapshot? = null,
    val guestPayload: JoinPayload? = null,
    val guestPayloadError: PayloadError? = null,
    val guestSecurityChoice: SecurityChoice = SecurityChoice.AUTO,
    val guestTimeoutSeconds: Int = GuestOptions.DEFAULT_TIMEOUT_SECONDS,
    val guestPlan: ConnectPlan? = null,
    val guestConnected: Boolean = false,
    val guestConnect: ConnectOutcome? = null,
    val guestVisibility: TargetVisibility? = null,
    val guestCellular: CellularReport? = null,
    val guestTimeline: List<TimelineEvent> = emptyList(),
    val guestRun: GuestRun? = null,
    val busy: Boolean = false,
    val report: String? = null,
)

/**
 * Steuert Gastgeber- und Gast-Seite (Paket 4.0). Die Messungen laufen auf Hintergrund-Dispatchern, die Oberfläche
 * beobachtet [state]. Ein Lauf sammelt Zeitlinie, Gäste und Ergebnisse, aus denen der Bericht entsteht.
 */
class NetlabViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(NetlabUiState())
    val state: StateFlow<NetlabUiState> = _state.asStateFlow()

    private var hostStartedAt = 0L
    private var hostJob: Job? = null
    private var hostBeats = CopyOnWriteArrayList<Long>()
    private var hostEvents = CopyOnWriteArrayList<TimelineEvent>()
    private var hostRunStartedAt = 0L
    private var hotspotStartedAt: Long? = null
    private var hotspotEndedAt: Long? = null
    private var hostLastAliveAt = 0L
    private var hostWifiAtStart: Boolean? = null
    private var hostNetworksAtStart: List<NetworkFact>? = null
    private var hostCellularSamples = CopyOnWriteArrayList<CellularSample>()

    private var guestStartedAt = 0L
    private var guestEvents = CopyOnWriteArrayList<TimelineEvent>()
    private var guestWatchJob: Job? = null
    private var connectStartedAt = 0L
    private var guestCellularSamples = CopyOnWriteArrayList<CellularSample>()

    private val host =
        HotspotHost(
            application,
            onEvent = { text -> hostEvent(text) },
            onSystemStop = { onHotspotStoppedBySystem() },
        )
    private val guest = GuestClient(application)
    private val scanner = TargetScanner(application)
    private val cellular = CellularProbe(application)

    fun refreshCapabilities() {
        val facts = DeviceProbe.collect(getApplication())
        val summary = Capabilities.summarize(facts)
        _state.update { it.copy(capabilities = summary) }
        Log.i(
            LOG_TAG,
            "Fähigkeiten: API ${facts.sdkInt}, ${facts.manufacturer} ${facts.model}, Netze ${summary.networks.size}",
        )
    }

    fun chooseRole(role: Role) {
        _state.update { it.copy(role = role) }
    }

    /** Auswahl der Verschlüsselung für den Gast. Wirkt beim nächsten Verbindungsaufbau. */
    fun chooseGuestSecurity(choice: SecurityChoice) {
        _state.update { it.copy(guestSecurityChoice = choice) }
    }

    /** Auswahl des Zeitlimits für den Gast (30, 60 oder 120 Sekunden). Andere Werte werden verworfen. */
    fun chooseGuestTimeout(seconds: Int) {
        if (GuestOptions.isAllowedTimeout(seconds)) _state.update { it.copy(guestTimeoutSeconds = seconds) }
    }

    /** Startet den Hotspot, den Testserver und die Zeitlinie. Der Aufrufer prüft die Berechtigungen vorher. */
    fun startHost() {
        if (_state.value.hostActive || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, hostCellular = null, hostStoppedBySystem = false) }
            hostStartedAt = SystemClock.elapsedRealtime()
            hostRunStartedAt = hostStartedAt
            hostEvents = CopyOnWriteArrayList()
            hostBeats = CopyOnWriteArrayList()
            hostCellularSamples = CopyOnWriteArrayList()
            hotspotStartedAt = null
            hotspotEndedAt = null
            // Der Netzzustand vor dem Hotspot ist der Ausgangspunkt. Sonst fiele ein WLAN-Verlust beim Start weg.
            hostNetworksAtStart = androidConnectivity()?.let { DeviceProbe.networks(it) }
            hostWifiAtStart = hostNetworksAtStart?.any { Transport.WIFI in it.transports }
            measureCellular(Role.HOST, CellularPhase.BEFORE)
            val token = JoinPayload.newToken()
            val outcome = host.start(token)
            val session: HostSession? = host.session
            val payload = session?.let { buildHostPayload(it, token) }
            _state.update {
                it.copy(
                    busy = false,
                    hostActive = outcome.started,
                    hotspot = outcome,
                    hostPayload = payload,
                    hostWifiQr = payload?.let { p -> WifiQr.encode(p.ssid, p.passphrase) },
                    hostBrowserUrl = payload?.let { p -> "http://${p.host}:${p.port}/browser" },
                    hostTimeline = hostEvents.toList(),
                )
            }
            Log.i(LOG_TAG, "Hotspot: gestartet=${outcome.started}, Schnittstelle=${outcome.interfaceName}")
            if (outcome.started) {
                val now = SystemClock.elapsedRealtime()
                hotspotStartedAt = now
                hostLastAliveAt = now
                startHostWatch()
                measureCellular(Role.HOST, CellularPhase.DURING)
            }
        }
    }

    /**
     * Android hat den Hotspot beendet (z. B. Zeitlimit des Systems). Der Code ist dann ungültig, also wird der
     * Gastgeber-Zustand zurückgesetzt und der Hinweis gesetzt. Die Zeitlinie bleibt für den Bericht erhalten.
     */
    private fun onHotspotStoppedBySystem() {
        hostJob?.cancel()
        hostJob = null
        if (hotspotStartedAt != null && hotspotEndedAt == null) hotspotEndedAt = hostLastAliveAt
        _state.update { HostStopRules.afterSystemStop(it, hostEvents.toList()) }
        viewModelScope.launch { measureCellular(Role.HOST, CellularPhase.AFTER) }
    }

    fun stopHost() {
        hostJob?.cancel()
        hostJob = null
        val beats = hostBeats.toList()
        val wasAlive = host.session != null
        host.stop()
        if (hotspotStartedAt != null && hotspotEndedAt == null) {
            // Lief der Hotspot noch, endet er jetzt. Hat das System ihn schon beendet, zählt das letzte Lebenszeichen.
            hotspotEndedAt = if (wasAlive) SystemClock.elapsedRealtime() else hostLastAliveAt
        }
        hostEvent("Hotspot beendet")
        _state.update {
            it.copy(
                hostActive = false,
                hostPayload = null,
                hostWifiQr = null,
                hostBrowserUrl = null,
                hostTimeline = hostEvents.toList(),
            )
        }
        Log.i(LOG_TAG, "Hotspot gestoppt nach ${beats.size} Lebenszeichen")
        viewModelScope.launch { measureCellular(Role.HOST, CellularPhase.AFTER) }
    }

    /**
     * Liest den Beitritts-QR-Code (oder eingefügten Text). Ergebnis in [NetlabUiState.guestPayload] oder dem Fehler.
     */
    fun acceptJoinText(raw: String) {
        when (val result = JoinPayload.decode(raw)) {
            is JoinPayload.DecodeResult.Success -> {
                _state.update { it.copy(guestPayload = result.payload, guestPayloadError = null) }
            }

            is JoinPayload.DecodeResult.Failure -> {
                _state.update { it.copy(guestPayload = null, guestPayloadError = result.reason) }
            }
        }
    }

    /**
     * Verbindet mit dem Hotspot (API 29 und neuer) oder wartet auf das manuell verbundene Netz (API 26 bis 28). Während
     * der Suche werden die Scan-Ergebnisse ausgewertet, und die Mobilfunk-Messungen laufen vor, während und nach dem
     * Verbindungsaufbau.
     */
    fun connectGuest() {
        val current = _state.value
        val payload = current.guestPayload ?: return
        // Ein frischer eigener Scan-Treffer hat Vorrang vor der Angabe im Code. Ohne Treffer gilt der Code.
        val scanSecurity = WifiScanRules.freshPayloadSecurity(scanner.read(payload.ssid))
        val plan =
            ConnectPlan.of(
                current.guestSecurityChoice,
                current.guestTimeoutSeconds,
                payload.security,
                scanSecurity,
                android.os.Build.VERSION.SDK_INT,
            )
        viewModelScope.launch {
            _state.update {
                it.copy(
                    busy = true,
                    guestConnect = null,
                    guestVisibility = null,
                    guestCellular = null,
                    guestPlan = plan,
                )
            }
            guestStartedAt = SystemClock.elapsedRealtime()
            guestEvents = CopyOnWriteArrayList()
            guestCellularSamples = CopyOnWriteArrayList()
            guestEvent("Auswahl: ${plan.describe()}")
            startGuestWatch()
            measureCellular(Role.GUEST, CellularPhase.BEFORE)

            connectStartedAt = SystemClock.elapsedRealtime()
            val tracker = TargetVisibilityTracker()
            val scanJob = startVisibilityWatch(payload.ssid, tracker)
            val outcome =
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    guest.connect(payload, plan) { guestEvent(it) }
                } else {
                    awaitManual(payload, plan)
                }
            scanJob.cancel()
            // Letzte Abfrage nach Ende des Verbindungsaufbaus, damit ein Treffer kurz davor nicht verloren geht.
            val observedMs = SystemClock.elapsedRealtime() - connectStartedAt
            tracker.onReading(scanner.read(payload.ssid), observedMs)
            val visibility = tracker.result(observedMs)
            guestEvent("Zielnetz sichtbar: ${WifiScanRules.summary(visibility)}")

            measureCellular(Role.GUEST, if (outcome.ok) CellularPhase.DURING else CellularPhase.AFTER)
            _state.update {
                it.copy(
                    busy = false,
                    guestConnected = outcome.ok,
                    guestConnect = outcome,
                    guestVisibility = visibility,
                    guestTimeline = guestEvents.toList(),
                )
            }
            Log.i(
                LOG_TAG,
                "Verbindung: ok=${outcome.ok}, Fehler=${outcome.error}, Abbruch=${outcome.abort ?: "keiner"}",
            )
        }
    }

    /** Führt die Gast-Messungen aus: gebundener Ping, Upload mit 10 MB, ungebundener Ping über das Standardnetz. */
    fun runGuestTests() {
        val payload = _state.value.guestPayload ?: return
        if (!_state.value.guestConnected) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result =
                withContext(Dispatchers.IO) {
                    val bound = guest.pingBound(payload.host, payload.port, payload.token)
                    val upload = guest.upload(payload.host, payload.port, payload.token, UPLOAD_BYTES)
                    val unbound = guest.pingDefault(payload.host, payload.port, payload.token)
                    val vpn =
                        DeviceProbe.networks(androidConnectivity()).any {
                            it.transports.contains(Transport.VPN)
                        }
                    GuestResult(bound, upload, unbound, vpn)
                }
            val run =
                GuestRun(
                    connect = _state.value.guestConnect,
                    bound = listOf(result.bound),
                    upload = result.upload,
                    unbound = result.unbound,
                    timeline = guestEvents.toList(),
                    vpnActive = result.vpn,
                )
            _state.update { it.copy(busy = false, guestRun = run, guestTimeline = guestEvents.toList()) }
            Log.i(
                LOG_TAG,
                "Messung: gebunden=${result.bound.ok}, upload=${result.upload.ok}, ungebunden=${result.unbound.ok}",
            )
        }
    }

    fun disconnectGuest() {
        guestWatchJob?.cancel()
        guestWatchJob = null
        guest.disconnect()
        guestEvent("Verbindung getrennt")
        _state.update { it.copy(guestConnected = false, guestTimeline = guestEvents.toList()) }
        viewModelScope.launch { measureCellular(Role.GUEST, CellularPhase.AFTER) }
    }

    /**
     * Erzeugt den Bericht aus allen vorliegenden Daten und legt ihn im Zustand ab. Jede Zeile geht auch in den Log.
     * Die Gast-Daten (Optionen, Sichtbarkeit, Mobilfunk) stehen auch dann im Bericht, wenn keine Messung lief.
     */
    fun buildReport() {
        val current = _state.value
        val caps = current.capabilities ?: return
        val now = SystemClock.elapsedRealtime()
        val hotspotMs =
            hotspotStartedAt?.let { start ->
                val end = hotspotEndedAt ?: if (host.session != null) now else hostLastAliveAt
                end - start
            }
        val hostRun =
            if (current.hotspot != null || current.hostCellular != null) {
                HostRun(
                    hotspot = current.hotspot,
                    timeline = current.hostTimeline,
                    heartbeatsMs = hostBeats.toList(),
                    runMs = now - hostRunStartedAt,
                    hotspotMs = hotspotMs,
                    wifiAtStart = hostWifiAtStart,
                    cellular = current.hostCellular,
                )
            } else {
                null
            }
        val guestRun =
            if (current.guestRun != null || current.guestConnect != null || current.guestCellular != null) {
                val base =
                    current.guestRun
                        ?: GuestRun(
                            connect = null,
                            bound = emptyList(),
                            upload = null,
                            unbound = null,
                            timeline = emptyList(),
                            vpnActive = null,
                        )
                base.copy(
                    connect = current.guestConnect,
                    timeline = current.guestTimeline,
                    plan = current.guestPlan,
                    visibility = current.guestVisibility,
                    cellular = current.guestCellular,
                )
            } else {
                null
            }
        val guests = current.guests?.let { GuestCount(total = it.total, active = it.active) }
        val summary = RunSummary(role = current.role, host = hostRun, guest = guestRun, guests = guests)
        val createdAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())
        val text = ReportBuilder.build(ReportMeta(appVersion = appVersionName(), createdAt = createdAt), caps, summary)
        text.lineSequence().filter { it.isNotBlank() }.forEach { Log.i(LOG_TAG, it) }
        _state.update { it.copy(report = text) }
    }

    fun closeReport() {
        _state.update { it.copy(report = null) }
    }

    /** Lebenszeichen, Zeitlinie und Gästezählung des Gastgebers, alle paar Sekunden. */
    private fun startHostWatch() {
        hostJob?.cancel()
        hostJob =
            viewModelScope.launch(Dispatchers.Main) {
                var previous: List<NetworkFact>? = hostNetworksAtStart
                var nextBeat = 0L
                while (isActive && host.session != null) {
                    val now = SystemClock.elapsedRealtime()
                    hostLastAliveAt = now
                    val networks = DeviceProbe.networks(androidConnectivity())
                    val changes = NetworkChanges.describe(previous, networks)
                    changes.forEach { hostEvent(it) }
                    previous = networks
                    if (now >= nextBeat) {
                        hostBeats += now - hostStartedAt
                        nextBeat = now + HEARTBEAT_MS
                    }
                    val snapshot = host.guests.snapshot(GUEST_ACTIVE_WINDOW_MS)
                    _state.update { it.copy(guests = snapshot, hostTimeline = hostEvents.toList()) }
                    delay(WATCH_INTERVAL_MS)
                }
            }
    }

    /** Netzzustand während des Gast-Laufs. Endet mit [disconnectGuest]. */
    private fun startGuestWatch() {
        guestWatchJob?.cancel()
        guestWatchJob =
            viewModelScope.launch(Dispatchers.Main) {
                var previous: List<NetworkFact>? = null
                while (isActive) {
                    val networks = DeviceProbe.networks(androidConnectivity())
                    NetworkChanges.describe(previous, networks).forEach { guestEvent(it) }
                    previous = networks
                    delay(WATCH_INTERVAL_MS)
                }
            }
    }

    /**
     * Scan-Abfragen während der Suche. Der Scan wird angestoßen, soweit das System es zulässt, und das Ergebnis
     * ausgewertet. Die Abfrage endet mit dem Job.
     */
    private fun startVisibilityWatch(
        ssid: String,
        tracker: TargetVisibilityTracker,
    ): Job =
        viewModelScope.launch(Dispatchers.Main) {
            while (isActive) {
                scanner.requestScan()
                tracker.onReading(scanner.read(ssid), SystemClock.elapsedRealtime() - connectStartedAt)
                delay(WATCH_INTERVAL_MS)
            }
        }

    /**
     * API 26 bis 28: Der Nutzer verbindet sich von Hand. Das Zeitlimit wirkt hier über einen eigenen Timer, weil Android
     * für diesen Weg keins setzt. Läuft es ab, ist der Grund eindeutig.
     */
    private suspend fun awaitManual(
        payload: JoinPayload,
        plan: ConnectPlan,
    ): ConnectOutcome =
        withTimeoutOrNull(plan.timeoutSeconds * 1_000L) {
            guest.awaitManualNetwork(payload.host) { guestEvent(it) }
        } ?: run {
            guestEvent("Zeitlimit abgelaufen, kein Netz erkannt")
            ConnectOutcome(
                ok = false,
                millis = null,
                error = ErrorKind.UNAVAILABLE_NETWORK,
                reason = null,
                abort = AbortReason.TIMEOUT,
            )
        }

    /** Eine Mobilfunk-Messung. Sie landet im Zustand der jeweiligen Rolle und in der Zeitlinie. */
    private suspend fun measureCellular(
        role: Role,
        phase: CellularPhase,
    ) {
        val sample = cellular.sample(phase)
        val text = "Mobilfunk ${phaseText(phase)}: ${CellularRules.summary(sample)}"
        val simPresent = cellular.simPresent()
        if (role == Role.HOST) {
            hostCellularSamples += sample
            hostEvent(text)
            val report = CellularReport(simPresent, hostCellularSamples.toList())
            _state.update { it.copy(hostCellular = report, hostTimeline = hostEvents.toList()) }
        } else {
            guestCellularSamples += sample
            guestEvent(text)
            val report = CellularReport(simPresent, guestCellularSamples.toList())
            _state.update { it.copy(guestCellular = report, guestTimeline = guestEvents.toList()) }
        }
    }

    private fun phaseText(phase: CellularPhase): String =
        when (phase) {
            CellularPhase.BEFORE -> "vor dem Start"
            CellularPhase.DURING -> "während des Betriebs"
            CellularPhase.AFTER -> "nach dem Ende"
        }

    private fun buildHostPayload(
        session: HostSession,
        token: String,
    ): JoinPayload? {
        val outcome = session.outcome
        val ssid = outcome.ssid
        val pass = outcome.passphrase
        val address = outcome.hostAddress
        val port = session.port
        if (ssid == null || pass == null || address == null || port == null) return null
        if (!JoinPayload.isIpv4(address)) return null
        return JoinPayload(
            ssid = ssid,
            passphrase = pass,
            host = address,
            port = port,
            token = token,
            security = session.security,
        )
    }

    private fun appVersionName(): String =
        runCatching {
            getApplication<Application>()
                .packageManager
                .getPackageInfo(
                    getApplication<Application>().packageName,
                    0,
                ).versionName
        }.getOrNull().orEmpty()

    private fun androidConnectivity() =
        getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)

    private fun hostEvent(text: String) {
        hostEvents += TimelineEvent(SystemClock.elapsedRealtime() - hostStartedAt, text)
        Log.i(LOG_TAG, "Gastgeber: $text")
    }

    private fun guestEvent(text: String) {
        guestEvents += TimelineEvent(SystemClock.elapsedRealtime() - guestStartedAt, text)
        // Live-Zeitlinie: der Automat liest den Stand während des Verbindungsaufbaus, nicht erst am Ende.
        _state.update { it.copy(guestTimeline = guestEvents.toList()) }
        Log.i(LOG_TAG, "Gast: $text")
    }

    private data class GuestResult(
        val bound: ProbeResult,
        val upload: TransferResult,
        val unbound: ProbeResult,
        val vpn: Boolean,
    )

    override fun onCleared() {
        host.stop()
        guest.disconnect()
    }

    companion object {
        const val LOG_TAG = "EmberlightNetlab"
        const val UPLOAD_BYTES = 10L * 1_000_000
        private const val HEARTBEAT_MS = 60_000L
        private const val WATCH_INTERVAL_MS = 3_000L
        private const val GUEST_ACTIVE_WINDOW_MS = 120_000L
    }
}

/** Zustandsübergänge, die ohne Android-Objekte testbar bleiben. */
internal object HostStopRules {
    /**
     * Android hat den Hotspot beendet. Adresse, Code und QR-Codes gelten dann nicht mehr und verschwinden. Die
     * Zeitlinie bleibt für den Bericht stehen.
     */
    fun afterSystemStop(
        state: NetlabUiState,
        timeline: List<TimelineEvent>,
    ): NetlabUiState =
        state.copy(
            hostActive = false,
            hostStoppedBySystem = true,
            hostPayload = null,
            hostWifiQr = null,
            hostBrowserUrl = null,
            guests = null,
            hostTimeline = timeline,
        )
}
