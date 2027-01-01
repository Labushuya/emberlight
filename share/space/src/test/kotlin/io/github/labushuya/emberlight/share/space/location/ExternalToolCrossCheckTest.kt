package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.DetectedFormat
import io.github.labushuya.emberlight.share.space.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * Gegenprobe mit ExifTool, ffmpeg, heif-enc und avifenc (ADR 0015, Tests). Unabhängige Werkzeuge prüfen den Standort
 * vorher und nachher.
 *
 * - (a) Eingaben entstehen mit Werkzeugen: ffmpeg für MP4 und MOV (`-metadata location=…`, Apple-Key ISO6709),
 *   heif-enc und avifenc aus einem synthetischen PNG. ExifTool schreibt den Standort in HEIC (EXIF-GPS) und AVIF
 *   (XMP-GPS) hinein.
 * - (b) ExifTool bestätigt, dass die Eingabe tatsächlich Standort enthält. Ein Leerlauf-Test fällt hier auf.
 * - (c) Der Scrubber bereinigt die Datei.
 * - (d) ExifTool findet danach keinen Standort-Wert mehr. Auch keine Nullkoordinaten (0/0): Standort-Boxen werden
 *   umbenannt, Werte überschrieben (ADR 0015, „Kein Null Island“).
 * - (e) Die Mediendaten sind vorher und nachher gleich: bei Videos die Prüfsumme je Bild- und Tonspur (ffmpeg
 *   `streamhash`), bei Bildern die dekodierten Pixel. Für diese Fälle entstehen die Eingaben mit echten Encodern.
 *
 * Lokal fehlen die Werkzeuge meist, dann wird der Test übersprungen. Mit `CI=true` (von GitHub Actions gesetzt) schlägt
 * er bei fehlenden Werkzeugen fehl. Der Runner installiert alle per apt (siehe `.github/workflows/ci.yml`).
 */
class ExternalToolCrossCheckTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun exiftoolSeesTheLocationBeforeAndNothingAfterScrubbing() {
        val missing = TOOLS.filterNot(::startsTool)
        if (missing.isNotEmpty()) {
            if (System.getenv("CI") == "true") {
                fail("Werkzeuge fehlen im CI-Lauf (Gegenprobe ist Pflicht): ${missing.joinToString()}")
            }
            Assume.assumeTrue("Werkzeuge fehlen lokal (${missing.joinToString()}), Gegenprobe übersprungen.", false)
            return
        }

