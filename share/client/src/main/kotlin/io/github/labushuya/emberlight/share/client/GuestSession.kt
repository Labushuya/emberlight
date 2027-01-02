package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

/** Was schiefging, ohne dass der Zugang verfällt. */
enum class GuestProblem {
    WIFI_OFF,

    /** Die WLAN-Verbindung kam nicht zustande. */
    WIFI_REFUSED,

    /** Im WLAN, aber der Gastgeber antwortet nicht. */
    HOST_UNREACHABLE,
    CONNECTION_LOST,

    /** Nach dem Neustart der App: Ohne neuen Scan fehlen die Zugangsdaten. */
    SCAN_AGAIN,
}

/** Warum ein Beitritt oder ein Aufenthalt zu Ende ist. */
enum class GuestEnd {
    REJECTED,
    REMOVED,
    SPACE_ENDED,
    REQUEST_EXPIRED,
    REQUEST_WITHDRAWN,
    CODE_INVALID,
    NAME_INVALID,
    TOO_MANY,
    WRONG_KEY,
    WPA3_UNSUPPORTED,
    HOST_ACTIVE,
}

sealed interface GuestState {
    data object Idle : GuestState

    data class Connecting(
        val spaceName: String,
    ) : GuestState

    /** Die Anfrage liegt beim Gastgeber. */
    data class Waiting(
        val spaceName: String,
        val full: Boolean = false,
    ) : GuestState

    data class Joined(
        val spaceName: String,
    ) : GuestState

    data class Reconnecting(
        val spaceName: String,
        val wifiOff: Boolean,
        val admitted: Boolean,
        /** Die schnellen Versuche sind vorbei, bis zum nächsten liegt eine lange Pause. Dann wirkt [GuestSession.retry]. */
        val waiting: Boolean = false,
    ) : GuestState

    /** [admitted]: Es gibt einen Zugang. [canRetry]: Die Zugangsdaten des Netzes sind noch im Speicher. */
    data class Failed(
        val spaceName: String,
        val problem: GuestProblem,
        val admitted: Boolean,
        val canRetry: Boolean,
    ) : GuestState

    data class Ended(
        val spaceName: String,
        val reason: GuestEnd,
    ) : GuestState

    /** Ein Vorgang läuft, ein zweiter Beitritt hat keinen Platz. */
    val busy: Boolean
        get() = this is Connecting || this is Waiting || this is Joined || this is Reconnecting
}

/** Zeiten der Sitzung. Tests verkürzen sie. */
data class GuestTiming(
    /**
     * Zeitlimit der WLAN-Anfrage, die der Nutzer auslöst (Beitritt, „Erneut versuchen“). Android sucht je Anlauf rund
     * 30 s und bietet dann einen neuen an, manche Geräte zeigen das Netz erst im zweiten (gemessen).
     */
    val wifiTimeoutMillis: Int = 120_000,
    /** Zeitlimit je Anfrage der Rückkehr ab Android 11. Android 10 nimmt [wifiTimeoutMillis]. */
    val returnTimeoutMillis: Int = 60_000,
    /** Abstand der Nachfrage, solange die Gast-Ansicht offen ist. */
    val heartbeatMillis: Long = 5_000,
    /**
     * Abstand der Nachfrage, solange sie verdeckt ist. Sie hält fest, ob der Space noch läuft, und zeigt dem Gastgeber,
     * dass der Gast da ist. Medien werden dabei nicht übertragen.
     */
    val backgroundHeartbeatMillis: Long = 10_000,
    /**
     * Pausen vor den Versuchen der Rückkehr ab Android 11. Android 10 bekommt nur die erste. Die erste entfällt, wenn
     * das WLAN aus war und wieder an ist.
     */
    val reconnectPausesMillis: List<Long> = listOf(1_000, 5_000, 15_000, 30_000),
    /**
     * Danach, ab Android 11 und nur für zugelassene Gäste: lange Pausen, zusammen 33 Minuten. Erst dann gibt die
     * Sitzung auf. Höchstens acht weitere Anfragen, jede nur bei App im Vordergrund.
     */
    val patientPausesMillis: List<Long> = listOf(60_000L, 120_000L) + List(6) { 300_000L },
    val busyPauseMillis: Long = 6_000,
    val retryPauseMillis: Long = 1_000,
    /**
     * Um so viel länger als geplant darf das Warten zwischen zwei Nachfragen dauern, bevor der Gast von einer Pause seiner
     * eigenen App ausgeht. Die Zeit einer Anfrage zählt nicht: Eine langsame Antwort oder ein WLAN-Abbruch ist keine Pause.
     * 60 s liegen über dem verzögerten Aufwachen eines Geräts und deutlich unter den Minuten, die ein Gerät die App
     * angehalten hat (ADR 0033, Nachtrag Pausenhinweis).
     */
    val pauseThresholdMillis: Long = 60_000L,
)

