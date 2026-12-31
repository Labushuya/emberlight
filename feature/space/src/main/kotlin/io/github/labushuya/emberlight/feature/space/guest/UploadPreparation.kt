package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import io.github.labushuya.emberlight.share.client.Preparation
import io.github.labushuya.emberlight.share.client.TransferProblem
import io.github.labushuya.emberlight.share.client.UploadSource
import io.github.labushuya.emberlight.share.space.ContentInspector
import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.location.LocationScrubResult
import io.github.labushuya.emberlight.share.space.location.LocationScrubber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.CoroutineContext

/** So viel bleibt auf dem Handy des Gasts neben der Kopie frei. */
internal const val FREE_RESERVE_BYTES = 256L * 1024 * 1024

private const val BUFFER_BYTES = 64 * 1024

private class CopyFailed(
    cause: IOException,
) : RuntimeException(cause)

/**
 * Entfernt den Standort auf dem Handy des Gasts, bevor etwas gesendet wird (ADR 0015), mit demselben
 * [LocationScrubber] wie der Gastgeber. Gibt es nichts zu entfernen und lässt sich die Datei wahlfrei lesen, geht das
 * Original ohne Kopie. Sonst entsteht eine Kopie in einem eigenen Ordner im Cache, die bereinigt und gesendet wird.
 * Lässt sich der Standort nicht entfernen oder fehlt etwas dafür, geht nichts hinaus.
 */
class UploadPreparation internal constructor(
    private val context: Context,
    private val uri: Uri,
    private val name: String,
    private val size: Long,
    private val freeBytes: (File) -> Long = File::getUsableSpace,
) {
    suspend fun prepare(): Preparation {
        val directory = directoryOf(context)
        var copy: File? = null
        var delivered = false
        try {
            val result =
                withContext(Dispatchers.IO) {
                    val format =
                        ContentInspector.identify(headOf(open(), ContentInspector.HEAD_BYTES))
                            ?: return@withContext Preparation.Refused(TransferProblem.UNSUPPORTED)
                    // Was kein Gastgeber nimmt, wird gar nicht erst geprüft und kopiert.
                    if (size > SpaceLimits().maxBytesFor(format.kind)) {
                        return@withContext Preparation.Refused(TransferProblem.TOO_LARGE)
                    }
                    when (val found = inspectInPlace(format, coroutineContext)) {
                        is LocationScrubResult.NotRemovable -> {
                            return@withContext Preparation.Refused(TransferProblem.LOCATION_UNSENT)
                        }

                        is LocationScrubResult.Clean -> {
                            if (!found.changed) return@withContext Preparation.Unchanged
                        }

                        // Nicht wahlfrei lesbar: nur über die Kopie zu prüfen.
                        null -> {}
                    }
                    directory.mkdirs()
                    if (freeBytes(directory) - FREE_RESERVE_BYTES < size) {
                        return@withContext Preparation.Refused(TransferProblem.LOCAL_WRITE)
                    }
                    val file =
                        try {
                            File.createTempFile("upload", null, directory)
                        } catch (failure: IOException) {
                            throw CopyFailed(failure)
                        }
                    copy = file
                    copyTo(file, coroutineContext)
                    scrubbed(file, format, coroutineContext)
                }
            delivered = result is Preparation.Copy
            return result
        } catch (failure: CopyFailed) {
            return Preparation.Refused(TransferProblem.LOCAL_WRITE)
        } catch (unreadable: IOException) {
            return Preparation.Refused(TransferProblem.SOURCE_UNREADABLE)
        } catch (denied: SecurityException) {
            return Preparation.Refused(TransferProblem.SOURCE_UNREADABLE)
        } finally {
            // Auch beim Abbruch nach getaner Arbeit: Was niemand übernimmt, verschwindet.
            if (!delivered) copy?.delete()
        }
    }

    private fun open(): InputStream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()

    private fun headOf(
        input: InputStream,
        count: Int,
    ): ByteArray =
        input.use {
            val head = ByteArray(count)
            var filled = 0
            while (filled < count) {
                val read = it.read(head, filled, count - filled)
                if (read < 0) break
                filled += read
            }
            head.copyOf(filled)
        }

    /**
     * Prüft das Original, ohne es zu kopieren. `null`, wenn der Anbieter keine ganze Datei mit wahlfreiem Zugriff
     * liefert: Dann könnten sich geprüfte und gesendete Bytes unterscheiden.
     */
    private fun inspectInPlace(
        format: DetectedFormat,
        job: CoroutineContext,
    ): LocationScrubResult? =
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { asset ->
                if (!isWholeFile(asset)) return@use null
                FileInputStream(asset.fileDescriptor).use { input ->
                    LocationScrubber.inspect(input.channel, format) { !job.isActive }
                }
            }
        } catch (failure: IOException) {
            job.ensureActive()
            null
        }

    private fun isWholeFile(asset: AssetFileDescriptor): Boolean {
        val stat = asset.parcelFileDescriptor.statSize
        val declared = asset.declaredLength
        return asset.startOffset == 0L && stat == size &&
            (declared == AssetFileDescriptor.UNKNOWN_LENGTH || declared == stat)
    }

    private fun copyTo(
        file: File,
        job: CoroutineContext,
    ) {
        val buffer = ByteArray(BUFFER_BYTES)
        open().use { input ->
            // Fehler beim Schreiben heißen „kein Platz“, Fehler beim Lesen „nicht lesbar“.
            val output = writing { file.outputStream() }
            output.use {
                while (true) {
                    job.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    writing { output.write(buffer, 0, read) }
                }
            }
        }
    }

    private fun <T> writing(block: () -> T): T =
        try {
            block()
        } catch (failure: IOException) {
            throw CopyFailed(failure)
        }

    private fun scrubbed(
        file: File,
        format: DetectedFormat,
        job: CoroutineContext,
    ): Preparation {
        val outcome =
            try {
                LocationScrubber.scrub(file, format, streamedSha256 = "") { !job.isActive }
            } catch (failure: IOException) {
                job.ensureActive()
                throw CopyFailed(failure)
            }
        if (outcome !is LocationScrubResult.Clean) return Preparation.Refused(TransferProblem.LOCATION_UNSENT)
        // Die Bereinigung kann Anhänge abschneiden: Größe und Wiedererkennung gelten für die Kopie.
        val length = file.length()
        if (length <= 0) return Preparation.Refused(TransferProblem.SOURCE_UNREADABLE)
        val fingerprint = fingerprintOf("$name/$length".toByteArray(), headOf(file.inputStream(), HEAD_BYTES))
        return Preparation.Copy(
            source = UploadSource(name, length, fingerprint) { file.inputStream() },
            changed = outcome.changed,
            isPresent = { file.length() == length },
            discard = { file.delete() },
        )
    }

    companion object {
        /** Eigener Ordner im Cache, nie in Sicherungen. Beim Start der App wird er geleert. */
        fun directoryOf(context: Context): File = File(context.cacheDir, "guest-upload")
    }
}
