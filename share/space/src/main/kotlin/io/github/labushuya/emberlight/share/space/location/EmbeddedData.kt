package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.ContentInspector
import java.util.Base64

/**
 * XMP kann ganze Dateien in Base64 tragen (Cardboard-Bild und -Ton, Tiefenkarten, Vorschaubilder). Jede Folge ab
 * [MIN_BASE64] Zeichen wird dekodiert:
 * - Bild oder Video, erkannt an den ersten Bytes: die Bereinigung für das Format, mit gleicher Länge zurückgeschrieben.
 * - Pixel-Aufnahmedaten (`HDRP`): geleert, wie die Exif-MakerNote.
 * - Nur Nullbytes (leere Maske): bleibt, darin steht nichts.
 * - Sonst: Ein Standort-Befund lehnt ab. Ebenso alles, was sich nicht prüfen lässt und eine Datei sein kann
 *   (Eigenschaft `…:Data`, gepacktes Format, mindestens [MIN_UNKNOWN_FILE] Bytes).
 *
 * Jede Ablehnung ist `extended_xmp`. Leerraum und Zeichen als Entity (Zeilenumbrüche) zählen nicht zur Folge.
 */
internal object EmbeddedData {
    private const val MIN_BASE64 = 64

    /** Ab dieser dekodierten Größe gilt unbekannter Inhalt als Datei. Kürzere Folgen sind Kennungen oder Tabellen. */
    private const val MIN_UNKNOWN_FILE = 4096

    /** Eingebettete Bilder und Videos je Datei. Echte Aufnahmen haben höchstens eine Handvoll. */
    private const val MAX_FILES = 64

    private val MAKER_NOTE = ascii("HDRP")

    /** gzip, ZIP, ID3 und TIFF: Für diese Inhalte gibt es keine Bereinigung. */
    private val UNCHECKABLE =
        listOf(
            byteArrayOf(0x1F, 0x8B.toByte()),
            ascii("PK\u0003\u0004"),
            ascii("ID3"),
            ascii("II*\u0000"),
            ascii("MM\u0000*"),
        )
    private val PAYLOAD_NAMES = listOf(":Data", ":Confidence")

    /** Bereinigt alle eingebetteten Inhalte in [packet] an Ort und Stelle. Die Länge bleibt. */
    fun scrub(
        pass: ScrubPass,
        packet: ByteArray,
    ) {
        val run = StringBuilder()
        var start = 0
        var i = 0
        while (i <= packet.size) {
            val c = if (i < packet.size) char(packet, i) else '<'
            val skipped = c == ' ' || c == '\t' || c == '\r' || c == '\n' || (c == '=' && run.isEmpty())
            when {
                isBase64(c) -> {
                    if (run.isEmpty()) start = i
                    run.append(c)
                }

                c == '&' && i + 1 < packet.size && packet[i + 1] == '#'.code.toByte() -> {
                    i = entityEnd(packet, i)
                }

                !skipped -> {
                    if (run.length >= MIN_BASE64) check(pass, packet, start, run)
                    run.setLength(0)
                }
            }
            i++
        }
    }

    private fun check(
        pass: ScrubPass,
        packet: ByteArray,
        start: Int,
        run: CharSequence,
    ) {
        // Ein einzelnes Restzeichen ist kein Base64. Ohne Auffüllzeichen kommt der Decoder mit 2 und 3 aus.
        val usable = if (run.length % 4 == 1) run.length - 1 else run.length
        val decoded = Base64.getDecoder().decode(run.substring(0, usable))
        if (startsWith(decoded, MAKER_NOTE)) {
            replace(packet, start, " ".repeat(run.length))
            return
        }
        val mime = ContentInspector.identify(decoded.copyOf(minOf(decoded.size, ContentInspector.HEAD_BYTES)))?.mimeType
        // Ein MP4 mit unbekannter Marke (etwa reiner Ton) geht trotzdem durch den Box-Walker.
        val boxed = decoded.size >= 8 && String(decoded, 4, 4, Charsets.ISO_8859_1) == "ftyp"
        val format = mime ?: if (boxed) "video/mp4" else null
        if (format != null) {
            pass.count("xmp_embedded", MAX_FILES)
            val store = MemoryStore(decoded)
            when (val result = LocationScrubber.scrubStore(store, format)) {
                is LocationScrubResult.NotRemovable -> bail(NotRemovableReason.EXTENDED_XMP)
                is LocationScrubResult.Clean -> if (result.changed) replace(packet, start, encode(store.bytes()))
            }
        } else if (decoded.any { it.toInt() != 0 } && isUnchecked(packet, start, decoded)) {
            bail(NotRemovableReason.EXTENDED_XMP)
        }
    }

    private fun isUnchecked(
        packet: ByteArray,
        start: Int,
        decoded: ByteArray,
    ): Boolean =
        decoded.size >= MIN_UNKNOWN_FILE ||
            UNCHECKABLE.any { startsWith(decoded, it) } ||
            PAYLOAD_NAMES.any { propertyName(packet, start).endsWith(it) } ||
            StrictLocationProbe.findings(MemoryStore(decoded), scanTiff = true).isNotEmpty()

    /** Name der Eigenschaft vor dem Wert bei [start], als Attribut (`name="…`) oder Element (`<name>…`). */
    private fun propertyName(
        packet: ByteArray,
        start: Int,
    ): String {
        var end = start
        while (end > 0 && char(packet, end - 1) in " \t\r\n=\"'>") end--
        var from = end
        while (from > 0 && (char(packet, from - 1).isLetterOrDigit() || char(packet, from - 1) in ":_-.")) from--
        return String(packet, from, end - from, Charsets.ISO_8859_1)
    }

    /** Schreibt [chars] der Reihe nach auf die Base64-Zeichen ab [start]. Leerraum und Entities bleiben. */
    private fun replace(
        packet: ByteArray,
        start: Int,
        chars: String,
    ) {
        var i = start
        var next = 0
        while (next < chars.length && i < packet.size) {
            val c = char(packet, i)
            if (isBase64(c)) {
                packet[i] = chars[next++].code.toByte()
            } else if (c == '&') {
                i = entityEnd(packet, i)
            }
            i++
        }
    }

    private fun entityEnd(
        packet: ByteArray,
        from: Int,
    ): Int {
        var i = from
        while (i < packet.size && packet[i] != ';'.code.toByte()) i++
        return i
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().withoutPadding().encodeToString(bytes)

    private fun char(
        packet: ByteArray,
        index: Int,
    ): Char = (packet[index].toInt() and 0xFF).toChar()

    private fun isBase64(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '+' || c == '/'

    private fun startsWith(
        bytes: ByteArray,
        prefix: ByteArray,
    ): Boolean = bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }
}
