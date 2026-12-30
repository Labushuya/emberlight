package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be16
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.box
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat

/** Synthetische MP4- und MOV-Dateien mit mehreren Spuren. Alles entsteht im Testcode, die Werte sind erfunden. */
internal object MovieFixtures {
    const val LOCATION = "+48.8566+002.3522/"

    /**
     * Eine Spur. [handler] steht in `mdia/hdlr`. [mediaHeader] ist `vmhd` oder `smhd`. [at] verschiebt die Samples
     * gegenüber der Stelle, an der [data] liegt (für widersprüchliche Tabellen).
     */
    class Track(
        val handler: String,
        val data: ByteArray,
        val mediaHeader: String? = null,
        val at: Long? = null,
        /** Wie PCM-Ton in QuickTime: So viele Samples mit der festen Größe 1 statt eines einzigen. */
        val unitSamples: Int? = null,
    )

    class Movie(
        val bytes: ByteArray,
        /** Bereich der Samples je Spur, in der Reihenfolge der Spuren. */
        val samples: List<IntRange>,
    )

    private fun full(vararg parts: ByteArray): ByteArray = concat(ByteArray(4), *parts)

    private fun hdlr(
        component: String,
        type: String,
    ): ByteArray = box("hdlr", full(ascii(component), ascii(type), ByteArray(13)))

    /** [quickTime]: wie von QuickTime geschrieben, mit einem zweiten `hdlr` (`dhlr`, `url `) unter `minf`. */
    fun movie(
        quickTime: Boolean,
        vararg tracks: Track,
    ): Movie {
        val ftyp = box("ftyp", ascii(if (quickTime) "qt  " else "isom") + ByteArray(4))
        val mdat = box("mdat", concat(*tracks.map { it.data }.toTypedArray()))
        var offset = ftyp.size + 8
        val samples = ArrayList<IntRange>()
        val traks =
            tracks.map { track ->
                val start = offset
                offset += track.data.size
                samples.add(start until offset)
                val stbl =
                    box(
                        "stbl",
                        concat(
                            box("stsd", full(be32(1), box("test", ByteArray(8)))),
                            box(
                                "stsz",
                                full(
                                    be32(if (track.unitSamples == null) track.data.size.toLong() else 1L),
                                    be32(track.unitSamples?.toLong() ?: 1L),
                                ),
                            ),
                            box("stsc", full(be32(1), be32(1), be32(track.unitSamples?.toLong() ?: 1L), be32(1))),
                            box("stco", full(be32(1), be32(track.at ?: start.toLong()))),
                        ),
                    )
                val header = track.mediaHeader?.let { box(it, ByteArray(12)) } ?: ByteArray(0)
                val dataHandler = if (quickTime) hdlr("dhlr", "url ") else ByteArray(0)
                box(
                    "trak",
                    box("mdia", hdlr("mhlr", track.handler) + box("minf", concat(header, dataHandler, stbl))),
                )
            }
        val xyz = box("©xyz", concat(be16(LOCATION.length), be16(0x15C7), ascii(LOCATION)))
        val moov = box("moov", concat(*traks.toTypedArray(), box("udta", xyz)))
        return Movie(concat(ftyp, mdat, moov), samples)
    }

    /** Deterministische Bytes ohne Null, als Ersatz für Bild- oder Tondaten. */
    fun payload(
        size: Int,
        seed: Int = 1,
    ): ByteArray = ByteArray(size) { (((it + seed) % 251) + 1).toByte() }
}
