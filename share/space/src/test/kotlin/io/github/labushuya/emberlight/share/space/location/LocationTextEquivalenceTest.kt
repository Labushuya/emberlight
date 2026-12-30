package io.github.labushuya.emberlight.share.space.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Die Textsuche prüft nur Stellen, an denen ein Treffer beginnen kann. Sie muss dabei dasselbe finden wie die Suche über
 * den dekodierten Text jedes Fensters. Die Referenz hier ist diese einfache Fassung; verglichen wird über viele erzeugte
 * Ströme, mit Treffern auch an den Fenstergrenzen.
 */
class LocationTextEquivalenceTest {
    private val window = 64 * 1024

    private val iso = Regex("[+-]\\d{1,3}\\.\\d+[+-]\\d{1,3}\\.\\d+")
    private val property =
        Regex(
            "(?:latitude|longitude|longtitude|gpsposition|gpscoordinates|exif:GPS[A-Za-z]+)" +
                "[\"']?\\s*(?:=\\s*[\"']|>)([^\"'<]{0,80})",
            RegexOption.IGNORE_CASE,
        )
    private val value =
        Regex(
            "(?:GPS(?:Altitude|Timestamp|DateStamp|Position|Coordinates)|latitude|longitude|longtitude)" +
                "\\s*(?:=\\s*[\"']|>)[^<\"']{0,80}\\d",
            RegexOption.IGNORE_CASE,
        )

    private fun referenceScanAll(bytes: ByteArray): Boolean {
        var pos = 0
        var carry = ""
        while (pos < bytes.size) {
            val count = minOf(window, bytes.size - pos)
            val text = carry + String(bytes, pos, count, Charsets.ISO_8859_1)
            if (iso.containsMatchIn(text) ||
                property.findAll(text).any { m -> m.groupValues[1].any { it.isDigit() } }
            ) {
                return true
            }
            carry = text.takeLast(256)
            pos += count
        }
        return false
    }

    private fun referenceProbe(bytes: ByteArray): Boolean {
        var pos = 0
        while (pos < bytes.size) {
            val count = minOf(window, bytes.size - pos)
            val text = String(bytes, pos, count, Charsets.ISO_8859_1)
            if (iso.containsMatchIn(text) || value.containsMatchIn(text)) return true
            if (pos + count >= bytes.size) break
            pos += count - 512
        }
        return false
    }

    /** Bausteine von Treffern und Beinahe-Treffern. */
    private val tokens =
        listOf(
            "+",
            "-",
            "48",
            "1",
            "123",
            "1234",
            ".",
            ".5",
            "+48.8566+002.3522",
            "Latitude",
            "LONGITUDE",
            "longtitude",
            "GpsLatitude",
            "GPSPosition",
            "gpscoordinates",
            "GPSAltitude",
            "GPSTimestamp",
            "GPSDateStamp",
            "exif:GPS",
            "EXIF:gpsmapdatum",
            "Ref",
            "=",
            "\"",
            "'",
            ">",
            "<",
            " ",
            "\n",
            "\t",
            "a",
            "lati",
            "tude",
            "x".repeat(70),
            " ".repeat(90),
            "0".repeat(300),
            // Ränder des Ausschnitts, auf dem die Muster laufen: lange Läufe, Leerraum jeder Art, Namen ohne Wert.
            "+1.",
            "-123.4+5.6",
            "+1.1-",
            "\u000B",
            "\u0085",
            "\u00A0",
            "\r",
            ":",
            "GPS",
            "gpsp",
            "exif",
            "latitude=\"",
            "7".repeat(200),
            "\t".repeat(200),
            "Latitude".repeat(20),
            "b".repeat(78),
            "b".repeat(80),
        )

    private fun piece(random: Random): String =
        (0 until 1 + random.nextInt(12)).joinToString("") { tokens[random.nextInt(tokens.size)] }

