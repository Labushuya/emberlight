package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be16
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.segment
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** MPF-Einträge mit gleichen oder überlappenden Bereichen werden abgelehnt (ADR 0015, Abschnitt „Grenzen“). */
class MpfOverlapScrubTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val extra = jpeg(segment(0xFE, ascii("zweites Bild")))

    /** APP2 mit MPF-Index für das Hauptbild und die Zusatzbilder [extras] als Paare aus Offset und Größe. */
    private fun mpf(extras: List<Pair<Long, Long>>): ByteArray {
        val indexAt = 8 + 2 + 12L + 4
        val ifd = be16(1) + be16(0xB002) + be16(7) + be32(16L * (extras.size + 1)) + be32(indexAt) + be32(0)
        val entries =
            listOf(be32(0x20000000) + ByteArray(12)) +
                extras.map { (offset, size) -> be32(0) + be32(size) + be32(offset) + ByteArray(4) }
        return segment(
            0xE2,
            ascii("MPF\u0000") + ascii("MM") + be16(42) + be32(8) + ifd + concat(*entries.toTypedArray()),
        )
    }

    /** JPEG, dessen Index auf die Bilder an [positions] (ab Ende des Hauptbilds) zeigt. */
    private fun file(
        positions: List<Int>,
        sizes: List<Int>,
        tail: ByteArray,
    ): ByteArray {
        val draft = jpeg(mpf(positions.map { 0L to 0L }))
        val base = 2 + 4 + 4
        val entries = positions.indices.map { (draft.size - base + positions[it]).toLong() to sizes[it].toLong() }
        return jpeg(mpf(entries)) + tail
    }

    private fun scrub(bytes: ByteArray): Pair<LocationScrubResult, ByteArray> {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val result = LocationScrubber.scrub(file, DetectedFormat("image/jpeg", MediaKind.IMAGE, boxed = false), "x")
        return result to file.readBytes()
    }

    private fun assertRefused(bytes: ByteArray) {
        val (result, out) = scrub(bytes)
        assertEquals(LocationScrubResult.NotRemovable(NotRemovableReason.STRUCTURE), result)
        assertArrayEquals(bytes, out)
    }

    @Test
    fun separateImagesAreAccepted() {
        val (result, _) = scrub(file(listOf(0, extra.size), listOf(extra.size, extra.size), extra + extra))
        assertTrue("$result", result is LocationScrubResult.Clean)
    }

    @Test
    fun twoEntriesForTheSameImageAreRefused() {
        assertRefused(file(listOf(0, 0), listOf(extra.size, extra.size), extra))
    }

    @Test
    fun overlappingEntriesAreRefused() {
        assertRefused(file(listOf(0, extra.size), listOf(2 * extra.size, extra.size), extra + extra))
    }
}
