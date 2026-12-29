package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.network.HotspotAddress
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.network.HotspotState
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.run.ActiveSpan
import io.github.labushuya.emberlight.share.space.run.PauseDetector
import io.github.labushuya.emberlight.share.space.run.PauseEvent
import io.github.labushuya.emberlight.share.space.run.RestartDecision
import io.github.labushuya.emberlight.share.space.run.RestartPolicy
import io.github.labushuya.emberlight.share.space.run.RunBeat
import io.github.labushuya.emberlight.share.space.run.RunBeatStore
import io.github.labushuya.emberlight.share.space.run.RunClock
import io.github.labushuya.emberlight.share.space.run.SpaceRunPolicy
import io.github.labushuya.emberlight.share.space.run.interruptionMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Befehle an den Betrieb. Sie laufen über einen Kanal und werden nacheinander verarbeitet (ADR 0017, Ablauf). */
internal sealed interface RunCommand {
    /**
     * Start eines Space. Mit [resume] setzt die Oberfläche oder der Neustart einen bereits aktiven, unterbrochenen Space
     * fort. Dann bleibt der Space bei einem Fehler aktiv und wird nicht auf Entwurf zurückgesetzt.
     */
    data class Start(
        val spaceId: SpaceId,
        val port: Int,
        val resume: Boolean = false,
        val mode: HostMode = HostMode.EXISTING_WIFI,
    ) : RunCommand

    /** Der Zustand des Hotspots hat sich geändert. Der Verarbeiter liest den aktuellen Stand. */
    data object HotspotChanged : RunCommand

    /** Der Gastgeber startet den verlorenen Hotspot neu. */
    data object RestartHotspot : RunCommand

    /** Der Gastgeber führt den Space nach dem Verlust des Hotspots im vorhandenen WLAN weiter. */
    data object SwitchToWifi : RunCommand

    /** Der Gastgeber führt den im WLAN pausierten Space im eigenen Hotspot weiter. */
    data object SwitchToHotspot : RunCommand

    /** Das eigene WLAN des Gastgebers, während er im Hotspot hostet. */
    data class OwnWifi(
        val available: Boolean,
    ) : RunCommand

    data class Stop(
        val reason: StopReason,
    ) : RunCommand

    /** Regelmäßiger Herzschlag: Ablauf prüfen, Pausen erkennen, Benachrichtigung aktualisieren. */
    data object Heartbeat : RunCommand

    /** Die Frist ist erreicht: Wecker oder eine Anfrage an einen abgelaufenen Space. */
    data object Expire : RunCommand

    /** Der Nachlauf nach dem Ende ist um: Der Server stoppt, die Sperren fallen (ADR 0017, Nachtrag 21.10.2026). */
    data object GraceOver : RunCommand

    /** Neustart des Dienstes ohne Auftrag (START_STICKY, Prozess-Tod). Entscheidet über den aktiven Space (ADR 0017). */
    data object Restart : RunCommand

    /** Der Netzstand hat sich geändert. `null` heißt: kein WLAN mit Adresse. */
    data class Network(
        val address: WifiAddress?,
    ) : RunCommand

    /** Der Gastgeber bestätigt den Wechsel in ein neues Netz. */
    data object ConfirmNetwork : RunCommand

    /**
     * Der Gastgeber hat den Hinweis zur automatisch erneuerten Einladung bestätigt oder die Einladung selbst erneuert. Der
     * Hinweis kehrt bis zum nächsten Start nicht zurück (Paket 3.4b).
     */
    data object InviteSettled : RunCommand

    /**
     * Verlängern auf eine neue Endzeit (Paket 3.6a). Die Prüfung und das Speichern laufen im Verarbeiter, nacheinander mit den
     * anderen Befehlen. Ein Stopp direkt davor oder danach gilt mit dem jeweils aktuellen Stand.
     */
    data class Extend(
        val spaceId: SpaceId,
        val endsAtMillis: Long,
    ) : RunCommand
}

internal enum class StopReason {
    /** Der Gastgeber beendet den Space in der App. Der Space wird sofort `ENDED`, das Ende ist jetzt. Dann folgt der Nachlauf. */
    USER,

    /** Die Frist ist um. Der Space wird sofort `ENDED`, das Ende ist der Zeitpunkt der Frist. Dann folgt der Nachlauf. */
    EXPIRED,

    /**
     * Der Dienst wird beendet (System, Prozess-Tod). Der Space bleibt `ACTIVE` und wird nicht beendet. Der letzte Herzschlag
     * bleibt gespeichert, damit der Neustart oder der Gastgeber den Lauf fortsetzt. Kein Nachlauf.
     */
    DESTROYED,
}

/** Ereignisse für Hinweise und Benachrichtigungen. Die Texte stehen in `strings.xml`, nicht hier. */
internal sealed interface RunEvent {
    /** Der Space kann nicht gestartet werden (kein aktiver Eintrag, Frist vorbei). */
    data object NotStartable : RunEvent

    /** Kein WLAN mit Adresse beim Start. */
    data object NoWifi : RunEvent

    /** Der Server ließ sich nicht starten. */
    data object StartFailed : RunEvent

    /** Der Server ließ sich nach einer Pause nicht wieder binden. Er bleibt pausiert. */
    data object ResumeFailed : RunEvent

    /** Der Start im vorhandenen WLAN ist nicht erlaubt: ohne Passwort oder nicht bestätigt (ADR 0028). */
    data class WifiNotApproved(
        val verdict: WifiVerdict,
    ) : RunEvent

    /** Das System hat den Dienst pausiert, eine Lücke im Herzschlag. */
    data class PauseDetected(
        val event: PauseEvent,
    ) : RunEvent

    /** Das WLAN ist weg. Der Server pausiert und setzt fort, sobald dasselbe Netz zurück ist. */
    data object NetworkLost : RunEvent

    /** Ein anderes Netz. Der Gastgeber muss den Wechsel bestätigen. */
    data class NetworkChanged(
        val address: WifiAddress,
    ) : RunEvent

    /** Der Space ist aktiv, aber nicht gestartet (Unterbrechung ohne Server). Die Benachrichtigung öffnet die App. */
    data object Interrupted : RunEvent

    /** Der Hotspot ließ sich beim Start nicht öffnen. */
    data class HotspotFailed(
        val spaceId: SpaceId,
        val failure: HotspotFailure,
    ) : RunEvent

    /** Der Hotspot ist während des Betriebs ausgegangen. */
    data object HotspotLost : RunEvent

    /** Ein Start kam während des Nachlaufs. Er wartet und startet, sobald der Nachlauf vorbei ist. */
    data object StartQueued : RunEvent

    /** Die Warteschlange ist abgearbeitet oder verworfen. Der wartende Start hat gestartet, gescheitert oder ist mit dem Dienst beendet. */
    data object StartQueueEnded : RunEvent

    /**
     * Der wartende Start ist abgebrochen: durch den Gastgeber oder weil der Dienst während des Wartens beendet wurde. Der Space
     * ist wieder Entwurf (ADR 0017, Nachtrag 22.10.2026).
     */
    data object StartCancelled : RunEvent
}

