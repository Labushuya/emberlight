package io.github.labushuya.emberlight.share.space.location

import io.github.labushuya.emberlight.share.space.ByteReader
import io.github.labushuya.emberlight.share.space.ContentInspector

/**
 * Alles hinter dem letzten Bild eines JPEG (ADR 0015, Anhänge und Nachtrag Motion Photo). Reihenfolge:
 * 1. Samsung: SEF-Trailer mit dem Block `MotionPhoto_Data`. Der Trailer bleibt samt Verzeichnis und Längen, das Video
 *    wird bereinigt, die Nutzdaten aller anderen Blöcke werden geleert.
 * 2. `ftyp` direkt hinter dem Bild (Google) oder kurz hinter dem Marker `MotionPhoto_Data`.
 * 3. Pixel: Daten vor dem Video. Die Lage nennen die XMP-Angaben, gezählt vom Dateiende. Die Bytes davor werden geleert.
 * 4. Sonst bleibt nur das Foto, und die Motion-Photo-Angaben im XMP werden unwirksam gemacht.
 */
internal object MotionPhoto {
    /** Marker vor einem angehängten MP4 (Samsung-artig). Hinter dem Marker beginnt das MP4 (Offset 4 vor `ftyp`). */
    private const val MOTION_MARKER = "MotionPhoto_Data"
    private const val MOTION_HEADER_WINDOW = 64
    private const val MIN_MOTION_HEADER = 8L
    private const val FINDING = "motion_extra"
    private const val HINT_FINDING = "motion_hint"

    /** `MicroVideoOffset` als Attribut oder Element: Abstand des Videos vom Dateiende. */
    private val MICRO_OFFSET = Regex("MicroVideoOffset\\s*(?:=\\s*[\"']|>)\\s*(\\d{1,12})")
    private val ITEM_LENGTH = Regex("Length\\s*(?:=\\s*[\"']|>)\\s*(\\d{1,12})")
    private val MOTION_SEMANTIC = Regex("Semantic\\s*(?:=\\s*[\"']|>)\\s*MotionPhoto\\b")
    private val ENABLED = Regex("(?:MotionPhoto|MicroVideo)\\s*(?:=\\s*[\"']|>)\\s*(1)(?!\\d)")

    /**
     * Verarbeitet alles ab [from]. [xmp] sind die XMP-Bereiche des Hauptbilds. [videoSeen] sagt, dass schon davor ein
     * Video lag (zwischen zwei Bildern). Liefert das Ende der Datei.
     */
    fun scrubTail(
        pass: ScrubPass,
        from: Long,
        size: Long,
        xmp: List<Pair<Long, Long>>,
        videoSeen: Boolean,
    ): Long {
        if (fromSef(pass, from, size)) return size
        val direct = directStart(pass, from, size)
        if (direct != null) {
            val end = BmffScrubber.scrubRegion(pass, direct, size)
            // Zählt das XMP vom Dateiende bis zu genau diesem Video, darf sich die Länge nicht ändern.
            if (end < size && pointer(pass, xmp, size) == direct) {
                blankLarge(pass, end, size)
                return size
            }
            return end
        }
        val pointed = pointer(pass, xmp, size)
        if (pointed != null && pointed >= from && isVideo(pass, pointed, size)) {
            blankLarge(pass, from, pointed)
            blankLarge(pass, BmffScrubber.scrubRegion(pass, pointed, size), size)
            return size
        }
        if (!videoSeen) disableHints(pass, xmp)
        return from
    }

    private fun fromSef(
        pass: ScrubPass,
        from: Long,
        size: Long,
    ): Boolean {
        val trailer = SefTrailer.read(pass, from, size) ?: return false
        val motion = trailer.blocks.singleOrNull { it.name == MOTION_MARKER } ?: return false
        if (!isVideo(pass, motion.data, motion.end)) return false
        var position = from
        for (block in trailer.blocks) {
            blankLarge(pass, position, block.start)
            if (block === motion) {
                blankLarge(pass, BmffScrubber.scrubRegion(pass, block.data, block.end), block.end)
            } else {
                blankLarge(pass, block.data, block.end)
            }
            position = block.end
        }
        blankLarge(pass, position, trailer.directory)
        return true
    }

