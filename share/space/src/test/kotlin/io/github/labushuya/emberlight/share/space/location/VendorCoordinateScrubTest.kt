package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.app1Xmp
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.jpeg
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.png
import io.github.labushuya.emberlight.share.space.location.LocationFixtures.pngChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Koordinaten in XMP-Namespaces von Herstellern (ADR 0015, Abschnitt „XMP“). Alle Werte sind erfunden, die Dateien
 * entstehen im Testcode.
 */
class VendorCoordinateScrubTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun xmp(
        namespaces: String,
        attributes: String,
        body: String = "",
    ): String =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">" +
            "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" $namespaces $attributes>" +
            "<dc:title>Urlaubsfoto</dc:title>$body</rdf:Description></rdf:RDF></x:xmpmeta>"

    private fun scrub(
        bytes: ByteArray,
        mime: String = "image/jpeg",
    ): Pair<LocationScrubResult, String> {
        val file = folder.newFile().apply { writeBytes(bytes) }
        val result = LocationScrubber.scrub(file, DetectedFormat(mime, MediaKind.IMAGE, boxed = false), "x")
        return result to String(file.readBytes(), Charsets.ISO_8859_1)
    }

    private fun assertRemoved(
        document: String,
        vararg secrets: String,
    ) {
        val original = jpeg(app1Xmp(document))
        val (result, out) = scrub(original)
        assertTrue("Erwartet Clean, war $result", result is LocationScrubResult.Clean)
        assertTrue("Datei muss geändert sein", (result as LocationScrubResult.Clean).changed)
        assertEquals(original.size, out.length)
        secrets.forEach { assertFalse("Wert bleibt: $it", out.contains(it)) }
        assertTrue("Übriges XMP bleibt", out.contains("Urlaubsfoto"))
    }

    private val dji = "xmlns:drone-dji=\"http://www.dji.com/drone-dji/1.0/\""

    @Test
    fun djiAttributesIncludingTheMisspelledLongitudeAreRemoved() {
        assertRemoved(
            xmp(
                dji,
                "drone-dji:GpsLatitude=\"+48.137154\" drone-dji:GpsLongtitude=\"+11.576124\" " +
                    "drone-dji:AbsoluteAltitude=\"+519.25\" drone-dji:RelativeAltitude=\"+31.75\"",
            ),
            "48.137154",
            "11.576124",
            "519.25",
            "31.75",
        )
    }

    @Test
    fun djiElementsAreRemoved() {
        assertRemoved(
            xmp(
                dji,
                "",
                "<drone-dji:Latitude>48.137154</drone-dji:Latitude>" +
                    "<drone-dji:Longitude>11.576124</drone-dji:Longitude>" +
                    "<drone-dji:GpsLongitude>11.999111</drone-dji:GpsLongitude>",
            ),
            "48.137154",
            "11.576124",
            "11.999111",
        )
    }

    @Test
    fun coordinatePropertiesOfAnyNamespaceAreRemoved() {
        assertRemoved(
            xmp(
                "xmlns:v=\"http://example.invalid/vendor/\"",
                "v:HomeLatitude=\"48.137154\" v:home_longitude=\"11.576124\" v:GPSPosition=\"48.2 11.6\"",
                "<v:TakeoffLONGTITUDE>11.111222</v:TakeoffLONGTITUDE><v:LatitudeRef>Nordhalbkugel</v:LatitudeRef>" +
                    "<Latitude xmlns=\"http://example.invalid/default/\">48.333444</Latitude>",
            ),
            "48.137154",
            "11.576124",
            "48.2 11.6",
            "11.111222",
            "Nordhalbkugel",
            "48.333444",
        )
    }

    @Test
    fun coordinatePropertiesOutsideTheXmpScrubberAreNeverPassedAsClean() {
        val texts =
            listOf(
                "drone-dji:GpsLatitude=\"48.137154\"",
                "drone-dji:GpsLongtitude=\"11.576124\"",
                "<v:Longitude>11.576124</v:Longitude>",
                "gpsposition=\"48.137154\"",
            )
        texts.forEach { text ->
            val original = png(pngChunk("tEXt", LocationFixtures.ascii("Comment\u0000$text")))
            val (result, _) = scrub(original, "image/png")
            assertEquals(
                text,
                LocationScrubResult.NotRemovable(NotRemovableReason.VERIFICATION_FAILED),
                result,
            )
        }
    }
}
