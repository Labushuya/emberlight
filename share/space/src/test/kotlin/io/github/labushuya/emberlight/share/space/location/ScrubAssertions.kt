package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.File
import java.security.MessageDigest

/** Gemeinsame Hilfen für Tests, die eine synthetische Datei bereinigen. */
internal object ScrubAssertions {
    class Outcome(
        val result: LocationScrubResult,
        val bytes: ByteArray,
    )

    fun scrub(
        original: ByteArray,
        mime: String = "image/jpeg",
    ): Outcome {
        val file = File.createTempFile("scrub", ".bin")
        file.deleteOnExit()
        file.writeBytes(original)
        val video = mime.startsWith("video/")
        val format = DetectedFormat(mime, if (video) MediaKind.VIDEO else MediaKind.IMAGE, boxed = video)
        val result = LocationScrubber.scrub(file, format, sha256(original))
        return Outcome(result, file.readBytes())
    }

    /** Bereinigt, ohne Koordinaten, Hash passt, zweiter Lauf ändert nichts. */
    fun clean(
        original: ByteArray,
        mime: String = "image/jpeg",
    ): ByteArray {
        val outcome = scrub(original, mime)
        assertTrue("Erwartet Clean, war ${outcome.result}", outcome.result is LocationScrubResult.Clean)
        assertEquals(sha256(outcome.bytes), (outcome.result as LocationScrubResult.Clean).sha256)
        assertFalse("Standort-Text im Ergebnis", LocationText.containsIn(latin1(outcome.bytes)))
        val again = scrub(outcome.bytes, mime)
        assertEquals("Zweiter Lauf", false, (again.result as LocationScrubResult.Clean).changed)
        return outcome.bytes
    }

    fun refused(
        original: ByteArray,
        reason: NotRemovableReason,
        mime: String = "image/jpeg",
    ) {
        val outcome = scrub(original, mime)
        assertEquals(LocationScrubResult.NotRemovable(reason), outcome.result)
        assertArrayEquals("Abgelehnte Datei bleibt unverändert", original, outcome.bytes)
    }

    fun latin1(bytes: ByteArray): String = String(bytes, Charsets.ISO_8859_1)

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
