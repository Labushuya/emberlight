package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ParticipantId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Eigene Grenze für Medien-Streams und Downloads (ADR 0019): vier gleichzeitig, getrennt von den Anfrage-Plätzen. */
class ServerGatesMediaTest {
    @Test
    fun fourMediaSlotsThenBusyUntilOneIsReleased() {
        val gates = ServerGates()
        val people = List(ServerGates.MEDIA_LIMIT + 1) { ParticipantId.generate() }
        repeat(ServerGates.MEDIA_LIMIT) { assertTrue(gates.tryEnterMedia(people[it])) }

        assertFalse(gates.tryEnterMedia(people.last()))
        gates.leaveMedia(people.first())
        assertTrue(gates.tryEnterMedia(people.last()))
    }

    @Test
    fun mediaSlotsAreSeparateFromRequestSlots() {
        val gates = ServerGates(requestLimit = 1)
        repeat(ServerGates.MEDIA_LIMIT) { assertTrue(gates.tryEnterMedia(ParticipantId.generate())) }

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

    @Test
    fun oneParticipantGetsTwoDownloadsAndLeavesRoomForOthers() {
        val gates = ServerGates()
        val greedy = ParticipantId.generate()
        repeat(ServerGates.MEDIA_PER_PARTICIPANT) { assertTrue(gates.tryEnterMedia(greedy)) }

        assertFalse(gates.tryEnterMedia(greedy))
        assertTrue(gates.tryEnterMedia(ParticipantId.generate()))
        gates.leaveMedia(greedy)
        assertTrue(gates.tryEnterMedia(greedy))
    }
}
