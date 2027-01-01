package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import io.github.labushuya.emberlight.share.space.location.HeifFixtures.Item
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.ascii
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.be32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.box
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.concat
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.exifTiff
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.le16
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.le32
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.motionMp4
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.segment
import io.github.labushuya.emberlight.share.space.location.MovieFixtures.payload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer

/**
 * Grenzen der Bereinigung gegen realistisch große Dateien (ADR 0015, Nachtrag 01.01.2027). Alle Dateien entstehen im
 * Test. Größen und Sample-Zahlen sind synthetisch und auf die Grenzen in [ScrubLimits] und [PlanStore] bezogen. Die
 * Ausgabe `MESSUNG` nennt Ergebnis und Laufzeit je Fall.
 */
class ScrubBudgetTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val mb = 1024 * 1024
    private val refused = LocationScrubResult.NotRemovable(NotRemovableReason.STRUCTURE)
    private val jpegStart = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
    private val jpegEnd = byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun scrubAs(
        label: String,
        bytes: ByteArray,
        mime: String,
        kind: MediaKind,
        boxed: Boolean,
    ): LocationScrubResult {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val started = System.nanoTime()
        val result = LocationScrubber.scrub(file, DetectedFormat(mime, kind, boxed), "x")
        val millis = (System.nanoTime() - started) / 1_000_000
        println("MESSUNG $label: ${bytes.size} Bytes -> $result, $millis ms")
        return result
    }

    private fun heic(vararg items: Item): ByteArray = HeifFixtures.standard("heic", items.toList(), ilocVersion = 1)

    private fun exifItem(): Item = Item(id = 1, type = "Exif", data = HeifFixtures.exifItem(exifTiff().bytes))

    private fun scrubHeic(
        label: String,
        bytes: ByteArray,
    ) = scrubAs(label, bytes, "image/heic", MediaKind.IMAGE, boxed = true)

    private fun scrubMp4(
        label: String,
        bytes: ByteArray,
    ) = scrubAs(label, bytes, "video/mp4", MediaKind.VIDEO, boxed = true)

    private fun scrubJpeg(
        label: String,
        bytes: ByteArray,
    ) = scrubAs(label, bytes, "image/jpeg", MediaKind.IMAGE, boxed = false)

    // ---------- HEIC ----------

    @Test
    fun heicWithFortyMbOfImageTilesIsAccepted() {
        val tiles = (0 until 40).map { Item(id = it + 2, type = "hvc1", data = payload(mb, seed = it)) }
        val grid = Item(id = 50, type = "grid", data = ByteArray(8))
        val file = heic(exifItem(), grid, *tiles.toTypedArray())
        assertTrue(scrubHeic("heic kachel 40 MB", file) is LocationScrubResult.Clean)
    }

    @Test
    fun heicWithOneSingleImageItemOf20MbIsAccepted() {
        val image = Item(id = 2, type = "hvc1", data = payload(20 * mb))
        assertTrue(scrubHeic("heic einzelnes Bild-Item 20 MB", heic(exifItem(), image)) is LocationScrubResult.Clean)
    }

    @Test
    fun heicWithAppendedMotionVideoOf21MbIsAccepted() {
        val image = Item(id = 2, type = "hvc1", data = payload(64 * 1024))
        val video = MovieFixtures.movie(quickTime = false, MovieFixtures.Track("vide", payload(21 * mb))).bytes
        val file = heic(exifItem(), image) + box("mpvd", video)
        assertTrue(scrubHeic("heic mit Motion-Video 21 MB", file) is LocationScrubResult.Clean)
    }

    // ---------- MP4 / MOV: Sample-Tabellen ----------

    /**
     * Ein Videotrack mit [samples] Samples zu je einem Byte und [perChunk] Samples je Chunk, dazu eine Metadatenspur
     * mit einem Sample. Ohne Datenspur liest der Scrubber die Sample-Tabellen der Videospur nicht (`finishTracks`).
     * Die Tabellen sind so groß wie bei einem echten Video gleicher Sample-Zahl, die Bilddaten selbst sind winzig.
     */
    private fun mp4WithSamples(
        samples: Int,
        perChunk: Int,
    ): ByteArray {
        val ftyp = box("ftyp", ascii("isom") + ByteArray(4))
        val videoStart = ftyp.size + 8L
        val dataStart = videoStart + samples
        val mdat = box("mdat", ByteArray(samples + 1) { 1 })
        val moov = box("moov", trak("vide", samples, perChunk, videoStart) + trak("meta", 1, 1, dataStart))
        return ftyp + mdat + moov
    }

    private fun trak(
        handler: String,
        samples: Int,
        perChunk: Int,
        firstOffset: Long,
    ): ByteArray {
        val chunks = (samples + perChunk - 1) / perChunk
        val sizes = ByteBuffer.allocate(4 * samples)
        repeat(samples) { sizes.putInt(1) }
        val offsets = ByteBuffer.allocate(4 * chunks)
        for (chunk in 0 until chunks) offsets.putInt((firstOffset + chunk.toLong() * perChunk).toInt())
        val full = { parts: List<ByteArray> -> concat(ByteArray(4), *parts.toTypedArray()) }
        val stbl =
            box(
                "stbl",
                concat(
                    box("stsd", full(listOf(be32(1), box("avc1", ByteArray(8))))),
                    box("stsz", full(listOf(be32(0), be32(samples.toLong()), sizes.array()))),
                    box("stsc", full(listOf(be32(1), be32(1), be32(perChunk.toLong()), be32(1)))),
                    box("stco", full(listOf(be32(chunks.toLong()), offsets.array()))),
                ),
            )
        val hdlr = box("hdlr", full(listOf(ascii("mhlr"), ascii(handler), ByteArray(13))))
        // Eine Spur mit vmhd gilt als Medienspur. Die Metadatenspur bekommt keinen Kopf.
        val header = if (handler == "vide") box("vmhd", ByteArray(12)) else ByteArray(0)
        return box("trak", box("mdia", hdlr + box("minf", header + stbl)))
    }

    @Test
    fun mp4OneHourAt60FpsChunkPerSampleIsAccepted() {
        val file = mp4WithSamples(samples = 216_000, perChunk = 1)
        assertTrue(scrubMp4("mp4 1 h 60 fps, Chunk je Sample", file) is LocationScrubResult.Clean)
    }

    @Test
    fun mp4TwoHoursAt240FpsWithOneChunkPerSecondIsAccepted() {
        // 240 fps über zwei Stunden: 1,7 Mio. Samples, etwa ein Chunk je Sekunde (typisches Handy-Muxing).
        val file = mp4WithSamples(samples = 1_728_000, perChunk = 240)
        assertTrue(scrubMp4("mp4 2 h 240 fps, 1 Chunk/s", file) is LocationScrubResult.Clean)
    }

    @Test
    fun mp4WithMoreThanOneMillionChunksIsRefused() {
        // Grenze MAX_TRACK_SAMPLES für die Chunk-Tabelle (chunkOffsets): ein Chunk je Sample über eine Million.
        val file = mp4WithSamples(samples = 1_100_000, perChunk = 1)
        assertEquals(refused, scrubMp4("mp4 1,1 Mio. Chunks", file))
    }

    // ---------- JPEG ----------

    @Test
    fun jpegWithTwentyMbOfScanDataIsAccepted() {
        val scan = concat(segment(0xDA, ByteArray(10)), payload(20 * mb), jpegEnd)
        val result = scrubJpeg("jpeg Bilddaten 20 MB", concat(jpegStart, scan))
        assertTrue(result is LocationScrubResult.Clean)
    }

    @Test
    fun jpegWithFifteenMbOfCommentSegmentsIsAccepted() {
        assertTrue(scrubJpeg("jpeg COM 15 MB", comments(15 * mb)) is LocationScrubResult.Clean)
    }

    @Test
    fun jpegWithSeventeenMbOfCommentSegmentsIsRefusedByPlanLimit() {
        assertEquals(refused, scrubJpeg("jpeg COM 17 MB", comments(17 * mb)))
    }

    @Test
    fun jpegWithThirtyFourMbOfCommentSegmentsIsRefusedByPlanLimit() {
        assertEquals(refused, scrubJpeg("jpeg COM 34 MB", comments(34 * mb)))
    }

    /** JPEG mit COM-Segmenten (Länge je 65535) bis etwa [total] Bytes. */
    private fun comments(total: Int): ByteArray {
        val per = 65533
        val segments = Array(total / per) { segment(0xFE, payload(per, seed = it)) }
        return jpeg(*segments)
    }

    // ---------- MP4: freie Box, Samsung-SEF ----------

    private fun movieWithTail(tail: ByteArray): ByteArray =
        MovieFixtures.movie(quickTime = false, MovieFixtures.Track("vide", payload(100))).bytes + tail

    @Test
    fun freeBoxOfSevenMbIsAccepted() {
        val file = movieWithTail(box("free", ByteArray(7 * mb)))
        assertTrue(scrubMp4("mp4 free 7 MB", file) is LocationScrubResult.Clean)
    }

    @Test
    fun freeBoxOfNineMbIsRefusedByTextLimit() {
        val file = movieWithTail(box("free", ByteArray(9 * mb)))
        assertEquals(refused, scrubMp4("mp4 free 9 MB", file))
    }

    @Test
    fun samsungSefWithTwentyMbOfOtherBlockIsRefusedByPlanLimit() {
        val photo = jpeg(segment(0xE1, ascii("Exif\u0000\u0000") + exifTiff().bytes))
        val other = SefBlock(0x0A99, "Depth_Data", payload(20 * mb))
        val motion = SefBlock(0x0A30, "MotionPhoto_Data", motionMp4())
        val file = photo + concat(other.bytes, motion.bytes) + sefDirectory(other, motion)
        assertEquals(refused, scrubJpeg("samsung sef Fremdblock 20 MB", file))
    }

    private class SefBlock(
        val type: Int,
        val name: String,
        val data: ByteArray,
    ) {
        val bytes = concat(le16(0), le16(type), le32(name.length.toLong()), ascii(name), data)
    }

    /** Verzeichnis und Ende eines SEF-Trailers für [blocks] in dieser Reihenfolge. Offsets zählen ab `SEFH`. */
    private fun sefDirectory(vararg blocks: SefBlock): ByteArray {
        val body = concat(*blocks.map { it.bytes }.toTypedArray())
        var start = 0
        val entries =
            blocks.map { block ->
                val offset = le32((body.size - start).toLong())
                val entry = concat(le16(0), le16(block.type), offset, le32(block.bytes.size.toLong()))
                start += block.bytes.size
                entry
            }
        val directory = concat(ascii("SEFH"), le32(107), le32(blocks.size.toLong()), *entries.toTypedArray())
        return concat(directory, le32(directory.size.toLong()), ascii("SEFT"))
    }
}
