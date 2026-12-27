package io.github.labushuya.emberlight.netlab.guest

import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WifiScanSecurityTest {
    @Test
    fun capabilityTextMapsToPayloadSecurity() {
        assertEquals(PayloadSecurity.TRANSITION, WifiScanRules.payloadSecurityOf("[RSN-PSK-CCMP][RSN-SAE-CCMP][ESS]"))
        assertEquals(PayloadSecurity.WPA3, WifiScanRules.payloadSecurityOf("[RSN-SAE-CCMP][ESS]"))
        assertEquals(PayloadSecurity.WPA2, WifiScanRules.payloadSecurityOf("[WPA2-PSK-CCMP][ESS]"))
        assertEquals(PayloadSecurity.WPA2, WifiScanRules.payloadSecurityOf("[RSN-PSK-CCMP][ESS]"))
    }

    @Test
    fun unknownOrEnterpriseTextGivesNoSecurity() {
        assertNull(WifiScanRules.payloadSecurityOf("[WPA2-EAP-CCMP][ESS]"))
        assertNull(WifiScanRules.payloadSecurityOf("[ESS]"))
        assertNull(WifiScanRules.payloadSecurityOf("[WEP][ESS]"))
    }

    @Test
    fun onlyFreshTargetCountsForScanSecurity() {
        val stale = TargetScanEntry(frequencyMhz = 2437, capabilities = "[RSN-SAE-CCMP]", ageMs = 120_000)
        assertNull(WifiScanRules.freshPayloadSecurity(ScanReading.Readable(hasFresh = true, targets = listOf(stale))))
        assertNull(WifiScanRules.freshPayloadSecurity(ScanReading.NotReadable("Berechtigung fehlt")))
        val fresh = TargetScanEntry(frequencyMhz = 2437, capabilities = "[RSN-SAE-CCMP]", ageMs = 3_000)
        assertEquals(
            PayloadSecurity.WPA3,
            WifiScanRules.freshPayloadSecurity(ScanReading.Readable(hasFresh = true, targets = listOf(fresh))),
        )
    }
}
