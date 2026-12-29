package io.github.labushuya.emberlight.share.server

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread

/** Entweder Gastgeber oder Gast, auch im Wettlauf und nach dem Ende des Prozesses (ADR 0032). */
@RunWith(RobolectricTestRunner::class)
class DeviceRoleTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun release() {
        DeviceRole.releaseGuest()
        DeviceRole.endHostStart()
        DeviceRole.endHostStart()
    }

    private fun claim(activeSpace: Boolean = false) = runBlocking { DeviceRole.claimGuest { activeSpace } }

    /** Wie nach einem Neustart der App: Es gibt nur, was gespeichert ist. Die Sperre liest nur Name und Ende. */
    private fun storedMembership(endsAtEpochSeconds: Long) {
        context
            .getSharedPreferences("emberlight.guest", Context.MODE_PRIVATE)
            .edit()
            .putString("token", "x")
            .putString("space-name", "Fremd")
            .putLong("ends-at", endsAtEpochSeconds)
            .commit()
    }

    @Test
    fun aGuestCannotStartASpace() {
        assertTrue(claim())

        assertFalse(DeviceRole.beginHostStart(context))
        DeviceRole.releaseGuest()
        assertTrue(DeviceRole.beginHostStart(context))
    }

    @Test
    fun aStartingSpaceBlocksTheJoin() {
        assertTrue(DeviceRole.beginHostStart(context))

        assertFalse(claim())
        DeviceRole.endHostStart()
        assertTrue(claim())
    }

    @Test
    fun anActiveSpaceInTheDatabaseBlocksTheJoinAndLeavesNothingClaimed() {
        assertFalse(claim(activeSpace = true))

        assertTrue(DeviceRole.beginHostStart(context))
    }

    @Test
    fun aFailingDatabaseLeavesNothingClaimed() {
        val failed = runCatching { runBlocking { DeviceRole.claimGuest { error("kaputt") } } }

        assertTrue(failed.isFailure)
        assertTrue(DeviceRole.beginHostStart(context))
    }

    @Test
    fun aStoredAccessKeepsTheDeviceAGuestAfterAProcessRestart() {
        storedMembership(endsAtEpochSeconds = System.currentTimeMillis() / 1_000 + 3_600)

        assertFalse(DeviceRole.beginHostStart(context))
    }

    @Test
    fun anExpiredAccessBlocksNothing() {
        storedMembership(endsAtEpochSeconds = 1_000)

        assertTrue(DeviceRole.beginHostStart(context))
    }

    @Test
    fun aRaceHasExactlyOneWinner() {
        repeat(200) {
            val barrier = CyclicBarrier(2)
            var host = false
            var guest = false
            val starting =
                thread {
                    barrier.await()
                    host = DeviceRole.beginHostStart(context)
                }
            val joining =
                thread {
                    barrier.await()
                    guest = claim()
                }
            starting.join()
            joining.join()

            assertTrue("genau einer: Gastgeber $host, Gast $guest", host != guest)
            if (host) DeviceRole.endHostStart() else DeviceRole.releaseGuest()
        }
    }
}
