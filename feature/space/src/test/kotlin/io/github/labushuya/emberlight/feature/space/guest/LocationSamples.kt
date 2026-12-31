package io.github.labushuya.emberlight.feature.space.guest

import java.nio.ByteBuffer
import kotlin.random.Random

/** Synthetische Dateien. Die Koordinate ist erfunden. Herkunft: dieser Code. */
internal object LocationSamples {
    const val COORDINATE = "+12.3456+065.4321/"

    private fun box(
        type: String,
        payload: ByteArray,
    ): ByteArray =
        ByteBuffer
            .allocate(8 + payload.size)
            .putInt(8 + payload.size)
            .put(type.toByteArray(Charsets.ISO_8859_1))
            .put(payload)
            .array()

    private val ftyp = box("ftyp", "isom".toByteArray() + ByteArray(4))

    /** `moov` mit dem Standort steht wie bei Kameras am Ende, hinter [mediaBytes] Mediendaten. */
    fun videoWithLocation(mediaBytes: Int = 3 shl 20): ByteArray {
        val text = COORDINATE.toByteArray(Charsets.ISO_8859_1)
        val xyz =
            ByteBuffer
                .allocate(4 + text.size)
                .putShort(text.size.toShort())
                .putShort(0x15C7)
                .put(text)
                .array()
        return ftyp + box("mdat", Random(1).nextBytes(mediaBytes)) + box("moov", box("udta", box("©xyz", xyz)))
    }

    fun videoWithoutLocation(mediaBytes: Int = 3 shl 20): ByteArray =
        ftyp + box("mdat", Random(2).nextBytes(mediaBytes)) + box("moov", box("free", ByteArray(8)))

    /** HEIC mit einem `meta`, dessen Handler nicht `pict` ist: nicht bereinigbar (ADR 0015, `unsupported`). */
    fun unremovable(): ByteArray {
        val handler = box("hdlr", ByteArray(8) + "vide".toByteArray() + ByteArray(13))
        return box("ftyp", "heic".toByteArray() + ByteArray(4)) + box("meta", ByteArray(4) + handler) +
            box("mdat", ByteArray(16))
    }
}
