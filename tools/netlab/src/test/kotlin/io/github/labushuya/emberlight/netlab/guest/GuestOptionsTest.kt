package io.github.labushuya.emberlight.netlab.guest

import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.report.AbortReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuestOptionsTest {
    private val android10 = 29
    private val android14 = 34

    @Test
    fun autoFollowsCodeWpa3() {
        val plan = ConnectPlan.of(SecurityChoice.AUTO, 60, PayloadSecurity.WPA3, null, android14)
        assertEquals(RequestedSecurity.WPA3, plan.requested)
    }

    @Test
    fun autoUsesWpa3SaeOnTransitionOnlyOnAndroid10() {
        assertEquals(
            RequestedSecurity.WPA3,
            ConnectPlan.of(SecurityChoice.AUTO, 60, PayloadSecurity.TRANSITION, null, android10).requested,
        )
        assertEquals(
            RequestedSecurity.WPA2,
            ConnectPlan.of(SecurityChoice.AUTO, 60, PayloadSecurity.TRANSITION, null, android14).requested,
        )
    }

    @Test
    fun autoWithoutCodeInfoUsesWpa2AsBefore() {
        assertEquals(RequestedSecurity.WPA2, ConnectPlan.of(SecurityChoice.AUTO, 60, null, null, android10).requested)
        assertEquals(RequestedSecurity.WPA2, ConnectPlan.of(SecurityChoice.AUTO, 60, null, null, android14).requested)
    }

    @Test
    fun autoWpa2CodeStaysWpa2OnEveryApi() {
        assertEquals(
            RequestedSecurity.WPA2,
            ConnectPlan.of(SecurityChoice.AUTO, 60, PayloadSecurity.WPA2, null, android10).requested,
        )
    }

    @Test
    fun freshScanOverridesCodeSecurity() {
        // Der Scan zeigt WPA2, der Code behauptet WPA3: der Scan gewinnt.
        assertEquals(
            RequestedSecurity.WPA2,
            ConnectPlan.of(SecurityChoice.AUTO, 60, PayloadSecurity.WPA3, PayloadSecurity.WPA2, android10).requested,
        )
        // Der Scan zeigt den Übergang, der Code sagt WPA2: auf Android 10 jetzt WPA3.
        assertEquals(
            RequestedSecurity.WPA3,
            ConnectPlan
                .of(SecurityChoice.AUTO, 60, PayloadSecurity.WPA2, PayloadSecurity.TRANSITION, android10)
                .requested,
        )
    }

    @Test
    fun explicitChoiceWinsOverCodeAndScan() {
        assertEquals(
            RequestedSecurity.WPA3,
            ConnectPlan.of(SecurityChoice.WPA3, 60, PayloadSecurity.WPA2, PayloadSecurity.WPA2, android14).requested,
        )
        assertEquals(
            RequestedSecurity.WPA2,
            ConnectPlan.of(SecurityChoice.WPA2, 60, PayloadSecurity.WPA3, PayloadSecurity.WPA3, android10).requested,
        )
    }

    @Test
    fun unsupportedSaeIsReportedBeforeConnecting() {
        val wpa3 = ConnectPlan.of(SecurityChoice.WPA3, 60, null, null, android10)
        assertTrue(wpa3.unsupportedReason(saeSupported = false)!!.contains("WPA3-SAE"))
        assertNull(wpa3.unsupportedReason(saeSupported = true))
        val wpa2 = ConnectPlan.of(SecurityChoice.WPA2, 60, null, null, android10)
        assertNull(wpa2.unsupportedReason(saeSupported = false))
    }

    @Test
    fun defaultTimeoutIsSixtySeconds() {
        assertEquals(60, GuestOptions.DEFAULT_TIMEOUT_SECONDS)
    }

    @Test
    fun timeoutOptionsAreThirtySixtyAndOneTwenty() {
        assertEquals(listOf(30, 60, 120), GuestOptions.TIMEOUT_OPTIONS_SECONDS)
        assertTrue(GuestOptions.isAllowedTimeout(60))
        assertFalse(GuestOptions.isAllowedTimeout(45))
        assertFalse(GuestOptions.isAllowedTimeout(0))
    }

    @Test
    fun describeNamesChoiceRequestCodeInfoAndLimit() {
        val text = ConnectPlan.of(SecurityChoice.AUTO, 60, PayloadSecurity.TRANSITION, null, android14).describe()
        assertEquals(
            "Verschlüsselung Automatisch, angefragt WPA2, Angabe im Code WPA2/WPA3-Übergang, Zeitlimit 60 s",
            text,
        )
    }

    @Test
    fun describeMarksMissingCodeInfo() {
        val text = ConnectPlan.of(SecurityChoice.WPA3, 120, null, null, android14).describe()
        assertEquals("Verschlüsselung WPA3, angefragt WPA3, Angabe im Code fehlt, Zeitlimit 120 s", text)
    }

    @Test
    fun describeNamesScanWhenPresent() {
        val text =
            ConnectPlan
                .of(
                    SecurityChoice.AUTO,
                    60,
                    PayloadSecurity.WPA2,
                    PayloadSecurity.WPA3,
                    android10,
                ).describe()
        assertEquals(
            "Verschlüsselung Automatisch, angefragt WPA3, Angabe im Code WPA2, Scan WPA3, Zeitlimit 60 s",
            text,
        )
    }

    @Test
    fun abortNearTheLimitCountsAsTimeout() {
        assertEquals(AbortReason.TIMEOUT, GuestOptions.abortFor(elapsedMs = 30_000, limitMs = 30_000))
        assertEquals(AbortReason.TIMEOUT, GuestOptions.abortFor(elapsedMs = 29_500, limitMs = 30_000))
    }

    @Test
    fun earlyAbortIsNotClaimedAsRefusal() {
        assertEquals(AbortReason.EARLY_UNAVAILABLE, GuestOptions.abortFor(elapsedMs = 4_000, limitMs = 30_000))
    }
}
