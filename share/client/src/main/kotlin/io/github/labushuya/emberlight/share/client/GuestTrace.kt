package io.github.labushuya.emberlight.share.client

private const val CAPACITY = 400

/**
 * Ringspeicher mit den Zeitpunkten der WLAN-Anfragen, nur im Arbeitsspeicher. Gelesen wird er allein vom Debug-Einstieg
 * (`src/devtools`). Einträge nennen nie Netznamen, Adressen, Namen oder Geheimnisse.
 */
class GuestTrace(
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val surroundings: () -> String = { "" },
) {
    data class Entry(
        val atMillis: Long,
        val text: String,
    )

    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun record(event: String) {
        if (entries.size == CAPACITY) entries.removeFirst()
        entries.addLast(Entry(nowMillis(), "$event ${surroundings()}".trim()))
    }

    @Synchronized
    fun entries(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()
}
