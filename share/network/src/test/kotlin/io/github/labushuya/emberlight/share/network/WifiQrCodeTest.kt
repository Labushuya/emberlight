package io.github.labushuya.emberlight.share.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WifiQrCodeTest {
    @Test
    fun plainValuesUseTheCommonFormat() {
        val code = WifiQrCode.of(HotspotCredentials("Testnetz", "geheim123", HotspotEncryption.WPA2))

        assertEquals("WIFI:T:WPA;S:Testnetz;P:geheim123;;", code)
    }

    @Test
    fun specialCharactersAreEscaped() {
        val code = WifiQrCode.of(HotspotCredentials("a;b:c", "p\\q,r\"s;", HotspotEncryption.UNKNOWN))

        assertEquals("WIFI:T:WPA;S:a\\;b\\:c;P:p\\\\q\\,r\\\"s\\;;;", code)
    }

    @Test
    fun onlyPureWpa3IsMarkedAsSae() {
        fun typeOf(encryption: HotspotEncryption) =
            WifiQrCode.of(HotspotCredentials("x", "12345678", encryption)).substringBefore(";S:")

        assertEquals("WIFI:T:SAE", typeOf(HotspotEncryption.WPA3))
        assertEquals("WIFI:T:WPA", typeOf(HotspotEncryption.WPA2_WPA3))
    }

    @Test
    fun credentialsNeverShowTheirValues() {
        val state =
            HotspotState.Running(
                HotspotCredentials("Testnetz", "geheim123", HotspotEncryption.WPA2),
                HotspotAddress("ap0", "192.168.43.1", 24),
            )

        assertFalse(state.toString().contains("geheim123"))
        assertFalse(state.toString().contains("Testnetz"))
    }
}
