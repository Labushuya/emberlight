package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Exif
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1ExtendedXmp
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Xmp
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.box
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.exifTiff
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.loci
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

/** Ganze Dateien als Base64 im XMP (Cardboard, Tiefenkarte). Alle Dateien sind synthetisch. */
class EmbeddedDataScrubTest {
    private fun audio(): ByteArray =
        concat(
            box("ftyp", ascii("mp42") + ByteArray(4) + ascii("mp42")),
            box("moov", box("udta", loci())),
            box("mdat", ByteArray(64) { 0x21 }),
        )

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun packet(
        name: String,
        value: String,
    ): String =
        """<x:xmpmeta xmlns:x="adobe:ns:meta/"><a xmlns:GAudio="urn:a" """ +
            """xmlns:GCamera="urn:c" $name="$value"/></x:xmpmeta>"""

    private fun extended(
        name: String,
        value: String,
    ): ByteArray = jpeg(app1ExtendedXmp(packet(name, value)))

    /** Der Wert der Eigenschaft [name], ohne Leerraum und Entities dekodiert. */
    private fun payload(
        file: ByteArray,
        name: String,
    ): ByteArray {
        val value = latin1(file).substringAfter("$name=\"").substringBefore('"')
        return Base64.getDecoder().decode(value.replace("&#xA;", "").filterNot { it.isWhitespace() })
    }

    private fun assertWithoutLoci(bytes: ByteArray) {
        for (text in listOf("loci", "Berlin", "Notiz")) assertFalse(text, latin1(bytes).contains(text))
    }

    @Test
    fun lociInEmbeddedAudioIsRemovedAndTheLengthStays() {
        val original = extended("GAudio:Data", encode(audio()))

        val out = clean(original)

        assertEquals(original.size, out.size)
        val inner = payload(out, "GAudio:Data")
        assertEquals(audio().size, inner.size)
        assertWithoutLoci(inner)
        assertTrue("Tondaten bleiben", latin1(inner).contains("!".repeat(64)))
    }

    @Test
    fun lociAcrossSegmentsIsRemovedAndTheGuidFollows() {
        val data = ascii(packet("GAudio:Data", encode(audio())))
        val guid = md5(data)
        val cut = data.size / 2

        fun part(
            from: Int,
            to: Int,
        ): ByteArray =
            segment(
                0xE1,
                concat(
                    ascii("http://ns.adobe.com/xmp/extension/\u0000$guid"),
                    be32(data.size.toLong()),
                    be32(from.toLong()),
                    data.copyOfRange(from, to),
                ),
            )
        val original = jpeg(part(0, cut), part(cut, data.size))

        val out = clean(original)

        assertEquals(original.size, out.size)
        assertFalse(latin1(out).contains(guid))
    }

    @Test
    fun entitiesAndLineBreaksInTheBase64Survive() {
        val wrapped = encode(audio()).chunked(20).joinToString("&#xA;\n")
        val original = jpeg(app1Xmp(packet("GAudio:Data", wrapped)))

        val out = clean(original)

        assertEquals(original.size, out.size)
        assertWithoutLoci(payload(out, "GAudio:Data"))
    }

    @Test
    fun embeddedAudioWithoutLocationStaysUnchanged() {
        val plain = box("ftyp", ascii("mp42") + ByteArray(4)) + box("moov", ByteArray(0)) + box("mdat", ByteArray(90))
        val original = extended("GAudio:Data", encode(plain))

        assertTrue(clean(original).contentEquals(original))
    }

    @Test
    fun aPixelMakerNoteIsBlankedLikeTheExifMakerNote() {
        val note = ascii("HDRP\u0002") + ByteArray(5000) { (it * 31).toByte() }
        val original = extended("GCamera:hdrp_makernote", encode(note))

        val out = clean(original)

        assertEquals(original.size, out.size)
        assertFalse(latin1(out).contains(encode(note).take(64)))
    }

    @Test
    fun contentThatCannotBeCheckedIsRefused() {
        val noise = ByteArray(300) { (it * 7 + 1).toByte() }
        val gzip = byteArrayOf(0x1F, 0x8B.toByte()) + noise
        val large = ByteArray(5000) { (it * 7 + 1).toByte() }
        // Beschädigtes MP4: Die Box reicht über das Ende.
        val broken = box("ftyp", ascii("mp42") + ByteArray(4)) + be32(5000) + ascii("moov") + ByteArray(40)

        for ((name, bytes) in listOf(
            "GAudio:Data" to noise,
            "GAudio:Other" to gzip,
            "GAudio:Other" to large,
            "GAudio:Data" to broken,
        )) {
            refused(extended(name, encode(bytes)), NotRemovableReason.EXTENDED_XMP)
        }
    }

    @Test
    fun shortUnknownValuesStayUnchanged() {
        val original = extended("GAudio:Other", encode(ByteArray(300) { (it * 7 + 1).toByte() }))

        assertTrue(clean(original).contentEquals(original))
    }

    @Test
    fun anEmptyRawMaskStaysUnchanged() {
        val original = extended("GAudio:Data", encode(ByteArray(5000)))

        assertTrue(clean(original).contentEquals(original))
    }

    @Test
    fun anEmbeddedImageWithGpsIsCleaned() {
        val image = jpeg(app1Exif(exifTiff().bytes))
        val original = extended("GAudio:Data", encode(image))

        val out = clean(original)

        val inner = payload(out, "GAudio:Data")
        assertEquals(image.size, inner.size)
        assertTrue(StrictLocationProbe.findings(MemoryStore(inner), scanTiff = true).isEmpty())
    }

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02X".format(it) }
}
