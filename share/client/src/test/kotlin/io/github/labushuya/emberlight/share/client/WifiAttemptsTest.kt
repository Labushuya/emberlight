package io.github.labushuya.emberlight.share.client

import org.junit.Assert.assertEquals
import org.junit.Test

private const val WPA3 = true
private const val WPA2 = false

/** Reihenfolge der Verschlüsselung je Android-Version und Angabe im QR-Code. */
class WifiAttemptsTest {
    private fun attempts(
        security: WifiSecurity,
        sdk: Int,
        wpa3Supported: Boolean = true,
    ) = wifiAttempts(security, sdk, wpa3Supported)

    @Test
    fun transitionStartsWithWpa3TwiceOnAndroid10() {
        assertEquals(listOf(WPA3, WPA3, WPA2), attempts(WifiSecurity.TRANSITION, 29))
    }

    @Test
    fun transitionStartsWithWpa2TwiceFromAndroid11() {
        assertEquals(listOf(WPA2, WPA2, WPA3), attempts(WifiSecurity.TRANSITION, 30))
        assertEquals(listOf(WPA2, WPA2, WPA3), attempts(WifiSecurity.TRANSITION, 37))
    }

    @Test
    fun pureWpa3AndWpa2HaveOneWay() {
        for (sdk in listOf(29, 30, 37)) {
            assertEquals(listOf(WPA3), attempts(WifiSecurity.WPA3, sdk))
            assertEquals(listOf(WPA2), attempts(WifiSecurity.WPA2, sdk))
        }
    }

    @Test
    fun anUnknownKindStartsWithWpa2() {
        assertEquals(listOf(WPA2, WPA3), attempts(WifiSecurity.UNKNOWN, 29))
        assertEquals(listOf(WPA2, WPA3), attempts(WifiSecurity.UNKNOWN, 34))
    }

    @Test
    fun aDeviceWithoutWpa3NeverAsksForIt() {
        assertEquals(listOf(WPA2), attempts(WifiSecurity.TRANSITION, 29, wpa3Supported = false))
        assertEquals(emptyList<Boolean>(), attempts(WifiSecurity.WPA3, 34, wpa3Supported = false))
    }
}