private const val WIFI_GRACE_MILLIS = 5_000L
private const val LOSS_GRACE_MILLIS = 2_000L
private const val FIRST_SDK_SILENT_RECONNECT = 30
private const val BUSY_TRIES = 3
private const val CONNECT_TRIES = 2
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_GONE = 410
private const val MILLIS = 1_000L
private const val CAUSE_DEPTH = 8

/**
 * Der Aufenthalt als Gast, vom WLAN bis zum Verlassen. Alle Aufrufe kommen von dem Thread, auf dem [scope] läuft.
 * Höchstens eine WLAN-Anfrage ist offen; sie endet mit dem Auftrag, der sie gestellt hat.
 */
class GuestSession(
    private val scope: CoroutineScope,
    private val wifi: GuestWifi,
    private val links: GuestLinks,
    private val vault: GuestVault,
    private val role: GuestRole,
    private val sdk: Int,
    private val timing: GuestTiming = GuestTiming(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /**
     * Uhr, die auch im Ruhezustand weiterläuft (`SystemClock.elapsedRealtime` auf dem Gerät). Nur damit misst der Gast, ob
     * seine App angehalten war. Die Wand-Uhr taugt dafür nicht, der Nutzer kann sie verstellen.
     */
    private val elapsedMillis: () -> Long,
    private val trace: GuestTrace = GuestTrace(nowMillis),
) {
    private enum class Outcome { DONE, LOST, REFUSED, UNREACHABLE }

    private data class Screen(
        val visible: Boolean = false,
        val leaving: Boolean = false,
    )

    private var target: GuestTarget? = null
    private var displayName = ""
    private var attempt = 0
    private var admitted = false
    private var job: Job? = null
    private var inSpace = false

    /** Womit die nächste Anfrage ausgelöst wurde, nur für [trace]. */
    private var origin = ""
    private val retryNow = MutableStateFlow(0)

    private val screen = MutableStateFlow(Screen())
    private val foreground = MutableStateFlow(true)
    private val mutableState = MutableStateFlow(idle())
    private val pauseShown = MutableStateFlow(false)

    /**
     * Ob der Gast bemerkt hat, dass seine App angehalten war, und den Hinweis noch nicht geschlossen hat. Gilt für eine
     * Sitzung: Ein neuer Beitritt oder das Verlassen setzt ihn zurück. Ein neues Anhalten zeigt ihn wieder.
     */
    val pauseNotice: StateFlow<Boolean> = pauseShown.asStateFlow()

    val state: StateFlow<GuestState> = mutableState.asStateFlow()

    private val mutableContent = MutableStateFlow<GuestContent?>(null)
    private val mutableInfo = MutableStateFlow<SpaceInfo?>(null)

    /** Der Inhalt des Space, nur solange die Verbindung steht. */
    val content: StateFlow<GuestContent?> = mutableContent.asStateFlow()

    /** Die letzte Auskunft des Gastgebers: Ende, Speicher, Grenzen und der Stand der Medienliste. */
    val info: StateFlow<SpaceInfo?> = mutableInfo.asStateFlow()

    /** Kennung des Space, in dem die Sitzung zuletzt war. */
    var spaceId: String? = null
        private set

    /** Ob die App im Vordergrund ist, siehe [setForeground]. */
    val inForeground: StateFlow<Boolean> get() = foreground

    /** Ob die Gast-Ansicht zu sehen ist. Nur dann fragt die Sitzung beim Gastgeber nach. */
    fun setVisible(visible: Boolean) {
        screen.update { it.copy(visible = visible) }
        // War der Space inzwischen vorbei, sagt die Ansicht das statt „keine Verbindung“.
        val failed = mutableState.value as? GuestState.Failed ?: return
        if (visible && failed.admitted && endedByClock()) {
            mutableState.value = GuestState.Ended(failed.spaceName, GuestEnd.SPACE_ENDED)
        }
    }

    /** Ob die App im Vordergrund ist. Nur dann darf sie ein WLAN anfragen. */
    fun setForeground(inForeground: Boolean) {
        if (foreground.value != inForeground) trace.record("vordergrund=${yesNo(inForeground)}")
        foreground.value = inForeground
    }

    fun join(
        target: GuestTarget,
        displayName: String,
    ) {
        if (mutableState.value.busy) return
        this.target = target
        this.displayName = displayName
        attempt = 0
        admitted = false
        mutableInfo.value = null
        origin = "beitritt"
        pauseShown.value = false
        start(target)
    }

    /**
     * Neuer Versuch auf Knopfdruck. Nach einem Fehlschlag des WLANs beim Beitritt mit der nächsten Art aus
     * [wifiAttempts].
     * Während einer langen Pause der Rückkehr beginnt der nächste Versuch sofort, auf demselben Weg wie von selbst.
     */
    fun retry() {
        val state = mutableState.value
        if (state is GuestState.Reconnecting) {
            if (state.waiting) retryNow.update { it + 1 }
            return
        }
        val failed = state as? GuestState.Failed ?: return
        val current = target ?: return
        if (failed.canRetry) {
            origin = "knopf"
            start(current)
        }
    }

    /** Bricht ab. Eine offene Anfrage wird zurückgezogen. Ein Zugang bleibt, dafür gibt es [leave]. */
    fun cancel() {
        // Sofort abbrechen. Der nächste Versuch wartet in [start], bis der Auftrag aufgeräumt hat.
        job?.cancel()
        val current = target
        mutableState.value =
            if (admitted && current != null) {
                GuestState.Failed(current.spaceName, GuestProblem.CONNECTION_LOST, admitted = true, canRetry = true)
            } else {
                idle()
            }
    }

    /** Verlässt den Space und verwirft den Zugang. Ohne Verbindung erfährt der Gastgeber es nicht. */
    fun leave() {
        vault.clear()
        admitted = false
        target = null
        pauseShown.value = false
        if (inSpace) {
            screen.update { it.copy(leaving = true) }
        } else {
            job?.cancel()
        }
        mutableState.value = GuestState.Idle
    }

    /** Der Hinweis zur Pause ist geschlossen. Erst ein neues Anhalten zeigt ihn in dieser Sitzung wieder. */
    fun closePauseNotice() {
        pauseShown.value = false
    }

    /** Die Meldung zum Ende ist gelesen. */
    fun acknowledge() {
        if (mutableState.value is GuestState.Ended) mutableState.value = idle()
    }

    private fun idle(): GuestState =
        vault.load()?.let {
            GuestState.Failed(it.spaceName, GuestProblem.SCAN_AGAIN, admitted = true, canRetry = false)
        } ?: GuestState.Idle

    private fun start(target: GuestTarget) {
        mutableState.value = GuestState.Connecting(target.spaceName)
        val previous = job
        job =
            scope.launch {
                // Ein laufendes Verlassen darf seine Abmeldung noch senden.
                if (!screen.value.leaving) previous?.cancel()
                previous?.join()
                screen.update { it.copy(leaving = false) }
                if (!role.claim()) {
                    end(target, GuestEnd.HOST_ACTIVE)
                    return@launch
                }
                try {
                    run(target)
                } finally {
                    role.release()
                }
            }
    }

    private suspend fun run(target: GuestTarget) {
        val kinds = wifiAttempts(target.security, sdk, wifi.wpa3Supported)
        if (kinds.isEmpty()) {
            end(target, GuestEnd.WPA3_UNSUPPORTED)
            return
        }
        if (!wifi.enabled.value) {
            fail(target, GuestProblem.WIFI_OFF)
            return
        }
        var outcome = connect(target, kinds, timing.wifiTimeoutMillis)
        // Geht das Netz während des Verlassens verloren, gibt es keine Rückkehr: Sie stellte sonst eine neue Anfrage.
        while (outcome == Outcome.LOST && !screen.value.leaving) outcome = reconnect(target, kinds)
        when (outcome) {
            Outcome.REFUSED -> {
                attempt++
                fail(target, GuestProblem.WIFI_REFUSED)
            }

            Outcome.UNREACHABLE -> {
                fail(target, GuestProblem.HOST_UNREACHABLE)
            }

            Outcome.DONE, Outcome.LOST -> {}
        }
    }

    /**
     * Wartet auf das WLAN und fragt neu an. Die alte Anfrage ist schon gelöst, ein neues Objekt ist nötig (gemessen).
     * Android 10 zeigt bei jeder Anfrage einen Dialog, dort gibt es je Rückkehr nur einen Versuch. Neuere Geräte fragen
     * ein freigegebenes Netz ohne Dialog an, ein zugelassener Gast versucht es dort nach den schnellen Versuchen mit
     * langen Pausen weiter. Die Verschlüsselung bleibt die der letzten Verbindung: Eine andere wäre nicht freigegeben
     * und zeigte einen Dialog.
     */
    private suspend fun reconnect(
        target: GuestTarget,
        kinds: List<Boolean>,
    ): Outcome {
        val silent = sdk >= FIRST_SDK_SILENT_RECONNECT
        val all = timing.reconnectPausesMillis
        val quick = if (silent) all else all.take(1)
        // Android 10 zeigt ein Fenster zum Verbinden und wartet dort so lange wie beim Beitritt (gemessen).
        val limit = if (silent) timing.returnTimeoutMillis else timing.wifiTimeoutMillis
        while (true) {
            showReconnecting(target)
            // War das WLAN aus, folgt der erste Versuch ohne Pause, sobald es wieder an ist. Das Warten darauf gibt
            // vorher ab: Der Dienst hat seine Sperren dann schon gelöst.
            val wifiWasOff = !wifi.enabled.value
            wifi.enabled.first { it }
            showReconnecting(target)
            val pauses = quick + if (silent && admitted) timing.patientPausesMillis else emptyList()
            for ((index, pause) in pauses.withIndex()) {
                val patient = index >= quick.size
                origin = "auto"
                when {
                    patient -> waitPatiently(target, pause)
                    index > 0 || !wifiWasOff -> delay(pause)
                }
                if (!wifi.enabled.value) break
                foreground.first { it }
                // Nach der Uhr vorbei: [fail] sagt das, weitere lange Pausen lohnen nicht.
                if (patient && endedByClock()) break
                showReconnecting(target)
                val outcome = connect(target, kinds, limit)
                if (outcome == Outcome.DONE || outcome == Outcome.LOST) return outcome
            }
            if (wifi.enabled.value) {
                fail(target, GuestProblem.CONNECTION_LOST)
                return Outcome.DONE
            }
        }
    }

    /** Lange Pause. Sie endet vorzeitig mit dem Knopf, bei WLAN aus oder wenn die App wieder nach vorn kommt. */
    private suspend fun waitPatiently(
        target: GuestTarget,
        millis: Long,
    ) {
        val seen = retryNow.value
        showReconnecting(target, waiting = true)
        withTimeoutOrNull(millis) {
            merge(
                retryNow.filter { it != seen }.map { "knopf" },
                wifi.enabled.filter { !it }.map { "auto" },
                foreground.dropWhile { it }.filter { it }.map { "vordergrund" },
            ).first()
        }?.let { origin = it }
    }

    private fun showReconnecting(
        target: GuestTarget,
        waiting: Boolean = false,
    ) {
        mutableState.value =
            GuestState.Reconnecting(target.spaceName, wifiOff = !wifi.enabled.value, admitted, waiting)
    }

    /** Eine WLAN-Anfrage samt allem, was darüber läuft. Sie ist am Ende in jedem Fall gelöst. */
    private suspend fun connect(
        target: GuestTarget,
        kinds: List<Boolean>,
        timeoutMillis: Int,
    ): Outcome {
        val events = Channel<WifiEvent>(Channel.UNLIMITED)
        val wpa3 = kinds[attempt % kinds.size]
        val asked = nowMillis()

        fun note(event: String) = trace.record("$event nach=${nowMillis() - asked}ms")
        trace.record(
            "anfrage quelle=$origin wpa=${if (wpa3) 3 else 2} wlan=${yesNo(wifi.enabled.value)} " +
                "vordergrund=${yesNo(foreground.value)}",
        )
        val request =
            wifi.request(target.ssid, target.passphrase, wpa3, timeoutMillis) { events.trySend(it) }
        try {
            val first = withTimeoutOrNull(timeoutMillis + WIFI_GRACE_MILLIS) { events.receive() }
            note(
                when (first) {
                    is WifiEvent.Available -> "onAvailable"
                    WifiEvent.Unavailable -> "onUnavailable"
                    WifiEvent.Lost -> "onLost"
                    null -> "eigenes-zeitlimit"
                },
            )
            val available = first as? WifiEvent.Available ?: return Outcome.REFUSED
            val network = RevocableNetwork(available.network)
            return coroutineScope {
                val talking = async { talk(network, target) }
                val watching =
                    launch {
                        while (events.receive() != WifiEvent.Lost) {
                            // Nur der Verlust zählt.
                        }
                        note("onLost")
                        network.revoke()
                        talking.cancel()
                    }
                talking.join()
                if (!network.revoked && talking.await() == Outcome.UNREACHABLE) {
                    // Der Fehler kommt oft vor der Meldung „verloren“.
                    withTimeoutOrNull(LOSS_GRACE_MILLIS) { watching.join() }
                }
                watching.cancel()
                if (network.revoked) Outcome.LOST else talking.await()
            }
        } finally {
            request.close()
            note("geloest")
        }
    }

    private suspend fun talk(
        network: BoundNetwork,
        target: GuestTarget,
    ): Outcome =
        try {
            returnWithToken(network, target) ?: ask(network, target)
        } catch (failure: SSLException) {
            if (isForeignKey(failure)) end(target, GuestEnd.WRONG_KEY) else Outcome.UNREACHABLE
        } catch (failure: IOException) {
            Outcome.UNREACHABLE
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: IllegalArgumentException) {
            // Unbrauchbare Antwort oder unbrauchbare Angaben der Gegenseite.
            Outcome.UNREACHABLE
        } catch (unexpected: IllegalStateException) {
            Outcome.UNREACHABLE
        }

    /** Mit gespeichertem Zugang zurück, ohne neue Zulassung. `null`: Es braucht eine neue Anfrage. */
    private suspend fun returnWithToken(
        network: BoundNetwork,
        target: GuestTarget,
    ): Outcome? {
        val stored = vault.remembered()?.takeIf { it.fingerprint == target.fingerprint } ?: return null
        links.open(network, target, stored.token).use { link ->
            try {
                if (link.me().spaceId == stored.spaceId) {
                    spaceId = stored.spaceId
                    return stay(link, target)
                }
                vault.clear()
            } catch (refused: SpaceApiException) {
                return when (refused.status) {
                    HTTP_UNAUTHORIZED -> {
                        vault.clear()
                        // Nach einem neuen Scan fragt die App einfach wieder an.
                        if (admitted) end(target, GuestEnd.REMOVED) else null
                    }

                    HTTP_GONE -> {
                        vault.clear()
                        end(target, GuestEnd.SPACE_ENDED)
                    }

                    else -> {
                        Outcome.UNREACHABLE
                    }
                }
            }
        }
        return null
    }

    private suspend fun ask(
        network: BoundNetwork,
        target: GuestTarget,
    ): Outcome {
        var busy = 0
        var unreachable = 0
        while (true) {
            var asked = false
            val result =
                try {
                    links.open(network, target, null).use { link ->
                        link.join(
                            target.inviteSecret,
                            displayName,
                            onWaiting = {
                                asked = true
                                mutableState.value = GuestState.Waiting(target.spaceName)
                            },
                            onFull = { mutableState.value = GuestState.Waiting(target.spaceName, it) },
                        )
                    }
                } catch (refused: SpaceApiException) {
                    when (refused.code) {
                        "invite_invalid" -> {
                            return end(target, GuestEnd.CODE_INVALID)
                        }

                        "name_invalid" -> {
                            return end(target, GuestEnd.NAME_INVALID)
                        }

                        // Die eigene Anfrage von vor dem Verbindungsverlust kann noch offen sein.
                        "too_many_requests" -> {
                            if (++busy > BUSY_TRIES) return end(target, GuestEnd.TOO_MANY)
                            delay(timing.busyPauseMillis)
                            continue
                        }

                        else -> {
                            return Outcome.UNREACHABLE
                        }
                    }
                }
            return when (result) {
                is JoinResult.Admitted -> {
                    admittedWith(network, target, result)
                }

                JoinResult.Rejected -> {
                    end(target, GuestEnd.REJECTED)
                }

                JoinResult.Expired -> {
                    end(target, GuestEnd.REQUEST_EXPIRED)
                }

                JoinResult.Withdrawn -> {
                    end(target, GuestEnd.REQUEST_WITHDRAWN)
                }

                JoinResult.SpaceEnded -> {
                    end(target, GuestEnd.SPACE_ENDED)
                }

                JoinResult.ConnectionLost -> {
                    // Gleich nach dem Verbinden fehlt manchmal noch die Route.
                    if (!asked && ++unreachable <= CONNECT_TRIES) {
                        delay(timing.retryPauseMillis)
                        continue
                    }
                    Outcome.UNREACHABLE
                }
            }
        }
    }

    private suspend fun admittedWith(
        network: BoundNetwork,
        target: GuestTarget,
        result: JoinResult.Admitted,
    ): Outcome =
        links.open(network, target, result.token).use { link ->
            val endsAt =
                try {
                    link.space().remainingSeconds?.let { nowMillis() / MILLIS + it }
                } catch (lost: IOException) {
                    null
                }
            vault.save(
                GuestMembership(
                    fingerprint = target.fingerprint,
                    spaceId = result.spaceId,
                    spaceName = target.spaceName,
                    token = result.token,
                    // Ohne Angabe verfällt der Zugang nach einem Tag.
                    endsAtEpochSeconds = endsAt ?: (nowMillis() / MILLIS + FALLBACK_SECONDS),
                ),
            )
            spaceId = result.spaceId
            stay(link, target)
        }

    /** Im Space. Nachgefragt wird nur, solange die Gast-Ansicht zu sehen ist. */
    private suspend fun stay(
        link: GuestLink,
        target: GuestTarget,
    ): Outcome {
        admitted = true
        inSpace = true
        try {
            mutableContent.value = link.content
            mutableState.value = GuestState.Joined(target.spaceName)
            while (true) {
                if (screen.value.leaving) {
                    try {
                        link.leave()
                    } catch (lost: IOException) {
                        // Ohne Verbindung bleibt der Eintrag beim Gastgeber, der Token ist hier verworfen.
                    }
                    return Outcome.DONE
                }
                try {
                    val info = link.space()
                    mutableInfo.value = info
                    info.remainingSeconds?.let { vault.extend(nowMillis() / MILLIS + it) }
                } catch (refused: SpaceApiException) {
                    if (screen.value.leaving) return Outcome.DONE
                    if (refused.status == HTTP_UNAUTHORIZED) {
                        vault.clear()
                        return end(target, GuestEnd.REMOVED)
                    }
                    if (refused.status == HTTP_GONE) {
                        vault.clear()
                        return end(target, GuestEnd.SPACE_ENDED)
                    }
                } catch (lost: IOException) {
                    // Den Verlust des Netzes meldet das WLAN.
                }
                val visible = screen.value.visible
                val pause = if (visible) timing.heartbeatMillis else timing.backgroundHeartbeatMillis
                // Nur das Zeigen der Ansicht fragt sofort nach, das Verdecken (etwa die Galerie) löst nichts aus.
                val waitingSince = elapsedMillis()
                withTimeoutOrNull(pause) { screen.first { (it.visible && !visible) || it.leaving } }
                noteWait(waitingSince, pause)
            }
        } finally {
            inSpace = false
            // Vor dem Schließen der Verbindung: Übertragungen sehen den Verlust und nicht einen Fehler.
            mutableContent.value = null
        }
    }

    /**
     * Prüft ein Warten zwischen zwei Nachfragen. Gemessen wird nur das Warten, nicht die Anfrage: Eine langsame Antwort
     * und ein WLAN-Abbruch verlängern es nicht. Ist es um mehr als [GuestTiming.pauseThresholdMillis] länger gewesen als
     * geplant, hat das Gerät die App angehalten.
     */
    private fun noteWait(
        sinceElapsed: Long,
        plannedMillis: Long,
    ) {
        val excess = elapsedMillis() - sinceElapsed - plannedMillis
        if (excess > timing.pauseThresholdMillis) pauseShown.value = true
    }

    /** Ein gemerkter Zugang, dessen bekanntes Ende vorbei ist. */
    private fun endedByClock() = vault.load() == null && vault.remembered() != null

    private fun fail(
        target: GuestTarget,
        problem: GuestProblem,
    ) {
        mutableState.value =
            if (admitted && endedByClock()) {
                // Nach der Uhr ist der Space vorbei. Der Zugang bleibt gemerkt, falls doch verlängert wurde.
                GuestState.Ended(target.spaceName, GuestEnd.SPACE_ENDED)
            } else {
                GuestState.Failed(target.spaceName, problem, admitted, canRetry = true)
            }
    }

    private fun end(
        target: GuestTarget,
        reason: GuestEnd,
    ): Outcome {
        mutableState.value = GuestState.Ended(target.spaceName, reason)
        return Outcome.DONE
    }

    private fun yesNo(value: Boolean) = if (value) "an" else "aus"

    private fun isForeignKey(failure: Throwable): Boolean =
        generateSequence(failure) { it.cause }
            .take(CAUSE_DEPTH)
            .any { it is CertificateException || it is SSLPeerUnverifiedException }

    private companion object {
        const val FALLBACK_SECONDS = 86_400L
    }
}