        for (case in cases()) {
            val input = File(folder.root, "${case.name}-input").apply { writeBytes(case.bytes) }
            val before = exiftool(input)
            assertTrue(
                "${case.name}: ExifTool sieht vor der Bereinigung keinen Standort (Leerlauf):\n$before",
                before.lines().any(::isLocationLineWithValue),
            )

            val cleaned = File(folder.root, "${case.name}-cleaned").apply { writeBytes(case.bytes) }
            val result = LocationScrubber.scrub(cleaned, case.format, sha256Hex(case.bytes))
            assertTrue("${case.name}: Bereinigung liefert $result, erwartet Clean", result is LocationScrubResult.Clean)
            assertEquals("${case.name}: Länge nach dem Abschneiden", case.keptLength.toLong(), cleaned.length())
            val after = exiftool(cleaned)
            // Ausgabe für die CI-Gegenprobe (ADR 0015): Der Schritt „Gegenprobe-Ausgabe“ zeigt diese Zeilen im Log.
            println(
                "GEGENPROBE ${case.name} vorher: ${before.lines().filter(
                    ::isLocationLineWithValue,
                ).joinToString(" | ")}",
            )
            println("GEGENPROBE ${case.name} nachher: ${after.lines().filter(::isLocationTagLine).joinToString(" | ")}")
            assertNoLocationTag(case.name, after)
            case.media?.let { media ->
                val expected = media(input)
                val actual = media(cleaned)
                println("GEGENPROBE ${case.name} Medien vorher: ${expected.replace('\n', ' ')}")
                println("GEGENPROBE ${case.name} Medien nachher: ${actual.replace('\n', ' ')}")
                assertEquals("${case.name}: Mediendaten verändert", expected, actual)
            }
        }
    }

    /**
     * Ein Prüffall: Name, Format für den Scrubber und die Bytes der Eingabe. [keptLength] ist die Länge nach dem Bereinigen.
     * Sie ist kleiner als die Eingabe, wenn ein Anhang abgeschnitten wird (ADR 0015, Anhänge).
     */
    private class Case(
        val name: String,
        val format: DetectedFormat,
        val bytes: ByteArray,
        val keptLength: Int = bytes.size,
        /** Fingerabdruck der Mediendaten, oder `null`, wenn die Eingabe nicht dekodierbar ist. */
        val media: ((File) -> String)? = null,
    )

    private fun cases(): List<Case> {
        val mp4 = ffmpegVideo("mp4")
        // Anhang nach der letzten Box: Zufallsbytes ohne Box-Struktur (ADR 0015, Anhänge).
        val attachment = ByteArray(257) { (it * 37 + 11).toByte() }
        return listOf(
            Case("mp4", DetectedFormat("video/mp4", MediaKind.VIDEO, boxed = true), mp4, media = ::streamHashes),
            Case(
                "mp4-anhang",
                DetectedFormat("video/mp4", MediaKind.VIDEO, boxed = true),
                mp4 + attachment,
                keptLength = mp4.size,
                media = ::streamHashes,
            ),
            Case(
                "mov",
                DetectedFormat("video/quicktime", MediaKind.VIDEO, boxed = true),
                ffmpegVideo("mov"),
                media = ::streamHashes,
            ),
            Case(
                "jpeg",
                DetectedFormat("image/jpeg", MediaKind.IMAGE, boxed = false),
                LocationFixtures.jpegWithAllLocations(),
            ),
            Case(
                "png",
                DetectedFormat("image/png", MediaKind.IMAGE, boxed = false),
                LocationFixtures.png(
                    LocationFixtures.pngChunk("eXIf", LocationFixtures.exifTiff().bytes),
                    LocationFixtures.pngChunk("iTXt", LocationFixtures.itxtXmp(LocationFixtures.XMP_WITH_LOCATION)),
                ),
            ),
            Case(
                "webp",
                DetectedFormat("image/webp", MediaKind.IMAGE, boxed = false),
                LocationFixtures.webp(
                    LocationFixtures.webpChunk("EXIF", LocationFixtures.exifTiff().bytes),
                    LocationFixtures.webpChunk("XMP ", LocationFixtures.ascii(LocationFixtures.XMP_WITH_LOCATION)),
                ),
            ),
            Case(
                "heic",
                DetectedFormat("image/heic", MediaKind.IMAGE, boxed = true),
                heicWithLocation(),
                media = { decodedPixels("heif-convert", it, "heic") },
            ),
            Case(
                "avif",
                DetectedFormat("image/avif", MediaKind.IMAGE, boxed = true),
                avifWithLocation(),
                media = { decodedPixels("avifdec", it, "avif") },
            ),
        ) + encodedImageCases() + motionPhotoCase()
    }

    /** JPEG, PNG und WebP aus einem echten Encoder, mit GPS per ExifTool. Ein JPEG mit XMP von DJI. */
    private fun encodedImageCases(): List<Case> {
        val gps = listOf("-GPSLatitude=48.8566", "-GPSLongitude=2.3522", "-GPSLatitudeRef=N", "-GPSLongitudeRef=E")
        val dji = listOf("-XMP-drone-dji:GPSLatitude=48.8566", "-XMP-drone-dji:GPSLongitude=2.3522")
        return listOf(
            Triple("jpeg-echt", "jpg" to "image/jpeg", gps),
            Triple("jpeg-dji", "jpg" to "image/jpeg", dji),
            Triple("png-echt", "png" to "image/png", gps),
            Triple("webp-echt", "webp" to "image/webp", gps),
        ).map { (name, type, tags) ->
            val (extension, mimeType) = type
            Case(
                name,
                DetectedFormat(mimeType, MediaKind.IMAGE, boxed = false),
                encodedImage(name, extension, tags),
                media = ::frameHashes,
            )
        }
    }

    private fun encodedImage(
        name: String,
        extension: String,
        tags: List<String>,
    ): ByteArray {
        val output = File(folder.root, "$name-source.$extension")
        run("ffmpeg", "-v", "error", "-y", "-i", syntheticPng("$name-plain").absolutePath, output.absolutePath)
        run(*(listOf("exiftool", "-overwrite_original") + tags + output.absolutePath).toTypedArray())
        return output.readBytes()
    }

    /** Motion Photo: echtes JPEG, dahinter ein MP4 mit Bild, Ton, Zeitcode-Datenspur und Standort. */
    private fun motionPhotoCase(): Case {
        val photo = encodedImage("motion-photo", "jpg", listOf("-GPSLatitude=48.8566", "-GPSLatitudeRef=N"))
        val clip = ffmpegVideo("mp4", "-timecode", "00:00:00:00")
        return Case(
            "motion-photo",
            DetectedFormat("image/jpeg", MediaKind.IMAGE, boxed = false),
            photo + clip,
            media = { file ->
                val tail = File(folder.root, "${file.name}-tail.mp4")
                tail.writeBytes(file.readBytes().copyOfRange(photo.size, file.length().toInt()))
                // Das Foto allein dekodieren, damit ffmpeg nichts aus dem Anhang meldet.
                val still = File(folder.root, "${file.name}-still.jpg")
                still.writeBytes(file.readBytes().copyOfRange(0, photo.size))
                frameHashes(still) + streamHashes(tail)
            },
        )
    }

    /** Prüfsumme der Pakete je Bild- und Tonspur, ohne Neukodierung. */
    private fun streamHashes(file: File): String =
        run(
            "ffmpeg",
            "-v",
            "error",
            "-i",
            file.absolutePath,
            "-map",
            "0:v",
            "-map",
            "0:a?",
            "-c",
            "copy",
            "-f",
            "streamhash",
            "-hash",
            "sha256",
            "-",
        )

    /** Prüfsumme der dekodierten Pixel. */
    private fun frameHashes(file: File): String =
        run("ffmpeg", "-v", "error", "-i", file.absolutePath, "-map", "0:v:0", "-f", "framemd5", "-")

    /** HEIC und AVIF dekodiert das passende Werkzeug nach PNG, verglichen werden die Pixel. */
    private fun decodedPixels(
        tool: String,
        file: File,
        extension: String,
    ): String {
        val source = File(folder.root, "${file.name}-decode.$extension").apply { writeBytes(file.readBytes()) }
        val target = File(folder.root, "${file.name}-decoded.png")
        run(tool, source.absolutePath, target.absolutePath)
        val image = checkNotNull(ImageIO.read(target)) { "Dekodiertes PNG nicht lesbar." }
        val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
        val bytes =
            java.nio.ByteBuffer
                .allocate(pixels.size * 4)
                .apply { asIntBuffer().put(pixels) }
                .array()
        return "${image.width}x${image.height} ${sha256Hex(bytes)}"
    }

    /** MP4 oder MOV mit Bild, Ton und dem Standort als `©xyz` und dem Apple-Key. */
    private fun ffmpegVideo(
        extension: String,
        vararg extra: String,
    ): ByteArray {
        val output = File(folder.root, "ffmpeg-input.$extension")
        val inputs =
            listOf(
                "ffmpeg",
                "-v",
                "error",
                "-y",
                "-f",
                "lavfi",
                "-i",
                "testsrc=s=64x64:d=0.5",
                "-f",
                "lavfi",
                "-i",
                "sine=frequency=440:duration=0.5",
                "-c:v",
                "mpeg4",
                "-c:a",
                "aac",
                "-shortest",
                "-movflags",
                "use_metadata_tags",
                "-metadata",
                "location=+48.8566+002.3522/",
                "-metadata",
                "com.apple.quicktime.location.ISO6709=+48.8566+002.3522/",
            )
        run(*(inputs + extra + output.absolutePath).toTypedArray())
        return output.readBytes()
    }

    /** HEIC aus einem synthetischen PNG per heif-enc, danach EXIF-GPS per ExifTool. */
    private fun heicWithLocation(): ByteArray {
        val source = syntheticPng("heic-source")
        val output = File(folder.root, "heic-source.heic")
        run("heif-enc", "-q", "50", "-o", output.absolutePath, source.absolutePath)
        run(
            "exiftool",
            "-overwrite_original",
            "-GPSLatitude=48.8566",
            "-GPSLongitude=2.3522",
            "-GPSLatitudeRef=N",
            "-GPSLongitudeRef=E",
            output.absolutePath,
        )
        return output.readBytes()
    }

    /** AVIF aus einem synthetischen PNG per avifenc, danach XMP-GPS per ExifTool. */
    private fun avifWithLocation(): ByteArray {
        val source = syntheticPng("avif-source")
        val output = File(folder.root, "avif-source.avif")
        run("avifenc", source.absolutePath, output.absolutePath)
        run(
            "exiftool",
            "-overwrite_original",
            "-XMP:GPSLatitude=48.8566",
            "-XMP:GPSLongitude=2.3522",
            output.absolutePath,
        )
        return output.readBytes()
    }

    /** Ein kleines, gültiges PNG (Farbverlauf), das die Encoder brauchen. Entsteht im Test, keine Fremddatei. */
    private fun syntheticPng(name: String): File {
        val image = BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 64) {
            for (y in 0 until 64) {
                image.setRGB(x, y, ((x * 4) shl 16) or ((y * 4) shl 8) or 0x80)
            }
        }
        val file = File(folder.root, "$name.png")
        check(ImageIO.write(image, "png", file)) { "PNG konnte nicht geschrieben werden." }
        return file
    }

    private fun exiftool(file: File): String =
        run("exiftool", "-a", "-G1", "-gps:all", "-location:all", "-xmp:all", file.absolutePath)

    /**
     * Eine Zeile mit Standort-Tag und einem Wert mit Ziffer. Nullkoordinaten zählen ebenso (0/0), denn die Bereinigung
     * darf keine Position mehr ableiten lassen. Namen ohne Wert sind unkritisch.
     */
    private fun isLocationLineWithValue(line: String): Boolean =
        isLocationTagLine(line) && line.substringAfter(':', "").any { it.isDigit() }

    /** Eine Zeile mit Standort-Tag, mit oder ohne Wert. */
    private fun isLocationTagLine(line: String): Boolean = GPS_TAG.containsMatchIn(line.substringBefore(':'))

    private fun assertNoLocationTag(
        name: String,
        output: String,
    ) {
        val leaks = output.lines().filter { it.contains("48.8566") || isLocationLineWithValue(it) }
        assertTrue(
            "$name: ExifTool findet nach der Bereinigung noch einen Standort:\n${leaks.joinToString("\n")}",
            leaks.isEmpty(),
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Startet das Werkzeug. Gilt als vorhanden, wenn der Prozess startet und endet. Der Exit-Code zählt nicht, weil
     * nicht jedes Werkzeug `-ver` oder `--version` kennt.
     */
    private fun startsTool(tool: String): Boolean =
        try {
            val process = ProcessBuilder(tool, PROBE_ARG).redirectErrorStream(true).start()
            process.inputStream.readBytes()
            process.waitFor(30, TimeUnit.SECONDS)
        } catch (missing: IOException) {
            false
        }

    private fun run(vararg command: String): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(120, TimeUnit.SECONDS)) { "Zeitüberschreitung: ${command.joinToString(" ")}" }
        assertEquals("Fehlgeschlagen: ${command.joinToString(" ")}\n$output", 0, process.exitValue())
        return output
    }

    private companion object {
        val GPS_TAG = Regex("(?i)gps|location|city|country|latitude|longitude|longtitude|altitude")
        val TOOLS = listOf("exiftool", "ffmpeg", "heif-enc", "heif-convert", "avifenc", "avifdec")
        const val PROBE_ARG = "-h"
    }
}
