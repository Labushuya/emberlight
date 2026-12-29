package io.github.labushuya.emberlight.share.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Eigene Grenze für Medien-Streams und Downloads (ADR 0019): vier gleichzeitig, getrennt von den Anfrage-Plätzen. */
class ServerGatesMediaTest {
    @Test
    fun fourMediaSlotsThenBusyUntilOneIsReleased() {
        val gates = ServerGates()
        repeat(ServerGates.MEDIA_LIMIT) { assertTrue(gates.tryEnterMedia()) }

        assertFalse(gates.tryEnterMedia())
        gates.leaveMedia()
        assertTrue(gates.tryEnterMedia())
    }

    @Test
    fun mediaSlotsAreSeparateFromRequestSlots() {
        val gates = ServerGates(requestLimit = 1)
        repeat(ServerGates.MEDIA_LIMIT) { assertTrue(gates.tryEnterMedia()) }

        assertTrue(gates.tryEnterRequest())
        assertFalse(gates.tryEnterRequest())
    }

    @Test
    fun inviteRequestsAreLimitedPerAddressAndInTotalAndFreedOnLeave() {
        val gates = ServerGates()
        repeat(ServerGates.INVITES_PER_ADDRESS) { assertTrue(gates.tryEnterInvite("a")) }
        assertFalse(gates.tryEnterInvite("a"))
        var others = ServerGates.INVITE_LIMIT - ServerGates.INVITES_PER_ADDRESS
        while (others > 0) assertTrue(gates.tryEnterInvite("b${others--}"))
        assertFalse(gates.tryEnterInvite("c"))

        gates.leaveInvite("a")

        assertTrue(gates.tryEnterInvite("c"))
    }
}
