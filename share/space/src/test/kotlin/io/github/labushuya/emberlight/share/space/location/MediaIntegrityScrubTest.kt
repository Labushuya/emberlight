package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.decodableJpeg
import io.github.labushuya.emberlight.share.space.location.MovieFixtures.Track
import io.github.labushuya.emberlight.share.space.location.MovieFixtures.movie
import io.github.labushuya.emberlight.share.space.location.MovieFixtures.payload
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Die Bereinigung verändert nie Bild- oder Tondaten (ADR 0015, Abschnitt „Schutz der Mediendaten“). */
class MediaIntegrityScrubTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val video = DetectedFormat("video/quicktime", MediaKind.VIDEO, boxed = true)
    private val jpegImage = DetectedFormat("image/jpeg", MediaKind.IMAGE, boxed = false)

    private fun scrub(
        bytes: ByteArray,
        format: DetectedFormat = video,
    ): Pair<LocationScrubResult, ByteArray> {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val result = LocationScrubber.scrub(file, format, "x")
        return result to file.readBytes()
    }

    private fun assertClean(result: LocationScrubResult) =
        assertTrue("Erwartet Clean, war $result", result is LocationScrubResult.Clean)

    private fun assertSame(
        original: ByteArray,
        scrubbed: ByteArray,
        range: IntRange,
    ) = assertArrayEquals(
        original.copyOfRange(range.first, range.last + 1),
        scrubbed.copyOfRange(range.first, range.last + 1),
    )

    private fun assertBlank(
        scrubbed: ByteArray,
        range: IntRange,
    ) = assertTrue("Datenspur nicht geleert", range.all { scrubbed[it] == 0.toByte() })

    private fun assertRefusedUnchanged(
        original: ByteArray,
        format: DetectedFormat = video,
    ) {
        val (result, out) = scrub(original, format)
        assertEquals(LocationScrubResult.NotRemovable(NotRemovableReason.VERIFICATION_FAILED), result)
        assertArrayEquals(original, out)
    }

    private fun quickTimeKeepsPictureAndSound(size: Int) {
        val original =
            movie(
                true,
                Track("vide", payload(size), "vmhd"),
                Track("soun", payload(4096, 7), "smhd"),
                Track("meta", payload(64, 3)),
            )
        val (result, out) = scrub(original.bytes)

        assertClean(result)
        assertEquals(original.bytes.size, out.size)
        assertSame(original.bytes, out, original.samples[0])
        assertSame(original.bytes, out, original.samples[1])
        assertBlank(out, original.samples[2])
        assertTrue(!String(out, Charsets.ISO_8859_1).contains("48.8566"))
    }

    @Test
    fun quickTimeMovieKeepsPictureAndSound() = quickTimeKeepsPictureAndSound(4096)

    @Test
    fun largeQuickTimeMovieIsAcceptedAndKeepsPictureAndSound() = quickTimeKeepsPictureAndSound(17 * 1024 * 1024)

    @Test
    fun soundTrackWithMillionsOfSamplesIsAccepted() {
        val original =
            movie(
                true,
                Track("soun", payload(3_000_000), "smhd", unitSamples = 3_000_000),
                Track("meta", payload(64, 3)),
            )
        val (result, out) = scrub(original.bytes)

        assertClean(result)
        assertSame(original.bytes, out, original.samples[0])
        assertBlank(out, original.samples[1])
    }

    @Test
    fun trackWithPictureHeaderButForeignHandlerIsRefused() {
        assertRefusedUnchanged(movie(false, Track("abcd", payload(512), "vmhd")).bytes)
        assertRefusedUnchanged(movie(false, Track("abcd", payload(512), "smhd")).bytes)
    }

    @Test
    fun dataTrackPointingIntoPictureDataIsRefused() {
        val first = movie(false, Track("vide", payload(512), "vmhd"), Track("meta", payload(64, 3)))
        val overlapping =
            movie(
                false,
                Track("vide", payload(512), "vmhd"),
                Track("meta", payload(64, 3), at = first.samples[0].first + 100L),
            )
        assertRefusedUnchanged(overlapping.bytes)
    }

    @Test
    fun motionVideoDataTrackIsBlankedAtItsPlaceAndThePhotoStaysUntouched() {
        val photo = decodableJpeg()
        val clip = movie(false, Track("vide", payload(2048), "vmhd"), Track("meta", payload(600, 3)))
        val original = concat(photo, clip.bytes)
        val (result, out) = scrub(original, jpegImage)

        assertClean(result)
        assertSame(original, out, 0 until photo.size)
        assertSame(original, out, clip.samples[0].shifted(photo.size))
        assertBlank(out, clip.samples[1].shifted(photo.size))
    }

    @Test
    fun motionVideoDataTrackPointingOutsideTheVideoIsRefused() {
        val photo = decodableJpeg()
        val clip = movie(false, Track("meta", payload(64, 3), at = 1L shl 20))
        val original = concat(photo, clip.bytes)
        val (result, out) = scrub(original, jpegImage)
        assertEquals(LocationScrubResult.NotRemovable(NotRemovableReason.STRUCTURE), result)
        assertArrayEquals(original, out)
    }

    private val heic = DetectedFormat("image/heic", MediaKind.IMAGE, boxed = true)

    /** JPEG-2000-, Masken- und Kachel-Items sind Bilddaten und dürfen nicht als unbekanntes Item geleert werden. */
    @Test
    fun furtherImageItemTypesAreKept() {
        for (type in listOf("j2k1", "mski", "hvt1", "lhe1")) {
            val data = payload(256)
            val original = HeifFixtures.standard("heic", listOf(HeifFixtures.Item(1, type, data)))
            val (result, out) = scrub(original, heic)

            assertClean(result)
            assertArrayEquals(type, original, out)
        }
    }

    @Test
    fun foreignItemSharingBytesWithAnImageItemIsRefused() {
        val data = payload(256)
        val ftypAndMeta = { offset: Long ->
            HeifFixtures.raw(
                "heic",
                listOf(
                    HeifFixtures.hdlr(),
                    HeifFixtures.iinf(HeifFixtures.infe(1, "hvc1"), HeifFixtures.infe(2, "uri ")),
                    HeifFixtures.iloc(
                        1,
                        listOf(
                            HeifFixtures.IlocEntry(1, HeifFixtures.METHOD_FILE, listOf(offset to 256L)),
                            HeifFixtures.IlocEntry(2, HeifFixtures.METHOD_FILE, listOf(offset + 16 to 32L)),
                        ),
                    ),
                ),
                data,
            )
        }
        val start = (ftypAndMeta(0).size - data.size).toLong()
        assertRefusedUnchanged(ftypAndMeta(start), heic)
    }

    private fun IntRange.shifted(by: Int): IntRange = (first + by)..(last + by)
}
