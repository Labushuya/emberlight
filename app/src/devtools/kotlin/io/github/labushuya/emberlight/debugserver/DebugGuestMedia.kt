package io.github.labushuya.emberlight.debugserver

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import androidx.core.graphics.createBitmap
import io.github.labushuya.emberlight.feature.space.guest.GuestRuntime
import io.github.labushuya.emberlight.feature.space.upload.HostUploadPort
import io.github.labushuya.emberlight.feature.space.upload.PickedUploadOutcome
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.UploadSource
import io.github.labushuya.emberlight.share.space.IngestResult
import io.github.labushuya.emberlight.share.space.SpaceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.CRC32
import kotlin.random.Random

/** Alle erzeugten Testmedien beginnen so. Nur sie lädt der Debug-Einstieg herunter. */
private const val PREFIX = "emberlight-test-"
private const val WIDTH = 640
private const val HEIGHT = 480
private const val FRAMES = 60
private const val FPS = 30
private const val BIT_RATE = 1_000_000
private const val TIMEOUT_US = 10_000L
private const val KIB = 1024

/** Nur Namen wie die erzeugten Testmedien, ohne Pfadanteile. */
private val PROVIDED_NAME = Regex("$PREFIX[A-Za-z0-9-]{1,64}\\.(jpg|mov|mp4)")

