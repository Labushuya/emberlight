package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.box
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.clean
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.refused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verwaiste Metadaten in `mdat`, auf die keine Sample-Tabelle verweist (iPhone-Videos). */
class OrphanedMediaDataScrubTest {
    private val location = ascii("com.apple.quicktime.location.ISO6709 +48.8566+002.3522+035.000/")
    private val frames = ByteArray(64) { (it + 1).toByte() }
    private val audio = ByteArray(32) { (it + 101).toByte() }

    private fun full(vararg parts: ByteArray): ByteArray = concat(ByteArray(4), *parts)

    private fun track(
        handler: String,
        offset: Int,
        size: Int,
        chunks: Long = 1,
        withTables: Boolean = true,
        fixedSize: Boolean = false,
    ): ByteArray {
        val sizes = if (fixedSize) full(be32(size.toLong()), be32(1)) else full(be32(0), be32(1), be32(size.toLong()))
        val tables =
            concat(
                box("stsz", sizes),
                box("stsc", full(be32(1), be32(1), be32(1), be32(1))),
                box("stco", full(be32(chunks), be32(offset.toLong()))),
            )
        val stbl = box("stbl", if (withTables) tables else ByteArray(0))
        val hdlr = box("hdlr", full(ByteArray(4), ascii(handler), ByteArray(13)))
        return box("trak", box("mdia", concat(hdlr, box("minf", stbl))))
    }

    /** `ftyp`, `mdat` (Bild, verwaister Block, Ton), `moov`. Der Block liegt zwischen den beiden Spuren. */
    private fun movie(
        orphan: ByteArray,
        videoSize: Int = frames.size,
        audioTrack: (Int) -> ByteArray = { track("soun", it, audio.size) },
        extra: ByteArray = ByteArray(0),
    ): ByteArray {
        val ftyp = box("ftyp", ascii("isom") + ByteArray(4))
        val mdat = box("mdat", concat(frames, orphan, audio))
        val videoAt = ftyp.size + 8
        val audioAt = videoAt + frames.size + orphan.size
        val moov = box("moov", concat(track("vide", videoAt, videoSize), audioTrack(audioAt)))
        return concat(ftyp, mdat, moov, extra)
    }

    @Test
    fun anUnreferencedGapWithCoordinatesIsZeroedAsAWhole() {
        val orphan = ByteArray(20) { 7 } + location + ByteArray(20) { 9 }
        val original = movie(orphan)

        val out = clean(original, "video/mp4")

        val gap = 16 + 8 + frames.size
        assertEquals(original.size, out.size)
        assertTrue(out.copyOfRange(gap, gap + orphan.size).all { it == 0.toByte() })
        assertTrue(out.copyOfRange(16 + 8, gap).contentEquals(frames))
        assertTrue(out.copyOfRange(gap + orphan.size, gap + orphan.size + audio.size).contentEquals(audio))
    }

    @Test
    fun aGapWithoutAHitStaysUntouched() {
        val original = movie(ByteArray(40) { 7 })

        assertTrue(clean(original, "video/mp4").contentEquals(original))
    }

    @Test
    fun coordinatesInsideReferencedDataAreRefused() {
        val original = movie(location, videoSize = frames.size + location.size)

        refused(original, NotRemovableReason.VERIFICATION_FAILED, "video/mp4")
    }

    @Test
    fun incompleteOrContradictingTablesAreRefused() {
        val missing = movie(location, audioTrack = { track("soun", it, audio.size, withTables = false) })
        val huge = movie(location, audioTrack = { track("soun", it, audio.size, chunks = 0xFFFF_FFFFL) })
        val outside = movie(location, audioTrack = { track("soun", it + 10_000, audio.size) })
        val fragmented = movie(location, extra = box("moof", ByteArray(8)))

        // QuickTime-Ton mit fester Sample-Größe: Die wahre Länge steht nicht in den Tabellen.
        val fixedSound = movie(location, audioTrack = { track("soun", it, audio.size, fixedSize = true) })
        val externalList = movie(location, extra = box("meta", ByteArray(4)))

        refused(externalList, NotRemovableReason.UNSUPPORTED, "video/mp4")
        // Riesige Zähler mit fester Größe dürfen keine überlaufende Länge ergeben.
        val overflow = movie(location, videoSize = -1)
        refused(overflow, NotRemovableReason.VERIFICATION_FAILED, "video/mp4")
        for (original in listOf(missing, huge, outside, fragmented, fixedSound)) {
            refused(original, NotRemovableReason.VERIFICATION_FAILED, "video/mp4")
        }
    }
}
