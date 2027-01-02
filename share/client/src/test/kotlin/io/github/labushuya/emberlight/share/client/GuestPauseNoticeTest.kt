package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOTICE_SPACE = "Grillabend"
private const val NOTICE_FINGERPRINT = "ab"
private const val FREEZE_MILLIS = 70_000L

/**
 * Uhr für `elapsedRealtime` im Test: folgt der virtuellen Zeit. [frozen] addiert eine Zeit, die verging, während die App
 * angehalten war und der Scheduler sie nicht gezählt hat.
 */
@OptIn(ExperimentalCoroutinesApi::class)
private class FreezeClock(
    private val scheduler: TestCoroutineScheduler,
) {
    var frozen = 0L

    fun millis(): Long = scheduler.currentTime + frozen
}

/** Der Pausenhinweis (ADR 0033, Nachtrag). Uhr gestellt, Gastgeber und WLAN aus den Fakes der Sitzungstests. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestPauseNoticeTest {
    private val wifi = FakeWifi()
    private val host = FakeHost()
    private val vault = FakeVault()
    private val role = FakeRole()

    private fun target() =
        GuestTarget(
            "netz",
            "passwort",
            WifiSecurity.TRANSITION,
            "192.168.43.1",
            4443,
            NOTICE_FINGERPRINT,
            "geheim",
            NOTICE_SPACE,
        )

    private fun TestScope.session(clock: FreezeClock) =
        GuestSession(
            backgroundScope,
            wifi,
            host,
            vault,
            role,
            34,
            nowMillis = { 0L },
            elapsedMillis = clock::millis,
        )

    /** Im Space, die Ansicht ist verdeckt: Nachfragen alle 10 s. */
    private fun TestScope.joined(clock: FreezeClock): GuestSession {
        val session = session(clock)
        session.join(target(), "Anna")
        runCurrent()
        wifi.connect()
        runCurrent()
        host.admit()
        runCurrent()
        assertEquals(GuestState.Joined(NOTICE_SPACE), session.state.value)
        return session
    }

    @Test
    fun aFreezeLongerThanTheThresholdShowsTheNotice() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            // Die App wird angehalten, während sie auf die nächste Nachfrage wartet.
            clock.frozen += FREEZE_MILLIS
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(session.pauseNotice.value)
        }

    @Test
    fun aFreezeAtTheThresholdDoesNotCount() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            // Eine Verzögerung von 50 s liegt unter der Schwelle von 60 s.
            clock.frozen += 50_000L
            advanceTimeBy(10_000)
            runCurrent()
            assertFalse(session.pauseNotice.value)
        }

    @Test
    fun aSlowAnswerIsNoPause() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            // Jede Antwort dauert 90 s. Das Warten selbst bleibt normal.
            host.spaceDelayMillis = 90_000L
            advanceTimeBy(600_000L)
            runCurrent()
            assertFalse(session.pauseNotice.value)
        }

    @Test
    fun aWifiBreakIsNoPause() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            wifi.lose()
            runCurrent()
            advanceTimeBy(120_000L)
            runCurrent()
            assertFalse(session.pauseNotice.value)
        }

    @Test
    fun switchingBetweenOpenAndHiddenIsNoPause() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            repeat(10) {
                session.setVisible(true)
                advanceTimeBy(2_000L)
                runCurrent()
                session.setVisible(false)
                advanceTimeBy(12_000L)
                runCurrent()
            }
            assertFalse(session.pauseNotice.value)
        }

    @Test
    fun closingTheNoticeHidesItUntilANewPause() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            clock.frozen += FREEZE_MILLIS
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(session.pauseNotice.value)

            session.closePauseNotice()
            assertFalse(session.pauseNotice.value)
            advanceTimeBy(10_000)
            runCurrent()
            assertFalse(session.pauseNotice.value)

            clock.frozen += FREEZE_MILLIS
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(session.pauseNotice.value)
        }

    @Test
    fun aNewJoinResetsTheNotice() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            clock.frozen += FREEZE_MILLIS
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(session.pauseNotice.value)

            session.cancel()
            runCurrent()
            session.join(target(), "Anna")
            runCurrent()
            assertFalse(session.pauseNotice.value)
        }

    @Test
    fun leavingResetsTheNotice() =
        runTest {
            val clock = FreezeClock(testScheduler)
            val session = joined(clock)
            clock.frozen += FREEZE_MILLIS
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(session.pauseNotice.value)

            session.leave()
            runCurrent()
            assertFalse(session.pauseNotice.value)
        }
}
