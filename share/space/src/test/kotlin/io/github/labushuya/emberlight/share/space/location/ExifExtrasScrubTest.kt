package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Exif
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.clean
import io.github.labushuya.emberlight.share.space.location.ScrubAssertions.latin1
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vorschaubild mit Füllbytes hinter seinem EOI. */
class ExifExtrasScrubTest {
    // ---------- D: Vorschaubild ----------

    @Test
    fun bytesBehindTheThumbnailEndAreZeroed() {
        val thumbnail = jpeg() + ByteArray(30) { 0xFF.toByte() } + ascii("SECRET")
        val original = jpeg(app1Exif(LocationFixtures.exifTiff(thumbnail).bytes))

        val out = clean(original)

        assertEquals(original.size, out.size)
        assertFalse(latin1(out).contains("SECRET"))
    }
}
