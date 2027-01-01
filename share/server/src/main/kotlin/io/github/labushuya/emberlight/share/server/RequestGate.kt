package io.github.labushuya.emberlight.share.server

private const val CR = '\r'.code.toByte()
private const val LF = '\n'.code.toByte()
private const val TAB = '\t'.code.toByte()
private const val SPACE = ' '.code.toByte()
private const val DEL: Byte = 0x7F

private const val INITIAL_HEAD_BYTES = 1_024

/** 18 Ziffern passen immer in einen `Long`, mehr braucht kein Körper. */
private const val MAX_LENGTH_DIGITS = 18

private val METHODS = setOf("GET", "POST", "PUT", "DELETE")

/** Methoden, deren Körper der Client immer mit `Content-Length` schickt. Die anderen haben nie einen. */
private val WITH_BODY = setOf("POST", "PUT")

private val REFUSED_HEADERS = setOf("transfer-encoding", "expect", "upgrade")
private val SINGLE_HEADERS = setOf("host", "content-length", "connection")

private const val TOKEN_SYMBOLS = "!#$%&'*+-.^_`|~"

/**
 * Strenger Leser vor CIO (ADR 0013): lässt nur die Teilmenge von HTTP/1.1 durch, die der Client der App benutzt.
 * Alles andere wird abgelehnt statt gedeutet, damit Front und CIO nie verschiedener Meinung über Anfang und Ende einer
 * Anfrage sind.
 *
 * Ein Kopf geht erst weiter, wenn er vollständig und zulässig ist. Der Körper wird nur gezählt und ohne Kopie
 * durchgereicht, seine Länge steht allein in `Content-Length`. Weitere Anfragen auf derselben Verbindung, auch ohne
 * Warten auf die Antwort (Pipelining), werden einzeln geprüft. Nach `Connection: close` geht nichts mehr weiter.
 *
 * Eine Instanz gilt für eine Verbindung und ist nicht threadsicher.
 */
internal class RequestGate(
    private val maxHeadBytes: Int = MAX_HEAD_BYTES,
    private val maxHeaderLines: Int = MAX_HEADER_LINES,
) {
    /** Grund der Ablehnung, mit dem Status der Antwort. */
    enum class Refusal(
        val status: Int,
        val reason: String,
    ) {
        MALFORMED(400, "Bad Request"),
        TOO_LARGE(431, "Request Header Fields Too Large"),
    }

    fun interface Sink {
        fun write(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        )
    }

    /** Gesetzt, sobald abgelehnt wurde. Danach geht nichts mehr weiter. */
    var refusal: Refusal? = null
        private set

    /** Zahl der bisher durchgelassenen Köpfe. */
    var requests = 0
        private set

    /** `Content-Length` der zuletzt durchgelassenen Anfrage. */
    var bodyLength = 0L
        private set

    /** So viele Körperbytes dieser Anfrage fehlen noch. */
    var bodyRemaining = 0L
        private set

    private var head = ByteArray(INITIAL_HEAD_BYTES)
    private var headSize = 0
    private var lineStart = 0
    private var headerLines = 0
    private var method: String? = null
    private val seen = HashSet<String>()
    private var declaredLength = 0L
    private var closing = false
    private var done = false

    /** Ein Kopf hat begonnen und ist noch nicht vollständig. */
    val headPending: Boolean get() = !done && headSize > 0

    /** Verarbeitet die nächsten Bytes der Verbindung, in beliebiger Stückelung, und gibt Zulässiges an [sink]. */
    fun feed(
        data: ByteArray,
        offset: Int,
        length: Int,
        sink: Sink,
    ) {
        var position = offset
        val end = offset + length
        while (position < end && !done) {
            if (bodyRemaining > 0) {
                val count = minOf(bodyRemaining, (end - position).toLong()).toInt()
                bodyRemaining -= count
                sink.write(data, position, count)
                position += count
                done = closing && bodyRemaining == 0L
            } else {
                accept(data[position++], sink)
            }
        }
    }

    private fun accept(
        byte: Byte,
        sink: Sink,
    ) {
        if (headSize == maxHeadBytes) return refuse(Refusal.TOO_LARGE)
        if (headSize == head.size) head = head.copyOf(minOf(maxHeadBytes, head.size * 2))
        val afterCr = headSize > 0 && head[headSize - 1] == CR
        head[headSize++] = byte
        when {
            // CR und LF gibt es nur als Paar.
            afterCr != (byte == LF) -> refuse(Refusal.MALFORMED)

            byte == LF -> endOfLine(sink)

            byte == CR || byte == TAB -> Unit

            // Steuerzeichen, DEL und alles außerhalb von ASCII (im Vorzeichen-Byte negativ).
            byte < SPACE || byte == DEL -> refuse(Refusal.MALFORMED)
        }
    }

    private fun endOfLine(sink: Sink) {
        val line = String(head, lineStart, headSize - 2 - lineStart, Charsets.ISO_8859_1)
        lineStart = headSize
        when {
            method == null -> requestLine(line)
            line.isEmpty() -> complete(sink)
            ++headerLines > maxHeaderLines -> refuse(Refusal.TOO_LARGE)
            else -> headerLine(line)
        }
    }

    private fun requestLine(line: String) {
        val parts = line.split(' ')
        if (parts.size != 3 || parts[0] !in METHODS || parts[2] != "HTTP/1.1") return refuse(Refusal.MALFORMED)
        val target = parts[1]
        if (!target.startsWith('/') || '\t' in target) return refuse(Refusal.MALFORMED)
        method = parts[0]
    }

    private fun headerLine(line: String) {
        val colon = line.indexOf(':')
        // Der Name ist ein Token: Damit fallen auch Fortsetzungszeilen und Leerraum vor dem Doppelpunkt weg.
        if (colon <= 0 || !(0 until colon).all { isTokenChar(line[it]) }) return refuse(Refusal.MALFORMED)
        val name = line.substring(0, colon).lowercase()
        val value = line.substring(colon + 1).trim(' ', '\t')
        if (name in REFUSED_HEADERS) return refuse(Refusal.MALFORMED)
        if (name in SINGLE_HEADERS && !seen.add(name)) return refuse(Refusal.MALFORMED)
        if (name == "content-length") {
            if (value.length !in 1..MAX_LENGTH_DIGITS || !value.all { it in '0'..'9' }) {
                return refuse(Refusal.MALFORMED)
            }
            declaredLength = value.toLong()
        }
        if (name == "connection") {
            when (value.lowercase()) {
                "close" -> closing = true
                "keep-alive" -> Unit
                else -> refuse(Refusal.MALFORMED)
            }
        }
    }

    private fun complete(sink: Sink) {
        val hasLength = "content-length" in seen
        if (method in WITH_BODY) {
            if (!hasLength) return refuse(Refusal.MALFORMED)
        } else if (declaredLength != 0L) {
            return refuse(Refusal.MALFORMED)
        }
        requests++
        bodyLength = declaredLength
        bodyRemaining = declaredLength
        val size = headSize
        done = closing && bodyRemaining == 0L
        headSize = 0
        lineStart = 0
        headerLines = 0
        method = null
        seen.clear()
        declaredLength = 0
        sink.write(head, 0, size)
    }

    private fun refuse(reason: Refusal) {
        refusal = reason
        done = true
    }

    private fun isTokenChar(char: Char): Boolean =
        char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in TOKEN_SYMBOLS

    companion object {
        /** Anfragezeile und Header samt Leerzeile. */
        const val MAX_HEAD_BYTES = 32 * 1024
        const val MAX_HEADER_LINES = 100
    }
}
