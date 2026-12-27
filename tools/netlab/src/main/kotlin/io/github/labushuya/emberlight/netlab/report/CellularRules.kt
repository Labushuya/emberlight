package io.github.labushuya.emberlight.netlab.report

/**
 * Trennt den Mobilfunk-Zustand in drei Fälle: keine SIM, verfügbar, ausgefallen. Reine Funktion.
 *
 * Eine fehlende SIM ist nur dann belegt, wenn Android sie ausdrücklich meldet. Ein unbekannter SIM-Status (`null`)
 * ergibt nie „keine SIM“, dann zählt allein das Ergebnis der Netzanforderung.
 */
object CellularRules {
    fun stateOf(
        simPresent: Boolean?,
        validated: Boolean,
    ): CellularState =
        when {
            simPresent == false -> CellularState.NO_SIM
            validated -> CellularState.AVAILABLE
            else -> CellularState.FAILED
        }

    /** Ein Satz für Log und Bericht, z. B. „verfügbar, von Android nach 850 ms validiert“. */
    fun summary(sample: CellularSample): String =
        when (sample.state) {
            CellularState.NO_SIM -> {
                "keine SIM"
            }

            CellularState.AVAILABLE -> {
                "verfügbar" +
                    (sample.millis?.let { ", von Android nach $it ms validiert" } ?: "")
            }

            CellularState.FAILED -> {
                "ausgefallen" + (sample.reason?.let { " ($it)" } ?: "")
            }
        }
}