/** Schnittstelle zur Umgebung des Betriebs: Speicher, Netz, Sperren, Wecker und Hinweise. Der Dienst setzt sie um. */
internal interface RunHost {
    /**
     * Einrichtung eines aktiven Space, `null` wenn er nicht gestartet werden kann. Bei [resuming] bleibt ein Space bei
     * fehlender Berechtigung aktiv, statt auf Entwurf zurückzufallen.
     */
    suspend fun setupFor(
        spaceId: SpaceId,
        resuming: Boolean,
    ): ServerSetup?

    /** Der aktive Space aus der Datenbank, `null` wenn keiner aktiv ist. */
    suspend fun activeSpan(): ActiveSpan?

    /** `true`, wenn die App von der Akku-Optimierung ausgenommen ist. Ohne Ausnahme startet der Dienst nicht von selbst. */
    fun batteryExempt(): Boolean

    /** Öffnet Speicher und Server, noch ohne Bindung. */
    suspend fun openServer(
        setup: ServerSetup,
        closure: SpaceClosure,
    ): OpenedServer

    fun currentWifi(): WifiAddress?

    /** Darf der Server in diesem WLAN lauschen (ADR 0028)? Bewusst ohne Vorgabe, damit niemand die Prüfung vergisst. */
    fun wifiVerdict(address: WifiAddress): WifiVerdict

    /** Öffnet den Hotspot. Liefert [HotspotState.Running] oder [HotspotState.Failed]. */
    suspend fun startHotspot(): HotspotState = HotspotState.Failed(HotspotFailure.UNSUPPORTED)

    fun stopHotspot() {}

    /** Entfernt den allgemeinen Hinweis, etwa „unterbrochen“, wenn der Gastgeber den unterbrochenen Space beendet. */
    fun dismissAlert() {}

    /** Entfernt den Hinweis zum Hotspot-Fehler oder -Ausfall, sobald er nicht mehr stimmt. */
    fun dismissHotspotAlert() {}

    fun hotspotState(): StateFlow<HotspotState> = MutableStateFlow(HotspotState.Off)

    /** Merkt die Netzwahl eines Space, ohne Zugangsdaten. Ein Neustart wechselt damit nie still das Netz. */
    fun rememberMode(
        spaceId: SpaceId,
        mode: HostMode,
    ) {}

    fun savedMode(spaceId: SpaceId): HostMode = HostMode.EXISTING_WIFI

    /** Netzänderungen. Der erste Wert ist der aktuelle Stand. */
    fun wifiChanges(): Flow<WifiAddress?>

    fun acquireLocks()

    fun releaseLocks()

    /** Wecker für das Ende, ungenau (ADR 0017). */
    fun scheduleExpiry(atMillis: Long)

    fun cancelExpiry()

    suspend fun endSpace(
        spaceId: SpaceId,
        endedAtMillis: Long,
    )

    suspend fun abortStart(spaceId: SpaceId)

    suspend fun recordPause(
        spaceId: SpaceId,
        event: PauseEvent,
    )

    /** Merkt den gebundenen Port am Space, damit er beim nächsten Start gilt (Paket 3.4). */
    suspend fun savePort(
        spaceId: SpaceId,
        port: Int,
    ) {}

    /**
     * Schreibt die neue Endzeit in die Datenbank. `false`, wenn der Space nicht verlängert werden kann (Paket 3.6a). Ohne
     * Speicher (Debug-Einstieg) gilt die Verlängerung nur im Speicher.
     */
    suspend fun extendSpace(
        spaceId: SpaceId,
        endsAtMillis: Long,
    ): Boolean = true

    /**
     * Die Endzeit hat sich geändert (Paket 3.6a): Die Revision der Gäste-Seite steigt, die Vorwarnung wird für die neue Endzeit
     * neu geplant. Eine schon gesendete alte Vorwarnung nimmt die Benachrichtigung weg.
     */
    fun onExtended(
        spaceId: SpaceId,
        endsAtMillis: Long,
    ) {}

    /**
     * Merkt einen Start, der im Nachlauf wartet. Stirbt der Dienst während des Wartens, findet der Neustart die Merkung und
     * setzt den Space zurück auf Entwurf (ADR 0017, Nachtrag 22.10.2026). Die Merkung ist in der Datei der App abgelegt.
     */
    fun markQueued(spaceId: SpaceId) {}

    /** Löscht die Merkung des wartenden Start: übernommen, abgebrochen oder verworfen. */
    fun clearQueued() {}

    /** Der gemerkte wartende Start aus einem früheren Lauf, `null` wenn keiner wartet. */
    fun queuedStart(): SpaceId? = null

    fun onEvent(event: RunEvent)

    /** Aktualisiert die Dauermeldung des laufenden Space (z. B. „noch 2 Std.“). */
    fun onRunningTick(state: RunState.Running)

    /** Der Space ist beendet, der Server antwortet noch für den Nachlauf. Die Dauermeldung zeigt das. */
    fun onClosing()

    /** Der Betrieb ist beendet, der Dienst darf enden. */
    fun onIdle()
}

/** Ein geöffneter Server. [release] gibt Speicher und Index frei. */
internal class OpenedServer(
    val server: LocalServer,
    val release: () -> Unit,
    /** `true`, wenn die Einladung nach einem Neustart neu entstand (Paket 3.4, ADR 0018). */
    val inviteRenewed: Boolean = false,
)

/**
 * Betrieb des Space als serieller Verarbeiter (ADR 0017). Start, Stopp, Pause und Fortsetzen laufen über einen Kanal und
 * werden nacheinander abgearbeitet. Damit überholt kein Stopp einen Start, und Sperren bleiben nie hängen. Die Klasse
 * kennt keine Android-Typen. Der Dienst ([SpaceServerService]) liefert die Umgebung über [RunHost].
 *
 * Zustände: [Phase.Idle] (kein Space), [Phase.Running] (Server nimmt Anfragen an), [Phase.Paused] (Space aktiv, Server
 * aus, wegen Netz). Eine Pause durch das System erkennt der Herzschlag (siehe [PauseDetector]).
 */
