package io.github.labushuya.emberlight.share.client

private const val CAPACITY = 400

/**
 * Schalter für [GuestTrace]. Nur der Debug-Einstieg (`src/devtools`) stellt ihn bereit, im Release fehlt er und es wird
 * nichts aufgezeichnet.
 */
class GuestTraceSwitch

/**
 * Ringspeicher mit den Zeitpunkten der WLAN-Anfragen, nur im Arbeitsspeicher. Gelesen wird er allein vom Debug-Einstieg
 * (`src/devtools`). Einträge nennen nie Netznamen, Adressen, Namen oder Geheimnisse. Ohne [recording] bleibt er leer,
 * und auch [surroundings] wird nicht gefragt.
 */
class GuestTrace(
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val surroundings: () -> String = { "" },
    private val recording: Boolean = true,
) {
    data class Entry(
        val atMillis: Long,
        val text: String,
    )

    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun record(event: String) {
        if (!recording) return
        if (entries.size == CAPACITY) entries.removeFirst()
        entries.addLast(Entry(nowMillis(), "$event ${surroundings()}".trim()))
    }

    @Synchronized
    fun entries(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()
}
