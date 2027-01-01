package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Xmp
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.le32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.png
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.pngChunk
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.segment
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

/** Präparierte Dateien kosten weder viel Zeit noch viel Speicher (ADR 0015, Abschnitt „Grenzen“). */
class ScrubLimitsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun scrub(
        bytes: ByteArray,
        mime: String = "image/jpeg",
    ): LocationScrubResult {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val result = LocationScrubber.scrub(file, DetectedFormat(mime, MediaKind.IMAGE, boxed = false), "x")
        if (result is LocationScrubResult.NotRemovable) assertArrayEquals(bytes, file.readBytes())
        return result
    }

    private val refused = LocationScrubResult.NotRemovable(NotRemovableReason.STRUCTURE)

    /** Ein JPEG-Kommentarsegment mit [count] TIFF-Köpfen, deren IFD0 jeweils 1024 Einträge nennt. */
    private fun jpegWithTiffHeaders(count: Int): ByteArray {
        val unit = concat(ascii("II*\u0000"), le32(8), byteArrayOf(0, 4, 1, 1))
        val body = ByteArrayOutputStream()
        repeat(count) { body.write(unit) }
        body.write(ByteArray(12 * 1024 + 64) { 1 })
        return jpeg(segment(0xE2, concat(ascii("ICC_PROFILE\u0000"), body.toByteArray())))
    }

    @Test
    fun manyTiffHeadersAreRefusedQuickly() {
        val started = System.nanoTime()
        assertEquals(refused, scrub(jpegWithTiffHeaders(3_000)))
        assertTrue("Zu langsam", System.nanoTime() - started < 2_000_000_000L)
    }

    @Test
    fun aHandfulOfTiffHeadersIsAccepted() {
        assertTrue(scrub(jpegWithTiffHeaders(32)) is LocationScrubResult.Clean)
    }

    @Test
    fun xmpWithVeryManyTagsIsRefused() {
        val xmp = "<a/>".repeat(100_001)
        val chunk = pngChunk("iTXt", LocationFixtures.itxtXmp(xmp))
        assertEquals(refused, scrub(png(chunk), "image/png"))
    }

    @Test
    fun veryLargeXmpIsRefused() {
        val xmp = "<a>" + " ".repeat(4 * 1024 * 1024) + "</a>"
        val chunk = pngChunk("iTXt", LocationFixtures.itxtXmp(xmp))
        assertEquals(refused, scrub(png(chunk), "image/png"))
    }

    @Test
    fun ordinaryXmpOfSomeSizeIsAccepted() {
        val xmp = "<a>" + "<b>x</b>".repeat(5_000) + "</a>"
        assertTrue(scrub(jpeg(app1Xmp(xmp))) is LocationScrubResult.Clean)
    }
}
