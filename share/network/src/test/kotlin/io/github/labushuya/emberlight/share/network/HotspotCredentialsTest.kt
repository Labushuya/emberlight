package io.github.labushuya.emberlight.share.network

import org.junit.Assert.assertFalse
import org.junit.Test

class HotspotCredentialsTest {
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
