package io.github.labushuya.emberlight.share.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HotspotAddressPickerTest {
    private val station = InterfaceAddress4("wlan0", "192.168.1.20", 24)

    private fun pick(
        now: List<InterfaceAddress4>,
        before: List<InterfaceAddress4> = listOf(station),
        internet: Set<String> = emptySet(),
    ) = HotspotAddressPicker.pick(before, now, internet)?.ipv4

    @Test
    fun theNewHotspotInterfaceWins() {
        assertEquals("192.168.43.1", pick(listOf(station, InterfaceAddress4("ap0", "192.168.43.1", 24))))
    }

    @Test
    fun theForeignWifiIsNeverChosen() {
        assertNull(pick(listOf(station)))
        assertNull(pick(listOf(station), before = emptyList(), internet = setOf(station.ipv4)))
    }

    @Test
    fun aNewAddressOnWlanCountsWhenTheStationWasReplaced() {
        assertEquals("192.168.49.1", pick(listOf(InterfaceAddress4("wlan0", "192.168.49.1", 24))))
    }

    @Test
    fun cellularVpnAndPublicAddressesAreIgnored() {
        val now =
            listOf(
                InterfaceAddress4("rmnet0", "10.1.2.3", 30),
                InterfaceAddress4("tun0", "10.8.0.2", 24),
                InterfaceAddress4("ap0", "100.64.0.1", 24),
            )

        assertNull(pick(now))
    }
}
