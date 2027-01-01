package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.box
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.MovieFixtures.Track
import io.github.labushuya.emberlight.share.space.location.MovieFixtures.movie
import io.github.labushuya.emberlight.share.space.location.MovieFixtures.payload
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.Deflater

/** Komprimierte XMP-Items und das Bewegtbild (`mpvd`) in HEIC (ADR 0015, Abschnitt „HEIC, HEIF, AVIF“). */
class HeifMotionScrubTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun scrub(bytes: ByteArray): Pair<LocationScrubResult, ByteArray> {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val result = LocationScrubber.scrub(file, DetectedFormat("image/heic", MediaKind.IMAGE, boxed = true), "x")
        return result to file.readBytes()
    }

    private fun deflate(text: String): ByteArray {
        val deflater = Deflater(9, false)
        deflater.setInput(ascii(text))
        deflater.finish()
        val out = ByteArray(1024)
        return out.copyOf(deflater.deflate(out))
    }

    @Test
    fun compressedXmpItemIsBlanked() {
        val compressed =
            deflate("<a xmlns:photoshop=\"http://ns.adobe.com/photoshop/1.0/\" photoshop:City=\"Musterstadt\"/>")
        val image = payload(128)
        val mime = ascii("application/rdf+xml\u0000deflate")
        val build = { offset: Long ->
            HeifFixtures.raw(
                "heic",
                listOf(
                    HeifFixtures.hdlr(),
                    HeifFixtures.iinf(
                        HeifFixtures.infe(1, "hvc1"),
                        HeifFixtures.infe(2, "mime", String(mime, Charsets.ISO_8859_1)),
                    ),
                    HeifFixtures.iloc(
                        1,
                        listOf(
                            HeifFixtures.IlocEntry(1, HeifFixtures.METHOD_FILE, listOf(offset to image.size.toLong())),
                            HeifFixtures.IlocEntry(
                                2,
                                HeifFixtures.METHOD_FILE,
                                listOf(offset + image.size to compressed.size.toLong()),
                            ),
                        ),
                    ),
                ),
                concat(image, compressed),
            )
        }
        val start = build(0).size - image.size - compressed.size
        val original = build(start.toLong())
        val (result, out) = scrub(original)

        assertTrue("$result", result is LocationScrubResult.Clean)
        assertEquals(original.size, out.size)
        assertArrayEquals(image, out.copyOfRange(start, start + image.size))
        assertTrue((start + image.size until out.size).all { out[it] == 0.toByte() })
    }

    @Test
    fun motionVideoInMpvdIsScrubbedLikeAnMp4() {
        val clip = movie(false, Track("vide", payload(2048), "vmhd"), Track("meta", payload(300, 3)))
        val still = HeifFixtures.standard("heic", listOf(HeifFixtures.Item(1, "hvc1", payload(128))))
        val original = concat(still, box("mpvd", clip.bytes))
        val (result, out) = scrub(original)

        assertTrue("$result", result is LocationScrubResult.Clean)
        assertEquals(original.size, out.size)
        val shift = still.size + 8
        val video = clip.samples[0]
        assertArrayEquals(
            original.copyOfRange(shift + video.first, shift + video.last + 1),
            out.copyOfRange(shift + video.first, shift + video.last + 1),
        )
        assertTrue(clip.samples[1].all { out[shift + it] == 0.toByte() })
        assertFalse(String(out, Charsets.ISO_8859_1).contains("48.8566"))
    }

    @Test
    fun unknownBytesAfterTheVideoInMpvdAreRefused() {
        val clip = movie(false, Track("vide", payload(64), "vmhd"))
        val still = HeifFixtures.standard("heic", listOf(HeifFixtures.Item(1, "hvc1", payload(128))))
        val original = concat(still, box("mpvd", concat(clip.bytes, byteArrayOf(1, 2, 3))))
        val (result, out) = scrub(original)

        assertEquals(LocationScrubResult.NotRemovable(NotRemovableReason.TRAILING_DATA), result)
        assertArrayEquals(original, out)
    }
}
