package io.github.labushuya.emberlight.share.server

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.labushuya.emberlight.share.network.Hotspot
import io.github.labushuya.emberlight.share.network.HotspotState
import io.github.labushuya.emberlight.share.network.Hotspots
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.invite.AndroidKeyStoreHostKey
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.participants.AndroidKeyStoreInviteSecretCipher
import io.github.labushuya.emberlight.share.space.participants.InviteSecretCipher
import io.github.labushuya.emberlight.share.space.retention.SpacePurge
import io.github.labushuya.emberlight.share.space.run.ActiveSpan
import io.github.labushuya.emberlight.share.space.run.PauseEvent
import io.github.labushuya.emberlight.share.space.run.PrefsRunBeatStore
import io.github.labushuya.emberlight.share.space.run.RunBeatStore
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.SystemRunClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/**
 * Foreground-Service für den lokalen Server (ADR 0012, ADR 0013, ADR 0017). Typ `connectedDevice`, weil `dataSync` ein
 * Zeitlimit hat. Der Dienst selbst ist dünn: Er übersetzt Intents in Befehle für den [SpaceRunner], der Start, Stopp,
 * Pausen und Fortsetzen seriell abarbeitet. Er stellt die Umgebung bereit: Sperren, Wecker, Hotspot, Benachrichtigungen.
 *
 * Solange der Server läuft, halten CPU-Wakelock und WLAN-Lock den Betrieb wach. Der Dienst startet nach einem
 * Prozess-Tod neu (`START_STICKY`, ADR 0017, Neustart). Ein Prozess-Tod oder ein Abbruch durch das System beendet den
 * Space nie. Er bleibt aktiv und unterbrochen, bis der Gastgeber ihn in der App fortsetzt: Die App öffnet nie von selbst
 * einen neuen Hotspot (ADR 0028).
 */
class SpaceServerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val host = ServiceHost()
    private val beats: RunBeatStore by lazy { beatStoreFactory(this) }
    private val runner: SpaceRunner by lazy {
        SpaceRunner(scope, SystemRunClock, host, runStateFlow, beats, closeGraceMillis = closeGraceMillis)
    }
    private lateinit var runnerJob: Job

    /** Kennung des letzten Intents. `stopSelf` mit ihr beendet den Dienst nur, wenn kein neuerer Auftrag wartet. */
    @Volatile
    private var lastStartId = 0

    /** CPU- und WLAN-Sperre. Entsteht beim ersten erfolgreichen Start. */
    @Volatile
    private var locks: ServerLocks? = null

    /** Der wartende Start im Nachlauf, über Prozess-Tod hinweg gemerkt (ADR 0017, Nachtrag 22.10.2026). */
    private val queuedStarts: QueuedStartStore by lazy {
        QueuedStartStore(getSharedPreferences(QUEUED_START_PREFS, MODE_PRIVATE))
    }

    private val hotspot: Hotspot by lazy { hotspotFactory(this) }

    override fun onCreate() {
        super.onCreate()
        runnerJob = runner.run()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        lastStartId = startId
        // START_STICKY: Nach einem Prozess-Tod startet das System den Dienst mit einem Intent ohne Auftrag neu.
        if (intent == null) {
            restartAfterProcessDeath(startId)
            return START_STICKY
        }
        when (intent.action) {
            ACTION_STOP -> {
                // Nur die App selbst sendet den Stopp (nicht exportiert). „Sofort löschen“ kommt nur mit der Bestätigung im Dialog.
                val purgeSofort = intent.getBooleanExtra(EXTRA_PURGE_SOFORT, false)
                runner.submit(RunCommand.Stop(StopReason.USER, purgeSofort = purgeSofort))
                return START_STICKY
            }

            ACTION_EXPIRE -> {
                runner.submit(RunCommand.Expire)
                return START_STICKY
            }

            ACTION_RESTART_HOTSPOT -> {
                runner.submit(RunCommand.RestartHotspot)
                return START_STICKY
            }

            ACTION_CANCEL_START -> {
                runner.cancelHotspotStart()
                if (runState.value is RunState.Idle) stopSelf(startId)
                return START_STICKY
            }

            ACTION_INVITE_SETTLED -> {
                // Der Verarbeiter entscheidet, ob der Dienst danach endet. Im Nachlauf läuft er weiter.
                runner.submit(RunCommand.InviteSettled)
                return START_STICKY
            }

            ACTION_EXTEND -> {
                // Ohne gültige Angaben nichts tun. Die Prüfung der Endzeit macht der Verarbeiter.
                val spaceId = intent.getStringExtra(EXTRA_SPACE_ID)?.let(::SpaceId)
                val endsAt = intent.getLongExtra(EXTRA_ENDS_AT, -1L)
                if (spaceId != null && endsAt > 0L) runner.submit(RunCommand.Extend(spaceId, endsAt))
                return START_STICKY
            }
        }
        // Vordergrund zuerst: Android verlangt den Aufruf kurz nach startForegroundService. Auch unbekannte Aufrufe
        // erfüllen diese Pflicht, bevor der Dienst wieder endet.
        if (!ensureForeground()) {
            Log.e(TAG, "Vordergrund-Start verweigert, der Dienst endet.")
            stopSelf(startId)
            return START_STICKY
        }
        if (intent.action != ACTION_START) {
            // Unbekannter Aufruf ohne Auftrag: Der Dienst endet, wenn kein Space läuft.
            if (runState.value is RunState.Idle) stopSelf(startId)
            return START_STICKY
        }
        val spaceId = intent.getStringExtra(EXTRA_SPACE_ID)?.let(::SpaceId) ?: SpaceId.generate()
        val port = intent.getIntExtra(EXTRA_PORT, 0)
        val resume = intent.getBooleanExtra(EXTRA_RESUME, false)
        // Auch Starts, die nicht aus der Oberfläche kommen, gehen durch die Sperre Gastgeber oder Gast.
        if (!DeviceRole.beginHostStart(this)) {
            postAlert(getString(R.string.space_server_guest_active))
            if (runState.value is RunState.Idle) stopSelf(startId)
            return START_STICKY
        }
        hotspotFailureFlow.value = null
        runner.submit(RunCommand.Start(spaceId, port, resume))
        DeviceRole.endHostStart()
        return START_STICKY
    }

    /**
     * Neustart nach einem Prozess-Tod. Ohne gespeicherten Lauf gibt es nichts fortzusetzen: Der Dienst endet, ohne in den
     * Vordergrund zu gehen. Sonst geht er in den Vordergrund und entscheidet der Verarbeiter. Scheitert der Vordergrund-
     * Start, endet der Dienst. Der Space bleibt `ACTIVE` und unterbrochen (ADR 0017).
     */
    private fun restartAfterProcessDeath(startId: Int) {
        val queued = queuedStarts.queued()
        if (queued == null && beats.load() == null) {
            stopSelf(startId)
            return
        }
        // Ein wartender Start braucht keinen Vordergrund: Der Verarbeiter setzt ihn nur auf Entwurf zurück (ADR 0017).
        if (queued == null && !ensureForeground()) {
            Log.w(TAG, "Neustart ohne Vordergrund: der Space bleibt unterbrochen.")
            stopSelf(startId)
            return
        }
        runner.submit(RunCommand.Restart)
    }

    override fun onDestroy() {
        // Sperren sofort lösen. Der Verarbeiter beendet danach einen laufenden Server und schließt den Kanal.
        locks?.release()
        runner.shutdown()
        closingFlow.value = false
        runnerJob.invokeOnCompletion { scope.cancel() }
        super.onDestroy()
    }

    /** Umgebung des Verarbeiters. Alles, was Android braucht, läuft hier. */
    private inner class ServiceHost : RunHost {
        private val runs: SpaceRunRepository by lazy {
            SpaceRunRepository(SpacesDatabase.shared(applicationContext), SystemRunClock)
        }

        /** Gemerkte Benachrichtigungen zum Ende. Eigene Einstellungsdatei, damit nichts doppelt kommt (ADR 0017). */
        private val endNotices: EndNoticeStore by lazy {
            PrefsEndNoticeStore(this@SpaceServerService.getSharedPreferences(END_NOTICE_PREFS, MODE_PRIVATE))
        }

        override suspend fun setupFor(
            spaceId: SpaceId,
            resuming: Boolean,
        ): ServerSetup? {
            if (!localNetworkAllowed()) {
                Log.w(TAG, "ACCESS_LOCAL_NETWORK fehlt auf API ${Build.VERSION.SDK_INT}, der Start ist abgelehnt.")
                // Ein frischer Start geht zurück auf Entwurf. Ein fortgesetzter Space bleibt aktiv und unterbrochen.
                if (!resuming) runs.abortStart(spaceId)
                return null
            }
            serverSetupProvider()?.let { return it }
            val record = runs.findActive()?.takeIf { it.id == spaceId } ?: return null
            return record.toServerSetup(port = runs.portOf(spaceId))
        }

        override suspend fun activeSpan(): ActiveSpan? =
            runs.findActive()?.let { ActiveSpan(it.id, it.startedAt, it.expiresAt) }

        override suspend fun savePort(
            spaceId: SpaceId,
            port: Int,
        ) {
            runs.savePort(spaceId, port)
        }

        override suspend fun openServer(
            setup: ServerSetup,
            closure: SpaceClosure,
        ): OpenedServer {
            val runtime = SpaceRuntime.open(applicationContext, setup, inviteCipherFactory())
            ActiveSpaces.publish(runtime.access)
            val requests = watchJoinRequests(runtime.access)
            return OpenedServer(
                serverFactory(runtime, setup, closure),
                // Die Vault bleibt offen: Der Vorschau-Worker und ein Upload aus der App laufen weiter (Paket 3.5c).
                release = {
                    requests.cancel()
                    ActiveSpaces.clear(setup.spaceId)
                },
                inviteRenewed = runtime.access.inviteRenewed,
                renewInvite = { runtime.access.rotateInvite() },
            )
        }

        override suspend fun startHotspot(): HotspotState = hotspot.start()

        override fun stopHotspot() {
            // Erst hier ist der Nachlauf vorbei: Server und Hotspot sind aus.
            closingFlow.value = false
            hotspot.stop()
        }

        override fun dismissHotspotAlert() {
            NotificationManagerCompat.from(this@SpaceServerService).cancel(HOTSPOT_NOTIFICATION_ID)
        }

        override fun dismissAlert() {
            NotificationManagerCompat.from(this@SpaceServerService).cancel(ALERT_NOTIFICATION_ID)
        }

        override fun hotspotState(): StateFlow<HotspotState> = hotspot.state

        override fun acquireLocks() {
            val current = locks ?: locksFactory(this@SpaceServerService).also { locks = it }
            current.acquire()
        }

        override fun releaseLocks() {
            locks?.release()
        }

        override fun scheduleExpiry(atMillis: Long) {
            alarmManager().setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, expiryIntentPending())
        }

        override fun cancelExpiry() {
            alarmManager().cancel(expiryIntentPending())
        }

        override suspend fun endSpace(
            spaceId: SpaceId,
            endedAtMillis: Long,
        ) {
            // Name und Aufbewahrung stehen noch in der Tabelle, bevor das Ende sie abschließt.
            val info = runs.endingInfoOf(spaceId)
            runs.end(spaceId, endedAtMillis)
            discardPartialUploads(spaceId)
            dismissHotspotAlert()
            if (info != null && !endNotices.ended(spaceId.value)) {
                endNotices.markEnded(spaceId.value)
                val date =
                    EndNotices.keptUntilDate(
                        EndNotices.keptUntilMillis(endedAtMillis, info.retentionDays),
                    )
                postAlert(
                    text = getString(R.string.space_server_ended_text, info.name, date),
                    title = getString(R.string.space_server_ended_title),
                    notificationId = END_ENDED_NOTIFICATION_ID,
                )
            }
        }

        /** Angefangene Uploads in Stücken enden mit dem Space (ADR 0026). Ein Fehler dabei hält das Ende nicht auf. */
        private suspend fun discardPartialUploads(spaceId: SpaceId) {
            try {
                SpaceVaults
                    .shared(applicationContext)
                    .vaultOf(spaceId, inviteCipherFactory())
                    ?.chunked
                    ?.discardAll()
            } catch (failure: IOException) {
                Log.w("EmberlightServer", "Teilstände nicht gelöscht")
            }
        }

        override fun purgeSofort(spaceId: SpaceId) {
            // Im Prozess, nicht im Dienst: Die Löschung läuft zu Ende, auch wenn der Dienst schon gestoppt ist.
            SpacePurge.launchSofortAfterEnd(applicationContext, spaceId)
        }

        override suspend fun abortStart(spaceId: SpaceId) {
            runs.abortStart(spaceId)
        }

        override suspend fun recordPause(
            spaceId: SpaceId,
            event: PauseEvent,
        ) {
            runs.recordPause(spaceId, event)
        }

        override fun onEvent(event: RunEvent) {
            when (event) {
                RunEvent.Interrupted -> {
                    postAlert(getString(R.string.space_server_interrupted))
                }

                RunEvent.NotStartable -> {
                    postAlert(getString(R.string.space_server_not_startable))
                }

                RunEvent.StartFailed -> {
                    postAlert(getString(R.string.space_server_start_failed))
                }

                RunEvent.ResumeFailed -> {
                    postAlert(getString(R.string.space_server_resume_failed))
                }

                is RunEvent.PauseDetected -> {
                    postAlert(
                        getString(R.string.space_server_pause_detected, minutesOf(event.event)),
                        route = null,
                    )
                }

                is RunEvent.HotspotFailed -> {
                    hotspotFailureFlow.value = HotspotStartFailure(event.spaceId, event.failure)
                    postAlert(
                        getString(R.string.space_server_hotspot_failed),
                        notificationId = HOTSPOT_NOTIFICATION_ID,
                    )
                }

                RunEvent.HotspotLost -> {
                    postAlert(getString(R.string.space_server_hotspot_lost), notificationId = HOTSPOT_NOTIFICATION_ID)
                }

                RunEvent.StartQueued -> {
                    startQueuedFlow.value = true
                    postAlert(getString(R.string.space_server_start_queued), notificationId = QUEUED_NOTIFICATION_ID)
                }

                RunEvent.StartQueueEnded -> {
                    // Der Start ist entschieden (gestartet, verweigert, abgebrochen oder verworfen). Die Meldung „wartet“ fällt weg.
                    startQueuedFlow.value = false
                    NotificationManagerCompat.from(this@SpaceServerService).cancel(QUEUED_NOTIFICATION_ID)
                }

                RunEvent.StartCancelled -> {
                    postAlert(getString(R.string.space_server_start_cancelled))
                }
            }
        }

        override fun markQueued(spaceId: SpaceId) {
            queuedStarts.mark(spaceId)
        }

        override fun clearQueued() {
            queuedStarts.clear()
        }

        override fun queuedStart(): SpaceId? = queuedStarts.queued()

        override fun onClosing() {
            closingFlow.value = true
            ActiveSpaces.current()?.joinRequests?.discardOpen()
            // Der Server läuft noch für den Nachlauf. Die Dauermeldung sagt das, „Beenden“ entfällt.
            updateOngoing(getString(R.string.space_server_closing_text), ending = true)
        }

        override fun onRunningTick(state: RunState.Running) {
            updateOngoing(ongoingText(state.spaceName, state.expiresAtMillis))
            // Vorwarnung aus dem Herzschlag (alle 30 s). Gemerkt, damit ein Neustart sie nicht doppelt sendet.
            val spaceId = state.spaceId.value
            if (EndNotices.warningDue(System.currentTimeMillis(), state.expiresAtMillis, endNotices.warned(spaceId))) {
                endNotices.markWarned(spaceId)
                postAlert(
                    text = getString(R.string.space_server_warning_text, state.spaceName),
                    title = getString(R.string.space_server_warning_title),
                    notificationId = END_WARNING_NOTIFICATION_ID,
                )
            }
        }

        override suspend fun extendSpace(
            spaceId: SpaceId,
            endsAtMillis: Long,
        ): Boolean = runs.extend(spaceId, endsAtMillis) == null

        override fun onExtended(
            spaceId: SpaceId,
            endsAtMillis: Long,
        ) {
            // Die Gast-App liest `/space` mit der neuen Endzeit und der neuen Revision (ADR 0019).
            ActiveSpaces.current()?.takeIf { it.spaceId == spaceId }?.extendEnd(endsAtMillis)
            // Die Vorwarnung gilt der neuen Endzeit. Die alte Meldung und ihre Merkung fallen weg (Paket 3.6a).
            endNotices.clearWarned(spaceId.value)
            NotificationManagerCompat.from(this@SpaceServerService).cancel(END_WARNING_NOTIFICATION_ID)
        }

        override fun onIdle() {
            // Nur die Dauermeldung entfernen und den Dienst beenden. Ein neuerer Auftrag verhindert das Beenden.
            ServiceCompat.stopForeground(this@SpaceServerService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(lastStartId)
        }
    }

    /**
     * Hält die Meldung zu offenen Beitrittsanfragen aktuell und räumt Verfallenes weg (ADR 0031). Endet mit dem Abbruch
     * des Auftrags, die Meldung fällt dann weg.
     */
    private fun watchJoinRequests(access: SpaceAccess): Job {
        val job =
            scope.launch {
                launch {
                    while (true) {
                        delay(JOIN_TIDY_MILLIS)
                        try {
                            access.tidyJoinRequests()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            Log.w(TAG, "Beitrittsanfragen nicht aufgeräumt: ${failure.javaClass.simpleName}")
                        }
                    }
                }
                // Verfallene Teilstände verschwinden auch ohne neue Anfragen (ADR 0026).
                launch {
                    while (true) {
                        delay(UPLOAD_SWEEP_MILLIS)
                        try {
                            access.vault.chunked.sweep()
                        } catch (failure: IOException) {
                            Log.w(TAG, "Teilstände nicht aufgeräumt")
                        }
                    }
                }
                access.joinRequests.pending.collect { showJoinRequests(it.size) }
            }
        job.invokeOnCompletion { NotificationManagerCompat.from(this).cancel(JOIN_NOTIFICATION_ID) }
        return job
    }

    /**
     * Meldet wartende Anfragen. Ohne Namen und ohne Space, also unbedenklich auf dem Sperrbildschirm. Kein Zulassen aus
     * der Meldung: Antippen öffnet die Anfragen in der App.
     */
    @SuppressLint("MissingPermission")
    private fun showJoinRequests(count: Int) {
        if (count == 0) {
            NotificationManagerCompat.from(this).cancel(JOIN_NOTIFICATION_ID)
            return
        }
        if (!canPostNotifications()) return
        val builder =
            NotificationCompat
                .Builder(this, JOIN_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(getString(R.string.space_server_join_title))
                .setContentText(resources.getQuantityString(R.plurals.space_server_join_text, count, count))
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                // Eigene Gruppe: Sonst bündelt das System ab vier Meldungen selbst, und seine Sammelmeldung bliebe im
                // Anfragen-Kanal stehen, auch wenn die Anfrage längst erledigt ist.
                .setGroup(JOIN_GROUP)
        launchPendingIntent(ROUTE_OPEN_SPACE, REQUEST_OPEN_SPACE)?.let(builder::setContentIntent)
        NotificationManagerCompat.from(this).notify(JOIN_NOTIFICATION_ID, builder.build())
    }

    /** Einrichtung eines gespeicherten, aktiven Space für den Server. */
    private fun SpaceRecord.toServerSetup(port: Int?): ServerSetup =
        ServerSetup(
            spaceId = id,
            spaceName = settings.name,
            colorIndex = settings.colorIndex,
            limits = SpaceLimits(storageLimitBytes = settings.storageLimitBytes),
            startedAtMillis = startedAt,
            expiresAtMillis = expiresAt,
            persisted = true,
            port = port,
        )

    /**
     * Prüft die Berechtigung `ACCESS_LOCAL_NETWORK`. Sie gilt nur, wenn das System API 37 oder neuer ist UND die App auf
     * targetSdk 37 oder neuer zielt. Andernfalls gilt die Prüfung als erfüllt (ADR 0012, Paket 3.3).
     */
    private fun localNetworkAllowed(): Boolean {
        if (Build.VERSION.SDK_INT < ANDROID_17_SDK) return true
        if (applicationInfo.targetSdkVersion < ANDROID_17_SDK) return true
        return ContextCompat.checkSelfPermission(this, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION")
    internal fun createServerLocks(): ServerLocks {
        val power = getSystemService(PowerManager::class.java)
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        val wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply { setReferenceCounted(false) }
        // WIFI_MODE_FULL_HIGH_PERF ist seit API 34 als veraltet markiert, ist aber der Modus, der auch bei ausgeschaltetem
        // Bildschirm greift. LOW_LATENCY wirkt nur bei eingeschaltetem Bildschirm im Vordergrund (ADR 0012).
        val wifiLock =
            wifi
                .createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    WIFI_LOCK_TAG,
                ).apply { setReferenceCounted(false) }
        return ServerLocks(wake.asServerLock(), wifiLock.asServerLock())
    }

    /**
     * Startet den Vordergrund-Betrieb. Liefert `false`, wenn Android den Start verweigert. Dann ist der Dienst nicht im
     * Vordergrund und der Aufrufer beendet ihn.
     */
    private fun ensureForeground(): Boolean {
        createChannels()
        try {
            foregroundStarter.start(this, buildOngoing(getString(R.string.space_server_starting)), foregroundType())
        } catch (failure: SecurityException) {
            Log.e(TAG, "startForeground verweigert: SecurityException")
            return false
        } catch (failure: IllegalStateException) {
            if (!isForegroundStartNotAllowed(failure)) throw failure
            Log.e(TAG, "startForeground verweigert: ForegroundServiceStartNotAllowedException")
            return false
        }
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            // Ohne Benachrichtigungs-Erlaubnis läuft der Dienst trotzdem, die Meldung bleibt unsichtbar.
            Log.w(TAG, "Benachrichtigungen sind nicht erlaubt, der Dienst läuft ohne sichtbare Meldung.")
        }
        return true
    }

    /** Ab API 31 kann Android den Vordergrund-Start aus dem Hintergrund ablehnen. Die Ausnahme gibt es erst ab dort. */
    private fun isForegroundStartNotAllowed(failure: IllegalStateException): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return failure is ForegroundServiceStartNotAllowedException
    }

    // Die Berechtigung prüft canPostNotifications() vor dem Aufruf. Lint erkennt die Prüfung über die Methode nicht.
    @SuppressLint("MissingPermission")
    private fun updateOngoing(
        text: String,
        ending: Boolean = false,
    ) {
        if (!canPostNotifications()) return
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildOngoing(text, ending))
    }

    /** Text der Dauermeldung: „Space ‚Name‘ läuft · noch X“. Ohne Ende nur der Name. */
    private fun ongoingText(
        spaceName: String,
        expiresAtMillis: Long?,
    ): String =
        if (expiresAtMillis == null) {
            getString(R.string.space_server_no_end_text, spaceName)
        } else {
            val remaining = expiresAtMillis - SystemRunClock.wallMillis()
            getString(R.string.space_server_ongoing_text, spaceName, remainingText(remaining))
        }

    private fun remainingText(millis: Long): String {
        val minutes = millis / MILLIS_PER_MINUTE
        return when {
            millis < MILLIS_PER_MINUTE -> {
                getString(R.string.space_server_remaining_under_minute)
            }

            minutes < MINUTES_PER_HOUR -> {
                getString(R.string.space_server_remaining_m, minutes)
            }

            else -> {
                getString(
                    R.string.space_server_remaining_hm,
                    minutes / MINUTES_PER_HOUR,
                    minutes % MINUTES_PER_HOUR,
                )
            }
        }
    }

    /**
     * Hinweis an den Gastgeber: Fehler, Pause, Netzwechsel. Mit [route] öffnet ein Tippen die passende Stelle der App.
     * Eigener Kanal, nicht die Dauermeldung. Die Berechtigung prüft [canPostNotifications] vor dem Aufruf. Lint erkennt
     * die Prüfung über die Methode nicht, deshalb die Unterdrückung.
     */
    @SuppressLint("MissingPermission")
    private fun postAlert(
        text: String,
        route: String? = null,
        title: String = getString(R.string.space_server_running_title),
        notificationId: Int = ALERT_NOTIFICATION_ID,
    ) {
        if (!canPostNotifications()) return
        val builder =
            NotificationCompat
                .Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .neutralOnLockScreen(this, ALERT_CHANNEL_ID, android.R.drawable.stat_sys_warning)
        launchPendingIntent(route ?: ROUTE_OPEN_SPACE, REQUEST_OPEN_SPACE)?.let(builder::setContentIntent)
        NotificationManagerCompat.from(this).notify(notificationId, builder.build())
    }

    /**
     * Dauermeldung des Dienstes. Tippen öffnet den Space. „Beenden“ öffnet die App mit Bestätigung, nie direkt. Im Nachlauf
     * ([ending]) gibt es nichts mehr zu beenden, dort fehlt die Schaltfläche.
     */
    private fun buildOngoing(
        text: String,
        ending: Boolean = false,
    ): Notification {
        val builder =
            NotificationCompat
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(getString(R.string.space_server_running_title))
                .setContentText(text)
                .setOngoing(true)
                .setSilent(true)
                .neutralOnLockScreen(this, CHANNEL_ID, android.R.drawable.stat_sys_upload)
        launchPendingIntent(ROUTE_OPEN_SPACE, REQUEST_OPEN_SPACE)?.let { pending ->
            builder.setContentIntent(pending)
            builder.addAction(0, getString(R.string.space_server_open), pending)
        }
        if (!ending) {
            launchPendingIntent(ROUTE_CONFIRM_END, REQUEST_CONFIRM_END)?.let { pending ->
                builder.addAction(0, getString(R.string.space_server_end), pending)
            }
        }
        return builder.build()
    }

    /** Öffnet die App über ihren Starteintrag mit einem Ziel. Liefert `null`, wenn es keinen Starteintrag gibt. */
    private fun launchPendingIntent(
        route: String,
        requestCode: Int,
    ): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launch.putExtra(EXTRA_ROUTE, route)
        launch.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        return PendingIntent.getActivity(
            this,
            requestCode,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun expiryIntentPending(): PendingIntent =
        PendingIntent.getService(
            this,
            REQUEST_EXPIRY,
            expireIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun alarmManager(): AlarmManager = getSystemService(AlarmManager::class.java)

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(POST_NOTIFICATIONS_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Typ connectedDevice gibt es erst ab API 29. Darunter bleibt der Typ ungesetzt (0). */
    private fun foregroundType(): Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE

    private fun createChannels() {
        val manager = NotificationManagerCompat.from(this)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.space_server_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        manager.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL_ID,
                getString(R.string.space_server_alert_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        // Eigener Kanal mit hoher Wichtigkeit: Ein wartender Gast soll nicht übersehen werden.
        manager.createNotificationChannel(
            NotificationChannel(
                JOIN_CHANNEL_ID,
                getString(R.string.space_server_join_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }

    /** Ein Aufruf von `startForeground`. Eigener Typ, damit Tests den Fehlerpfad auslösen können. */
    internal fun interface ForegroundStarter {
        fun start(
            service: SpaceServerService,
            notification: Notification,
            type: Int,
        )
    }

    companion object {
        const val ACTION_START = "io.github.labushuya.emberlight.share.server.START"
        const val ACTION_STOP = "io.github.labushuya.emberlight.share.server.STOP"
        const val ACTION_EXPIRE = "io.github.labushuya.emberlight.share.server.EXPIRE"
        const val ACTION_INVITE_SETTLED = "io.github.labushuya.emberlight.share.server.INVITE_SETTLED"
        const val ACTION_EXTEND = "io.github.labushuya.emberlight.share.server.EXTEND"
        const val ACTION_RESTART_HOTSPOT = "io.github.labushuya.emberlight.share.server.RESTART_HOTSPOT"
        const val ACTION_CANCEL_START = "io.github.labushuya.emberlight.share.server.CANCEL_START"
        const val EXTRA_PORT = "io.github.labushuya.emberlight.share.server.PORT"
        const val EXTRA_SPACE_ID = "io.github.labushuya.emberlight.share.server.SPACE_ID"
        const val EXTRA_RESUME = "io.github.labushuya.emberlight.share.server.RESUME"
        const val EXTRA_PURGE_SOFORT = "io.github.labushuya.emberlight.share.server.PURGE_SOFORT"
        const val EXTRA_ENDS_AT = "io.github.labushuya.emberlight.share.server.ENDS_AT"

        /** Ziel, das die App beim Öffnen per Benachrichtigung bekommt. Die App wertet es aus. */
        const val EXTRA_ROUTE = "io.github.labushuya.emberlight.share.server.ROUTE"
        const val ROUTE_OPEN_SPACE = "open_space"
        const val ROUTE_CONFIRM_END = "confirm_end"

        private const val TAG = "EmberlightServer"
        private const val WAKE_LOCK_TAG = "emberlight:space-server"
        private const val WIFI_LOCK_TAG = "emberlight:space-server-wifi"
        private const val CHANNEL_ID = "space_server"
        private const val ALERT_CHANNEL_ID = "space_server_alerts"
        private const val NOTIFICATION_ID = 4711
        private const val ALERT_NOTIFICATION_ID = 4712
        private const val END_WARNING_NOTIFICATION_ID = 4713
        private const val END_ENDED_NOTIFICATION_ID = 4714
        private const val END_NOTICE_PREFS = "emberlight.end-notices"
        private const val QUEUED_START_PREFS = "emberlight.queued-start"
        private const val QUEUED_NOTIFICATION_ID = 4715
        private const val HOTSPOT_NOTIFICATION_ID = 4716
        private const val JOIN_CHANNEL_ID = "space_join_requests"
        private const val JOIN_NOTIFICATION_ID = 4717
        private const val JOIN_GROUP = "space_join_requests"
        private const val JOIN_TIDY_MILLIS = 1_000L
        private const val UPLOAD_SWEEP_MILLIS = 60_000L
        private const val REQUEST_OPEN_SPACE = 1
        private const val REQUEST_CONFIRM_END = 2
        private const val REQUEST_EXPIRY = 3
        private const val ANDROID_17_SDK = 37
        private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        private const val POST_NOTIFICATIONS_PERMISSION = "android.permission.POST_NOTIFICATIONS"

        /** Zustand des Betriebs für die Oberfläche. Prozessweit, weil der Dienst nur einmal läuft. */
        private val runStateFlow = MutableStateFlow<RunState>(RunState.Idle)

        /** Zustand des Betriebs. Die Oberfläche beobachtet ihn für die Anzeige und den Netzwechsel-Hinweis. */
        val runState: StateFlow<RunState> = runStateFlow.asStateFlow()

        /** `true`, solange ein Start im Nachlauf des vorigen Space wartet (ADR 0017, Nachtrag 21.10.2026). Prozessweit. */
        private val startQueuedFlow = MutableStateFlow(false)

        /** Ein neuer Space wartet auf den Nachlauf des vorigen. Die Oberfläche zeigt dann einen Hinweis statt „Unterbrochen“. */
        val startQueued: StateFlow<Boolean> = startQueuedFlow.asStateFlow()

        /** Dauer des Nachlaufs in ganzen Sekunden, für Texte der Oberfläche. Quelle ist [SpaceRunner.CLOSE_GRACE_MILLIS]. */
        val closeGraceSeconds: Int = (SpaceRunner.CLOSE_GRACE_MILLIS / 1000L).toInt()

        private val closingFlow = MutableStateFlow(false)

        /** `true`, solange ein beendeter Space noch nachläuft: Server und Hotspot sind noch an, [runState] ruht schon. */
        val closing: StateFlow<Boolean> = closingFlow.asStateFlow()

        /**
         * Einrichtung des Serverlaufs ohne gespeicherten Space. Nur der Debug-Einstieg setzt sie (ADR 0014). Ist sie
         * gesetzt, nimmt der Dienst sie vor dem gespeicherten Space.
         */
        @Volatile
        var serverSetupProvider: () -> ServerSetup? = { null }

        // Verschlüsselung des Einladungsgeheimnisses (ADR 0018). Tests setzen ein Fake, weil Robolectric keinen Keystore hat.
        internal var inviteCipherFactory: () -> InviteSecretCipher = { AndroidKeyStoreInviteSecretCipher() }

        private val hotspotFailureFlow = MutableStateFlow<HotspotStartFailure?>(null)

        /** Der letzte gescheiterte Hotspot-Start, bis zum nächsten Start. Die Oberfläche bietet dann Auswege an. */
        val hotspotFailure: StateFlow<HotspotStartFailure?> = hotspotFailureFlow.asStateFlow()

        /** Setzt den Fehlschlag ohne Dienst, für Tests anderer Module. */
        @VisibleForTesting
        fun reportHotspotFailureForTest(failure: HotspotStartFailure?) {
            hotspotFailureFlow.value = failure
        }

        /** Test-Nähte. Produktion nutzt die Standardwerte. */
        internal var serverFactory: (SpaceRuntime, ServerSetup, SpaceClosure) -> LocalServer =
            { runtime, setup, closure ->
                val gates = ServerGates()
                KtorLocalServer(
                    routes = spaceRoutes(runtime.access, gates),
                    authorizer = runtime.access.live,
                    requestLog = { line -> if (setup.debugLogging) Log.i(TAG, line) },
                    gates = gates,
                    closure = closure,
                    // Der einzige Zugang im Netz (ADR 0029), mit dem Schlüssel des Space aus dem Keystore (ADR 0023).
                    tlsIdentity = {
                        val key = AndroidKeyStoreHostKey()
                        TlsIdentity(key.keyPair().private, key.certificate())
                    },
                    onStop = { runtime.access.joinRequests.discardOpen() },
                    tlsFailed = { failure ->
                        Log.w(TAG, "TLS-Zugang nicht gestartet: ${failure.javaClass.simpleName}")
                    },
                )
            }
        internal var hotspotFactory: (Context) -> Hotspot = { context -> Hotspots.shared(context) }
        internal var locksFactory: (SpaceServerService) -> ServerLocks = { service -> service.createServerLocks() }

        /** Nachlauf nach dem Ende. Tests verkürzen ihn, Produktion nutzt den Standardwert (ADR 0017). */
        internal var closeGraceMillis: Long = SpaceRunner.CLOSE_GRACE_MILLIS

        /** Speicher für den letzten Herzschlag. Tests setzen einen Speicher im Arbeitsspeicher. */
        internal var beatStoreFactory: (Context) -> RunBeatStore = { context -> PrefsRunBeatStore(context) }

        internal var foregroundStarter: ForegroundStarter =
            ForegroundStarter { service, notification, type ->
                ServiceCompat.startForeground(service, NOTIFICATION_ID, notification, type)
            }

        /**
         * Räumt die Meldung zu Beitrittsanfragen nach einem Prozessstart weg. Anfragen liegen nur im Speicher (ADR 0031),
         * eine Meldung aus dem vorigen Prozess gehört zu keiner mehr.
         */
        fun dismissStaleJoinNotice(context: Context) {
            NotificationManagerCompat.from(context).cancel(JOIN_NOTIFICATION_ID)
        }

        /**
         * Startintent für einen aktiven Space. Ohne Kennung nimmt der Debug-Einstieg den Weg über [serverSetupProvider].
         * Mit [resume] setzt er einen unterbrochenen, aktiven Space fort (Schaltfläche „Fortsetzen“).
         */
        fun startIntent(
            context: Context,
            spaceId: SpaceId? = null,
            port: Int = 0,
            resume: Boolean = false,
        ): Intent =
            Intent(context, SpaceServerService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_PORT, port)
                .putExtra(EXTRA_RESUME, resume)
                .apply { spaceId?.let { putExtra(EXTRA_SPACE_ID, it.value) } }

        /**
         * Stoppintent. Beendet den Space durch den Gastgeber und gibt die Sperren frei. Mit [purgeSofort] hat der Gastgeber
         * „Sofort löschen“ im Beenden-Dialog bestätigt.
         */
        fun stopIntent(
            context: Context,
            purgeSofort: Boolean = false,
        ): Intent =
            Intent(context, SpaceServerService::class.java)
                .setAction(ACTION_STOP)
                .putExtra(EXTRA_PURGE_SOFORT, purgeSofort)

        /** Intent für den Wecker am geplanten Ende (ADR 0017). */
        fun expireIntent(context: Context): Intent =
            Intent(context, SpaceServerService::class.java).setAction(ACTION_EXPIRE)

        /** Startet den verlorenen Hotspot neu. Nur aus der sichtbaren Oberfläche. */
        fun restartHotspotIntent(context: Context): Intent =
            Intent(context, SpaceServerService::class.java).setAction(ACTION_RESTART_HOTSPOT)

        /** Bricht einen laufenden Hotspot-Start ab. Beendet keinen laufenden Space. */
        fun cancelStartIntent(context: Context): Intent =
            Intent(context, SpaceServerService::class.java).setAction(ACTION_CANCEL_START)

        /** Quittiert den Hinweis zur erneuerten Einladung. Kein Start, kein Vordergrund nötig. */
        fun inviteSettledIntent(context: Context): Intent =
            Intent(context, SpaceServerService::class.java).setAction(ACTION_INVITE_SETTLED)

        /** Verlängert den Space auf eine neue Endzeit (UTC-Millisekunden). Kein Start, die Prüfung macht der Verarbeiter (Paket 3.6a). */
        fun extendIntent(
            context: Context,
            spaceId: SpaceId,
            endsAtMillis: Long,
        ): Intent =
            Intent(context, SpaceServerService::class.java)
                .setAction(ACTION_EXTEND)
                .putExtra(EXTRA_SPACE_ID, spaceId.value)
                .putExtra(EXTRA_ENDS_AT, endsAtMillis)

        private fun minutesOf(event: PauseEvent): Long =
            (event.durationMillis + MILLIS_PER_MINUTE / 2) / MILLIS_PER_MINUTE

        private const val MILLIS_PER_MINUTE = 60_000L
        private const val MINUTES_PER_HOUR = 60L
    }
}

// Ohne Timeout mit Absicht: Der Typ connectedDevice hat kein Zeitlimit. Die Sperre gilt, bis sie in Stopp oder onDestroy
// ausdrücklich freigegeben wird (siehe SpaceRunner.stop und SpaceServerService.onDestroy).
@SuppressLint("WakelockTimeout")
private fun PowerManager.WakeLock.asServerLock(): ServerLock =
    object : ServerLock {
        override val isHeld: Boolean get() = this@asServerLock.isHeld

        override fun acquire() = this@asServerLock.acquire()

        override fun release() = this@asServerLock.release()
    }

private fun WifiManager.WifiLock.asServerLock(): ServerLock =
    object : ServerLock {
        override val isHeld: Boolean get() = this@asServerLock.isHeld

        override fun acquire() = this@asServerLock.acquire()

        override fun release() = this@asServerLock.release()
    }
