package io.github.labushuya.emberlight.netlab

import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.report.TimelineEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HostStopRulesTest {
    @Test
    fun systemStopClearsCodeAndQrAndSetsNotice() {
        val payload = JoinPayload("ssid", "passphrase1", "192.168.1.1", 8787, "token-0123456789abcdef")
        val running =
            NetlabUiState(
                hostActive = true,
                hostPayload = payload,
                hostWifiQr = "WIFI:S:ssid;",
                hostBrowserUrl = "http://192.168.1.1:8787/browser",
            )
        val timeline = listOf(TimelineEvent(1_000, "Hotspot durch das System beendet"))
        val after = HostStopRules.afterSystemStop(running, timeline)
        assertFalse(after.hostActive)
        assertTrue(after.hostStoppedBySystem)
        assertNull(after.hostPayload)
        assertNull(after.hostWifiQr)
        assertNull(after.hostBrowserUrl)
        assertEquals(timeline, after.hostTimeline)
    }
}
