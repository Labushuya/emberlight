package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Xmp
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.exifTiff
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.segment
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.clean
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.latin1
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.refused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/** Mehrteiliges Extended XMP (XMP Specification Part 3). Alle Dateien sind synthetisch. */
class ExtendedXmpScrubTest {
    private fun xmp(body: String): ByteArray =
        ascii(
            """<x:xmpmeta xmlns:x="adobe:ns:meta/">""" +
                """<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">""" +
                """<rdf:Description xmlns:exif="http://ns.adobe.com/exif/1.0/" """ +
                """xmlns:d="urn:d">$body</rdf:Description></rdf:RDF></x:xmpmeta>""",
        )

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02X".format(it) }

    private fun part(
        guid: String,
        total: Int,
        offset: Int,
        data: ByteArray,
    ): ByteArray =
        segment(
            0xE1,
            concat(
                ascii("http://ns.adobe.com/xmp/extension/\u0000$guid"),
                be32(total.toLong()),
                be32(offset.toLong()),
                data,
            ),
        )

    private fun main(guid: String): ByteArray =
        app1Xmp(
            """<x:xmpmeta xmlns:x="adobe:ns:meta/"><a xmlns:xmpNote="http://ns.adobe.com/xmp/note/" """ +
                """xmpNote:HasExtendedXMP="$guid"/></x:xmpmeta>""",
        )

    private fun split(
        data: ByteArray,
        at: Int,
        guid: String = md5(data),
    ): List<ByteArray> =
        listOf(
            part(guid, data.size, 0, data.copyOfRange(0, at)),
            part(guid, data.size, at, data.copyOfRange(at, data.size)),
        )

    private fun extendedOf(bytes: ByteArray): ByteArray {
        val text = latin1(bytes)
        var from = 0
        var out = ByteArray(0)
        while (true) {
            val id = text.indexOf("http://ns.adobe.com/xmp/extension/\u0000", from)
            if (id < 0) return out
            val length = ((bytes[id - 2].toInt() and 0xFF) shl 8) or (bytes[id - 1].toInt() and 0xFF)
            out += bytes.copyOfRange(id + 35 + 40, id - 2 + length)
            from = id + 1
        }
    }

    @Test
    fun aLocationAcrossTheSegmentBorderIsRemovedAndBothGuidsAreRewritten() {
        val data = xmp("<d:keep>bleibt</d:keep><exif:GPSLatitude>48,51.3N</exif:GPSLatitude>")
        val cut = latin1(data).indexOf("48,51") + 2
        val original = jpeg(main(md5(data)), *split(data, cut).toTypedArray())

        val out = clean(original)

        assertEquals(original.size, out.size)
        val extended = extendedOf(out)
        assertFalse(latin1(extended).contains("GPSLatitude"))
        assertTrue(latin1(extended).contains("bleibt"))
        val guid = md5(extended)
        assertEquals("Haupt-XMP und zwei Blöcke", 3, latin1(out).split(guid).size - 1)
        assertFalse(latin1(out).contains(md5(data)))
    }

    @Test
    fun partsWithoutLocationStayUnchanged() {
        val data = xmp("<d:keep>bleibt</d:keep>")
        val original = jpeg(main(md5(data)), *split(data, 17).toTypedArray().reversedArray())

        assertTrue(clean(original).contentEquals(original))
    }

    @Test
    fun contradictingPartsAreRefused() {
        val data = xmp("<d:keep>bleibt</d:keep>")
        val guid = md5(data)
        val head = data.copyOfRange(0, 40)
        val tail = data.copyOfRange(40, data.size)
        val overlap = listOf(part(guid, data.size, 0, head), part(guid, data.size, 30, data.copyOfRange(30, data.size)))
        val gap = listOf(part(guid, data.size, 0, head), part(guid, data.size, 41, data.copyOfRange(41, data.size)))
        val totals = listOf(part(guid, data.size, 0, head), part(guid, data.size + 1, 40, tail))
        val twoGuids = listOf(part(guid, data.size, 0, head), part(md5(tail), data.size, 40, tail))
        val huge = listOf(part(guid, Int.MAX_VALUE, 0, head))

        for (parts in listOf(overlap, gap, totals, twoGuids, huge)) {
            refused(jpeg(*parts.toTypedArray()), NotRemovableReason.STRUCTURE)
        }
    }

    @Test
    fun coordinatesAsFreeTextAcrossTheBorderAreRefused() {
        val data = xmp("<d:note>+48.8566+002.3522/</d:note>")
        val cut = latin1(data).indexOf("+002") + 1

        refused(jpeg(*split(data, cut).toTypedArray()), NotRemovableReason.VERIFICATION_FAILED)
    }

    @Test
    fun aBase64ImageWithGpsInsideTheExtendedXmpIsCleanedInPlace() {
        val inner = jpeg(LocationFixtures.app1Exif(exifTiff().bytes))
        val data = xmp("<d:image>${Base64.getEncoder().encodeToString(inner)}</d:image>")
        val original = jpeg(*split(data, 100).toTypedArray())

        val out = clean(original)

        assertEquals(original.size, out.size)
        val value = latin1(extendedOf(out)).substringAfter("<d:image>").substringBefore("</d:image>")
        val image = Base64.getDecoder().decode(value)
        assertEquals(inner.size, image.size)
        assertTrue(StrictLocationProbe.findings(MemoryStore(image), scanTiff = true).isEmpty())
    }
}
