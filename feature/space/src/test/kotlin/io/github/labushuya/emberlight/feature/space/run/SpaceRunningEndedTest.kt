package io.github.labushuya.emberlight.feature.space.run

import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nach dem Beenden in der Ansicht des laufenden Space öffnet das Detail des beendeten Space (Entscheidung Nachtrag, Punkt 3). */
class SpaceRunningEndedTest {
    @Test
    fun endingInThisViewOpensTheDetailOnceTheSpaceIsEnded() {
        assertTrue(endedOpensDetail(endRequested = true, status = SpaceStatus.ENDED))
    }

    @Test
    fun aRunningSpaceDoesNotOpenTheDetail() {
        assertFalse(endedOpensDetail(endRequested = true, status = SpaceStatus.ACTIVE))
    }

    @Test
    fun anAlreadyEndedSpaceOpenedWithoutEndingStaysHere() {
        assertFalse(endedOpensDetail(endRequested = false, status = SpaceStatus.ENDED))
    }

    @Test
    fun noRecordDoesNotOpenTheDetail() {
        assertFalse(endedOpensDetail(endRequested = true, status = null))
    }
}
