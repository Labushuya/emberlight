package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

/**
 * GIF nach Adobe XMP Part 3: Das XMP-Paket liegt roh hinter der Kennung, danach folgt der Magic-Trailer von 258 Bytes.
 * Dazu große und lange GIFs.
 */
class GifSpecScrubTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val header = ascii("GIF89a") + byteArrayOf(1, 0, 1, 0, 0, 0, 0)
    private val trailer = byteArrayOf(1) + ByteArray(256) { (255 - it).toByte() } + byteArrayOf(0)

    private fun xmpExtension(xmp: String): ByteArray =
        byteArrayOf(0x21, 0xFF.toByte(), 11) + ascii("XMP DataXMP") + ascii(xmp) + trailer

    /** Ein Bild mit [dataSize] Bytes in vollen Datenblöcken. */
    private fun frame(dataSize: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 8))
        var left = dataSize
        while (left > 0) {
            val length = minOf(255, left)
            out.write(length)
            out.write(ByteArray(length) { 0x55 })
            left -= length
        }
        out.write(0)
        return out.toByteArray()
    }

    private fun gif(vararg parts: ByteArray): ByteArray = concat(header, *parts, byteArrayOf(0x3B))

    private fun scrub(bytes: ByteArray): Pair<LocationScrubResult, ByteArray> {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val result = LocationScrubber.scrub(file, DetectedFormat("image/gif", MediaKind.IMAGE, boxed = false), "x")
        return result to file.readBytes()
    }

    private fun xmp(padding: Int): String =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description rdf:about=\"\" xmlns:photoshop=\"http://ns.adobe.com/photoshop/1.0/\"" +
            " ".repeat(padding) + "><photoshop:City>Musterstadt</photoshop:City>" +
            "</rdf:Description></rdf:RDF></x:xmpmeta>"

    private fun packet(padding: Int): String =
        "<?xpacket begin=\"\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>" + xmp(padding) + "<?xpacket end=\"w\"?>"

    @Test
    fun rawXmpPacketIsScrubbedWhereverTheSubBlockWalkLands() {
        for (padding in 0..300) {
            val original = gif(xmpExtension(packet(padding)), frame(10))
            val (result, out) = scrub(original)
            assertTrue("$padding: $result", result is LocationScrubResult.Clean)
            assertEquals(original.size, out.size)
            assertFalse("$padding: Ort bleibt", String(out, Charsets.ISO_8859_1).contains("uster"))
        }
    }

    @Test
    fun rawXmpWithoutPacketMarkersIsScrubbed() {
        val (result, out) = scrub(gif(xmpExtension(xmp(0)), frame(10)))
        assertTrue("$result", result is LocationScrubResult.Clean)
        assertFalse(String(out, Charsets.ISO_8859_1).contains("uster"))
    }

    @Test
    fun largeAndLongGifsAreAccepted() {
        val large = gif(frame(20 * 1024 * 1024))
        val long = gif(*Array(12_000) { frame(3) })
        for (original in listOf(large, long)) {
            val (result, out) = scrub(original)
            assertTrue("$result", result is LocationScrubResult.Clean)
            assertArrayEquals(original, out)
        }
    }
}
