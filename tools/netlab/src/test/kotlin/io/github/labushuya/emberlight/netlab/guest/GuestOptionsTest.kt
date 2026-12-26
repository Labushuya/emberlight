package io.github.labushuya.emberlight.netlab.guest

import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.report.AbortReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuestOptionsTest {
    @Test
    fun autoFollowsCodeWpa3() {
        val plan = ConnectPlan.of(SecurityChoice.AUTO, 30, PayloadSecurity.WPA3)
        assertEquals(RequestedSecurity.WPA3, plan.requested)
    }

    @Test
    fun autoKeepsTransitionOnWpa2() {
        val plan = ConnectPlan.of(SecurityChoice.AUTO, 30, PayloadSecurity.TRANSITION)
        assertEquals(RequestedSecurity.WPA2, plan.requested)
    }

    @Test
    fun autoWithoutCodeInfoUsesWpa2AsBefore() {
        val plan = ConnectPlan.of(SecurityChoice.AUTO, 30, null)
        assertEquals(RequestedSecurity.WPA2, plan.requested)
    }

    @Test
    fun explicitChoiceWinsOverCodeInfo() {
        assertEquals(
            RequestedSecurity.WPA3,
            ConnectPlan.of(SecurityChoice.WPA3, 30, PayloadSecurity.WPA2).requested,
        )
        assertEquals(
            RequestedSecurity.WPA2,
            ConnectPlan.of(SecurityChoice.WPA2, 30, PayloadSecurity.WPA3).requested,
        )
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
        val text = ConnectPlan.of(SecurityChoice.AUTO, 60, PayloadSecurity.TRANSITION).describe()
        assertEquals(
            "Verschlüsselung Automatisch, angefragt WPA2, Angabe im Code WPA2/WPA3-Übergang, Zeitlimit 60 s",
            text,
        )
    }

    @Test
    fun describeMarksMissingCodeInfo() {
        val text = ConnectPlan.of(SecurityChoice.WPA3, 120, null).describe()
        assertEquals("Verschlüsselung WPA3, angefragt WPA3, Angabe im Code fehlt, Zeitlimit 120 s", text)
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
