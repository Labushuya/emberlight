package io.github.labushuya.emberlight.netlab

import io.github.labushuya.emberlight.netlab.guest.ConnectPlan
import io.github.labushuya.emberlight.netlab.guest.SecurityChoice
import io.github.labushuya.emberlight.netlab.report.ConnectOutcome
import io.github.labushuya.emberlight.netlab.report.ErrorKind
import io.github.labushuya.emberlight.netlab.report.GuestRun
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuestRulesTest {
    private val ok = ConnectOutcome(ok = true, millis = 100, error = ErrorKind.NONE, reason = null)
    private val oldRun = GuestRun(ok, emptyList(), null, null, emptyList(), vpnActive = false)
    private val connected = NetlabUiState(guestConnected = true, guestConnect = ok, guestRun = oldRun)

    @Test
    fun lossChangesTheVisibleStateAndMarksARunningMeasurement() {
        val after = GuestRules.afterLoss(connected.copy(busy = true), emptyList(), testsRunning = true)
        assertFalse(after.guestConnected)
        assertFalse(after.busy)
        assertTrue(after.guestLost)
        assertTrue(after.guestRun!!.aborted)
    }

    @Test
    fun lossKeepsFinishedResults() {
        val after = GuestRules.afterLoss(connected, emptyList(), testsRunning = false)
        assertEquals(oldRun, after.guestRun)
    }

    @Test
    fun newConnectDropsOldResults() {
        val plan = ConnectPlan.of(SecurityChoice.AUTO, 60, null, null, 34)
        val after = GuestRules.startConnect(connected.copy(guestLost = true), plan)
        assertNull(after.guestRun)
        assertNull(after.guestConnect)
        assertFalse(after.guestLost)
        assertTrue(after.busy)
    }
}
