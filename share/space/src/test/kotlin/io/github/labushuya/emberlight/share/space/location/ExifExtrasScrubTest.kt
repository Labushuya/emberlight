package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Exif
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.iim
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.irb
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.le16
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.le32
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.clean
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.latin1
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.refused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vorschaubild-Füllbytes, defekter Next-IFD-Zeiger und Metadaten-Blöcke innerhalb von TIFF. */
class ExifExtrasScrubTest {
    private fun entry(
        tag: Int,
        type: Int,
        count: Int,
        value: Long,
    ): ByteArray = concat(le16(tag), le16(type), le32(count.toLong()), le32(value))

    /** IFD0 ab Offset 8 mit [entries] (Zahl), danach [next] und die ausgelagerten Daten. */
    private fun tiff(
        vararg values: Triple<Int, Int, ByteArray>,
        next: Long = 0,
    ): ByteArray {
        var dataAt = 8 + 2 + 12 * values.size + 4
        val entries =
            values.map { (tag, type, data) ->
                val size = if (type == 4) 4 else 1
                entry(tag, type, data.size / size, dataAt.toLong()).also { dataAt += data.size }
            }
        return concat(
            ascii("II"),
            le16(42),
            le32(8),
            le16(values.size),
            *entries.toTypedArray(),
            le32(next),
            *values.map { it.third }.toTypedArray(),
        )
    }

    // ---------- D: Vorschaubild ----------

    @Test
    fun bytesBehindTheThumbnailEndAreZeroed() {
        val thumbnail = jpeg() + ByteArray(30) { 0xFF.toByte() } + ascii("SECRET")
        val original = jpeg(app1Exif(LocationFixtures.exifTiff(thumbnail).bytes))

        val out = clean(original)

        assertEquals(original.size, out.size)
        assertFalse(latin1(out).contains("SECRET"))
    }

    // ---------- E: Next-IFD-Zeiger ----------

    @Test
    fun aNextIfdPointerOutsideTheBlockIsSetToZero() {
        val original = jpeg(app1Exif(tiff(Triple(0x010E, 2, ascii("Beschreibung\u0000")), next = 0x7000_0000)))

        val out = clean(original)

        val tiffAt = latin1(out).indexOf("Exif\u0000\u0000") + 6
        val next = tiffAt + 8 + 2 + 12
        assertTrue(out.copyOfRange(next, next + 4).all { it == 0.toByte() })
        assertTrue(latin1(out).contains("Beschreibung"))
    }

    @Test
    fun gpsAndExifPointersOutsideTheBlockStayRefused() {
        for (tag in listOf(0x8825, 0x8769)) {
            val block = concat(ascii("II"), le16(42), le32(8), le16(1), entry(tag, 4, 1, 0x7000_0000), le32(0))
            refused(jpeg(app1Exif(block)), NotRemovableReason.STRUCTURE)
        }
        val firstIfdOutside = concat(ascii("II"), le16(42), le32(0x7000_0000))
        refused(jpeg(app1Exif(firstIfdOutside)), NotRemovableReason.STRUCTURE)
    }

    // ---------- F: XMP, IPTC, Photoshop im TIFF ----------

    private val xmp =
        ascii(
            """<a xmlns:drone="http://www.dji.com/drone-dji/1.0/" drone:AbsoluteAltitude="+512.3" keep="ja"/>""",
        )

    @Test
    fun xmpInsideTiffIsScrubbed() {
        val out = clean(jpeg(app1Exif(tiff(Triple(0x02BC, 1, xmp)))))

        assertFalse(latin1(out).contains("512.3"))
        assertTrue(latin1(out).contains("""keep="ja""""))
    }

    @Test
    fun iptcPlaceNamesInsideTiffAreScrubbed() {
        val data = iim(2, 90, "Berlinstadt") + iim(2, 25, "Schlagwort")
        val iptc = data + ByteArray((4 - data.size % 4) % 4)

        val out = clean(jpeg(app1Exif(tiff(Triple(0x83BB, 4, iptc)))))

        assertFalse(latin1(out).contains("Berlinstadt"))
        assertTrue(latin1(out).contains("Schlagwort"))
    }

    @Test
    fun photoshopResourcesInsideTiffAreScrubbed() {
        val block = irb(0x0404, iim(2, 101, "Deutschland")) + ByteArray(6)

        val out = clean(jpeg(app1Exif(tiff(Triple(0x8649, 1, block)))))

        assertFalse(latin1(out).contains("Deutschland"))
    }

    @Test
    fun unreadableXmpInsideTiffIsEmptiedInsteadOfRefused() {
        val broken = ascii("""<a><b drone:AbsoluteAltitude="+512.3">""")

        val out = clean(jpeg(app1Exif(tiff(Triple(0x02BC, 1, broken)))))

        assertFalse(latin1(out).contains("512.3"))
    }
}