    private fun stream(random: Random): ByteArray {
        val boundaries = listOf(0, window - 512, window, 2 * window - 1024, 2 * window)
        val size =
            when (random.nextInt(4)) {
                0 -> 1 + random.nextInt(600)
                1 -> window - 300 + random.nextInt(600)
                else -> 2 * window - 1100 + random.nextInt(2200)
            }
        // Füllung ohne Treffer: entweder Nullen oder Zufall, aus dem Vorzeichen und Buchstaben entfernt sind.
        val out = ByteArray(size)
        if (random.nextBoolean()) {
            random.nextBytes(out)
            for (i in out.indices) if (out[i].toInt().toChar() in "+-gGlLeE") out[i] = 0
        }
        repeat(1 + random.nextInt(3)) {
            val text = piece(random).toByteArray(Charsets.ISO_8859_1)
            val at = boundaries[random.nextInt(boundaries.size)] + random.nextInt(161) - 120
            val from = if (random.nextInt(3) == 0) random.nextInt(size) else at
            for (i in text.indices) if (from + i in out.indices) out[from + i] = text[i]
        }
        return out
    }

    @Test
    fun bothScansFindExactlyWhatTheSimpleSearchFinds() {
        val random = Random(20261230)
        var hits = 0
        var misses = 0
        repeat(CASES) { case ->
            val bytes = stream(random)
            val store = MemoryStore(bytes)
            val expectedScan = referenceScanAll(bytes)
            assertEquals("scanAll, Fall $case", expectedScan, LocationText.scanAll(store, null))
            val probe = StrictLocationProbe.findings(store, scanTiff = false).isNotEmpty()
            assertEquals("Gegenprobe, Fall $case", referenceProbe(bytes), probe)
            val text = String(bytes, Charsets.ISO_8859_1)
            val expectedText =
                iso.containsMatchIn(text) ||
                    property.findAll(text).any { m -> m.groupValues[1].any { it.isDigit() } }
            assertEquals("containsIn, Fall $case", expectedText, LocationText.containsIn(text))
            if (expectedScan) hits++ else misses++
        }
        assertTrue("Zu wenige Treffer: $hits", hits > CASES / 10)
        assertTrue("Zu wenige Fälle ohne Treffer: $misses", misses > CASES / 10)
    }

    /**
     * Viele kurze Folgen in zufälliger Stückelung: Jeder Ausschnitt, auf dem die Muster laufen, muss dasselbe finden
     * wie die Suche über den ganzen Text, auch am Anfang und Ende und bei Werten an der Grenze von 80 Zeichen.
     */
    @Test
    fun excerptsFindExactlyWhatTheWholeTextFinds() {
        val random = Random(20261231)
        val openings =
            listOf("latitude=\"", "GPSPosition >", "exif:GPSFoo = '", "Longitude\"  =  \"", "+12.3", "GpsAltitude>")
        var hits = 0
        repeat(SHORT_CASES) { case ->
            val padded = openings[random.nextInt(openings.size)] + "c".repeat(random.nextInt(90)) + piece(random)
            val text = if (case % 2 == 0) padded else piece(random) + piece(random)
            val bytes = text.toByteArray(Charsets.ISO_8859_1)
            val expected =
                iso.containsMatchIn(text) ||
                    property.findAll(text).any { m -> m.groupValues[1].any { it.isDigit() } }
            assertEquals("containsIn, Fall $case", expected, LocationText.containsIn(text))
            val probe = StrictLocationProbe.findings(MemoryStore(bytes), scanTiff = false).isNotEmpty()
            assertEquals("Gegenprobe, Fall $case", iso.containsMatchIn(text) || value.containsMatchIn(text), probe)
            if (expected) hits++
        }
        assertTrue("Zu wenige Treffer: $hits", hits > SHORT_CASES / 10)
        assertTrue("Zu wenige Fälle ohne Treffer: $hits", hits < SHORT_CASES * 9 / 10)
    }

    private companion object {
        const val SHORT_CASES = 100_000
        const val CASES = 600
    }
}
