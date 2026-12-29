package io.github.labushuya.emberlight.feature.space.guest

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.MediaStream
import java.io.IOException

private const val SCHEME = "emberlight-guest"

internal fun guestMediaUri(id: String): Uri = Uri.fromParts(SCHEME, id, null)

/**
 * Datenstrom des Videoplayers beim Gast. Er liest ausschließlich über [GuestContent], also über das gebundene Netz und
 * TLS mit geprüftem Schlüssel. Ohne Verbindung liefert [content] nichts, und jedes Öffnen scheitert.
 */
@OptIn(UnstableApi::class)
internal class GuestDataSource(
    private val content: () -> GuestContent?,
) : BaseDataSource(true) {
    private var stream: MediaStream? = null
    private var uri: Uri? = null
    private var remaining = 0L

    class Factory(
        private val content: () -> GuestContent?,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = GuestDataSource(content)
    }

    override fun open(dataSpec: DataSpec): Long {
        val client = content() ?: throw IOException("Keine Verbindung zum Gastgeber.")
        val id = dataSpec.uri.schemeSpecificPart.orEmpty()
        if (dataSpec.uri.scheme != SCHEME) throw IOException("Unbekannte Adresse.")
        transferInitializing(dataSpec)
        val opened =
            try {
                client.openStream(id, dataSpec.position)
            } catch (invalid: IllegalArgumentException) {
                throw IOException(invalid)
            }
        stream = opened
        uri = dataSpec.uri
        remaining =
            if (dataSpec.length == C.LENGTH_UNSET.toLong()) opened.length else minOf(dataSpec.length, opened.length)
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val current = stream ?: throw IOException("Nicht geöffnet.")
        val read = current.input.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (read < 0) throw IOException("Antwort abgeschnitten.")
        remaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        val current = stream ?: return
        stream = null
        current.close()
        transferEnded()
    }
}
