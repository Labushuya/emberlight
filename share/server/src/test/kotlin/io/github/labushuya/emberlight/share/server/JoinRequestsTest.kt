package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ParticipantId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zustände, Grenzen und Verfall der Beitrittsanfragen (ADR 0031), ohne Server und mit eigener Uhr. */
class JoinRequestsTest {
    private var now = 0L
    private val requests = JoinRequests(nowMillis = { now })

    private fun open(
        sender: String = "10.0.0.2",
        name: String = "Anna",
    ): String = (requests.open(sender, name) as JoinOpen.Waiting).secret

    private fun keyOf(name: String) =
        requests.pending.value
            .single { it.name == name }
            .key

    private fun admit(
        key: String,
        id: ParticipantId = ParticipantId.generate(),
    ): ParticipantId {
        requests.claim(key)
        assertTrue(requests.admitted(key, JoinStatus.Admitted(id, "Anna", "token")))
        return id
    }

    @Test
    fun aRequestShowsTheNameButNeverTheSecret() {
        val secret = open()

        val pending = requests.pending.value.single()

        assertEquals("Anna", pending.name)
        assertTrue(pending.key != secret && secret !in pending.toString())
        assertEquals(JoinStatus.Waiting, requests.status(secret))
    }

    @Test
    fun oneOpenRequestPerSenderAndEightInTotal() {
        open()
        assertEquals(JoinOpen.Busy, requests.open("10.0.0.2", "Zweite"))
        for (number in 3..9) open("10.0.0.$number", "Gast $number")

        assertEquals(JoinRequests.MAX_PENDING, requests.pending.value.size)
        assertEquals(JoinOpen.Busy, requests.open("10.0.0.99", "Zu viel"))
    }

    @Test
    fun aRejectedSenderWaitsAndAfterTheSecondTimeStaysOutWithoutAffectingOthers() {
        val secret = open()
        requests.reject(keyOf("Anna"))

        assertEquals(JoinStatus.Rejected, requests.status(secret))
        assertEquals(JoinOpen.Rejected, requests.open("10.0.0.2", "Anna"))
        assertTrue(requests.open("10.0.0.3", "Ben") is JoinOpen.Waiting)
        now += JoinRequests.COOLDOWN_MILLIS
        open(name = "Anna")
        requests.reject(keyOf("Anna"))
        now += 60 * 60_000L

        assertEquals(JoinOpen.Rejected, requests.open("10.0.0.2", "Anderer Name"))
    }

    @Test
    fun anUnansweredRequestExpiresAfterTwoMinutesEvenWhileTheGuestKeepsAsking() {
        val secret = open()
        repeat(11) {
            now += 10_000
            requests.status(secret)
            requests.prune()
        }
        assertEquals(1, requests.pending.value.size)
        now += 10_000
        requests.prune()

        assertEquals(emptyList<PendingJoin>(), requests.pending.value)
        assertEquals(JoinStatus.Expired, requests.status(secret))
    }

    @Test
    fun aSilentGuestDisappearsAfterFifteenSeconds() {
        open()
        now += JoinRequests.STALE_MILLIS
        requests.prune()

        assertTrue(requests.pending.value.isEmpty())
    }

    @Test
    fun discardingWithdrawsOpenRequestsAndKeepsAdmissions() {
        val admitted = open()
        admit(keyOf("Anna"))
        val waiting = open("10.0.0.3", "Ben")

        requests.discardOpen()

        assertTrue(requests.pending.value.isEmpty())
        assertEquals(JoinStatus.Withdrawn, requests.status(waiting))
        assertTrue(requests.status(admitted) is JoinStatus.Admitted)
    }

    @Test
    fun aClaimedRequestCannotBeAdmittedTwiceAndAWithdrawalWins() {
        val secret = open()
        val key = keyOf("Anna")

        assertEquals("Anna", requests.claim(key))
        assertNull(requests.claim(key))
        assertNull(requests.cancel(secret))
        assertTrue(!requests.admitted(key, JoinStatus.Admitted(ParticipantId.generate(), "Anna", "token")))
    }

    @Test
    fun cancellingAnAdmissionHandsBackTheParticipant() {
        val secret = open()
        val id = admit(keyOf("Anna"))

        assertEquals(id, requests.cancel(secret))
        assertEquals(JoinStatus.Expired, requests.status(secret))
    }

    @Test
    fun onlyAnUncollectedAdmissionIsReportedAsAbandoned() {
        open()
        val abandoned = admit(keyOf("Anna"))
        val collected = open("10.0.0.3", "Ben")
        admit(keyOf("Ben"))
        requests.status(collected)
        now += JoinRequests.TTL_MILLIS

        assertEquals(listOf(abandoned), requests.prune())
    }

    @Test
    fun aForgottenParticipantCannotFetchTheTokenAgain() {
        val secret = open()
        val id = admit(keyOf("Anna"))

        requests.forget(id)

        assertEquals(JoinStatus.Expired, requests.status(secret))
    }

    @Test
    fun aFullSpaceIsToldToTheWaitingGuestUntilTheNextAttempt() {
        val secret = open()
        val key = keyOf("Anna")
        requests.claim(key)

        requests.release(key, full = true)

        assertEquals(JoinStatus.Full, requests.status(secret))
        requests.claim(key)
        requests.release(key)
        assertEquals(JoinStatus.Waiting, requests.status(secret))
    }

    @Test
    fun severalRejectionsInShortTimeAreReportedUntilTheyAgeOrTheInvitationIsRenewed() {
        fun declineFrom(number: Int) {
            open("10.0.1.$number", "Gast $number")
            requests.reject(keyOf("Gast $number"))
        }

        declineFrom(1)
        declineFrom(2)
        assertEquals(false, requests.repeatedRejections.value)
        declineFrom(3)
        assertEquals(true, requests.repeatedRejections.value)

        now += JoinRequests.REPEATED_WINDOW_MILLIS
        requests.prune()
        assertEquals(false, requests.repeatedRejections.value)

        (4..6).forEach(::declineFrom)
        requests.discardOpen()
        assertEquals(false, requests.repeatedRejections.value)
    }
}