    private fun blankLarge(
        pass: ScrubPass,
        from: Long,
        to: Long,
    ) {
        if (to > from) pass.blank(from, to - from, 0x00, FINDING)
    }

    /** Beginnt bei [at] ein MP4 mit gültiger Box-Kette? Ohne Ausnahme bei einer kaputten Kette. */
    private fun isVideo(
        pass: ScrubPass,
        at: Long,
        end: Long,
    ): Boolean {
        if (at < 0 || end - at < 8 || !pass.startsWith(at + 4, end, ascii("ftyp"))) return false
        val reader =
            ByteReader { offset, length ->
                val count = minOf(length.toLong(), end - at - offset).toInt()
                if (count <= 0) ByteArray(0) else pass.bytes(at + offset, count.toLong(), end)
            }
        return ContentInspector.validBoxEnd(end - at, reader) != null
    }

    /**
     * Start eines Videos ohne Auswertung von Verzeichnissen. Google-Motion-Photo: `ftyp` direkt nach dem Bild (Offset 4).
     * Samsung-artig: ein Kopf mit dem Marker `MotionPhoto_Data`, danach das MP4. Sonst `null`.
     */
    private fun directStart(
        pass: ScrubPass,
        from: Long,
        size: Long,
    ): Long? {
        if (from + 8 <= size && pass.startsWith(from + 4, size, ascii("ftyp"))) return from
        val window = minOf(MOTION_HEADER_WINDOW.toLong(), size - from)
        if (window < MIN_MOTION_HEADER) return null
        val head = pass.bytes(from, window, size).toString(Charsets.ISO_8859_1)
        val marker = head.indexOf(MOTION_MARKER)
        if (marker < 0) return null
        val afterMarker = marker + MOTION_MARKER.length
        val ftyp = head.indexOf("ftyp", startIndex = afterMarker + 4)
        if (ftyp < 0) return null
        return from + ftyp - 4
    }

    private fun text(
        pass: ScrubPass,
        region: Pair<Long, Long>,
    ): String = pass.bytes(region.first, region.second - region.first, region.second).toString(Charsets.ISO_8859_1)

    /** Die Längenangaben des Video-Eintrags im Container-Verzeichnis, je `li`-Abschnitt: Stelle und Ziffern. */
    private fun videoLengths(xml: String): List<Pair<Int, String>> {
        val found = ArrayList<Pair<Int, String>>()
        var start = 0
        while (start < xml.length) {
            val next = xml.indexOf("<rdf:li", start + 1).let { if (it < 0) xml.length else it }
            // Nur im Abschnitt suchen, damit viele Abschnitte nicht quadratisch Zeit kosten.
            val part = xml.substring(start, next)
            if (MOTION_SEMANTIC.containsMatchIn(part)) {
                val digits = ITEM_LENGTH.find(part)?.groups?.get(1)
                if (digits != null) found.add(start + digits.range.first to digits.value)
            }
            start = next
        }
        return found
    }

    /** Start des Videos laut XMP, oder `null`, wenn es keine Angabe gibt oder sich Angaben widersprechen. */
    private fun pointer(
        pass: ScrubPass,
        xmp: List<Pair<Long, Long>>,
        size: Long,
    ): Long? {
        val lengths = HashSet<Long>()
        for (region in xmp) {
            val xml = text(pass, region)
            MICRO_OFFSET.findAll(xml).forEach { lengths.add(it.groupValues[1].toLong()) }
            videoLengths(xml).forEach { lengths.add(it.second.toLong()) }
        }
        lengths.remove(0L)
        val length = lengths.singleOrNull() ?: return null
        return if (length <= size) size - length else null
    }

    /** Ohne Video darf nichts ins Leere zeigen: Schalter auf 0, Offsets und Länge des Videos auf Nullen. */
    private fun disableHints(
        pass: ScrubPass,
        xmp: List<Pair<Long, Long>>,
    ) {
        for (region in xmp) {
            val xml = text(pass, region)
            val matches = ENABLED.findAll(xml) + MICRO_OFFSET.findAll(xml)
            val targets =
                matches.mapNotNull { match -> match.groups[1]?.let { it.range.first to it.value } }.toList() +
                    videoLengths(xml)
            for ((at, digits) in targets) {
                pass.overwrite(region.first + at, ByteArray(digits.length) { '0'.code.toByte() }, HINT_FINDING)
            }
        }
    }
}
