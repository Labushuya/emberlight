package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.labushuya.emberlight.share.client.DownloadTarget
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.export.MediaStoreExportSink
import io.github.labushuya.emberlight.share.space.export.ExportFileMeta
import io.github.labushuya.emberlight.share.space.export.ExportHandle
import io.github.labushuya.emberlight.share.space.export.ExportNames
import io.github.labushuya.emberlight.share.space.export.ExportSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** So viel bleibt auf dem Gerät nach einem Download mindestens frei. */
private const val RESERVE_BYTES = 200L shl 20

/**
 * Downloads des Gasts nach `Pictures/Emberlight/<Space>` wie bei der Übernahme des Gastgebers (ADR 0022). Gemerkt wird
 * je Medium der Eintrag in der Galerie, damit nichts doppelt ankommt. Wer die Datei dort löscht, darf sie neu laden.
 */
@Singleton
class GuestDownloads internal constructor(
    private val context: Context,
    val sink: ExportSink,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context, MediaStoreExportSink(context))

    private val ledger = context.getSharedPreferences("emberlight.guest-downloads", Context.MODE_PRIVATE)

    /** Entfernt unfertige Kopien, die ein beendeter Prozess hinterlassen hat. */
    suspend fun removeAbandoned() {
        (sink as? MediaStoreExportSink)?.removeAbandonedCopies()
    }

    /** Alle Kopien, die es in der Galerie noch gibt, auch aus früheren Spaces. */
    fun recorded(): List<Uri> =
        ledger.all.keys
            .filterNot { it.startsWith("folder/") }
            .mapNotNull { key -> savedUri(key.substringBefore('/'), key.substringAfter('/')) }

    fun isDownloaded(
        spaceId: String,
        mediaId: String,
    ): Boolean = savedUri(spaceId, mediaId) != null

    /** Die Kopie in der Galerie, sofern es sie noch gibt. */
    fun savedUri(
        spaceId: String,
        mediaId: String,
    ): Uri? {
        val uri = ledger.getString("$spaceId/$mediaId", null)?.toUri() ?: return null
        val present =
            try {
                context.contentResolver
                    .query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                    ?.use { it.moveToFirst() } == true
            } catch (denied: SecurityException) {
                false
            } catch (unknown: IllegalArgumentException) {
                false
            }
        return uri.takeIf { present }
    }

    fun target(
        spaceId: String,
        spaceName: String,
        item: MediaItem,
    ): DownloadTarget =
        object : DownloadTarget {
            private var handle: ExportHandle? = null

            override suspend fun open(): OutputStream =
                withContext(Dispatchers.IO) {
                    discard()
                    if (!item.type.startsWith("image/") && !item.type.startsWith("video/")) {
                        throw IOException("Kein Foto und kein Video.")
                    }
                    if (sink.availableBytes() < item.size + RESERVE_BYTES) throw IOException("Zu wenig Speicher.")
                    val folder = folderOf(spaceId, spaceName)
                    val created =
                        sink.create(
                            ExportFileMeta(
                                folderName = folder,
                                fileName = freeName(folder, item),
                                mime = item.type,
                                captureTimeMillis = null,
                                sizeBytes = item.size,
                            ),
                        )
                    handle = created
                    sink.openOutput(created)
                }

            override suspend fun commit() {
                val current = handle ?: throw IOException("Keine Kopie.")
                sink.publish(current)
                // Nach dem Sichtbarmachen nie mehr verwerfen, auch wenn der Vermerk danach scheitert (ADR 0022).
                handle = null
                ledger.edit { putString("$spaceId/${item.id}", current.uri) }
            }

            override suspend fun discard() {
                handle?.let { sink.discard(it) }
                handle = null
            }
        }

    /** Der Ordner des Space. Beim ersten Mal ein freier Name, damit sich zwei Spaces nicht mischen. */
    private suspend fun folderOf(
        spaceId: String,
        spaceName: String,
    ): String {
        ledger.getString("folder/$spaceId", null)?.let { return it }
        val base = ExportNames.folderName(spaceName)
        var taken = emptySet<String>()
        var candidate = base
        while (sink.folderExists(candidate)) {
            taken = taken + candidate
            candidate = ExportNames.unique(base, taken)
        }
        ledger.edit { putString("folder/$spaceId", candidate) }
        return candidate
    }

    private suspend fun freeName(
        folder: String,
        item: MediaItem,
    ): String {
        val base = ExportNames.fileName(item.name ?: item.id, item.type)
        var taken = emptySet<String>()
        var candidate = base
        while (sink.fileExists(folder, candidate)) {
            taken = taken + candidate
            candidate = ExportNames.unique(base, taken)
        }
        return candidate
    }
}
