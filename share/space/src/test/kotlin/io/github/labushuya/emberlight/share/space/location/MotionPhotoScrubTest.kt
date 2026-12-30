package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Exif
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Xmp
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.exifTiff
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.le16
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.le32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.motionMp4
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.clean
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.latin1
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Motion Photos: Samsung mit SEF-Trailer, Pixel mit Debug-Daten vor dem Video. Alle Dateien sind synthetisch. */
class MotionPhotoScrubTest {
    private class Block(
        val type: Int,
        val name: String,
        val data: ByteArray,
    ) {
        val bytes = concat(le16(0), le16(type), le32(name.length.toLong()), ascii(name), data)
    }

    /** SEF-Trailer: Blöcke, `SEFH`-Verzeichnis, Länge, `SEFT`. Offsets zählen rückwärts ab `SEFH`. */
    private fun sef(
        vararg blocks: Block,
        offsetShift: Int = 0,
        count: Long = blocks.size.toLong(),
    ): ByteArray {
        val body = concat(*blocks.map { it.bytes }.toTypedArray())
        var start = 0
        val entries =
            blocks.map { block ->
                val entry =
                    concat(
                        le16(0),
                        le16(block.type),
                        le32((body.size - start + offsetShift).toLong()),
                        le32(block.bytes.size.toLong()),
                    )
                start += block.bytes.size
                entry
            }
        val directory = concat(ascii("SEFH"), le32(107), le32(count), *entries.toTypedArray())
        return concat(body, directory, le32(directory.size.toLong()), ascii("SEFT"))
    }

    private fun photo(vararg segments: ByteArray): ByteArray = jpeg(app1Exif(exifTiff().bytes), *segments)

    private val time = Block(0x0A01, "Image_UTC_Data", ascii("1700000000000"))
    private val mcc = Block(0x0AA1, "MCC_Data", ascii("262-SECRET-COUNTRY"))
    private val motion = Block(0x0A30, "MotionPhoto_Data", motionMp4())

    @Test
    fun samsungSefKeepsTheVideoBehindOtherBlocksAndEmptiesThem() {
        val still = photo()
        val original = still + sef(time, mcc, motion)

        val out = clean(original)

        assertEquals("Länge bleibt", original.size, out.size)
        val videoAt = still.size + time.bytes.size + mcc.bytes.size + 8 + "MotionPhoto_Data".length
        assertEquals("ftyp", latin1(out.copyOfRange(videoAt + 4, videoAt + 8)))
        assertFalse(latin1(out).contains("SECRET"))
        assertFalse(latin1(out).contains("1700000000000"))
        assertTrue(latin1(out).contains("MCC_Data"))
        assertTrue(latin1(out).endsWith("SEFT"))
    }

    @Test
    fun manipulatedSefDirectoriesNeverKeepUnknownData() {
        val still = photo()
        val shifted = still + sef(time, mcc, motion, offsetShift = 7)
        val hugeCount = still + sef(time, mcc, motion, count = 0xFFFF_FFFFL)
        val overlapping =
            still +
                sef(time, mcc, motion).also { trailer ->
                    // Zweiter Eintrag zeigt auf denselben Block wie der erste.
                    val directory = latin1(trailer).lastIndexOf("SEFH")
                    trailer.copyInto(trailer, directory + 24, directory + 12, directory + 24)
                }
        val noVideo = still + sef(time, Block(0x0A30, "MotionPhoto_Data", ascii("kein Video hier")))

        for (original in listOf(shifted, hugeCount, overlapping, noVideo)) {
            val out = clean(original)
            assertEquals("Nur das Foto bleibt", still.size, out.size)
        }
    }

    // ---------- Pixel ----------

    private fun xmp(videoLength: Int): ByteArray =
        app1Xmp(
            """<x:xmpmeta xmlns:x="adobe:ns:meta/">""" +
                """<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">""" +
                """<rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" """ +
                """GCamera:MotionPhoto="1" GCamera:MicroVideo="1" GCamera:MicroVideoOffset="$videoLength" """ +
                """xmlns:Container="http://ns.google.com/photos/1.0/container/" """ +
                """xmlns:Item="http://ns.google.com/photos/1.0/container/item/">""" +
                """<Container:Directory><rdf:Seq><rdf:li><Container:Item Item:Semantic="Primary"/></rdf:li>""" +
                """<rdf:li><Container:Item Item:Semantic="MotionPhoto" Item:Length="$videoLength"/></rdf:li>""" +
                """</rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>""",
        )

    private val debug = ascii("aecDebug SECRET-DEBUG ") + ByteArray(4_000) { (it % 250 + 1).toByte() }

    @Test
    fun pixelVideoBehindDebugDataIsKeptByItsXmpOffset() {
        val video = motionMp4()
        val still = photo(xmp(video.size))
        val original = still + debug + video

        val out = clean(original)

        assertEquals(original.size, out.size)
        assertEquals("ftyp", latin1(out.copyOfRange(out.size - video.size + 4, out.size - video.size + 8)))
        assertTrue(out.copyOfRange(still.size, still.size + debug.size).all { it == 0.toByte() })
        assertTrue(latin1(out).contains("""GCamera:MotionPhoto="1""""))
    }

    @Test
    fun aWrongOffsetKeepsOnlyThePhotoAndDisablesTheMotionPhotoHint() {
        val video = motionMp4()
        val still = photo(xmp(video.size + 3))
        val original = still + debug + video

        val out = clean(original)

        assertEquals(still.size, out.size)
        val text = latin1(out)
        assertTrue(text.contains("""GCamera:MotionPhoto="0""""))
        assertTrue(text.contains("""GCamera:MicroVideo="0""""))
        assertFalse(text.contains("""MicroVideoOffset="${video.size + 3}""""))
        assertFalse(text.contains("""Item:Length="${video.size + 3}""""))
    }

    @Test
    fun contradictingOffsetsKeepOnlyThePhoto() {
        val video = motionMp4()
        val contradicting =
            app1Xmp(
                """<a xmlns:G="urn:g" G:MicroVideoOffset="${video.size}"><b xmlns:Item="urn:i" """ +
                    """Item:Semantic="MotionPhoto" Item:Length="${video.size - 1}"/></a>""",
            )
        val still = photo(contradicting)

        val out = clean(still + debug + video)

        assertEquals(still.size, out.size)
    }
}
