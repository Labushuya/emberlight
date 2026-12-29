package io.github.labushuya.emberlight.share.space

import java.text.Normalizer

/**
 * Bereinigung des Dateinamens, den ein Gast mitschickt (ADR 0014, Upload). Der bereinigte Name steht nur als Metadatum
 * in der Datenbank, in `Content-Disposition` und als Name in der Galerie. Als Pfad im Space wird er nie verwendet.
 *
 * Die Endung bestimmt der serverseitig erkannte Typ, nicht der Gast ([forType], ADR 0013, Nachtrag 29.12.2026).
 */
object UploadFileName {
    /** Höchstlänge in Unicode-Codepunkten nach der Bereinigung. */
    const val MAX_CODE_POINTS = 120

    /** Höchstlänge in UTF-8-Bytes mit Endung. Dateisysteme erlauben 255, der Rest bleibt für Nummern wie „ (2)“. */
    private const val MAX_BYTES = 200

    /** Name, wenn nach der Bereinigung nichts übrig bleibt. */
    const val FALLBACK = "datei"

    private val forbidden = "/\\:*?\"<>|".map { it.code }.toSet()

    /** Zero Width (Non-)Joiner sind Formatzeichen, gehören aber zu Emoji-Folgen und Schriften wie Persisch. */
    private val joiners = setOf(0x200C, 0x200D)

    /** Erlaubte Endungen je erkanntem Typ (siehe [ContentInspector]). Die erste ist die Standard-Endung. */
    private val extensionsByType =
        mapOf(
            "image/jpeg" to listOf("jpg", "jpeg", "jpe", "jfif"),
            "image/png" to listOf("png"),
            "image/gif" to listOf("gif"),
            "image/webp" to listOf("webp"),
            "image/heic" to listOf("heic"),
            "image/heif" to listOf("heif", "heic"),
            "image/avif" to listOf("avif"),
            "video/mp4" to listOf("mp4", "m4v"),
            "video/quicktime" to listOf("mov", "qt"),
            "video/3gpp" to listOf("3gp", "3gpp"),
        )

    /** Endung für einen Typ außerhalb der Liste. */
    private const val UNKNOWN_EXTENSION = "bin"

    /** Endungen, die vor der letzten Endung nicht stehen bleiben: Medien sowie Ausführbares, Skripte und aktive Inhalte. */
    private val knownExtensions =
        extensionsByType.values.flatten().toSet() +
            (
                "ade adp apk app appx bat bin cab chm cmd com cpl deb desktop dex dll dmg docm exe gadget " +
                    "hta htm html inf ins iso jar js jse lnk mht msc msi msix msp mst pif pkg pl pptm ps1 " +
                    "psm1 py rb reg rpm scf scr sct sh shb shs svg svgz url vb vbe vbs ws wsc wsf wsh xhtml " +
                    "xlsm xml zip"
            ).split(' ')

    /** Gerätenamen, die Windows mit jeder Endung reserviert. */
    private val reservedNames = Regex("(?i)CON|PRN|AUX|NUL|CLOCK\\$|CONIN\\$|CONOUT\\$|(COM|LPT)[0-9¹²³]")

    /**
     * NFC-Normalisierung; Steuer-, Format- (auch Bidi) und Trennzeichen für Zeilen sowie `/ \\ : * ? " < > |` entfernen;
     * führende und abschließende Punkte und Leerzeichen entfernen, auf [MAX_CODE_POINTS] kürzen. Leer nach der
     * Bereinigung wird zu [FALLBACK].
     */
    fun sanitize(raw: String): String = truncate(clean(raw), MAX_CODE_POINTS, Int.MAX_VALUE).ifEmpty { FALLBACK }

    /**
     * Name mit der Endung des erkannten Typs [mime]. Passt die vorhandene Endung zum Typ, bleibt sie, sonst ersetzt oder
     * ergänzt die Standard-Endung sie. Bekannte Endungen davor („foto.exe.jpg“) entfallen. Ein für Windows reservierter
     * Name bekommt einen Unterstrich davor. Der Aufruf ist wiederholbar, ohne den Namen weiter zu ändern.
     */
    fun forType(
        raw: String,
        mime: String,
    ): String {
        val allowed = extensionsByType[mime] ?: listOf(UNKNOWN_EXTENSION)
        var stem = clean(raw)
        val own = extensionOf(stem)?.takeIf { it.lowercase() in allowed }
        stem = stripKnownExtensions(stem)
        val extension = own ?: allowed.first()
        if (reservedNames.matches(stem.substringBefore('.').trim())) stem = "_$stem"
        val room = extension.length + 1
        // Nach dem Kürzen noch einmal: Der Schnitt kann eine bekannte Endung ans Ende bringen.
        stem = stripKnownExtensions(truncate(stem, MAX_CODE_POINTS - room, MAX_BYTES - room)).ifEmpty { FALLBACK }
        return "$stem.$extension"
    }

    private fun stripKnownExtensions(name: String): String {
        var stem = name
        while (true) {
            val last = extensionOf(stem)?.takeIf { it.lowercase() in knownExtensions } ?: return stem
            stem = trimEdges(stem.dropLast(last.length + 1))
        }
    }

    private fun clean(raw: String): String {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFC)
        val kept =
            buildString {
                normalized.codePoints().forEach { codePoint ->
                    if (isAllowed(codePoint)) appendCodePoint(codePoint)
                }
            }
        return trimEdges(kept)
    }

    private fun isAllowed(codePoint: Int): Boolean =
        codePoint in joiners ||
            (
                codePoint !in forbidden &&
                    when (Character.getType(codePoint).toByte()) {
                        Character.CONTROL,
                        Character.FORMAT,
                        Character.SURROGATE,
                        Character.LINE_SEPARATOR,
                        Character.PARAGRAPH_SEPARATOR,
                        -> false

                        else -> true
                    }
            )

    private fun trimEdges(name: String): String =
        name.trim { it == '.' || it.isWhitespace() || Character.isSpaceChar(it) }

    private fun extensionOf(name: String): String? = if ('.' in name) name.substringAfterLast('.').trim() else null

    private fun truncate(
        name: String,
        maxCodePoints: Int,
        maxBytes: Int,
    ): String {
        var end = 0
        var points = 0
        var bytes = 0
        while (end < name.length && points < maxCodePoints) {
            val codePoint = name.codePointAt(end)
            bytes += String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).size
            if (bytes > maxBytes) break
            end += Character.charCount(codePoint)
            points++
        }
        return trimEdges(name.substring(0, end))
    }
}
