package io.github.labushuya.emberlight.share.client

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/**
 * Der Inhalt eines Space aus Sicht eines zugelassenen Gasts. Die App bekommt ihn nur von der [GuestSession], solange die
 * Verbindung steht: Danach ist er geschlossen und jede Anfrage scheitert, auch die von Bildlader und Videoplayer.
 */
interface GuestContent {
    suspend fun media(
        cursor: String? = null,
        limit: Int? = null,
    ): MediaList

    suspend fun preview(
        id: String,
        sink: OutputStream,
    )

    suspend fun download(
        id: String,
        sink: OutputStream,
        offset: Long = 0,
        length: Long? = null,
    ): Long

    /**
     * Zieht ein selbst geteiltes Medium aus dem Space zurück. Ein fremdes lehnt der Gastgeber mit `403` ab. Ist es schon
     * weg, ist das kein Fehler.
     */
    suspend fun remove(id: String)

    /** Blockierend, für den Videoplayer: liest [id] ab [offset]. Nie auf dem Haupt-Thread aufrufen. */
    fun openMedia(
        id: String,
        offset: Long,
    ): MediaStream

    suspend fun upload(
        name: String,
        size: Long,
        fingerprint: String,
        keepLocation: Boolean = false,
        onStarted: (String) -> Unit = {},
        onProgress: (Long) -> Unit = {},
        open: () -> InputStream,
    ): Uploaded

    /** Verwirft einen angefangenen Upload beim Gastgeber. */
    suspend fun cancelUpload(uploadId: String)
}

/** Ein offener Datenstrom ab einer Stelle. [length] ist die Zahl der restlichen Bytes. */
class MediaStream(
    val input: InputStream,
    val length: Long,
    private val release: () -> Unit,
) : Closeable {
    override fun close() = release()
}
