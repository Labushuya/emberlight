package io.github.labushuya.emberlight.share.space.location

/**
 * Samsung-SEF-Trailer am Dateiende (Struktur nach ExifTool `Samsung.pm`): Blöcke, dann das Verzeichnis `SEFH` (Version,
 * Anzahl, je Eintrag Typ, Offset rückwärts ab `SEFH`, Länge), dessen Länge (32 Bit) und `SEFT`. Jeder Block beginnt mit
 * zwei Nullbytes, dem Typ, der Namenslänge und dem Namen. Alle Zahlen sind Little Endian.
 */
internal object SefTrailer {
    class Block(
        val name: String,
        val start: Long,
        /** Erstes Byte hinter dem Namen. */
        val data: Long,
        val end: Long,
    )

    /** [blocks] sind nach Position sortiert und überlappen nicht. [directory] ist die Position von `SEFH`. */
    class Trailer(
        val blocks: List<Block>,
        val directory: Long,
    )

    private const val TAIL = 8
    private const val HEAD = 12
    private const val ENTRY = 12
    private const val BLOCK_HEAD = 8
    private const val MAX_BLOCKS = 1000
    private const val MAX_NAME = 256

    /**
     * Liest den Trailer, dessen Blöcke alle zwischen [from] und dem Dateiende liegen. `null`, wenn es keinen gibt oder
     * er in irgendeinem Punkt widersprüchlich ist. Dann gilt der Aufrufer als ohne Trailer.
     */
    fun read(
        pass: ScrubPass,
        from: Long,
        size: Long,
    ): Trailer? {
        if (size - from < HEAD + TAIL || !pass.bytes(size - 4, 4, size).contentEquals(ascii("SEFT"))) return null
        val length = pass.u32(size - TAIL, size, big = false)
        val directory = size - TAIL - length
        if (length < HEAD || directory < from ||
            !pass.bytes(directory, 4, size).contentEquals(ascii("SEFH"))
        ) {
            return null
        }
        val count = pass.u32(directory + 8, size, big = false)
        if (count < 1 || count > MAX_BLOCKS || length != HEAD + ENTRY * count) return null
        val blocks = ArrayList<Block>(count.toInt())
        for (index in 0 until count) {
            val at = directory + HEAD + ENTRY * index
            val type = pass.u16(at + 2, size, big = false)
            val start = directory - pass.u32(at + 4, size, big = false)
            val blockLength = pass.u32(at + 8, size, big = false)
            if (start < from || blockLength < BLOCK_HEAD || blockLength > directory - start) return null
            if (pass.u16(start, size, big = false) != 0 || pass.u16(start + 2, size, big = false) != type) return null
            val nameLength = pass.u32(start + 4, size, big = false)
            if (nameLength > MAX_NAME || nameLength > blockLength - BLOCK_HEAD) return null
            val name = pass.bytes(start + BLOCK_HEAD, nameLength, size).toString(Charsets.ISO_8859_1)
            blocks.add(Block(name, start, start + BLOCK_HEAD + nameLength, start + blockLength))
        }
        blocks.sortBy { it.start }
        if (blocks.zipWithNext().any { (first, next) -> next.start < first.end }) return null
        return Trailer(blocks, directory)
    }
}
