package io.github.labushuya.emberlight.share.client

import java.io.OutputStream

/**
 * Wie viel der Gast höchstens auf sein Handy schreibt (ADR 0033). Die Angaben des Gastgebers gelten nur innerhalb dieser
 * festen Grenzen, sie entsprechen denen beim Upload.
 */
object MediaBounds {
    /** Eine 320-px-Vorschau ist weit kleiner. */
    const val PREVIEW_MAX_BYTES = 4L shl 20
    const val IMAGE_MAX_BYTES = 50L shl 20
    const val VIDEO_MAX_BYTES = 2L shl 30

    /** Liegt die gemeldete Größe in dem Rahmen, den die Medienart erlaubt? */
    fun allows(item: MediaItem): Boolean =
        item.size in 0..(if (item.type.startsWith("video/")) VIDEO_MAX_BYTES else IMAGE_MAX_BYTES)
}

/** Die Antwort ist größer als erlaubt. Keine `IOException`: Wiederholen hilft nicht. */
class ResponseTooLargeException : RuntimeException("Antwort zu groß.")

/** Reicht höchstens [maxBytes] an [target] weiter. Was darüber ginge, wird nicht geschrieben und bricht ab. */
class BoundedOutputStream(
    private val target: OutputStream,
    private val maxBytes: Long,
) : OutputStream() {
    private var written = 0L

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

    override fun write(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ) {
        if (length > maxBytes - written) throw ResponseTooLargeException()
        target.write(buffer, offset, length)
        written += length
    }

    override fun flush() = target.flush()

    override fun close() = target.close()
}
