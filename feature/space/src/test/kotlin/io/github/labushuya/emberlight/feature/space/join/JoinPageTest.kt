package io.github.labushuya.emberlight.feature.space.join

import io.github.labushuya.emberlight.share.client.GuestEnd
import io.github.labushuya.emberlight.share.client.GuestProblem
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Welche Seite der Beitritt zeigt. */
class JoinPageTest {
    private val invitation =
        ScanResult.Invitation(
            GuestTarget("n", "p", WifiSecurity.WPA2, "192.168.43.1", 4443, "ab", "g", "Grillabend"),
            0,
        )
    private val joined = GuestState.Joined("Grillabend")
    private val rescan = GuestState.Failed("Grillabend", GuestProblem.SCAN_AGAIN, admitted = true, canRetry = false)

    @Test
    fun withoutAnythingThereIsTheCamera() {
        assertEquals(JoinPage.Scanner, joinPage(GuestState.Idle, null, wantsScan = false, hostBusy = false))
    }

    @Test
    fun aRunningSessionComesFirst() {
        for (state in listOf(joined, GuestState.Waiting("G"), GuestState.Ended("G", GuestEnd.REMOVED))) {
            assertEquals(JoinPage.Session(state), joinPage(state, invitation, wantsScan = true, hostBusy = true))
        }
    }

    @Test
    fun anOwnSpaceBlocksBeforeTheCameraOpens() {
        assertEquals(JoinPage.HostActive, joinPage(GuestState.Idle, null, wantsScan = false, hostBusy = true))
        assertEquals(JoinPage.HostActive, joinPage(GuestState.Idle, invitation, wantsScan = false, hostBusy = true))
    }

    @Test
    fun aScannedCodeShowsPreviewOrProblem() {
        assertTrue(joinPage(GuestState.Idle, invitation, false, false) is JoinPage.Preview)
        assertEquals(
            JoinPage.Problem(ScanResult.Legacy),
            joinPage(GuestState.Idle, ScanResult.Legacy, false, false),
        )
    }

    @Test
    fun aMemberWhoIsNotConnectedCanScanAgain() {
        assertEquals(JoinPage.Session(rescan), joinPage(rescan, null, wantsScan = false, hostBusy = false))
        assertEquals(JoinPage.Scanner, joinPage(rescan, null, wantsScan = true, hostBusy = false))
    }
}
