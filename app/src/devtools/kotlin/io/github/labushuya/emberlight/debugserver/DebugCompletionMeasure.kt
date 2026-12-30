package io.github.labushuya.emberlight.debugserver

import android.content.Context
import android.os.Debug
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import io.github.labushuya.emberlight.share.space.ContentInspector
import io.github.labushuya.emberlight.share.space.location.LocationScrubResult
import io.github.labushuya.emberlight.share.space.location.LocationScrubber
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.CRC32
import kotlin.concurrent.thread

private const val TAG = "EmberlightMeasure"
private const val BUFFER = 64 * 1024
private const val SAMPLE_MILLIS = 100L
private const val NANOS_PER_MILLI = 1_000_000L
private val GC_STATS =
    listOf("gc-count", "gc-time", "blocking-gc-count", "blocking-gc-time", "bytes-allocated")

/**
 * Misst die Schritte des Abschlusses eines Uploads (ADR 0026) an einem Testmedium: Lesen, SHA-256, CRC32, beides in
 * einem Durchgang wie im Abschluss, dann die Standort-Bereinigung. Die Durchgänge der Bereinigung werden an der
 * Lesestellung der Datei erkannt (`/proc/self/fdinfo`), das gilt auch im nicht debuggbaren Build. Ergebnisse stehen im
 * Log unter [TAG].
 */
internal object DebugCompletionMeasure {
    fun start(file: File) {
        thread(name = "measure") {
            try {
                run(file)
            } catch (failure: IOException) {
                Log.i(TAG, "fehler " + failure.javaClass.simpleName)
            }
        }
    }

    private fun run(file: File) {
        Log.i(TAG, "start ${file.name} ${file.length()}")
        timed("lesen") { pass(file, null, null) }
        timed("sha") { pass(file, MessageDigest.getInstance("SHA-256"), null) }
        timed("crc") { pass(file, null, CRC32()) }
        val sha = MessageDigest.getInstance("SHA-256")
        val total = System.nanoTime()
        timed("sha+crc") { pass(file, sha, CRC32()) }
        val head = file.inputStream().use { input -> ByteArray(ContentInspector.HEAD_BYTES).also { input.read(it) } }
        val format = ContentInspector.identify(head) ?: return run { Log.i(TAG, "fehler format") }
        val hex = sha.digest().joinToString("") { "%02x".format(it) }
        var outcome: LocationScrubResult? = null
        val sampler = PassSampler(file)
        timed("scrub") { outcome = LocationScrubber.scrub(file, format, hex) }
        sampler.stop()
        val result =
            when (val done = outcome) {
                is LocationScrubResult.Clean -> "sauber geaendert=${done.changed}"
                is LocationScrubResult.NotRemovable -> "abgelehnt ${done.reason.code}"
                null -> "ohne"
            }
        Log.i(TAG, "abschluss ${(System.nanoTime() - total) / NANOS_PER_MILLI} ms, $result")
    }

    private fun pass(
        file: File,
        sha: MessageDigest?,
        crc: CRC32?,
    ) {
        val buffer = ByteArray(BUFFER)
        file.inputStream().use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                sha?.update(buffer, 0, count)
                crc?.update(buffer, 0, count)
            }
        }
    }

    private fun timed(
        phase: String,
        work: () -> Unit,
    ) {
        val before = stats()
        val start = System.nanoTime()
        work()
        val millis = (System.nanoTime() - start) / NANOS_PER_MILLI
        val delta = stats().mapIndexed { index, value -> "${GC_STATS[index]}=${value - before[index]}" }
        Log.i(TAG, "phase $phase $millis ms ${delta.joinToString(" ")}")
    }

    private fun stats(): List<Long> = GC_STATS.map { Debug.getRuntimeStat("art.gc.$it")?.toLongOrNull() ?: 0 }

    /** Liest alle [SAMPLE_MILLIS] die Lesestellung. Springt sie zurück, beginnt ein neuer Durchgang. */
    private class PassSampler(
        file: File,
    ) {
        private val path = file.canonicalPath

        @Volatile
        private var running = true
        private val worker =
            thread(name = "measure-sampler") {
                var began = System.nanoTime()
                var last = 0L
                var furthest = 0L
                var number = 1
                while (running) {
                    val position = position()
                    if (position != null) {
                        if (position < last - BUFFER * 16) {
                            began = report(number++, began, furthest)
                            furthest = 0
                        }
                        last = position
                        furthest = maxOf(furthest, position)
                    }
                    Thread.sleep(SAMPLE_MILLIS)
                }
                report(number, began, furthest)
            }

        private fun report(
            number: Int,
            began: Long,
            furthest: Long,
        ): Long {
            val now = System.nanoTime()
            Log.i(TAG, "durchgang $number ${(now - began) / NANOS_PER_MILLI} ms bis byte $furthest")
            return now
        }

        private fun position(): Long? =
            File("/proc/self/fd").listFiles().orEmpty().firstNotNullOfOrNull { entry ->
                try {
                    if (Os.readlink(entry.path) != path) return@firstNotNullOfOrNull null
                    File("/proc/self/fdinfo/${entry.name}")
                        .readLines()
                        .firstOrNull { it.startsWith("pos:") }
                        ?.substringAfter(':')
                        ?.trim()
                        ?.toLongOrNull()
                } catch (gone: ErrnoException) {
                    null
                } catch (gone: IOException) {
                    null
                }
            }

        fun stop() {
            running = false
            worker.join()
        }
    }
}
