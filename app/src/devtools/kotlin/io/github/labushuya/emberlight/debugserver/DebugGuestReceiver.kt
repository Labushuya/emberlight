package io.github.labushuya.emberlight.debugserver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.labushuya.emberlight.feature.space.guest.GuestRuntime
import io.github.labushuya.emberlight.feature.space.join.GuestInbox
import io.github.labushuya.emberlight.feature.space.join.ScanResult
import io.github.labushuya.emberlight.feature.space.run.SpaceHostActions
import io.github.labushuya.emberlight.feature.space.upload.HostUploadPort
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.GuestTrace
import io.github.labushuya.emberlight.share.server.RefusedHeads
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.server.SpaceServerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Zugriff des Debug-Einstiegs auf die Teile des Beitritts. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface DebugGuestEntry {
    fun inbox(): GuestInbox

    fun session(): GuestSession

    fun hostActions(): SpaceHostActions

    fun runtime(): GuestRuntime

    fun trace(): GuestTrace

    fun hostUploads(): HostUploadPort
}

/**
 * Debug-Einstieg für den automatischen Gerätetest des Beitritts (ADR 0032). Liegt nur im Source-Set `devtools`, nie im
 * Release, und verlangt `android.permission.DUMP`.
 *
 * INVITE (Gastgeber) liefert den Inhalt des QR-Codes als Ergebnis des Broadcasts. SCAN (Gast) nimmt ihn an wie die
 * Kamera. STATUS (Gast) liefert den Zustand. Der Code enthält Geheimnisse: Er geht nur an `adb`, nie ins Log.
 *
 * Für den Space des Gasts (ADR 0033, Testkatalog 22c): UPLOAD erzeugt ein Testmedium und lädt es hoch, DOWNLOAD lädt
 * nur solche Testmedien herunter, TRANSFERS und CHECKSUMS liefern Stand und Prüfsummen, NOTIFICATIONS die eigenen
 * Benachrichtigungen je Kanal, LEAVE verlässt den Space. Private Fotos werden dabei nie gelesen.
 *
 * UPLOAD mit `--es kind file --es name <datei>` sendet eine vorher per `adb exec-in run-as` nach `cache/debug-media`
 * gelegte Testdatei.
 *
 * HOST_UPLOAD (Gastgeber) stellt ein erzeugtes Testmedium ohne Fotoauswahl in den laufenden Space, auf dem Weg der App.
 * DOWNLOADS (Gast) nennt die heruntergeladenen Testmedien mit Eintrag, Zielpfad und Prüfsumme, damit der Test genau
 * diese wieder löschen kann.
 *
 * REMOVE_OWN (Gast) zieht die selbst hochgeladenen Testmedien wieder aus dem Space zurück.
 *
 * MEASURE misst die Schritte des Abschlusses an einem Testmedium (`--es name`, sonst neu erzeugt mit `--ei kib`), die
 * Ergebnisse stehen im Log ([DebugCompletionMeasure]).
 *
 * SOAK_START (Gast) startet den Dauerlauf für den Akkutest ohne Kabel ([DebugSoak], `--ei minutes`, `--ei pause` in
 * Sekunden, `--ei kib` je Upload), SOAK_STOP beendet ihn.
 *
 * DIAG liefert die Zeitpunkte der WLAN-Anfragen (Testkatalog 23b) ohne Netznamen, Adressen und Geheimnisse, mit
 * `--ez clear true` leert es den Speicher danach. Die letzte Zeile `abgelehnte-koepfe=n` zählt auf dem Gastgeber die
 * Anfragen, die die TLS-Front mit `400` oder `431` abgelehnt hat.
 */
class DebugGuestReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val entry = EntryPointAccessors.fromApplication(context.applicationContext, DebugGuestEntry::class.java)
        when (intent.action) {
            ACTION_INVITE -> {
                invite(entry.hostActions())
            }

            ACTION_SCAN -> {
                val result = entry.inbox().offer(intent.getStringExtra(EXTRA_LINK).orEmpty())
                if (isOrderedBroadcast) resultData = describe(result)
            }

            ACTION_STATUS -> {
                if (isOrderedBroadcast) resultData = describe(entry.session().state.value)
            }

            ACTION_UPLOAD -> {
                val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
                val kib = intent.getIntExtra(EXTRA_KIB, DEFAULT_KIB).coerceIn(1, MAX_KIB)
                val runtime = entry.runtime()
                val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
                answer { DebugGuestMedia(context.applicationContext, runtime).upload(kind, kib, name) }
            }

            ACTION_DOWNLOAD -> {
                val runtime = entry.runtime()
                answer { DebugGuestMedia(context.applicationContext, runtime).download() }
            }

            ACTION_REMOVE_OWN -> {
                val runtime = entry.runtime()
                answer { DebugGuestMedia(context.applicationContext, runtime).removeOwn() }
            }

            ACTION_HOST_UPLOAD -> {
                val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
                val kib = intent.getIntExtra(EXTRA_KIB, DEFAULT_KIB).coerceIn(1, MAX_HOST_KIB)
                val runtime = entry.runtime()
                val port = entry.hostUploads()
                val running = SpaceServerService.runState.value as? RunState.Running
                answer {
                    if (running == null) {
                        "aus"
                    } else {
                        DebugGuestMedia(context.applicationContext, runtime)
                            .uploadAsHost(kind, kib, port, running.spaceId)
                    }
                }
            }

            ACTION_DOWNLOADS -> {
                val runtime = entry.runtime()
                answer { DebugGuestMedia(context.applicationContext, runtime).downloads() }
            }

            ACTION_CHECKSUMS -> {
                val runtime = entry.runtime()
                answer { DebugGuestMedia(context.applicationContext, runtime).checksums() }
            }

            ACTION_TRANSFERS -> {
                val runtime = entry.runtime()
                answer { DebugGuestMedia(context.applicationContext, runtime).transfers() }
            }

            ACTION_NOTIFICATIONS -> {
                if (isOrderedBroadcast) resultData = notifications(context)
            }

            ACTION_DIAG -> {
                if (isOrderedBroadcast) resultData = diagnosis(entry.trace())
                if (intent.getBooleanExtra(EXTRA_CLEAR, false)) {
                    entry.trace().clear()
                    RefusedHeads.reset()
                }
            }

            ACTION_MEASURE -> {
                val runtime = entry.runtime()
                val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
                val kib = intent.getIntExtra(EXTRA_KIB, DEFAULT_KIB).coerceIn(1, MAX_KIB)
                answer { DebugGuestMedia(context.applicationContext, runtime).measure(name, kib) }
            }

            ACTION_SOAK_START -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, DEFAULT_SOAK_MINUTES).coerceIn(1, MAX_SOAK_MINUTES)
                val pause = intent.getIntExtra(EXTRA_PAUSE, DEFAULT_SOAK_PAUSE).coerceIn(MIN_SOAK_PAUSE, MAX_SOAK_PAUSE)
                val kib = intent.getIntExtra(EXTRA_KIB, DEFAULT_KIB).coerceIn(1, MAX_SOAK_KIB)
                val result = DebugSoak.start(context, entry.runtime(), minutes, pause, kib)
                if (isOrderedBroadcast) resultData = result
            }

            ACTION_SOAK_STOP -> {
                val result = DebugSoak.stop()
                if (isOrderedBroadcast) resultData = result
            }

            ACTION_LEAVE -> {
                entry.session().leave()
            }

            else -> {
                Log.w(TAG, "Unbekannte Aktion ignoriert.")
            }
        }
    }

    private fun invite(actions: SpaceHostActions) {
        val running = SpaceServerService.runState.value as? RunState.Running
        if (!isOrderedBroadcast) return
        if (running == null) {
            resultData = "aus"
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                pending.resultData =
                    actions.inviteLink(running, actions.participants(running.spaceId)) ?: "kein-code"
            } finally {
                pending.finish()
            }
        }
    }

    /** Läuft auf dem Haupt-Thread wie die Sitzung, das Lesen und Schreiben wechselt selbst. */
    private fun answer(work: suspend () -> String) {
        // Vor goAsync() lesen: Danach ist der Wert immer false, und das Ergebnis ginge verloren.
        val ordered = isOrderedBroadcast
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val result = work()
                if (ordered) pending.resultData = result
            } catch (failure: IOException) {
                if (ordered) pending.resultData = "fehler " + failure.javaClass.simpleName
            } finally {
                pending.finish()
            }
        }
    }

    /** Je Zeile Uhrzeit (wie `logcat -v time`) und Ereignis. */
    private fun diagnosis(trace: GuestTrace): String {
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
        val events = trace.entries().map { "${time.format(Date(it.atMillis))} ${it.text}" }
        return (events + "abgelehnte-koepfe=${RefusedHeads.count}").joinToString("\n")
    }

    /** Nur Kanal und Anzahl, nie Titel oder Text. */
    private fun notifications(context: Context): String =
        context
            .getSystemService(NotificationManager::class.java)
            .activeNotifications
            .groupingBy { it.notification.channelId }
            .eachCount()
            .entries
            .joinToString(";") { "${it.key}=${it.value}" }

    private fun describe(result: ScanResult): String =
        when (result) {
            is ScanResult.Invitation -> "einladung"
            ScanResult.Foreign -> "fremd"
            ScanResult.Legacy -> "alt"
            ScanResult.UpdateRequired -> "neuer"
            ScanResult.Broken -> "kaputt"
            ScanResult.Expired -> "abgelaufen"
        }

    private fun describe(state: GuestState): String =
        when (state) {
            GuestState.Idle -> "ruht"
            is GuestState.Connecting -> "verbindet"
            is GuestState.Waiting -> if (state.full) "wartet-voll" else "wartet"
            is GuestState.Joined -> "drin"
            is GuestState.Reconnecting -> if (state.wifiOff) "weg-wlan-aus" else "weg"
            is GuestState.Failed -> "fehler ${state.problem.ordinal}"
            is GuestState.Ended -> "ende ${state.reason.ordinal}"
        }

    companion object {
        const val ACTION_INVITE = "io.github.labushuya.emberlight.DEBUG_HOST_INVITE"
        const val ACTION_SCAN = "io.github.labushuya.emberlight.DEBUG_GUEST_SCAN"
        const val ACTION_STATUS = "io.github.labushuya.emberlight.DEBUG_GUEST_STATUS"
        const val EXTRA_LINK = "link"
        const val ACTION_UPLOAD = "io.github.labushuya.emberlight.DEBUG_GUEST_UPLOAD"
        const val ACTION_DOWNLOAD = "io.github.labushuya.emberlight.DEBUG_GUEST_DOWNLOAD"
        const val ACTION_CHECKSUMS = "io.github.labushuya.emberlight.DEBUG_GUEST_CHECKSUMS"
        const val ACTION_TRANSFERS = "io.github.labushuya.emberlight.DEBUG_GUEST_TRANSFERS"
        const val ACTION_NOTIFICATIONS = "io.github.labushuya.emberlight.DEBUG_NOTIFICATIONS"
        const val ACTION_LEAVE = "io.github.labushuya.emberlight.DEBUG_GUEST_LEAVE"
        const val ACTION_HOST_UPLOAD = "io.github.labushuya.emberlight.DEBUG_HOST_UPLOAD"
        const val ACTION_DOWNLOADS = "io.github.labushuya.emberlight.DEBUG_GUEST_DOWNLOADS"
        const val ACTION_REMOVE_OWN = "io.github.labushuya.emberlight.DEBUG_GUEST_REMOVE_OWN"
        const val ACTION_MEASURE = "io.github.labushuya.emberlight.DEBUG_MEASURE_COMPLETE"
        const val ACTION_DIAG = "io.github.labushuya.emberlight.DEBUG_GUEST_DIAG"
        const val ACTION_SOAK_START = "io.github.labushuya.emberlight.DEBUG_SOAK_START"
        const val ACTION_SOAK_STOP = "io.github.labushuya.emberlight.DEBUG_SOAK_STOP"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_PAUSE = "pause"
        const val EXTRA_CLEAR = "clear"
        const val EXTRA_KIND = "kind"
        const val EXTRA_NAME = "name"
        const val EXTRA_KIB = "kib"
        private const val DEFAULT_KIB = 1_024
        private const val MAX_KIB = 2 * 1024 * 1024

        // Der Gastgeber antwortet erst nach der Übernahme, ein Broadcast darf nicht beliebig lange dauern.
        private const val MAX_HOST_KIB = 200 * 1024
        private const val DEFAULT_SOAK_MINUTES = 20
        private const val MAX_SOAK_MINUTES = 60
        private const val DEFAULT_SOAK_PAUSE = 60
        private const val MIN_SOAK_PAUSE = 10
        private const val MAX_SOAK_PAUSE = 600
        private const val MAX_SOAK_KIB = 256 * 1024
        private const val TAG = "EmberlightServer"
    }
}
