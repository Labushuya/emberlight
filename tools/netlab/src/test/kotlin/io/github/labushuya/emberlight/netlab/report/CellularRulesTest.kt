package io.github.labushuya.emberlight.netlab.report

import kotlin.test.Test
import kotlin.test.assertEquals

class CellularRulesTest {
    @Test
    fun missingSimIsNoSimEvenIfANetworkWasValidated() {
        assertEquals(CellularState.NO_SIM, CellularRules.stateOf(simPresent = false, validated = true))
        assertEquals(CellularState.NO_SIM, CellularRules.stateOf(simPresent = false, validated = false))
    }

    @Test
    fun validatedNetworkIsAvailable() {
        assertEquals(CellularState.AVAILABLE, CellularRules.stateOf(simPresent = true, validated = true))
    }

    @Test
    fun unvalidatedNetworkIsFailedWithSimPresent() {
        assertEquals(CellularState.FAILED, CellularRules.stateOf(simPresent = true, validated = false))
    }

    @Test
    fun unknownSimStateIsNeverTakenForNoSim() {
        assertEquals(CellularState.AVAILABLE, CellularRules.stateOf(simPresent = null, validated = true))
        assertEquals(CellularState.FAILED, CellularRules.stateOf(simPresent = null, validated = false))
    }

    @Test
    fun summaryNamesTheThreeStates() {
        val none = CellularSample(CellularPhase.BEFORE, CellularState.NO_SIM, millis = null, reason = null)
        val available = CellularSample(CellularPhase.DURING, CellularState.AVAILABLE, millis = 850, reason = null)
        val failed =
            CellularSample(
                CellularPhase.AFTER,
                CellularState.FAILED,
                millis = null,
                reason = "Android stellt kein Mobilfunknetz bereit",
            )
        assertEquals("keine SIM", CellularRules.summary(none))
        assertEquals("verfügbar, von Android nach 850 ms validiert", CellularRules.summary(available))
        assertEquals("ausgefallen (Android stellt kein Mobilfunknetz bereit)", CellularRules.summary(failed))
    }
}