internal class SpaceRunner(
    private val scope: CoroutineScope,
    private val clock: RunClock,
    private val host: RunHost,
    private val state: MutableStateFlow<RunState>,
    private val beats: RunBeatStore,
    private val heartbeatMillis: Long = SpaceRunPolicy.HEARTBEAT_INTERVAL_MS,
    private val closeGraceMillis: Long = CLOSE_GRACE_MILLIS,
) : SpaceClosure {
    private val commands = Channel<RunCommand>(Channel.UNLIMITED)
    private val pauses = PauseDetector()
    private var phase: Phase = Phase.Idle
    private var jobs: Jobs? = null

    /** Der feste Port war belegt, der Space läuft auf einer neuen Adresse (Paket 3.4). */
    private var addressChanged = false

    /** Die Einladung entstand neu, weil das gespeicherte Geheimnis nicht lesbar war (ADR 0018). */
    private var inviteRenewed = false

    /** Netzwahl des laufenden Space und, im Hotspot, dessen Zugangsdaten. */
    private var mode = HostMode.EXISTING_WIFI
    private var hotspot: HotspotCredentials? = null
    private var hotspotRestarted = false
    private var hotspotFailure: HotspotFailure? = null

    /** Der laufende Hotspot-Start. Er ist abbrechbar, ohne auf den seriellen Verarbeiter zu warten. */
    @Volatile
    private var hotspotAttempt: Deferred<HotspotState>? = null

    /** Der Lauf ist vom Hotspot ins vorhandene WLAN gewechselt: Gäste müssen neu scannen. */
    private var switchedToWifi = false

    /** Der Wechsel ins WLAN ging nicht, weil keines verbunden ist. */
    private var wifiMissing = false

    /** Im Hotspot: Der Gastgeber hatte beim Start ein eigenes WLAN, und jetzt fehlt es. */
    private var hadOwnWifi = false
    private var ownWifiLost = false

    /** Der letzte Stand des laufenden, dauerhaften Space. Er wird bei jedem Herzschlag in [beats] festgehalten. */
    private var runBeat: RunBeat? = null

    /** Frist für die Abfrage aus den Anfragen. Gesetzt, solange der Server läuft oder pausiert ist. */
    @Volatile
    private var deadline: Deadline? = null

    /**
     * Ende des Space, sobald der Betrieb ihn festgestellt hat (Ablauf oder Gastgeber). Gilt ab dann für jede Anfrage bis zum
     * Stopp des Servers. Der Wert ist die Stoppzeit für die Antwort `410`.
     */
    @Volatile
    private var closedAt: Long? = null

    /** Ein Start, der während des Nachlaufs eingeht. Er startet, sobald der Nachlauf vorbei ist. Nur der neueste zählt. */
    private var pendingStart: RunCommand.Start? = null

    /** Wartet die Frist des Nachlaufs ab und meldet dann [RunCommand.GraceOver]. */
    private var graceJob: Job? = null

    /** Startet den Verarbeiter. Einmal aufrufen. */
    fun run(): Job = scope.launch { for (command in commands) handle(command) }

    /** Reiht einen Befehl ein. Blockiert nicht, auch aus Netz-Threads und Anfragen heraus. */
    fun submit(command: RunCommand) {
        commands.trySend(command)
    }

    /**
     * Bricht einen laufenden Hotspot-Start ab. Ohne laufenden Start ohne Wirkung. Kein [RunCommand]: Der Verarbeiter wartet
     * gerade auf den Hotspot und käme erst danach an die Reihe.
     */
    fun cancelHotspotStart() {
        hotspotAttempt?.cancel()
    }

    /** Beendet den Verarbeiter. Der Dienst ruft das in `onDestroy`. Der Befehl gibt die Sperren frei. */
    fun shutdown() {
        submit(RunCommand.Stop(StopReason.DESTROYED))
        commands.close()
    }

    override fun isClosed(): Boolean {
        if (closedAt != null) return true
        val frame = deadline ?: return false
        return SpaceRunPolicy.isClosed(
            expiresAtMillis = frame.expiresAtMillis,
            startedAtMillis = frame.startedAtMillis,
            startedElapsedMillis = frame.startedElapsedMillis,
            nowWallMillis = clock.wallMillis(),
            nowElapsedMillis = clock.elapsedMillis(),
        )
    }

    override fun onClosedRequest() {
        submit(RunCommand.Expire)
    }

    override fun endedAtMillis(): Long? = closedAt ?: if (isClosed()) deadline?.expiresAtMillis else null

    private suspend fun handle(command: RunCommand) {
        when (command) {
            is RunCommand.Start -> start(command)
            is RunCommand.Stop -> stop(command.reason)
            RunCommand.Heartbeat -> heartbeat()
            RunCommand.Expire -> expire()
            RunCommand.GraceOver -> graceOver()
            RunCommand.Restart -> restart()
            is RunCommand.Network -> network(command.address)
            RunCommand.ConfirmNetwork -> confirm()
            RunCommand.InviteSettled -> settleInvite()
            is RunCommand.Extend -> extend(command)
            RunCommand.HotspotChanged -> hotspotChanged()
            RunCommand.RestartHotspot -> restartHotspot()
            RunCommand.SwitchToWifi -> switchToWifi()
            RunCommand.SwitchToHotspot -> switchToHotspot()
            is RunCommand.OwnWifi -> ownWifi(command.available)
        }
    }

    private suspend fun start(command: RunCommand.Start) {
        val current = phase
        if (current is Phase.Closing) {
            queue(command)
            return
        }
        if (current !is Phase.Idle) return
        val setup = host.setupFor(command.spaceId, resuming = command.resume)
        if (setup == null) {
            host.onEvent(RunEvent.NotStartable)
            host.onIdle()
            return
        }
        val now = clock.wallMillis()
        val expires = setup.expiresAtMillis
        // Ein fortgesetzter Space bleibt bei einem Fehler aktiv. Nur ein frischer Start fällt auf Entwurf zurück.
        val revert = !command.resume
        if (expires != null && expires <= now) {
            // Die Frist lief schon, bevor der Dienst den Space aufnehmen konnte: Der Space ist beendet, nicht Entwurf.
            if (setup.persisted) endWithoutServer(setup.spaceId, expires)
            fail(setup, RunEvent.NotStartable, revert = false)
            return
        }
        mode = command.mode
        hotspot = null
        hotspotRestarted = false
        hotspotFailure = null
        ownWifiLost = false
        switchedToWifi = false
        wifiMissing = false
        // Ein Hinweis aus einem früheren Versuch gilt für diesen Start nicht mehr.
        host.dismissHotspotAlert()
        if (setup.persisted) host.rememberMode(setup.spaceId, mode)
        val wifi =
            if (mode == HostMode.HOTSPOT) {
                openHotspot(setup, revert) ?: return
            } else {
                val current = host.currentWifi()
                if (current == null) {
                    fail(setup, RunEvent.NoWifi, revert = revert)
                    return
                }
                // Früh abbrechen, bevor etwas geöffnet wird. Die verbindliche Prüfung steht in [bind].
                val verdict = host.wifiVerdict(current)
                if (verdict != WifiVerdict.Allowed) {
                    fail(setup, RunEvent.WifiNotApproved(verdict), revert = revert)
                    return
                }
                current
            }
        val opened =
            try {
                host.openServer(setup, this)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { fail(setup, RunEvent.StartFailed, revert = revert) }
                throw cancelled
            } catch (failure: Exception) {
                fail(setup, RunEvent.StartFailed, revert = revert)
                return
            }
        inviteRenewed = opened.inviteRenewed
        val nowElapsed = clock.elapsedMillis()
        val prior = if (command.resume) beats.load()?.takeIf { it.spaceId == setup.spaceId } else null
        val port =
            try {
                // Der feste Port des Space gilt bei jedem Start (ADR 0017, Paket 3.4). Eine Wiederaufnahme nimmt den Port von
                // vorher, damit die Adresse für die Gäste gleich bleibt. Ist der Port belegt, nimmt der Server einen freien.
                val preferred = prior?.port ?: setup.port ?: command.port
                val bound =
                    bind(opened.server, wifi, preferred, setup) ?: throw IllegalStateException("Bindung verweigert.")
                addressChanged = setup.port != null && bound != setup.port
                if (setup.persisted && bound != setup.port) host.savePort(setup.spaceId, bound)
                host.acquireLocks()
                bound
            } catch (cancelled: CancellationException) {
                // Abbruch des Dienstes: Das Aufräumen läuft ohne Abbruch durch, danach wird der Abbruch weitergereicht.
                withContext(NonCancellable) {
                    closeQuietly(opened)
                    fail(setup, RunEvent.StartFailed, revert = revert)
                }
                throw cancelled
            } catch (failure: Exception) {
                closeQuietly(opened)
                fail(setup, RunEvent.StartFailed, revert = revert)
                return
            }

        val startedAt = setup.startedAtMillis ?: now
        // Die Messung der Laufzeit läuft weiter, solange dasselbe Gerät läuft. Sonst beginnt sie jetzt (ohne Messung: Wand-Uhr).
        val startedElapsed =
            when {
                prior != null && nowElapsed >= prior.startedElapsedMillis -> prior.startedElapsedMillis
                command.resume -> nowElapsed - (now - startedAt).coerceAtLeast(0L)
                else -> nowElapsed
            }
        if (prior != null) {
            // Die Unterbrechung reicht vom letzten Herzschlag bis zur Wiederaufnahme (ADR 0017, Pausen).
            host.recordPause(
                setup.spaceId,
                PauseEvent(
                    startedAtMillis = prior.lastWallMillis,
                    durationMillis = interruptionMillis(prior, now, nowElapsed),
                    deepSleepMillis = 0L,
                ),
            )
        }
        deadline = expires?.let { Deadline(it, startedAt, startedElapsed) }
        phase = Phase.Running(setup, opened, wifi, port)
        pauses.reset()
        runBeat =
            if (setup.persisted) {
                RunBeat(setup.spaceId, startedAt, startedElapsed, now, nowElapsed, port).also(beats::save)
            } else {
                null
            }
        startJobs()
        expires?.let { host.scheduleExpiry(it) }
        publish(runningState(setup, port, wifi, startedAt))
    }

    /** Öffnet den Hotspot und liefert seine Adresse. `null`, wenn er nicht läuft. Dann ist der Start abgeschlossen. */
    private suspend fun openHotspot(
        setup: ServerSetup,
        revert: Boolean,
    ): WifiAddress? {
        // Vor dem Start gemessen: Manche Geräte trennen ihr WLAN schon beim Öffnen des Hotspots.
        hadOwnWifi = host.currentWifi() != null
        val result =
            try {
                startCancellableHotspot(setup.spaceId)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { fail(setup, RunEvent.StartFailed, revert = revert) }
                throw cancelled
            }
        if (result == null) {
            // Vom Gastgeber abgebrochen. Ein fortgesetzter Space bleibt aktiv und unterbrochen, ohne Meldung.
            fail(setup, RunEvent.StartCancelled.takeIf { revert }, revert = revert)
            return null
        }
        if (result is HotspotState.Running) {
            hotspot = result.credentials
            ownWifiLost = hadOwnWifi && host.currentWifi() == null
            return result.address.toWifiAddress()
        }
        val failure = (result as? HotspotState.Failed)?.failure ?: HotspotFailure.GENERIC
        fail(setup, RunEvent.HotspotFailed(setup.spaceId, failure), revert = revert)
        return null
    }

    /** Startet den Hotspot als eigenen Auftrag. `null`, wenn der Gastgeber ihn abgebrochen hat. */
    private suspend fun startCancellableHotspot(spaceId: SpaceId): HotspotState? {
        val attempt = scope.async(start = CoroutineStart.LAZY) { host.startHotspot() }
        hotspotAttempt = attempt
        // Erst jetzt anzeigen: Sobald „Abbrechen“ sichtbar ist, gibt es etwas abzubrechen.
        publish(RunState.Starting(spaceId))
        return try {
            attempt.await()
        } catch (cancelled: CancellationException) {
            attempt.cancel()
            // Ein Abbruch des Dienstes wird weitergereicht, der des Gastgebers nicht.
            currentCoroutineContext().ensureActive()
            host.stopHotspot()
            null
        } finally {
            hotspotAttempt = null
        }
    }

    private fun HotspotAddress.toWifiAddress(): WifiAddress = WifiAddress(ipv4, prefixLength)

    private suspend fun hotspotChanged() {
        if (mode != HostMode.HOTSPOT) return
        val running = phase as? Phase.Running ?: return
        val current = host.hotspotState().value
        if (current is HotspotState.Running && current.address.toWifiAddress() == running.address) return
        // Ohne eigenen Stopp verschwunden. Die Reservierung wird trotzdem freigegeben.
        host.stopHotspot()
        hotspot = null
        pauseRunning(running, PauseCause.HOTSPOT_LOST, null, RunEvent.HotspotLost)
    }

    /** Neuer Hotspot heißt neue Zugangsdaten. Scheitert er, bleibt der Space pausiert. */
    private suspend fun restartHotspot() {
        val paused = phase as? Phase.Paused ?: return
        if (mode != HostMode.HOTSPOT) return
        hotspotFailure = null
        wifiMissing = false
        val result = startCancellableHotspot(paused.setup.spaceId)
        if (result == null) {
            publish(pausedState(paused.setup, paused.cause, null))
            return
        }
        if (result !is HotspotState.Running) {
            hotspotFailure = (result as? HotspotState.Failed)?.failure ?: HotspotFailure.GENERIC
            publish(pausedState(paused.setup, paused.cause, null))
            return
        }
        hotspot = result.credentials
        hotspotRestarted = true
        ownWifiLost = hadOwnWifi && host.currentWifi() == null
        resume(paused, result.address.toWifiAddress())
        if (phase !is Phase.Running) {
            host.stopHotspot()
            hotspot = null
            publish(pausedState(paused.setup, paused.cause, null))
            return
        }
        host.dismissHotspotAlert()
    }

    /**
     * Wechselt nach dem Verlust des Hotspots ins vorhandene WLAN, nur auf Wunsch des Gastgebers. Server, Teilnehmer und
     * Medien bleiben, Adresse und Einladung sind neu. Ohne WLAN bleibt der Space pausiert. [RunHost.currentWifi] liefert
     * nur WLAN, nie Mobilfunk.
     */
    private suspend fun switchToWifi() {
        val paused = phase as? Phase.Paused ?: return
        if (mode != HostMode.HOTSPOT) return
        val wifi = host.currentWifi()
        if (wifi == null) {
            wifiMissing = true
            publish(pausedState(paused.setup, paused.cause, null))
            return
        }
        val verdict = host.wifiVerdict(wifi)
        if (verdict != WifiVerdict.Allowed) {
            host.onEvent(RunEvent.WifiNotApproved(verdict))
            return
        }
        jobs?.cancel()
        mode = HostMode.EXISTING_WIFI
        if (paused.setup.persisted) host.rememberMode(paused.setup.spaceId, mode)
        hotspot = null
        hotspotRestarted = false
        hotspotFailure = null
        ownWifiLost = false
        wifiMissing = false
        switchedToWifi = true
        resume(paused, wifi)
        if (phase is Phase.Running) {
            host.dismissHotspotAlert()
        } else {
            mode = HostMode.HOTSPOT
            if (paused.setup.persisted) host.rememberMode(paused.setup.spaceId, mode)
            switchedToWifi = false
            publish(pausedState(paused.setup, paused.cause, null))
        }
        startJobs()
    }

    /**
     * Führt einen im WLAN pausierten Space im eigenen Hotspot weiter, nur auf Wunsch des Gastgebers. Server, Teilnehmer und
     * Medien bleiben, Zugangsdaten und Adresse sind neu. Scheitert der Hotspot, bleibt es bei der Pause im WLAN.
     */
    private suspend fun switchToHotspot() {
        val paused = phase as? Phase.Paused ?: return
        if (mode != HostMode.EXISTING_WIFI) return
        jobs?.cancel()
        mode = HostMode.HOTSPOT
        if (paused.setup.persisted) host.rememberMode(paused.setup.spaceId, mode)
        hadOwnWifi = false
        ownWifiLost = false
        switchedToWifi = false
        hotspotFailure = null
        val result = startCancellableHotspot(paused.setup.spaceId)
        if (result is HotspotState.Running) {
            hotspot = result.credentials
            hotspotRestarted = true
            resume(paused, result.address.toWifiAddress())
        }
        if (phase !is Phase.Running) {
            host.stopHotspot()
            hotspot = null
            hotspotRestarted = false
            mode = HostMode.EXISTING_WIFI
            if (paused.setup.persisted) host.rememberMode(paused.setup.spaceId, mode)
            hotspotFailure = (result as? HotspotState.Failed)?.failure
            publish(pausedState(paused.setup, paused.cause, paused.pending))
        } else {
            host.dismissAlert()
        }
        startJobs()
    }

    private fun ownWifi(available: Boolean) {
        val running = phase as? Phase.Running ?: return
        val lost = hadOwnWifi && !available
        if (lost == ownWifiLost) return
        ownWifiLost = lost
        publish(
            runningState(
                running.setup,
                running.port,
                running.address,
                running.setup.startedAtMillis ?: clock.wallMillis(),
            ),
        )
    }

    /**
     * Reiht einen Start im Nachlauf ein. Der Space ist in der Datenbank schon aktiv (SpaceStarter), der Server läuft noch für
     * den Nachlauf. Die Merkung sorgt dafür, dass ein Prozess-Tod den Start nicht als aktiven, verwaisten Space zurücklässt.
     * Gleicher Space: der wartende Start gilt. Ein anderer Space ersetzt den wartenden. Der ersetzte geht auf Entwurf zurück.
     */
    private suspend fun queue(command: RunCommand.Start) {
        val held = pendingStart
        if (held != null) {
            if (held.spaceId == command.spaceId) {
                // Gleicher Space: Die neuere Netzwahl gilt.
                pendingStart = command
                return
            }
            host.abortStart(held.spaceId)
        }
        pendingStart = command
        host.markQueued(command.spaceId)
        host.onClosing()
        host.onEvent(RunEvent.StartQueued)
    }

    /**
     * Bricht den wartenden Start ab (Stopp des Gastgebers, ADR 0017, Nachtrag 22.10.2026). Der Space geht zurück auf den Stand
     * vor dem Start, also Entwurf. Der Nachlauf des vorigen Space läuft unbeeinflusst weiter. Nichts anderes ist entstanden: der
     * Server und die Einladung entstehen erst mit dem Start, und die Merkung fällt weg.
     */
    private suspend fun cancelQueued(): Boolean {
        val held = pendingStart ?: return false
        pendingStart = null
        host.clearQueued()
        host.abortStart(held.spaceId)
        host.onEvent(RunEvent.StartCancelled)
        host.onEvent(RunEvent.StartQueueEnded)
        return true
    }

    /**
     * Wecker oder Anfrage an einen abgelaufenen Space. Läuft der Server, endet er nur, wenn die Frist wirklich um ist (ein
     * früher Wecker bleibt folgenlos). Ohne Server entscheidet der Stand nach dem Neustart, ob der Space endet.
     */
    private suspend fun expire() {
        val current = phase
        // Im Nachlauf läuft der Ende-Pfad schon. Weitere Anfragen bekommen weiter 410, sonst passiert nichts.
        if (current is Phase.Closing) return
        if (current !is Phase.Idle) {
            if (isClosed()) stop(StopReason.EXPIRED)
            return
        }
        when (val decision = decideIdle()) {
            is RestartDecision.Expired -> {
                endWithoutServer(decision.spaceId, decision.endedAtMillis)
            }

            is RestartDecision.Resume, is RestartDecision.Interrupted -> {
                // Der Wecker startet den Server nicht selbst. Der Gastgeber soll den Space fortsetzen.
                host.onEvent(RunEvent.Interrupted)
            }

            RestartDecision.NothingToDo -> {}
        }
        host.onIdle()
    }

    /**
     * Neustart des Dienstes ohne Auftrag (Prozess-Tod, START_STICKY). Ein aktiver, nicht abgelaufener Space geht wieder an
     * den Server, wenn die Akku-Ausnahme besteht. Sonst bleibt er `ACTIVE` und unterbrochen, der Dienst endet.
     */
    private suspend fun restart() {
        if (phase !is Phase.Idle) return
        val queued = host.queuedStart()
        if (queued != null) {
            // Der Dienst ist während des Wartens beendet worden. Der Start lief nie: der Space geht zurück auf Entwurf und
            // nicht in den Zustand „aktiv, unterbrochen“ (ADR 0017, Nachtrag 22.10.2026).
            host.clearQueued()
            host.abortStart(queued)
            host.onEvent(RunEvent.StartCancelled)
            // Die Meldung „wartet“ stammt aus dem alten Prozess und bliebe sonst stehen.
            host.onEvent(RunEvent.StartQueueEnded)
            host.onIdle()
            return
        }
        when (val decision = decideIdle()) {
            RestartDecision.NothingToDo, is RestartDecision.Interrupted -> {
                host.onIdle()
            }

            is RestartDecision.Expired -> {
                endWithoutServer(decision.spaceId, decision.endedAtMillis)
                host.onIdle()
            }

            is RestartDecision.Resume -> {
                // Ein neuer Hotspot hätte neue Zugangsdaten, und ins vorhandene WLAN wechselt die App nicht von selbst.
                if (host.savedMode(decision.spaceId) == HostMode.HOTSPOT) {
                    host.onEvent(RunEvent.Interrupted)
                    host.onIdle()
                    return
                }
                val port = beats.load()?.takeIf { it.spaceId == decision.spaceId }?.port ?: 0
                start(RunCommand.Start(decision.spaceId, port = port, resume = true))
            }
        }
    }

    /** Entscheidung über den aktiven Space, wenn kein Server läuft. */
    private suspend fun decideIdle(): RestartDecision =
        RestartPolicy.decide(
            active = host.activeSpan(),
            beat = beats.load(),
            nowWallMillis = clock.wallMillis(),
            nowElapsedMillis = clock.elapsedMillis(),
            batteryExempt = host.batteryExempt(),
        )

    /**
     * Beendet einen Space, während kein Server läuft (Frist um oder Gastgeber). Eine Unterbrechung bis zum Ende wird als Pause
     * festgehalten, danach ist der gespeicherte Lauf erledigt.
     */
    private suspend fun endWithoutServer(
        spaceId: SpaceId,
        endedAtMillis: Long,
    ) {
        beats.load()?.takeIf { it.spaceId == spaceId }?.let { beat ->
            host.recordPause(
                spaceId,
                PauseEvent(
                    startedAtMillis = beat.lastWallMillis,
                    durationMillis = (endedAtMillis - beat.lastWallMillis).coerceAtLeast(0L),
                    deepSleepMillis = 0L,
                ),
            )
        }
        host.endSpace(spaceId, endedAtMillis)
        beats.clear()
        runBeat = null
    }

    /**
     * Der Start scheitert. Mit [revert] geht der Space zurück auf Entwurf (wenn er gespeichert ist), sonst bleibt sein
     * Zustand. Der Dienst endet danach.
     */
    private suspend fun fail(
        setup: ServerSetup,
        event: RunEvent?,
        revert: Boolean,
    ) {
        host.stopHotspot()
        hotspot = null
        if (setup.persisted && revert) host.abortStart(setup.spaceId)
        event?.let(host::onEvent)
        deadline = null
        phase = Phase.Idle
        publish(RunState.Idle)
        host.onIdle()
    }

    /**
     * Der einzige Ende-Pfad, für den Gastgeber und für den Ablauf (ADR 0017, Nachtrag 21.10.2026). Der Space wird sofort
     * `ENDED`. Läuft der Server, bleibt er für den Nachlauf von [closeGraceMillis] offen: Authentifizierte Anfragen bekommen
     * `410` mit der Stoppzeit, Medien, Uploads und Beitritte gibt es nicht mehr. Danach stoppt der Server, und die Sperren
     * fallen. Pausiert ist der Server schon aus, dann endet der Betrieb sofort. Nur [StopReason.DESTROYED] lässt den Nachlauf
     * aus, weil der Dienst dann ohnehin endet.
     */
    private suspend fun stop(reason: StopReason) {
        val current = phase
        if (current is Phase.Closing) {
            // Der Nachlauf läuft schon. Ein Stopp gilt dem wartenden Start (er wird abgebrochen). Nur das Ende des Dienstes
            // bricht den Nachlauf ab. Jedes andere Ende ist bereits geschehen.
            when (reason) {
                StopReason.USER -> {
                    cancelQueued()
                }

                StopReason.DESTROYED -> {
                    val dropped = pendingStart
                    if (dropped != null) {
                        pendingStart = null
                        host.clearQueued()
                        host.abortStart(dropped.spaceId)
                    }
                    finishClosing(current)
                    if (dropped != null) host.onEvent(RunEvent.StartQueueEnded)
                }

                StopReason.EXPIRED -> {}
            }
            return
        }
        if (current is Phase.Idle) {
            // Ein Ende des Dienstes (DESTROYED) lässt den Space aktiv, nur der Gastgeber beendet ihn.
            if (reason == StopReason.USER) endInterrupted()
            host.onIdle()
            return
        }
        jobs?.cancel()
        jobs = null
        host.cancelExpiry()
        val setup = setupOf(current)
        if (reason == StopReason.DESTROYED) {
            closeServer(current)
            host.stopHotspot()
            host.releaseLocks()
            deadline = null
            pendingStart = null
            phase = Phase.Idle
            publish(RunState.Idle)
            host.onIdle()
            return
        }
        val now = clock.wallMillis()
        val endedAt = if (reason == StopReason.EXPIRED) minOf(now, setup.expiresAtMillis ?: now) else now
        // Ab hier gilt das Ende für jede Anfrage, auch während die Datenbank den Space schreibt.
        if (current is Phase.Running) closedAt = endedAt
        if (setup.persisted) host.endSpace(setup.spaceId, endedAt)
        // Ein beendeter Space hat keinen Lauf mehr zum Fortsetzen.
        beats.clear()
        runBeat = null
        deadline = null
        if (current is Phase.Running) {
            phase = Phase.Closing(setup, current.opened)
            publish(RunState.Idle)
            host.onClosing()
            graceJob =
                scope.launch {
                    delay(closeGraceMillis)
                    submit(RunCommand.GraceOver)
                }
        } else {
            // Pausiert: Der Server ist seit der Pause aus und nimmt nichts an. Ein Nachlauf würde nichts bringen.
            closeServer(current)
            host.stopHotspot()
            closedAt = null
            host.releaseLocks()
            phase = Phase.Idle
            publish(RunState.Idle)
            host.onIdle()
        }
    }

    /**
     * Der Gastgeber beendet einen unterbrochenen Space: aktiv in der Datenbank, aber ohne Server, etwa nach einem
     * Prozess-Tod. Er endet wie beim Ablauf ohne Server, ohne Server oder Hotspot zu starten. War die Frist schon um, gilt
     * sie als Ende. Ein Start, der im Nachlauf gewartet hat und nie lief, geht dagegen zurück auf Entwurf.
     */
    private suspend fun endInterrupted() {
        val (spaceId, endedAt) =
            when (val decision = decideIdle()) {
                RestartDecision.NothingToDo -> return
                is RestartDecision.Expired -> decision.spaceId to decision.endedAtMillis
                is RestartDecision.Resume -> decision.spaceId to clock.wallMillis()
                is RestartDecision.Interrupted -> decision.spaceId to clock.wallMillis()
            }
        if (host.queuedStart() == spaceId) {
            host.clearQueued()
            host.abortStart(spaceId)
            host.onEvent(RunEvent.StartCancelled)
            host.onEvent(RunEvent.StartQueueEnded)
            return
        }
        host.cancelExpiry()
        endWithoutServer(spaceId, endedAt)
        host.dismissAlert()
    }

    /** Die Frist des Nachlaufs ist um. Der Server stoppt. Ein Befehl, der nach dem Ende kommt, bleibt folgenlos. */
    private suspend fun graceOver() {
        val closing = phase as? Phase.Closing ?: return
        finishClosing(closing)
    }

    /**
     * Schließt den Nachlauf ab: Server stoppen, Sperren freigeben, Betrieb auf Leerlauf. Ein wartender Start läuft danach an,
     * sonst endet der Dienst.
     */
    private suspend fun finishClosing(closing: Phase.Closing) {
        graceJob?.cancel()
        graceJob = null
        closeQuietly(closing.opened)
        // Der Hotspot bleibt bis hierher, damit Gäste im Nachlauf das Ende noch erfahren.
        host.stopHotspot()
        hotspot = null
        host.releaseLocks()
        closedAt = null
        phase = Phase.Idle
        publish(RunState.Idle)
        val next = pendingStart
        pendingStart = null
        if (next != null) {
            // Die Merkung fällt mit der Übernahme. Scheitert der Start, geht der Space über `fail` auf Entwurf.
            host.clearQueued()
            // Die Meldung „wartet“ bleibt, bis der Start entschieden ist: gestartet, verweigert oder abgelehnt.
            start(next)
            host.onEvent(RunEvent.StartQueueEnded)
        } else {
            host.onIdle()
        }
    }

    private suspend fun heartbeat() {
        val current = phase
        if (current is Phase.Idle || current is Phase.Closing) return
        val wall = clock.wallMillis()
        val elapsed = clock.elapsedMillis()
        val beat = pauses.beat(wall, elapsed, clock.uptimeMillis())
        if (isClosed()) {
            stop(StopReason.EXPIRED)
            return
        }
        // Der letzte Herzschlag gilt auch in einer Pause: Ab hier beginnt eine Unterbrechung, falls der Prozess endet.
        runBeat = runBeat?.copy(lastWallMillis = wall, lastElapsedMillis = elapsed)?.also(beats::save)
        if (current is Phase.Running) {
            if (beat != null) {
                host.recordPause(current.setup.spaceId, beat)
                host.onEvent(RunEvent.PauseDetected(beat))
            }
            host.onRunningTick(
                runningState(
                    current.setup,
                    current.port,
                    current.address,
                    current.setup.startedAtMillis ?: clock.wallMillis(),
                ),
            )
        }
    }

    private suspend fun network(address: WifiAddress?) {
        when (val current = phase) {
            is Phase.Idle, is Phase.Closing -> {}

            is Phase.Running -> {
                when (val action = NetworkPolicy.whileRunning(current.address, address, verdictOf(address))) {
                    is NetworkAction.Resume -> {}

                    NetworkAction.Keep -> {
                        // Neue, bestätigte Verbindung mit denselben Adressen: Sie ist jetzt die Bezugs-Verbindung.
                        if (address != null && address.connection != current.address.connection) {
                            phase = Phase.Running(current.setup, current.opened, address, current.port)
                        }
                    }

                    NetworkAction.Lost -> {
                        pauseRunning(current, PauseCause.NETWORK_LOST, null, RunEvent.NetworkLost)
                    }

                    is NetworkAction.Changed -> {
                        pauseRunning(
                            current,
                            PauseCause.NETWORK_CHANGED,
                            action.address,
                            RunEvent.NetworkChanged(action.address),
                        )
                    }
                }
            }

            is Phase.Paused -> {
                when (val action = NetworkPolicy.whilePaused(current.lastAddress, address, verdictOf(address))) {
                    NetworkAction.Lost, NetworkAction.Keep -> {}

                    is NetworkAction.Resume -> {
                        resume(current, action.address)
                    }

                    is NetworkAction.Changed -> {
                        if (current.pending != action.address || current.cause != PauseCause.NETWORK_CHANGED) {
                            phase = current.copy(cause = PauseCause.NETWORK_CHANGED, pending = action.address)
                            publish(pausedState(setupOf(current), PauseCause.NETWORK_CHANGED, action.address))
                            host.onEvent(RunEvent.NetworkChanged(action.address))
                        }
                    }
                }
            }
        }
    }

    private fun verdictOf(address: WifiAddress?): WifiVerdict =
        address?.let(host::wifiVerdict) ?: WifiVerdict.Ask(securityUnknown = true)

    /** Der Gastgeber hat ein neues Netz bestätigt. Der Server bindet an die aktuelle Adresse. */
    private suspend fun confirm() {
        val paused = phase as? Phase.Paused ?: return
        if (paused.pending == null) return
        val current = host.currentWifi() ?: return
        resume(paused, current)
    }

    /** Der Gastgeber hat den Hinweis zur erneuerten Einladung beantwortet. Der Lauf selbst bleibt unverändert. */
    private fun settleInvite() {
        // Ohne laufenden Space gibt es nichts zu quittieren. Der Dienst endet dann gleich wieder. Im Nachlauf bleibt er.
        if (phase is Phase.Idle) {
            host.onIdle()
            return
        }
        if (!inviteRenewed) return
        inviteRenewed = false
        val running = phase as? Phase.Running ?: return
        publish(
            runningState(
                running.setup,
                running.port,
                running.address,
                running.setup.startedAtMillis ?: clock.wallMillis(),
            ),
        )
    }

    private suspend fun pauseRunning(
        running: Phase.Running,
        cause: PauseCause,
        pending: WifiAddress?,
        event: RunEvent,
    ) {
        try {
            running.opened.server.stop()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { closeQuietly(running.opened) }
            throw cancelled
        } catch (failure: Exception) {
            // Der Stopp kann fehlschlagen. Der Zustand gilt trotzdem als pausiert, der Server nimmt nichts mehr an.
        }
        phase = Phase.Paused(running.setup, running.opened, running.address, running.port, cause, pending)
        publish(pausedState(running.setup, cause, pending))
        host.onEvent(event)
    }

    private suspend fun resume(
        paused: Phase.Paused,
        address: WifiAddress,
    ) {
        val setup = paused.setup
        if (mode == HostMode.EXISTING_WIFI && host.wifiVerdict(address) != WifiVerdict.Allowed) {
            phase = paused.copy(cause = PauseCause.NETWORK_CHANGED, pending = address)
            publish(pausedState(setup, PauseCause.NETWORK_CHANGED, address))
            host.onEvent(RunEvent.NetworkChanged(address))
            return
        }
        val bound =
            bind(paused.opened.server, address, paused.port, setup) ?: run {
                host.onEvent(RunEvent.ResumeFailed)
                return
            }
        // Die Gäste haben den QR-Code mit dem Port vor der Pause. Weicht der Port ab, gilt dasselbe wie beim Start (ADR 0018,
        // Entscheidung 8): Hinweis in der Oberfläche und der neue Port wird gemerkt, auch für den nächsten Start.
        if (bound != paused.port) {
            addressChanged = true
            runBeat = runBeat?.copy(port = bound)?.also(beats::save)
            if (setup.persisted) {
                try {
                    host.savePort(setup.spaceId, bound)
                } catch (cancelled: CancellationException) {
                    // Abbruch des Dienstes: Der Server ist schon auf dem neuen Port gebunden. Er wird gestoppt, damit kein Port offen
                    // bleibt. Der Lauf wird nicht Running. Danach wird der Abbruch weitergereicht.
                    withContext(NonCancellable) { closeQuietly(paused.opened) }
                    throw cancelled
                } catch (failure: Exception) {
                    // Das Speichern scheitert: Der Server läuft trotzdem auf dem neuen Port, und der Hinweis bleibt. Beim nächsten
                    // Start versucht der Server den alten Port erneut und weicht sonst wieder aus.
                }
            }
        }
        // Der Hinweis „bitte bestätigen“ ist erledigt, sobald der Server wieder läuft.
        if (paused.cause == PauseCause.NETWORK_CHANGED) host.dismissAlert()
        phase = Phase.Running(setup, paused.opened, address, bound)
        publish(runningState(setup, bound, address, setup.startedAtMillis ?: clock.wallMillis()))
    }

    /**
     * Verlängert den Space (Paket 3.6a). Geprüft wird wie beim Start: aktiv, neue Endzeit in der Zukunft und nach dem bisherigen
     * Ende, Gesamtlaufzeit höchstens 30 Tage ab Start. Der Laufzeit-Anker (Start in Wand-Uhr und `elapsedRealtime`) bleibt
     * unverändert. Die Frist gilt damit wie zuvor: das frühere von Wand-Uhr und gemessener Laufzeit (ADR 0017). Der Wecker wird
     * neu gesetzt, die Gastgeber-Vorwarnung für die neue Endzeit neu geplant. Im Nachlauf gibt es nichts zu verlängern.
     */
    private suspend fun extend(command: RunCommand.Extend) {
        val current = phase
        if (current is Phase.Closing) return
        val now = clock.wallMillis()
        if (current is Phase.Idle) {
            // Kein Server läuft: Der Space ist aktiv und unterbrochen. Nur die Datenbank und der Wecker zählen.
            if (host.extendSpace(command.spaceId, command.endsAtMillis)) {
                host.cancelExpiry()
                host.scheduleExpiry(command.endsAtMillis)
                host.onExtended(command.spaceId, command.endsAtMillis)
            }
            host.onIdle()
            return
        }
        val setup = setupOf(current)
        if (setup.spaceId != command.spaceId) return
        val problem =
            SpaceRunPolicy.extendProblem(
                status = SpaceStatus.ACTIVE,
                startedAtMillis = setup.startedAtMillis,
                currentEndsAtMillis = setup.expiresAtMillis,
                newEndsAtMillis = command.endsAtMillis,
                nowWallMillis = now,
            )
        if (problem != null) return
        if (setup.persisted && !host.extendSpace(setup.spaceId, command.endsAtMillis)) return
        val newSetup = setup.copy(expiresAtMillis = command.endsAtMillis)
        deadline = deadline?.withEnd(command.endsAtMillis)
        val updated: Phase =
            when (current) {
                is Phase.Running -> {
                    Phase.Running(newSetup, current.opened, current.address, current.port)
                }

                is Phase.Paused -> {
                    Phase.Paused(
                        newSetup,
                        current.opened,
                        current.lastAddress,
                        current.port,
                        current.cause,
                        current.pending,
                    )
                }
            }
        phase = updated
        host.cancelExpiry()
        host.scheduleExpiry(command.endsAtMillis)
        host.onExtended(setup.spaceId, command.endsAtMillis)
        when (updated) {
            is Phase.Running -> {
                publish(
                    runningState(
                        newSetup,
                        updated.port,
                        updated.address,
                        newSetup.startedAtMillis ?: clock.wallMillis(),
                    ),
                )
            }

            is Phase.Paused -> {
                publish(pausedState(newSetup, updated.cause, updated.pending))
            }

            is Phase.Idle, is Phase.Closing -> {}
        }
    }

    private fun runningState(
        setup: ServerSetup,
        port: Int,
        address: WifiAddress,
        startedAtMillis: Long,
    ): RunState.Running =
        RunState.Running(
            spaceId = setup.spaceId,
            spaceName = setup.spaceName,
            port = port,
            address = address,
            startedAtMillis = startedAtMillis,
            expiresAtMillis = setup.expiresAtMillis,
            addressChanged = addressChanged,
            inviteRenewed = inviteRenewed,
            hotspot = hotspot,
            hotspotRestarted = hotspotRestarted,
            ownWifiLost = ownWifiLost,
            switchedToWifi = switchedToWifi,
        )

    /** Bindet an die Adresse. Gelingt der alte Port nicht, nimmt der Server einen freien. Liefert `null` bei Misserfolg. */
    private suspend fun bind(
        server: LocalServer,
        address: WifiAddress,
        preferredPort: Int,
        setup: ServerSetup,
    ): Int? {
        // Die eine Stelle, durch die jede Bindung geht: Start, Fortsetzen, Neustart, Netzwechsel (ADR 0028).
        if (mode == HostMode.EXISTING_WIFI && host.wifiVerdict(address) != WifiVerdict.Allowed) return null
        for (port in listOf(preferredPort, 0).distinct()) {
            try {
                return server.start(serverConfig(port, address, setup))
            } catch (cancelled: CancellationException) {
                // Abbruch des Dienstes: kein Ausweichen auf einen anderen Port. Der Aufrufer räumt auf und reicht ihn weiter.
                throw cancelled
            } catch (failure: Exception) {
                // Nächster Versuch mit einem freien Port.
            }
        }
        return null
    }

    private fun startJobs() {
        val inHotspot = mode == HostMode.HOTSPOT
        val watch =
            scope.launch {
                host.wifiChanges().collect { address ->
                    // Im Hotspot ist das eigene WLAN nur ein Hinweis, der Server hängt nicht daran.
                    submit(
                        if (inHotspot) RunCommand.OwnWifi(address != null) else RunCommand.Network(address),
                    )
                }
            }
        val access =
            if (inHotspot) {
                scope.launch { host.hotspotState().collect { submit(RunCommand.HotspotChanged) } }
            } else {
                null
            }
        val beat =
            scope.launch {
                while (true) {
                    delay(heartbeatMillis)
                    submit(RunCommand.Heartbeat)
                }
            }
        jobs = Jobs(watch, beat, access)
    }

    private fun pausedState(
        setup: ServerSetup,
        cause: PauseCause,
        pending: WifiAddress?,
    ): RunState.Paused =
        RunState.Paused(
            spaceId = setup.spaceId,
            spaceName = setup.spaceName,
            cause = cause,
            expiresAtMillis = setup.expiresAtMillis,
            pendingAddress = pending,
            hotspotFailure = hotspotFailure,
            wifiMissing = wifiMissing,
            wifiVerdict = pending?.takeIf { mode == HostMode.EXISTING_WIFI }?.let(host::wifiVerdict),
        )

    private fun publish(value: RunState) {
        state.value = value
    }

    private suspend fun closeServer(current: Phase) {
        val opened =
            when (current) {
                is Phase.Idle -> return
                is Phase.Running -> current.opened
                is Phase.Paused -> current.opened
                is Phase.Closing -> current.opened
            }
        closeQuietly(opened)
    }

    private suspend fun closeQuietly(opened: OpenedServer) {
        // Das Aufräumen läuft auch bei einem Abbruch zu Ende. Ein Abbruch wird nie geschluckt.
        withContext(NonCancellable) {
            try {
                opened.server.stop()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // Ein Fehler beim Stopp darf die Freigabe der Sperren nicht verhindern.
            } finally {
                opened.release()
            }
        }
    }

    private fun setupOf(current: Phase): ServerSetup =
        when (current) {
            is Phase.Idle -> error("Kein Space aktiv.")
            is Phase.Running -> current.setup
            is Phase.Paused -> current.setup
            is Phase.Closing -> current.setup
        }

    private fun serverConfig(
        port: Int,
        address: WifiAddress,
        setup: ServerSetup,
    ): ServerConfig = ServerConfig(port = port, subnet = address.subnet, debugLogging = setup.debugLogging)

    private sealed interface Phase {
        data object Idle : Phase

        class Running(
            val setup: ServerSetup,
            val opened: OpenedServer,
            val address: WifiAddress,
            val port: Int,
        ) : Phase

        class Paused(
            val setup: ServerSetup,
            val opened: OpenedServer,
            val lastAddress: WifiAddress,
            val port: Int,
            val cause: PauseCause,
            val pending: WifiAddress?,
        ) : Phase {
            fun copy(
                cause: PauseCause,
                pending: WifiAddress?,
            ): Paused = Paused(setup, opened, lastAddress, port, cause, pending)
        }

        /** Der Space ist beendet. Der Server läuft noch für den Nachlauf, Anfragen bekommen `410`. */
        class Closing(
            val setup: ServerSetup,
            val opened: OpenedServer,
        ) : Phase
    }

    private class Deadline(
        val expiresAtMillis: Long,
        val startedAtMillis: Long,
        val startedElapsedMillis: Long,
    ) {
        /** Dieselbe Messung mit einer neuen Frist. Start und gemessene Laufzeit bleiben die Anker (ADR 0017). */
        fun withEnd(newExpiresAtMillis: Long): Deadline =
            Deadline(newExpiresAtMillis, startedAtMillis, startedElapsedMillis)
    }

    private class Jobs(
        val watch: Job,
        val heartbeat: Job,
        val hotspot: Job?,
    ) {
        fun cancel() {
            watch.cancel()
            heartbeat.cancel()
            hotspot?.cancel()
        }
    }

    companion object {
        /**
         * Nachlauf nach jedem Ende, durch den Gastgeber oder durch den Ablauf (ADR 0017, Nachtrag 21.10.2026): Authentifizierte
         * Anfragen bekommen 410, Medien, Vorschauen, Uploads und Beitritte gibt es nicht mehr. Danach stoppt der Server. 60 s,
         * damit die Gäste-Seite die Ende-Ansicht sicher erreicht.
         */
        const val CLOSE_GRACE_MILLIS = 60_000L
    }
}
