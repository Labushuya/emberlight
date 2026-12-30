package io.github.labushuya.emberlight.share.space.location

/**
 * Verwaiste Metadaten in `mdat` (ADR 0015, Nachtrag verwaiste Daten). Manche Kameras lassen in `mdat` eine alte Kopie
 * der Metadaten samt Koordinaten liegen, auf die nichts verweist. Sind **alle** Spuren vollständig und widerspruchsfrei
 * gelesen, wird die ganze nicht referenzierte Lücke um einen Fund mit Nullen geleert. Andere Lücken bleiben.
 *
 * Jeder Zweifel heißt: nichts tun, die Datei bleibt abgelehnt. Dazu gehören Fragmente, Verweise außerhalb der
 * Sample-Tabellen (`iloc`, `saio`, `stz2`), Tonspuren mit fester Sample-Größe (bei QuickTime nicht die wahre Länge),
 * Chunks außerhalb von `mdat` und Funde, die einen Chunk berühren. Der Speicherbedarf hängt nicht von der Zahl der
 * Chunks mal Funde ab: Je Fund werden nur die nächsten Grenzen gemerkt.
 */
internal object BmffOrphans {
    private const val MAX_HITS = 64
    private const val MAX_GAP = 8L * 1024 * 1024
    private const val WINDOW = 64 * 1024
    private const val FINDING = "orphaned_media_data"

    /** Boxen mit Verweisen, die hier nicht gelesen werden. */
    private val OTHER_REFERENCES = listOf("iloc", "saio", "stz2", "mvex", "cmov")

    private class Hit(
        val start: Long,
        val end: Long,
    ) {
        var low = 0L
        var high = 0L
    }

    private class Trak {
        var handler: String? = null
        val tables = HashMap<String, BmffScrubber.Box>()
    }

    /** `true`, wenn mindestens eine Lücke geleert ist. */
    fun blank(pass: ScrubPass): Boolean =
        try {
            blankGaps(pass)
        } catch (unclear: Unremovable) {
            false
        }

    private fun blankGaps(pass: ScrubPass): Boolean {
        val size = pass.store.length
        val media = ArrayList<BmffScrubber.Box>()
        val movies = ArrayList<BmffScrubber.Box>()
        var p = 0L
        while (p < size) {
            pass.count("orphan_boxes")
            val box = BmffScrubber.box(pass, p, size, top = true)
            when (box.type) {
                "mdat" -> media.add(box)
                "moov" -> movies.add(box)
                "moof", "meta" -> return false
            }
            p = box.end
        }
        val moov = movies.singleOrNull() ?: return false
        if (OTHER_REFERENCES.any { contains(pass, moov, it) }) return false
        val hits = ArrayList<Hit>()
        for (box in media) {
            for (range in LocationText.hits(pass.store, box.payload, box.end, MAX_HITS)) {
                val hit = Hit(range.first, range.last + 1)
                hit.low = box.payload
                hit.high = box.end
                hits.add(hit)
            }
        }
        if (hits.isEmpty() || hits.size > MAX_HITS) return false
        val tracks = ArrayList<Trak>()
        collect(pass, moov, null, tracks, 1)
        if (tracks.isEmpty() || !tracks.all { bound(pass, it, media, hits) }) return false
        if (hits.any { it.high - it.low > MAX_GAP }) return false
        for (hit in hits) pass.blank(hit.low, hit.high - hit.low, 0, FINDING)
        return true
    }

    private fun collect(
        pass: ScrubPass,
        parent: BmffScrubber.Box,
        track: Trak?,
        tracks: MutableList<Trak>,
        depth: Int,
    ) {
        if (depth > ScrubLimits.MAX_DEPTH) bail(NotRemovableReason.STRUCTURE)
        var p = parent.payload
        while (p < parent.end) {
            pass.count("orphan_boxes")
            val box = BmffScrubber.box(pass, p, parent.end, top = false)
            when (box.type) {
                "trak" -> {
                    val fresh = Trak()
                    tracks.add(fresh)
                    collect(pass, box, fresh, tracks, depth + 1)
                }

                "mdia", "minf", "stbl" -> {
                    collect(pass, box, track, tracks, depth + 1)
                }

                "hdlr" -> {
                    if (track != null && parent.type == "mdia") {
                        track.handler = pass.bytes(box.payload + 8, 4, box.end).toString(Charsets.ISO_8859_1)
                    }
                }

                "stsz", "stsc", "stco", "co64" -> {
                    val key = if (box.type == "co64") "stco" else box.type
                    if (track == null || track.tables.put(key, box) != null) bail(NotRemovableReason.STRUCTURE)
                }
            }
            p = box.end
        }
    }

    /** Geht alle Chunks einer Spur durch und zieht die Grenzen um die Funde enger. `false` bei jedem Zweifel. */
    private fun bound(
        pass: ScrubPass,
        track: Trak,
        media: List<BmffScrubber.Box>,
        hits: List<Hit>,
    ): Boolean {
        val chunkBox = track.tables["stco"] ?: return false
        val sizeBox = track.tables["stsz"] ?: return false
        val mapBox = track.tables["stsc"] ?: return false
        val chunks = BmffScrubber.chunkOffsets(pass, chunkBox)
        val map = BmffScrubber.sampleToChunk(pass, mapBox)
        val fixed = pass.u32Be(sizeBox.payload + 4, sizeBox.end)
        val count = pass.u32Be(sizeBox.payload + 8, sizeBox.end)
        if (fixed != 0L && track.handler == "soun") return false
        if (count == 0L) return true
        if (map.isEmpty() || map[0][0] != 1L) return false
        val sizes = if (fixed != 0L) null else pass.bytes(sizeBox.payload + 12, count * 4, sizeBox.end)
        var sample = 0L
        var entry = 0
        for (chunk in chunks.indices) {
            while (entry + 1 < map.size && map[entry + 1][0] <= chunk + 1L) entry++
            val inChunk = map[entry][1]
            if (inChunk < 0 || inChunk > count - sample) return false
            // Überlaufende Längen könnten einen Verweis verstecken.
            if (fixed != 0L && inChunk > pass.store.length / fixed) return false
            var length = inChunk * fixed
            if (sizes != null) {
                for (i in sample until sample + inChunk) length += BmffScrubber.beUint(sizes, (i * 4).toInt())
            }
            sample += inChunk
            val start = chunks[chunk]
            val end = start + length
            if (media.none { start >= it.payload && end <= it.end }) return false
            for (hit in hits) {
                when {
                    length == 0L -> Unit
                    end <= hit.start -> hit.low = maxOf(hit.low, end)
                    start >= hit.end -> hit.high = minOf(hit.high, start)
                    else -> return false
                }
            }
        }
        return sample == count
    }

    private fun contains(
        pass: ScrubPass,
        box: BmffScrubber.Box,
        type: String,
    ): Boolean {
        var pos = box.payload
        while (pos < box.end) {
            val count = minOf(WINDOW.toLong(), box.end - pos)
            if (pass.bytes(pos, count, box.end).toString(Charsets.ISO_8859_1).contains(type)) return true
            if (pos + count >= box.end) return false
            pos += count - type.length
        }
        return false
    }
}
