package io.github.labushuya.emberlight.share.space.location

import java.security.MessageDigest
import java.util.Base64

/**
 * Extended XMP eines JPEG (XMP Specification Part 3): Das Paket liegt in mehreren APP1-Segmenten mit GUID (32 Zeichen),
 * Gesamtlänge, Offset und Daten. Es wird als Ganzes geprüft und bereinigt, auch über Segmentgrenzen. Der GUID ist der
 * MD5 des Pakets und steht als `xmpNote:HasExtendedXMP` im Haupt-XMP. Nach einer Änderung wird beides in gleicher
 * Länge neu geschrieben, sonst verwerfen Leser den Teil.
 */
internal object ExtendedXmp {
    private const val GUID_LENGTH = 32

    /** Ein Bild hat ein Paket, nach Bearbeitungen vielleicht veraltete dazu. */
    private const val MAX_PACKETS = 16
    private const val HEADER = GUID_LENGTH + 8L

    /** Ab dieser Länge gilt eine Folge aus Base64-Zeichen als eingebettete Datei und wird geprüft. */
    private const val MIN_BASE64 = 64

    class Part(
        val guid: String,
        val guidAt: Long,
        val total: Long,
        val offset: Long,
        val data: Long,
        val length: Int,
    )

    /** Liest den Kopf eines Segments. [start] liegt hinter der Kennung, [end] ist das Segmentende. */
    fun part(
        pass: ScrubPass,
        start: Long,
        end: Long,
    ): Part {
        if (end - start < HEADER) bail(NotRemovableReason.STRUCTURE)
        return Part(
            guid = pass.bytes(start, GUID_LENGTH.toLong(), end).toString(Charsets.ISO_8859_1),
            guidAt = start,
            total = pass.u32Be(start + GUID_LENGTH, end),
            offset = pass.u32Be(start + GUID_LENGTH + 4, end),
            data = start + HEADER,
            length = (end - start - HEADER).toInt(),
        )
    }

    /**
     * Setzt die [parts] je GUID zusammen und bereinigt sie. Jedes Paket muss lückenlos und ohne Überlappung sein, alle
     * zusammen höchstens [ScrubLimits.MAX_XMP] groß. [mainXmp] sind die Bereiche des Haupt-XMP desselben Bilds.
     */
    fun scrub(
        pass: ScrubPass,
        parts: List<Part>,
        mainXmp: List<Pair<Long, Long>>,
    ) {
        var budget = ScrubLimits.MAX_XMP.toLong()
        val packets = parts.groupBy { it.guid }
        if (packets.size > MAX_PACKETS) bail(NotRemovableReason.STRUCTURE)
        for ((guid, group) in packets) {
            val sorted = group.sortedBy { it.offset }
            val total = sorted[0].total
            if (total > budget) bail(NotRemovableReason.STRUCTURE)
            budget -= total
            var next = 0L
            for (part in sorted) {
                if (part.total != total || part.offset != next) bail(NotRemovableReason.STRUCTURE)
                next += part.length
            }
            if (next != total) bail(NotRemovableReason.STRUCTURE)
            scrubPacket(pass, guid, sorted, total.toInt(), mainXmp)
        }
    }

    private fun scrubPacket(
        pass: ScrubPass,
        guid: String,
        parts: List<Part>,
        total: Int,
        mainXmp: List<Pair<Long, Long>>,
    ) {
        val packet = ByteArray(total)
        for (part in parts) {
            val end = part.data + part.length
            pass.bytes(part.data, part.length.toLong(), end).copyInto(packet, part.offset.toInt())
        }
        if (hasEmbeddedLocation(packet)) bail(NotRemovableReason.EXTENDED_XMP)
        val spans = XmpScrubber.locationSpans(packet)
        for (span in spans) {
            for (part in parts) {
                val from = maxOf(span.start.toLong(), part.offset)
                val to = minOf(span.end.toLong(), part.offset + part.length)
                if (from < to) pass.blank(part.data + from - part.offset, to - from, 0x20, "xmp_location")
            }
            packet.fill(0x20, span.start, span.end)
        }
        // Koordinaten als freier Text könnten über eine Segmentgrenze reichen, die der Byte-Scan nicht sieht.
        if (LocationText.containsIn(packet.toString(Charsets.ISO_8859_1))) bail(NotRemovableReason.VERIFICATION_FAILED)
        if (spans.isEmpty()) return
        val renamed = ascii(md5(packet))
        for (part in parts) pass.overwrite(part.guidAt, renamed, "xmp_guid")
        for ((start, end) in mainXmp) {
            val xml = pass.bytes(start, end - start, end).toString(Charsets.ISO_8859_1)
            var at = xml.indexOf(guid, ignoreCase = true)
            while (at >= 0) {
                pass.overwrite(start + at, renamed, "xmp_guid")
                at = xml.indexOf(guid, at + guid.length, ignoreCase = true)
            }
        }
    }

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02X".format(it) }

    /**
     * XMP kann ganze Dateien in Base64 tragen (Cardboard-Bild und -Ton, Vorschaubilder). Ein Standort darin ist nicht
     * längenerhaltend entfernbar, deshalb führt er zur Ablehnung. Leerraum und Zeilenumbrüche als Entity zählen nicht.
     */
    fun hasEmbeddedLocation(packet: ByteArray): Boolean {
        val run = StringBuilder()
        var i = 0
        while (i <= packet.size) {
            val c = if (i < packet.size) (packet[i].toInt() and 0xFF).toChar() else '<'
            when {
                c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '+' || c == '/' -> {
                    run.append(c)
                }

                c == ' ' || c == '\t' || c == '\r' || c == '\n' || (c == '=' && run.isEmpty()) -> {
                    Unit
                }

                c == '&' && i + 1 < packet.size && packet[i + 1] == '#'.code.toByte() -> {
                    while (i < packet.size && packet[i] != ';'.code.toByte()) i++
                }

                else -> {
                    if (run.length >= MIN_BASE64 && decodedHasLocation(run)) return true
                    run.setLength(0)
                }
            }
            i++
        }
        return false
    }

    private fun decodedHasLocation(run: StringBuilder): Boolean {
        // Ein einzelnes Restzeichen ist kein Base64. Ohne Auffüllzeichen kommt der Decoder mit 2 und 3 aus.
        val usable = if (run.length % 4 == 1) run.length - 1 else run.length
        val decoded = Base64.getDecoder().decode(run.substring(0, usable))
        return StrictLocationProbe.findings(MemoryStore(decoded), scanTiff = true).isNotEmpty()
    }
}
