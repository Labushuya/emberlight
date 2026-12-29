package io.github.labushuya.emberlight.core.media.thumbnail

import android.os.CancellationSignal
import android.util.Size
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.Dimension
import kotlinx.coroutines.Job
import kotlin.coroutines.coroutineContext

/** Kantenlänge in Pixeln, falls Coil keine Zielgröße nennt (etwa bei `Size.ORIGINAL`). */
internal const val FALLBACK_THUMBNAIL_EDGE_PX = 512

/**
 * Längere Kante der Zielgröße in Pixeln. Die Zelle ist quadratisch mit Zuschnitt, so reicht die größere Kante,
 * damit kein Bereich unscharf nachskaliert wird.
 */
internal fun thumbnailEdgePx(size: coil3.size.Size): Int {
    val width = (size.width as? Dimension.Pixels)?.px
    val height = (size.height as? Dimension.Pixels)?.px
    return listOfNotNull(width, height).maxOrNull()?.takeIf { it > 0 } ?: FALLBACK_THUMBNAIL_EDGE_PX
}

/**
 * Lädt Vorschaubilder über [ContentResolver.loadThumbnail] in der Zielgröße. Das System cached diese
 * Thumbnails selbst, deshalb legt Coil keine Kopie auf dem Datenträger an (ADR 0008).
 *
 * Bricht Coil den Auftrag ab, wird das Abbrechen an das [CancellationSignal] weitergereicht, damit das Laden im
 * System aufhört und nicht im Hintergrund weiterläuft.
 */
internal class MediaThumbnailFetcher(
    private val thumbnail: MediaThumbnail,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val signal = CancellationSignal()
        val handle = coroutineContext[Job]?.invokeOnCompletion { cause -> if (cause != null) signal.cancel() }
        try {
            val edge = thumbnailEdgePx(options.size)
            val bitmap =
                options.context.contentResolver.loadThumbnail(
                    thumbnail.uri.toUri(),
                    Size(edge, edge),
                    signal,
                )
            return ImageFetchResult(
                image = bitmap.asImage(),
                isSampled = true,
                dataSource = DataSource.DISK,
            )
        } finally {
            handle?.dispose()
        }
    }
}

internal class MediaThumbnailFetcherFactory : Fetcher.Factory<MediaThumbnail> {
    override fun create(
        data: MediaThumbnail,
        options: Options,
        imageLoader: ImageLoader,
    ): Fetcher = MediaThumbnailFetcher(data, options)
}

/** Registriert [MediaThumbnail] in Coil. */
fun coil3.ComponentRegistry.Builder.addMediaThumbnails(): coil3.ComponentRegistry.Builder =
    add(MediaThumbnailFetcherFactory())
