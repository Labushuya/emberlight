package io.github.labushuya.emberlight.netlab.guest

import io.github.labushuya.emberlight.netlab.report.VisibilityState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TargetVisibilityTest {
    private val fresh = 5_000L
    private val stale = 120_000L

    private fun entry(
        frequency: Int,
        capabilities: String,
        age: Long = fresh,
    ) = TargetScanEntry(frequencyMhz = frequency, capabilities = capabilities, ageMs = age)

    @Test
    fun bandIsReadFromFrequency() {
        assertEquals("2,4 GHz", WifiScanRules.bandOf(2437))
        assertEquals("5 GHz", WifiScanRules.bandOf(5180))
        assertEquals("6 GHz", WifiScanRules.bandOf(6115))
        assertNull(WifiScanRules.bandOf(1000))
    }

    @Test
    fun securityNamesTheTransitionApartFromPureWpa3() {
        assertEquals("WPA2/WPA3-Übergang", WifiScanRules.securityOf("[RSN-PSK-CCMP][RSN-SAE-CCMP][ESS]"))
        assertEquals("WPA3", WifiScanRules.securityOf("[RSN-SAE-CCMP][ESS]"))
        assertEquals("WPA2", WifiScanRules.securityOf("[WPA2-PSK-CCMP][ESS]"))
        assertEquals("Enterprise (EAP)", WifiScanRules.securityOf("[WPA2-EAP-CCMP][ESS]"))
        assertEquals("OWE", WifiScanRules.securityOf("[RSN-OWE-CCMP][ESS]"))
        assertEquals("WPA", WifiScanRules.securityOf("[WPA-PSK-TKIP][ESS]"))
        assertEquals("WEP", WifiScanRules.securityOf("[WEP][ESS]"))
        assertEquals("offen", WifiScanRules.securityOf("[ESS]"))
    }

    @Test
    fun visibleTargetReportsFirstSeenBandAndSecurity() {
        val tracker = TargetVisibilityTracker()
        tracker.onReading(
            ScanReading.Readable(hasFresh = true, targets = listOf(entry(5180, "[RSN-PSK][RSN-SAE]"))),
            elapsedMs = 4_000,
        )
        val result = tracker.result(observedMs = 10_000)
        assertEquals(VisibilityState.VISIBLE, result.state)
        assertEquals(4_000L, result.firstSeenMs)
        assertEquals("5 GHz", result.band)
        assertEquals("WPA2/WPA3-Übergang", result.security)
        assertEquals("ja, nach 4 s, Band 5 GHz, Verschlüsselung WPA2/WPA3-Übergang", WifiScanRules.summary(result))
    }

    @Test
    fun firstObservationStaysTheFirstSeenTime() {
        val tracker = TargetVisibilityTracker()
        val target = ScanReading.Readable(hasFresh = true, targets = listOf(entry(2437, "[WPA2-PSK][ESS]")))
        tracker.onReading(ScanReading.Readable(hasFresh = true, targets = emptyList()), elapsedMs = 3_000)
        tracker.onReading(target, elapsedMs = 6_000)
        tracker.onReading(target, elapsedMs = 9_000)
        assertEquals(6_000L, tracker.result(observedMs = 12_000).firstSeenMs)
    }

    @Test
    fun freshScanWithoutTargetIsNotVisible() {
        val tracker = TargetVisibilityTracker()
        tracker.onReading(ScanReading.Readable(hasFresh = true, targets = emptyList()), elapsedMs = 3_000)
        val result = tracker.result(observedMs = 10_000)
        assertEquals(VisibilityState.NOT_VISIBLE, result.state)
        assertEquals("nein, 10 s beobachtet", WifiScanRules.summary(result))
    }

    @Test
    fun staleTargetEntryDoesNotCountAsVisible() {
        val tracker = TargetVisibilityTracker()
        tracker.onReading(
            ScanReading.Readable(hasFresh = true, targets = listOf(entry(2437, "[WPA2-PSK][ESS]", age = stale))),
            elapsedMs = 3_000,
        )
        assertEquals(VisibilityState.NOT_VISIBLE, tracker.result(observedMs = 10_000).state)
    }

    @Test
    fun onlyStaleScanResultsGiveNotEvaluable() {
        val tracker = TargetVisibilityTracker()
        tracker.onReading(ScanReading.Readable(hasFresh = false, targets = emptyList()), elapsedMs = 3_000)
        val result = tracker.result(observedMs = 10_000)
        assertEquals(VisibilityState.NOT_EVALUABLE, result.state)
        assertEquals(WifiScanRules.NO_FRESH_RESULTS, result.reason)
    }

    @Test
    fun missingPermissionIsReportedAsNotEvaluable() {
        val tracker = TargetVisibilityTracker()
        tracker.onReading(ScanReading.NotReadable("Berechtigung fehlt"), elapsedMs = 3_000)
        val result = tracker.result(observedMs = 10_000)
        assertEquals(VisibilityState.NOT_EVALUABLE, result.state)
        assertEquals("nicht auswertbar, Berechtigung fehlt", WifiScanRules.summary(result))
    }

    @Test
    fun readableScanIsNotTurnedIntoNotEvaluableByLaterFailure() {
        val tracker = TargetVisibilityTracker()
        tracker.onReading(ScanReading.Readable(hasFresh = true, targets = emptyList()), elapsedMs = 3_000)
        tracker.onReading(ScanReading.NotReadable("WLAN ist aus"), elapsedMs = 6_000)
        assertEquals(VisibilityState.NOT_VISIBLE, tracker.result(observedMs = 10_000).state)
    }
}