/** Testmedien für den automatischen Gerätetest, nur in Debug- und Benchmark-Builds. */
internal class DebugGuestMedia(
    private val context: Context,
    private val runtime: GuestRuntime,
) {
    private val directory = File(context.cacheDir, "debug-media")

    /**
     * [kind]: `image` (JPEG), `clip` (abspielbares Video), `video` (MP4-Hülle mit [kib] KiB, für große Dateien) oder
     * `file` (vom Testrechner abgelegte Datei [name] in `cache/debug-media`, etwa MOV oder Motion Photo).
     */
    suspend fun upload(
        kind: String,
        kib: Int,
        name: String = "",
    ): String {
        val file =
            if (kind == "file") {
                provided(name) ?: return "unbekannte-datei"
            } else {
                create(kind, kib) ?: return "unbekannte-art"
            }
        val crc = CRC32().apply { update(file.name.toByteArray()) }.value
        val fingerprint = "%08x-%08x".format(crc, file.length() and 0xffffffffL)
        runtime.transfers.upload(listOf(UploadSource(file.name, file.length(), fingerprint) { file.inputStream() }))
        return "gestartet ${file.name} ${file.length()}"
    }

    /** Misst den Abschluss an [name] oder an einem neuen Video mit [kib] KiB. */
    suspend fun measure(
        name: String,
        kib: Int,
    ): String {
        val file = (if (name.isEmpty()) create("video", kib) else provided(name)) ?: return "unbekannte-datei"
        DebugCompletionMeasure.start(file)
        return "gestartet ${file.name} ${file.length()}"
    }

    /** Stellt ein Testmedium als Gastgeber in den Space, mit denselben Prüfungen wie die Auswahl in der App. */
    suspend fun uploadAsHost(
        kind: String,
        kib: Int,
        port: HostUploadPort,
        spaceId: SpaceId,
    ): String {
        if (!port.canUpload(spaceId)) return "aus"
        val file = create(kind, kib) ?: return "unbekannte-art"
        val outcome = port.upload(spaceId, Uri.fromFile(file).toString(), keepLocation = false) {}
        val result =
            when ((outcome as? PickedUploadOutcome.Ingested)?.result) {
                is IngestResult.Created -> "im-space"
                is IngestResult.Duplicate -> "vorhanden"
                null -> "unlesbar"
                else -> "abgelehnt"
            }
        return "$result ${file.name} ${file.length()}"
    }

    /** Je Zeile `eintrag<TAB>zielpfad<TAB>sha256`, nur Testmedien. Auch nach dem Verlassen des Space. */
    suspend fun downloads(): String =
        withContext(Dispatchers.IO) {
            val columns = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME)
            runtime.downloads
                .recorded()
                .mapNotNull { uri ->
                    val path =
                        context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                            val name = if (cursor.moveToFirst()) cursor.getString(1).orEmpty() else ""
                            if (name.startsWith(PREFIX)) cursor.getString(0).orEmpty() + name else null
                        } ?: return@mapNotNull null
                    context.contentResolver.openInputStream(uri)?.let { "$uri\t$path\t${sha256(it)}" }
                }.joinToString("\n")
        }

    private suspend fun provided(name: String): File? =
        withContext(Dispatchers.IO) {
            File(directory, name).takeIf { PROVIDED_NAME.matches(name) && it.isFile && it.length() > 0 }
        }

    private suspend fun create(
        kind: String,
        kib: Int,
    ): File? =
        withContext(Dispatchers.IO) {
            directory.mkdirs()
            val name = PREFIX + System.currentTimeMillis()
            when (kind) {
                "image" -> File(directory, "$name.jpg").also(::writeImage)
                "clip" -> File(directory, "$name.mp4").also(::writeClip)
                "video" -> File(directory, "$name.mp4").also { writeBox(it, kib) }
                else -> null
            }
        }

    /** Lädt alle Testmedien des Space herunter. */
    suspend fun download(): String {
        val items = testMedia() ?: return "nicht-im-space"
        val present = runtime.download(items)
        return "gestartet ${items.size - present}, vorhanden $present"
    }

    /** Zieht die selbst hochgeladenen Testmedien wieder zurück, nie andere Medien. */
    suspend fun removeOwn(): String {
        val own = testMedia()?.filter { it.mine } ?: return "nicht-im-space"
        val gone = runtime.remove(own).size
        return "entfernt $gone, fehlgeschlagen ${own.size - gone}"
    }

    /** Je Zeile `quelle|galerie name sha256`. */
    suspend fun checksums(): String {
        val items = testMedia().orEmpty()
        val spaceId = runtime.session.spaceId
        return withContext(Dispatchers.IO) {
            val sources =
                directory.listFiles().orEmpty().map { "quelle ${it.name} ${sha256(it.inputStream())}" }
            val saved =
                items.mapNotNull { item ->
                    val uri = spaceId?.let { runtime.downloads.savedUri(it, item.id) } ?: return@mapNotNull null
                    context.contentResolver.openInputStream(uri)?.let { "galerie ${item.name} ${sha256(it)}" }
                }
            (sources + saved).joinToString("\n")
        }
    }

    /** Je Zeile `nummer richtung stand problem getan/gesamt abschlussMillis`. */
    fun transfers(): String =
        runtime.transfers.transfers.value.joinToString("\n") {
            "${it.id} ${it.kind} ${it.status} ${it.problem ?: "-"} ${it.done}/${it.total} ${it.completionMillis ?: "-"}"
        }

    private suspend fun testMedia(): List<MediaItem>? {
        val content = runtime.session.content.value ?: return null
        val items = mutableListOf<MediaItem>()
        var cursor: String? = null
        do {
            val page = content.media(cursor)
            items += page.items.filter { it.name?.startsWith(PREFIX) == true }
            cursor = page.nextCursor
        } while (cursor != null)
        return items
    }

    private fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        input.use { stream ->
            val buffer = ByteArray(64 * KIB)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writeImage(file: File) {
        val random = Random(file.name.hashCode())
        val bitmap = createBitmap(WIDTH, HEIGHT)
        val pixels = IntArray(WIDTH * HEIGHT) { Color.rgb(random.nextInt(256), 128, random.nextInt(256)) }
        bitmap.setPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
    }

    /** `ftyp`, leeres `moov` und ein `mdat` mit Zufall: gültige Struktur, nicht abspielbar, ohne viel Speicher. */
    private fun writeBox(
        file: File,
        kib: Int,
    ) {
        fun header(
            size: Long,
            type: String,
        ) = ByteBuffer
            .allocate(8)
            .putInt(size.toInt())
            .put(type.toByteArray(Charsets.ISO_8859_1))
            .array()
        val payload = (kib.toLong() * KIB).coerceAtMost(Int.MAX_VALUE - 64L)
        val random = Random(file.name.hashCode())
        val buffer = ByteArray(64 * KIB)
        file.outputStream().use { out ->
            out.write(header(16, "ftyp") + "isom".toByteArray() + ByteArray(4))
            out.write(header(16, "moov") + header(8, "free"))
            out.write(header(payload + 8, "mdat"))
            var left = payload
            while (left > 0) {
                random.nextBytes(buffer)
                val count = minOf(left, buffer.size.toLong()).toInt()
                out.write(buffer, 0, count)
                left -= count
            }
        }
    }

    /** Zwei Sekunden farbige Bilder als H.264, mit dem Encoder des Geräts. */
    private fun writeClip(file: File) {
        val format =
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            var track = -1
            var frame = 0
            var written = 0L
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (frame < FRAMES) {
                    val canvas = surface.lockHardwareCanvas()
                    canvas.drawColor(Color.HSVToColor(floatArrayOf(frame * 6f, 1f, 1f)))
                    surface.unlockCanvasAndPost(canvas)
                    if (++frame == FRAMES) codec.signalEndOfInputStream()
                }
                val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (index >= 0) {
                    val data = codec.getOutputBuffer(index)
                    if (data != null && track >= 0 && info.size > 0 &&
                        info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                    ) {
                        // Gleichmäßige Zeiten statt der Wanduhr des Zeichnens.
                        info.presentationTimeUs = written++ * 1_000_000 / FPS
                        muxer.writeSampleData(track, data, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            surface.release()
            codec.stop()
            muxer.stop()
        } catch (failure: IllegalStateException) {
            throw IOException("Kein Video erzeugt.", failure)
        } finally {
            codec.release()
            muxer.release()
        }
    }
}
