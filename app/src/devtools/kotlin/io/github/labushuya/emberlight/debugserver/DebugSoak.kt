package io.github.labushuya.emberlight.debugserver

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import io.github.labushuya.emberlight.feature.space.guest.GuestRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MILLIS_PER_MINUTE = 60_000L
private const val ROUND_TIMEOUT_MILLIS = 5 * MILLIS_PER_MINUTE

/**
 * Dauerlauf ohne Kabel für den Akkutest: Der Gast lädt in Runden ein Testvideo hoch und alle Testmedien des Space
 * herunter. Jede Runde steht mit Uhrzeit, Zustand, Akkustand und Ergebnis in `cache/debug-media/soak.log`, lesbar per
 * `run-as`, auch wenn der Prozess dazwischen beendet wurde. Ohne Namen von Personen, Netzen oder Geheimnisse.
 */
internal object DebugSoak {
    private var job: Job? = null

    fun start(
        context: Context,
        runtime: GuestRuntime,
        minutes: Int,
        pauseSeconds: Int,
        kib: Int,
    ): String {
        if (job?.isActive == true) return "laeuft-schon"
        val app = context.applicationContext
        val media = DebugGuestMedia(app, runtime)
        val log = File(app.cacheDir, "debug-media/soak.log")
        job =
            CoroutineScope(Dispatchers.Main.immediate).launch {
                val started = SystemClock.elapsedRealtime()
                append(app, runtime, log, "start minuten=$minutes pause=$pauseSeconds kib=$kib")
                var round = 0
                while (SystemClock.elapsedRealtime() - started < minutes * MILLIS_PER_MINUTE) {
                    round++
                    append(app, runtime, log, "runde $round ${run(media, runtime, kib)}")
                    delay(pauseSeconds * 1_000L)
                }
                append(app, runtime, log, "ende runden=$round")
            }
        return "gestartet"
    }

    fun stop(): String {
        val running = job?.isActive == true
        job?.cancel()
        return if (running) "gestoppt" else "lief-nicht"
    }

    private suspend fun run(
        media: DebugGuestMedia,
        runtime: GuestRuntime,
        kib: Int,
    ): String {
        val before =
            runtime.transfers.transfers.value
                .map { it.id }
                .toSet()
        return try {
            val up = media.upload("video", kib)
            val down = media.download()
            val idle =
                withTimeoutOrNull(ROUND_TIMEOUT_MILLIS) {
                    runtime.transfers.transfers.first { all -> all.none { it.active } }
                }
            val results =
                runtime.transfers.transfers.value
                    .filter { it.id !in before }
                    .groupingBy { "${it.kind}-${it.status}-${it.problem ?: "ok"}" }
                    .eachCount()
            "${up.substringBefore(' ')}; $down; ${if (idle == null) "zeitlimit" else "fertig"} $results"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            "fehler ${failure.javaClass.simpleName}"
        }
    }

    private suspend fun append(
        context: Context,
        runtime: GuestRuntime,
        log: File,
        text: String,
    ) {
        val battery =
            context
                .getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        val state = runtime.session.state.value.javaClass.simpleName
        val line = "$time zustand=$state akku=$battery $text\n"
        withContext(Dispatchers.IO) {
            log.parentFile?.mkdirs()
            log.appendText(line)
        }
    }
}
