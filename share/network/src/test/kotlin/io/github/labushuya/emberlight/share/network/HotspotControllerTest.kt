package io.github.labushuya.emberlight.share.network

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HotspotControllerTest {
    private val hotspotAddress = InterfaceAddress4("ap0", "192.168.43.1", 24)

    private class FakeReservation(
        private val credentials: HotspotCredentials? =
            HotspotCredentials("Testnetz", "geheim123", HotspotEncryption.WPA2),
    ) : HotspotReservation {
        var closed = false

        override fun credentials() = credentials

        override fun close() {
            closed = true
        }
    }

    private class FakePlatform : HotspotPlatform {
        val callbacks = mutableListOf<HotspotCallback>()

        override fun start(callback: HotspotCallback) {
            callbacks += callback
        }
    }

    private class FakeInterfaces : InterfaceSource {
        var list: List<InterfaceAddress4>? = emptyList()

        override fun addresses() = list

        override fun internetAddresses() = emptySet<String>()
    }

    private val platform = FakePlatform()
    private val interfaces = FakeInterfaces()

    private fun TestScope.controller() = HotspotController(platform, interfaces, backgroundScope)

    private fun TestScope.started(
        controller: HotspotController,
        reservation: FakeReservation = FakeReservation(),
    ): HotspotState {
        interfaces.list = emptyList()
        val result = async { controller.start() }
        runCurrent()
        interfaces.list = listOf(hotspotAddress)
        platform.callbacks.last().onStarted(reservation)
        runCurrent()
        return result.getCompleted()
    }

    @Test
    fun startDeliversCredentialsAndAddress() =
        runTest {
            val controller = controller()

            val state = started(controller) as HotspotState.Running

            assertEquals("Testnetz", state.credentials.ssid)
            assertEquals("192.168.43.1", state.address.ipv4)
            assertEquals(state, controller.state.value)
        }

    @Test
    fun stopClosesAndARestartUsesANewReservation() =
        runTest {
            val controller = controller()
            val first = FakeReservation()
            started(controller, first)

            controller.stop()
            assertTrue(first.closed)
            assertEquals(HotspotState.Off, controller.state.value)

            assertTrue(started(controller) is HotspotState.Running)
        }

    @Test
    fun lateAndRepeatedCallbacksCannotTouchTheCurrentSession() =
        runTest {
            val controller = controller()
            val current = FakeReservation()
            started(controller)
            controller.stop()
            started(controller, current)
            val old = platform.callbacks.first()
            val late = FakeReservation()
            val repeated = FakeReservation()

            old.onStarted(late)
            old.onStopped()
            old.onFailed(HotspotFailure.GENERIC)
            platform.callbacks.last().onStarted(repeated)
            platform.callbacks.last().onStarted(current)

            assertTrue(late.closed)
            assertTrue(repeated.closed)
            assertTrue(!current.closed)
            assertTrue(controller.state.value is HotspotState.Running)
        }

    @Test
    fun everyErrorCodeIsReported() =
        runTest {
            val controller = controller()
            HotspotFailure.entries.forEach { failure ->
                val result = async { controller.start() }
                runCurrent()
                platform.callbacks.last().onFailed(failure)

                assertEquals(HotspotState.Failed(failure), result.await())
                assertEquals(HotspotState.Failed(failure), controller.state.value)
            }
        }

    @Test
    fun aMissingCallbackTimesOutAndTheLateReservationIsClosed() =
        runTest {
            val controller = controller()
            val result = async { controller.start() }

            assertEquals(HotspotState.Failed(HotspotFailure.TIMEOUT), result.await())
            val late = FakeReservation()
            platform.callbacks.last().onStarted(late)

            assertTrue(late.closed)
        }

    @Test
    fun withoutAnAddressTheHotspotIsClosedAgain() =
        runTest {
            val controller = controller()
            val reservation = FakeReservation()
            val result = async { controller.start() }
            runCurrent()
            platform.callbacks.last().onStarted(reservation)

            assertEquals(HotspotState.Failed(HotspotFailure.NO_ADDRESS), result.await())
            assertTrue(reservation.closed)
        }

    @Test
    fun anOpenNetworkIsRefused() =
        runTest {
            val controller = controller()
            val reservation = FakeReservation(credentials = null)

            assertEquals(HotspotState.Failed(HotspotFailure.GENERIC), started(controller, reservation))
            assertTrue(reservation.closed)
        }

    @Test
    fun aVanishedInterfaceIsALossEvenWithoutOnStopped() =
        runTest {
            val controller = controller()
            val reservation = FakeReservation()
            started(controller, reservation)

            interfaces.list = null
            advanceTimeBy(HotspotController.WATCH_MILLIS + 1)
            assertTrue(controller.state.value is HotspotState.Running)
            interfaces.list = emptyList()
            advanceTimeBy(HotspotController.WATCH_MILLIS)
            runCurrent()

            assertEquals(HotspotState.Lost, controller.state.value)
            assertTrue(reservation.closed)
        }

    @Test
    fun onStoppedReportsTheLoss() =
        runTest {
            val controller = controller()
            started(controller)

            platform.callbacks.last().onStopped()

            assertEquals(HotspotState.Lost, controller.state.value)
        }

    @Test
    fun cancellingTheStartReleasesTheSession() =
        runTest {
            val controller = controller()
            val result = async { controller.start() }
            runCurrent()

            result.cancel()
            runCurrent()
            val late = FakeReservation()
            platform.callbacks.last().onStarted(late)

            assertTrue(late.closed)
            assertEquals(HotspotState.Off, controller.state.value)
        }

    @Test
    fun aStartAfterACancelledOneWaitsUntilTheOldRequestIsAnswered() =
        runTest {
            val controller = controller()
            val cancelled = async { controller.start() }
            runCurrent()
            cancelled.cancel()
            runCurrent()

            val next = async { controller.start() }
            runCurrent()
            // Android erlaubt je Prozess nur einen offenen Auftrag. Ein zweiter käme als „läuft noch“ zurück.
            assertEquals(1, platform.callbacks.size)
            val late = FakeReservation()
            platform.callbacks.single().onStarted(late)
            runCurrent()

            assertTrue(late.closed)
            assertEquals(2, platform.callbacks.size)
            interfaces.list = listOf(hotspotAddress)
            platform.callbacks.last().onStarted(FakeReservation())
            runCurrent()
            assertTrue(next.getCompleted() is HotspotState.Running)
        }
}
