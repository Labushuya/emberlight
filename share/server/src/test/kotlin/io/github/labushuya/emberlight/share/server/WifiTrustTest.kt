package io.github.labushuya.emberlight.share.server

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress

/** Entscheidung über das vorhandene WLAN und das Merken (ADR 0028). */
@RunWith(RobolectricTestRunner::class)
class WifiTrustTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("wifi-trust-test", Context.MODE_PRIVATE)
    private val home =
        WifiAddress(
            ipv4 = "192.168.178.20",
            prefixLength = 24,
            gateway = "192.168.178.1",
            connection = 1,
            security = WifiSecurity.PROTECTED,
            routerId = "fe80::1a2b:3cff:fe4d:5e6f",
        )
    private val ask = WifiVerdict.Ask(securityUnknown = false)

    @Test
    fun everySecurityTypeIsMapped() {
        val open = listOf(0, 10)
        val protectedTypes = listOf(2, 3, 4, 5, 7, 8, 9, 11, 12, 13)
        open.forEach { assertEquals(WifiSecurity.OPEN, wifiSecurityOf(it)) }
        protectedTypes.forEach { assertEquals(WifiSecurity.PROTECTED, wifiSecurityOf(it)) }
        assertEquals(WifiSecurity.WEP, wifiSecurityOf(1))
        assertEquals(WifiSecurity.OWE, wifiSecurityOf(6))
        assertEquals(WifiSecurity.UNKNOWN, wifiSecurityOf(-1))
        assertEquals(WifiSecurity.UNKNOWN, wifiSecurityOf(99))
    }

    @Test
    fun withoutAPasswordNothingHelps() {
        for (security in listOf(WifiSecurity.OPEN, WifiSecurity.OWE, WifiSecurity.WEP)) {
            assertEquals(WifiVerdict.Blocked, decideWifi(security, connectionApproved = true, routerRemembered = true))
            val trust = PrefsWifiTrust(prefs)
            trust.approve(home.copy(security = security))
            assertFalse(trust.hasRemembered())
        }
    }

    @Test
    fun anUnknownSecurityAsksWithTheHintAndIsNeverAllowedSilently() {
        val unknown = home.copy(security = WifiSecurity.UNKNOWN)
        val trust = PrefsWifiTrust(prefs)

        assertEquals(WifiVerdict.Ask(securityUnknown = true), trust.verdict(unknown))
        trust.approve(unknown)
        assertEquals(WifiVerdict.Allowed, trust.verdict(unknown))
    }

    @Test
    fun aConfirmedWifiIsRememberedAcrossConnectionsAndProcesses() {
        PrefsWifiTrust(prefs).approve(home)

        val later = home.copy(connection = 2, ipv4 = "192.168.178.55")
        assertEquals(WifiVerdict.Allowed, PrefsWifiTrust(prefs).verdict(later))
    }

    @Test
    fun anUnansweredOrRefusedWifiIsAskedAgain() {
        val trust = PrefsWifiTrust(prefs)

        assertEquals(ask, trust.verdict(home))
        assertEquals(ask, trust.verdict(home))
        assertFalse(trust.hasRemembered())
    }

    @Test
    fun anotherRouterWithTheSameAddressRangeIsNotRemembered() {
        PrefsWifiTrust(prefs).approve(home)

        val cafe = home.copy(connection = 2, routerId = "fe80::1a2b:3cff:fe4d:9999")
        assertEquals(ask, PrefsWifiTrust(prefs).verdict(cafe))
    }

    @Test
    fun withoutARouterFeatureTheAnswerHoldsForThisConnectionOnly() {
        val plain = home.copy(routerId = null)
        val trust = PrefsWifiTrust(prefs)
        trust.approve(plain)

        assertEquals(WifiVerdict.Allowed, trust.verdict(plain))
        assertEquals(ask, trust.verdict(plain.copy(connection = 2)))
        assertEquals(ask, PrefsWifiTrust(prefs).verdict(plain))
        assertFalse(trust.hasRemembered())
    }

    @Test
    fun aRouterFeatureArrivingLaterOnTheApprovedConnectionIsRemembered() {
        val trust = PrefsWifiTrust(prefs)
        trust.approve(home.copy(routerId = null))

        assertEquals(WifiVerdict.Allowed, trust.verdict(home))
        assertEquals(WifiVerdict.Allowed, PrefsWifiTrust(prefs).verdict(home.copy(connection = 5)))
    }

    @Test
    fun forgettingAsksAgain() {
        val trust = PrefsWifiTrust(prefs)
        trust.approve(home)
        trust.forgetAll()

        assertFalse(trust.hasRemembered())
        assertEquals(ask, trust.verdict(home))
    }

    @Test
    fun onlySaltedHashesAreStored() {
        PrefsWifiTrust(prefs).approve(home)

        val stored = prefs.all.values.joinToString()
        assertFalse(stored.contains("192.168"))
        assertFalse(stored.contains("fe80"))
        assertNotNull(prefs.getString("salt", null))
        assertTrue(prefs.getStringSet("routers", null)!!.single().matches(Regex("[0-9a-f]{64}")))
        assertFalse(home.toString().contains("fe80"))
    }

    @Test
    fun onlyADistinctiveLinkLocalGatewayIdentifiesARouter() {
        fun id(vararg gateways: String) = routerIdOf(gateways.map(InetAddress::getByName))

        assertNotNull(id("fe80::1a2b:3cff:fe4d:5e6f"))
        assertNotNull(id("fe80::9c41:7be2:d05a:13f8"))
        // Auf vielen Routern gleich.
        assertNull(id("fe80::1"))
        assertNull(id("fe80::a:1"))
        assertNull(id("fe80::200:5eff:fe00:101"))
        assertNull(id("fe80::200:cff:fe07:ac01"))
        // Kein IPv6, keine Link-Local-Adresse.
        assertNull(id("192.168.178.1"))
        assertNull(id("fd00::1a2b:3cff:fe4d:5e6f"))
        assertNull(id())
    }
}
