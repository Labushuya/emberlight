package io.github.labushuya.emberlight.netlab.android

import io.github.labushuya.emberlight.netlab.hostPayloadOf
import io.github.labushuya.emberlight.netlab.net.AddressCandidate
import io.github.labushuya.emberlight.netlab.payload.WifiQr
import io.github.labushuya.emberlight.netlab.report.HotspotFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HotspotHostTest {
    private class FakeReservation(
        ssid: String,
        passphrase: String,
    ) : HotspotReservation {
        var closed = false
        private val config = HotspotConfig(ssid, passphrase, securityType = null, bands = null, security = null)

        override fun config() = config

        override fun close() {
            closed = true
        }
    }

    private class FakePlatform : HotspotPlatform {
        val callbacks = mutableListOf<HotspotCallback>()
        var next: FakeReservation? = null

        override fun start(callback: HotspotCallback) {
            callbacks += callback
            next?.let(callback::onStarted)
        }
    }

    private val token = "token-0123456789abcdef"
    private val address = AddressCandidate("wlan2", "192.168.50.7")
    private val home = AddressCandidate("wlan0", "192.168.0.1")

    private val platform = FakePlatform()
    private val events = mutableListOf<String>()
    private var systemStops = 0
    private var serversStopped = 0
    private var candidates: () -> List<AddressCandidate> = { listOf(home, address) }

    private val host =
        HotspotHost(
            platform,
            onEvent = { events += it },
            onSystemStop = { systemStops++ },
            candidates = { candidates() },
            foreignAddresses = { setOf(home.address) },
            startServer = { _, _, _ -> BoundServer(8787) { serversStopped++ } },
            history = SessionHistory(),
        )

    @Test
    fun homeWifiAddressIsNeverChosen() =
        runTest {
            platform.next = FakeReservation("Netz-A", "passwort-a")
            assertEquals(address.address, host.start(token).hostAddress)
        }

    @Test
    fun lateAddressIsAwaitedAndAnnounced() =
        runTest {
            platform.next = FakeReservation("Netz-A", "passwort-a")
            candidates = { if (currentTime >= 2_000) listOf(home, address) else listOf(home) }
            var announced = false
            val outcome = host.start(token) { announced = true }
            assertTrue(announced)
            assertEquals(address.address, outcome.hostAddress)
            assertNotNull(hostPayloadOf(host.session!!, token))
        }

    @Test
    fun addressThatNeverAppearsGivesNoCode() =
        runTest {
            platform.next = FakeReservation("Netz-A", "passwort-a")
            candidates = { listOf(home) }
            val outcome = host.start(token)
            assertTrue(outcome.started)
            assertNull(outcome.hostAddress)
            assertNull(hostPayloadOf(host.session!!, token))
        }

    @Test
    fun cancelWhileAwaitingAddressClosesTheHotspot() =
        runTest {
            val reservation = FakeReservation("Netz-A", "passwort-a")
            platform.next = reservation
            candidates = { emptyList() }
            val job = async { host.start(token) }
            advanceTimeBy(1_000)
            runCurrent()
            job.cancel()
            assertFailsWith<CancellationException> { job.await() }
            assertTrue(reservation.closed)
            assertNull(host.session)
        }

    @Test
    fun reservationArrivingAfterCancelIsClosed() =
        runTest {
            val job = async { host.start(token) }
            runCurrent()
            job.cancel()
            runCurrent()
            val late = FakeReservation("Netz-A", "passwort-a")
            platform.callbacks.single().onStarted(late)
            assertTrue(late.closed)
        }

    @Test
    fun secondSessionUsesNewDataAndClosesTheOldOneFirst() =
        runTest {
            val first = FakeReservation("Netz-A", "passwort-a")
            platform.next = first
            host.start(token)
            val old = hostPayloadOf(host.session!!, token)!!

            val second = FakeReservation("Netz-B", "passwort-b")
            platform.next = second
            host.start(token)
            val new = hostPayloadOf(host.session!!, token)!!

            assertTrue(first.closed)
            assertFalse(second.closed)
            assertEquals("Netz-B" to "passwort-b", new.ssid to new.passphrase)
            assertTrue(host.matchesReservation(new.encode(), WifiQr.encode(new.ssid, new.passphrase)))
            assertFalse(host.matchesReservation(old.encode(), WifiQr.encode(old.ssid, old.passphrase)))
            val line = events.last { it.startsWith("Sitzung") }
            assertTrue("Netzname geändert=ja, Passwort geändert=ja" in line)
            assertTrue(events.none { "Netz-" in it || "passwort-" in it })
        }

    @Test
    fun lateStopOfTheOldSessionChangesNothing() =
        runTest {
            platform.next = FakeReservation("Netz-A", "passwort-a")
            host.start(token)
            val second = FakeReservation("Netz-B", "passwort-b")
            platform.next = second
            host.start(token)
            val stoppedBefore = serversStopped

            platform.callbacks.first().onStopped()

            assertEquals(0, systemStops)
            assertEquals(stoppedBefore, serversStopped)
            assertFalse(second.closed)
            assertEquals("Netz-B", host.session?.outcome?.ssid)
        }

    @Test
    fun stopBySystemEndsTheCurrentSession() =
        runTest {
            platform.next = FakeReservation("Netz-A", "passwort-a")
            host.start(token)
            platform.callbacks.single().onStopped()
            assertEquals(1, systemStops)
            assertNull(host.session)
        }

    @Test
    fun failureIsReported() =
        runTest {
            val job = async { host.start(token) }
            runCurrent()
            platform.callbacks.single().onFailed(HotspotFailure.NO_CHANNEL)
            assertEquals(HotspotFailure.NO_CHANNEL, job.await().failure)
        }
}
