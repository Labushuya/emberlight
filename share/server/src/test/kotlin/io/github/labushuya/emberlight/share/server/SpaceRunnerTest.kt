package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.network.HotspotAddress
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotEncryption
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.network.HotspotState
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.run.ActiveSpan
import io.github.labushuya.emberlight.share.space.run.MemoryRunBeatStore
import io.github.labushuya.emberlight.share.space.run.PauseEvent
import io.github.labushuya.emberlight.share.space.run.RunBeat
import io.github.labushuya.emberlight.share.space.run.RunClock
import io.github.labushuya.emberlight.share.space.run.SpaceRunPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Verarbeiter des Betriebs (ADR 0017). Die Zeit ist virtuell, es gibt keine echten Pausen. Der Server, die Sperren, das
 * Netz und die Datenbank sind Fakes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SpaceRunnerTest {
    private val clock = FakeClock()
    private val wifi = WifiAddress("192.168.1.20", 24, gateway = "192.168.1.1")
    private val otherWifi = WifiAddress("10.0.0.7", 24, gateway = "10.0.0.1")
    private val spaceId = SpaceId.generate()
    private val expires = START + HOUR

    @Test
    fun noStartPathBindsInAWifiThatIsNotApproved() =
        runTest {
            for (verdict in listOf(WifiVerdict.Blocked, WifiVerdict.Ask(securityUnknown = true))) {
                for (resume in listOf(false, true)) {
                    val env = Env(this)
                    env.setup = persistedSetup()
                    env.host.verdictFor = { verdict }

                    env.submit(RunCommand.Start(spaceId, port = 0, resume = resume))
                    runCurrent()

                    assertTrue(env.servers.isEmpty())
                    assertEquals(RunState.Idle, env.state.value)
                    // Ein frischer Start geht auf Entwurf zurück, ein fortgesetzter Space bleibt aktiv.
                    assertEquals(if (resume) emptyList<SpaceId>() else listOf(spaceId), env.host.aborted)
                    assertTrue(env.host.events.contains(RunEvent.WifiNotApproved(verdict)))
                }
            }
        }

    @Test
    fun aRestartByAndroidStaysInterruptedInAnUnapprovedWifi() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.beats.save(RunBeat(spaceId, START, 0L, START, 0L, FIXED_PORT))
            env.host.verdictFor = { WifiVerdict.Ask(securityUnknown = false) }

            env.submit(RunCommand.Restart)
            runCurrent()

            assertTrue(env.servers.isEmpty())
            assertTrue(env.host.aborted.isEmpty())
            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun aQueuedStartIsCheckedWhenItFinallyRuns() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            val next = SpaceId.generate()
            env.setup = persistedSetup().copy(spaceId = next)
            env.submit(RunCommand.Start(next, port = 0))
            runCurrent()

            // Während des Nachlaufs wechselt das Handy in ein fremdes WLAN.
            env.host.verdictFor = { WifiVerdict.Ask(securityUnknown = false) }
            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()

            assertEquals(1, env.servers.size)
            assertEquals(listOf(next), env.host.aborted)
        }

    @Test
    fun aChangeToAnotherWifiWithTheSameAddressesPausesUntilApproved() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            val cafe = wifi.copy(connection = 7)
            val ask = WifiVerdict.Ask(securityUnknown = false)
            env.host.verdictFor = { if (it.connection == 7L) ask else WifiVerdict.Allowed }
            env.wifiNow = cafe

            env.submit(RunCommand.Network(cafe))
            runCurrent()

            val paused = env.state.value as RunState.Paused
            assertEquals(PauseCause.NETWORK_CHANGED, paused.cause)
            assertEquals(ask, paused.wifiVerdict)
            assertEquals(1, env.servers.single().stops)

            // Ohne Bestätigung ändert auch „Hier fortsetzen“ nichts.
            env.submit(RunCommand.ConfirmNetwork)
            runCurrent()
            assertTrue(env.state.value is RunState.Paused)
            assertEquals(1, env.servers.single().starts)

            env.host.verdictFor = { WifiVerdict.Allowed }
            env.submit(RunCommand.ConfirmNetwork)
            runCurrent()
            assertTrue(env.state.value is RunState.Running)
        }

    @Test
    fun theSameWifiComingBackWithoutRouterFeaturePausesUntilApproved() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Network(null))
            runCurrent()
            env.host.verdictFor = { WifiVerdict.Ask(securityUnknown = false) }

            env.submit(RunCommand.Network(wifi.copy(connection = 2)))
            runCurrent()

            assertEquals(PauseCause.NETWORK_CHANGED, (env.state.value as RunState.Paused).cause)
            assertEquals(1, env.servers.single().starts)
        }

    @Test
    fun switchingFromTheHotspotToAnUnapprovedWifiStaysPaused() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0, mode = HostMode.HOTSPOT))
            runCurrent()
            env.host.hotspot.value = HotspotState.Off
            runCurrent()
            env.host.verdictFor = { WifiVerdict.Blocked }

            env.submit(RunCommand.SwitchToWifi)
            runCurrent()

            assertEquals(PauseCause.HOTSPOT_LOST, (env.state.value as RunState.Paused).cause)
            assertEquals(HostMode.HOTSPOT, env.host.modes[spaceId])
            assertEquals(1, env.servers.single().starts)
        }

    @Test
    fun aPausedSpaceMovesToTheOwnHotspotOnRequest() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.host.verdictFor = { WifiVerdict.Blocked }
            env.submit(RunCommand.Network(wifi.copy(connection = 9)))
            runCurrent()

            env.submit(RunCommand.SwitchToHotspot)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertNotNull(running.hotspot)
            assertEquals(HostMode.HOTSPOT, env.host.modes[spaceId])
        }

    @Test
    fun aFailedHotspotLeavesThePausedSpaceInWifiMode() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.host.verdictFor = { WifiVerdict.Blocked }
            env.submit(RunCommand.Network(wifi.copy(connection = 9)))
            runCurrent()
            env.host.hotspotResult = HotspotState.Failed(HotspotFailure.GENERIC)

            env.submit(RunCommand.SwitchToHotspot)
            runCurrent()

            val paused = env.state.value as RunState.Paused
            assertEquals(HotspotFailure.GENERIC, paused.hotspotFailure)
            assertEquals(HostMode.EXISTING_WIFI, env.host.modes[spaceId])
            assertEquals(1, env.servers.single().starts)
        }

    @Test
    fun aStopOfAnInterruptedSpaceEndsItWithoutServerOrHotspot() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.host.modes[spaceId] = HostMode.HOTSPOT
            env.beats.save(RunBeat(spaceId, START, 0L, START, 0L, FIXED_PORT))

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertEquals(listOf(spaceId to clock.wallMillis()), env.host.ended)
            assertEquals(1, env.host.pauses.size)
            assertEquals(1, env.host.expiryCancelled.size)
            assertEquals(1, env.host.alertDismissals)
            assertNull(env.beats.load())
            assertTrue(env.servers.isEmpty())
            assertEquals(0, env.host.hotspotStarts)
            assertEquals(RunState.Idle, env.state.value)
            assertTrue(env.host.idles > 0)
        }

    @Test
    fun aSecondStopOfAnInterruptedSpaceDoesNothing() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()

            env.submit(RunCommand.Stop(StopReason.USER))
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertEquals(1, env.host.ended.size)
        }

    @Test
    fun aStopAfterTheEndTimePassedDuringTheInterruptionEndsAtThatTime() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(expiresAtMillis = START - 1)

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertEquals(listOf(spaceId to START - 1), env.host.ended)
        }

    @Test
    fun aDestroyedServiceNeverEndsAnInterruptedSpace() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()

            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()

            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun aStopOfAQueuedStartThatDiedRevertsItToDraft() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.host.queued = spaceId

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertEquals(listOf(spaceId), env.host.aborted)
            assertTrue(env.host.ended.isEmpty())
            assertNull(env.host.queued)
        }

    @Test
    fun aStopRightAfterResumeEndsTheSpaceOnce() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()

            env.submit(RunCommand.Start(spaceId, port = 0, resume = true))
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)

            assertEquals(1, env.host.ended.size)
            assertEquals(1, env.servers.single().stops)
            assertEquals(RunState.Idle, env.state.value)
        }

    @Test
    fun theFixedPortOfTheSpaceIsUsedAndNotSavedAgain() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(FIXED_PORT, running.port)
            assertFalse(running.addressChanged)
            assertTrue(env.host.savedPorts.isEmpty())
        }

    @Test
    fun aBusyFixedPortMovesTheSpaceToANewAddressAndSavesIt() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)
            env.busyPort = FIXED_PORT

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(FAKE_PORT, running.port)
            assertTrue("Die Adressänderung muss sichtbar sein.", running.addressChanged)
            assertEquals(listOf(FAKE_PORT), env.host.savedPorts)
        }

    @Test
    fun aRenewedInviteIsShownAsAStatusOfTheRunningSpace() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.inviteRenewed = true

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertTrue((env.state.value as RunState.Running).inviteRenewed)
        }

    @Test
    fun aSettledRenewedInviteHidesTheHintAndTheHeartbeatDoesNotBringItBack() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.inviteRenewed = true
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.submit(RunCommand.InviteSettled)
            runCurrent()
            assertFalse((env.state.value as RunState.Running).inviteRenewed)

            advanceTimeBy(SpaceRunPolicy.HEARTBEAT_INTERVAL_MS)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertFalse(running.inviteRenewed)
            assertEquals(1, env.servers.single().starts)
        }

    @Test
    fun settlingWithoutARenewedInviteChangesNothing() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            val before = env.state.value

            env.submit(RunCommand.InviteSettled)
            runCurrent()

            assertEquals(before, env.state.value)
        }

    @Test
    fun aSettleDuringTheGraceKeepsTheServiceAlive() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            env.submit(RunCommand.InviteSettled)
            runCurrent()

            assertEquals(0, env.host.idles)
            assertEquals(0, env.servers.single().stops)
        }

    @Test
    fun aSettleWithoutAnySpaceEndsTheService() =
        runTest {
            val env = Env(this)
            env.submit(RunCommand.InviteSettled)
            runCurrent()

            assertEquals(1, env.host.idles)
        }

    @Test
    fun aFirstStartWithoutAFixedPortSavesTheBoundPort() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertEquals(listOf(FAKE_PORT), env.host.savedPorts)
            assertFalse((env.state.value as RunState.Running).addressChanged)
        }

    @Test
    fun aStartBindsTheServerTakesTheLocksAndSchedulesTheEnd() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(spaceId, running.spaceId)
            assertEquals(FAKE_PORT, running.port)
            assertEquals(1, env.host.locksAcquired)
            assertEquals(listOf(expires), env.host.expiries)
            assertEquals(1, env.servers.single().starts)
        }

    @Test
    fun aStartWithoutWifiRevertsTheSpaceToDraftAndEnds() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.wifiNow = null

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(RunEvent.NoWifi), env.host.events)
            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(1, env.host.idles)
            assertEquals(0, env.host.locksAcquired)
        }

    @Test
    fun aServerThatFailsToStartLeavesNoLocksAndRevertsTheSpace() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.failStart = true

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(RunEvent.StartFailed), env.host.events)
            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(0, env.host.locksAcquired)
        }

    @Test
    fun aSpaceThatHasEndedBeforeTheStartIsEndedNotReverted() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup(expiresAt = START - 1)

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(RunEvent.NotStartable), env.host.events)
            assertEquals(listOf(spaceId to START - 1), env.host.ended)
            assertTrue(env.host.aborted.isEmpty())
        }

    @Test
    fun aUserStopEndsTheSpaceNowAndKeepsTheServerForTheGrace() =
        runTest {
            val env = runningEnv()
            clock.advance(5 * MINUTE)

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertFalse(env.host.expiryCancelled.isEmpty())
            assertGraceAfter(env, endedAt = START + 5 * MINUTE)
        }

    @Test
    fun anExpiryByHeartbeatKeepsTheServerForTheGrace() =
        runTest {
            val env = runningEnv()
            clock.advance(HOUR + 5 * MINUTE)
            advanceTimeBy(SpaceRunPolicy.HEARTBEAT_INTERVAL_MS)
            runCurrent()

            assertGraceAfter(env, endedAt = expires)
        }

    @Test
    fun anExpiryByTheAlarmKeepsTheServerForTheGrace() =
        runTest {
            val env = runningEnv()
            clock.advance(HOUR + 1)

            env.submit(RunCommand.Expire)
            runCurrent()

            assertGraceAfter(env, endedAt = expires)
        }

    @Test
    fun anExpiryByARequestKeepsTheServerForTheGrace() =
        runTest {
            val env = runningEnv()
            clock.advance(HOUR + 1)

            env.runner.onClosedRequest()
            runCurrent()

            assertGraceAfter(env, endedAt = expires)
        }

    @Test
    fun aUserEndWhilePausedNeedsNoGraceBecauseTheServerIsOff() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Network(null))
            runCurrent()

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            // Die Pause hat den Server schon gestoppt. Hier geht es um den Betrieb: kein Nachlauf, sofort Leerlauf.
            assertEquals(RunState.Idle, env.state.value)
            assertEquals(1, env.host.locksReleased)
            assertEquals(1, env.host.idles)
            assertEquals(0, env.host.closings)
            assertNull(env.runner.endedAtMillis())
        }

    @Test
    fun aDestroyedServiceEndsTheGraceAtOnce() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()

            assertEquals(1, env.servers.single().stops)
            assertEquals(1, env.host.locksReleased)
            assertEquals(1, env.host.idles)
            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()
            assertEquals(1, env.servers.size)
            assertEquals(RunState.Idle, env.state.value)
        }

    @Test
    fun repeatedEndsDuringTheGraceChangeNothing() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            env.runner.onClosedRequest()
            env.submit(RunCommand.Stop(StopReason.USER))
            env.submit(RunCommand.Expire)
            runCurrent()

            assertEquals(1, env.host.ended.size)
            assertEquals(0, env.servers.single().stops)
            assertEquals(1, env.host.closings)
        }

    @Test
    fun theGraceIsNotCutShortByAnOldAlarmOrAHeartbeat() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS / 2)
            env.submit(RunCommand.Heartbeat)
            env.submit(RunCommand.Expire)
            runCurrent()

            assertEquals(0, env.servers.single().stops)
            assertEquals(0, env.host.idles)
        }

    @Test
    fun theHeartbeatEndsAnExpiredSpaceAtItsPlannedEnd() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            clock.advance(HOUR + 5 * MINUTE)
            advanceTimeBy(SpaceRunPolicy.HEARTBEAT_INTERVAL_MS)
            runCurrent()
            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(spaceId to expires), env.host.ended)
            assertEquals(1, env.servers.single().stops)
        }

    @Test
    fun theClosingGraceIsSixtySecondsAfterTheEnd() {
        assertEquals(60_000L, SpaceRunner.CLOSE_GRACE_MILLIS)
    }

    @Test
    fun aRequestToAClosedSpaceAnswersAndThenTheRunStops() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            clock.advance(HOUR + 1)

            // Die Anfrage erkennt den Ablauf sofort, bevor der Betrieb reagiert.
            assertTrue(env.runner.isClosed())
            env.runner.onClosedRequest()
            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS - 1)
            runCurrent()
            assertEquals(0, env.servers.single().stops)

            advanceTimeBy(2)
            runCurrent()
            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(spaceId to expires), env.host.ended)
        }

    @Test
    fun anExpireCommandWithoutARunOnlyLetsTheServiceEnd() =
        runTest {
            val env = Env(this)
            env.submit(RunCommand.Expire)
            runCurrent()

            assertEquals(1, env.host.idles)
            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun aLostWifiPausesTheServerAndTheSameNetworkResumesIt() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.wifiNow = null
            env.wifiFlow.emit(null)
            runCurrent()
            assertEquals(PauseCause.NETWORK_LOST, (env.state.value as RunState.Paused).cause)
            assertEquals(1, env.servers.single().stops)
            assertEquals(RunEvent.NetworkLost, env.host.events.last())

            env.wifiNow = wifi
            env.wifiFlow.emit(wifi)
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertEquals(2, env.servers.single().starts)
            assertEquals(0, env.host.ended.size)
        }

    @Test
    fun aDifferentNetworkPausesAndOnlyTheConfirmationResumesOnTheNewAddress() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.wifiNow = otherWifi
            env.wifiFlow.emit(otherWifi)
            runCurrent()
            val paused = env.state.value as RunState.Paused
            assertEquals(PauseCause.NETWORK_CHANGED, paused.cause)
            assertEquals(otherWifi, paused.pendingAddress)
            assertEquals(RunEvent.NetworkChanged(otherWifi), env.host.events.last())

            // Ohne Bestätigung bleibt der Server aus, auch wenn das neue Netz steht.
            runCurrent()
            assertTrue(env.state.value is RunState.Paused)

            env.submit(RunCommand.ConfirmNetwork)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(otherWifi, running.address)
            assertEquals(2, env.servers.single().starts)
        }

    @Test
    fun confirmingWithoutAPendingNetworkChangesNothing() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.submit(RunCommand.ConfirmNetwork)
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertEquals(1, env.servers.single().starts)
        }

    @Test
    fun aResumeThatCannotBindKeepsTheSpacePausedAndReportsIt() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.wifiNow = null
            env.wifiFlow.emit(null)
            runCurrent()
            env.servers.single().refuseStarts = true

            env.wifiNow = wifi
            env.wifiFlow.emit(wifi)
            runCurrent()

            assertTrue(env.state.value is RunState.Paused)
            assertEquals(RunEvent.ResumeFailed, env.host.events.last())
        }

    @Test
    fun aBusyFixedPortOnResumeMovesTheSpaceSaysSoAndSavesTheNewPort() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.wifiNow = null
            env.wifiFlow.emit(null)
            runCurrent()
            // Während der Pause belegt ein anderer Prozess den festen Port.
            env.busyPort = FIXED_PORT

            env.wifiNow = wifi
            env.wifiFlow.emit(wifi)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(FAKE_PORT, running.port)
            assertTrue("Die Adressänderung muss nach einer Fortsetzung sichtbar sein.", running.addressChanged)
            assertEquals(listOf(FAKE_PORT), env.host.savedPorts)
            assertEquals(FAKE_PORT, env.beats.load()?.port)
        }

    @Test
    fun aResumeOnTheSameFixedPortChangesNothingVisible() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.wifiNow = null
            env.wifiFlow.emit(null)
            runCurrent()

            env.wifiNow = wifi
            env.wifiFlow.emit(wifi)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(FIXED_PORT, running.port)
            assertFalse(running.addressChanged)
            assertTrue(env.host.savedPorts.isEmpty())
        }

    @Test
    fun aCancelledSaveOfTheNewPortOnResumeRethrowsAndLeavesNoRunningSpaceAndNoOpenPort() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.wifiNow = null
            env.wifiFlow.emit(null)
            runCurrent()
            env.busyPort = FIXED_PORT
            env.host.saveFailure = CancellationException("Dienst beendet.")

            env.wifiNow = wifi
            env.wifiFlow.emit(wifi)
            runCurrent()

            assertTrue("Der Abbruch muss den Verarbeiter beenden.", checkNotNull(env.runJob).isCancelled)
            assertTrue(env.state.value is RunState.Paused)
            assertEquals(
                ServerState.Stopped,
                env.servers
                    .single()
                    .state.value,
            )
        }

    @Test
    fun aFailedSaveOfTheNewPortOnResumeKeepsTheSpaceRunningAndTheNotice() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.wifiNow = null
            env.wifiFlow.emit(null)
            runCurrent()
            env.busyPort = FIXED_PORT
            env.host.saveFailure = IllegalStateException("Speicher voll.")

            env.wifiNow = wifi
            env.wifiFlow.emit(wifi)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(FAKE_PORT, running.port)
            assertTrue(running.addressChanged)
            assertTrue(
                env.servers
                    .single()
                    .state.value is ServerState.Running,
            )
            assertFalse(checkNotNull(env.runJob).isCancelled)
        }

    @Test
    fun aCancelledSaveOfTheNewPortOnStartRethrowsAndStopsTheServer() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)
            env.busyPort = FIXED_PORT
            env.host.saveFailure = CancellationException("Dienst beendet.")

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertTrue("Der Abbruch muss den Verarbeiter beenden.", checkNotNull(env.runJob).isCancelled)
            assertFalse(env.state.value is RunState.Running)
            assertEquals(
                ServerState.Stopped,
                env.servers
                    .single()
                    .state.value,
            )
            assertEquals(listOf(spaceId), env.host.aborted)
        }

    @Test
    fun aCancelWhileOpeningTheFixedPortRethrowsAndNeverFallsBackToAnotherPort() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup().copy(port = FIXED_PORT)
            env.cancelledPort = FIXED_PORT

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertTrue("Der Abbruch muss den Verarbeiter beenden.", checkNotNull(env.runJob).isCancelled)
            assertFalse("Ein Abbruch darf keinen Lauf starten.", env.state.value is RunState.Running)
            val server = env.servers.single()
            assertEquals(
                "Nach einem Abbruch darf kein Ausweichport versucht werden.",
                listOf(FIXED_PORT),
                server.requestedPorts,
            )
            assertEquals(ServerState.Stopped, server.state.value)
            assertEquals(listOf(spaceId), env.host.aborted)
        }

    @Test
    fun aPauseOfTheSystemIsRecordedWithItsStartAndDuration() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Heartbeat)
            runCurrent()

            // Der Dienst bekommt zehn Minuten lang keinen Herzschlag. Die Uhr läuft in dieser Zeit weiter.
            clock.skip(10 * MINUTE)
            env.submit(RunCommand.Heartbeat)
            runCurrent()

            val (pausedSpace, event) = env.host.pauses.single()
            assertEquals(spaceId, pausedSpace)
            assertEquals(10 * MINUTE, event.durationMillis)
            assertEquals(0L, event.deepSleepMillis)
            assertEquals(START, event.startedAtMillis)
            assertEquals(RunEvent.PauseDetected(event), env.host.events.last())
        }

    @Test
    fun quickSequencesDuringTheGraceQueueTheLastStartAndLeaveNoLockBehind() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.USER))
            env.submit(RunCommand.Start(spaceId, port = 0))
            env.submit(RunCommand.Stop(StopReason.USER))
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            // Während des Nachlaufs läuft kein zweiter Start. Die Sperren bleiben bis zum Ende des Nachlaufs.
            assertEquals(RunState.Idle, env.state.value)
            assertEquals(1, env.host.locksHeldNow)
            assertEquals(1, env.servers.size)

            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()

            assertTrue("zuletzt gestartet", env.state.value is RunState.Running)
            assertEquals(2, env.host.locksAcquired)
            assertEquals(1, env.host.locksReleased)
            assertEquals(1, env.host.locksHeldNow)
            assertEquals(2, env.servers.size)
            assertEquals(1, env.servers.last().starts)
            assertEquals(1, env.host.ended.size)
        }

    @Test
    fun aStartDuringTheGraceIsQueuedWithAMessageAndRunsAfterIt() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertTrue(RunEvent.StartQueued in env.host.events)
            assertEquals(1, env.servers.size)

            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertEquals(2, env.servers.size)
            assertEquals(0, env.host.idles)
            // Die Warteschlange ist abgearbeitet, nachdem der Start entschieden ist. Die Meldung „wartet“ endet dann.
            assertEquals(RunEvent.StartQueueEnded, env.host.events.last())
        }

    @Test
    fun aQueuedStartDroppedWithTheServiceEndsItsQueueToo() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()

            assertTrue(RunEvent.StartQueueEnded in env.host.events)
            assertEquals(RunState.Idle, env.state.value)
            assertEquals(1, env.servers.size)
        }

    @Test
    fun aStopOfTheWaitingStartCancelsItAndTheSpaceGoesBackToDraftWithNothingCreated() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            assertEquals(spaceId, env.host.queued)

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            // Der wartende Start ist zurückgerollt: Entwurf, keine Merkung, kein zweiter Server, keine Einladung.
            assertEquals(listOf(spaceId), env.host.aborted)
            assertNull(env.host.queued)
            assertTrue(RunEvent.StartCancelled in env.host.events)
            assertEquals(RunEvent.StartQueueEnded, env.host.events.last())
            assertEquals(1, env.servers.size)
            assertEquals(RunState.Idle, env.state.value)

            // Der Nachlauf des vorigen Space läuft unbeeinflusst zu Ende, die Sperren fallen danach.
            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()
            assertEquals(1, env.servers.single().stops)
            assertEquals(1, env.host.locksReleased)
            assertEquals(0, env.host.locksHeldNow)
            assertEquals(1, env.host.idles)
            assertEquals(1, env.host.ended.size)
            assertEquals(listOf(spaceId), env.host.aborted)
        }

    @Test
    fun aStopRightBeforeTheTakeoverCancelsTheStartAndNothingIsStarted() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            // Der Stopp kommt vor der Übernahme in den Verarbeiter: Der Start ist abgebrochen, bevor der Nachlauf endet.
            env.submit(RunCommand.Stop(StopReason.USER))
            env.submit(RunCommand.GraceOver)
            runCurrent()

            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(1, env.servers.size)
            assertEquals(RunState.Idle, env.state.value)
            assertEquals(1, env.host.idles)
        }

    @Test
    fun aStopRightAfterTheTakeoverEndsTheNewSpaceNormallyAndRollsBackNothing() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            // Die Übernahme kommt zuerst. Der Stopp gilt dann dem laufenden Space und beendet ihn mit eigenem Nachlauf.
            env.submit(RunCommand.GraceOver)
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertTrue(env.host.aborted.isEmpty())
            assertEquals(2, env.servers.size)
            assertEquals(2, env.host.ended.size)
            assertNull(env.host.queued)
            assertEquals(RunState.Idle, env.state.value)
        }

    @Test
    fun aProcessDeathWhileTheStartWaitsIsRolledBackOnTheRestart() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            assertEquals(spaceId, env.host.queued)

            // Der Dienst stirbt im Nachlauf. Der neue Verarbeiter findet die Merkung und setzt den Space zurück.
            env.restartRunner(this)
            env.submit(RunCommand.Restart)
            runCurrent()

            assertEquals(listOf(spaceId), env.host.aborted)
            assertNull(env.host.queued)
            assertTrue(RunEvent.StartCancelled in env.host.events)
            // Auch die Meldung „wartet“ aus dem alten Prozess fällt weg.
            assertTrue(env.host.events.count { it == RunEvent.StartQueueEnded } == 1)
            assertEquals(1, env.servers.size)
            assertEquals(RunState.Idle, env.state.value)
        }

    @Test
    fun aServiceEndWhileTheStartWaitsRollsItBackToDraft() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()

            assertEquals(listOf(spaceId), env.host.aborted)
            assertNull(env.host.queued)
            assertTrue(RunEvent.StartQueueEnded in env.host.events)
            assertEquals(1, env.servers.size)
        }

    @Test
    fun aSecondStartForTheSameSpaceDuringTheGraceQueuesItOnlyOnce() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertTrue(env.host.aborted.isEmpty())
            assertEquals(listOf(spaceId), env.host.marks)

            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()

            assertEquals(2, env.servers.size)
            assertEquals(1, env.servers.last().starts)
            assertTrue(env.state.value is RunState.Running)
        }

    @Test
    fun aNewerStartReplacesTheWaitingOneAndTheReplacedSpaceGoesBackToDraft() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            val newer = SpaceId.generate()
            env.setup =
                ServerSetup(
                    spaceId = newer,
                    spaceName = "Neu",
                    startedAtMillis = START,
                    expiresAtMillis = expires,
                    persisted = true,
                )
            env.submit(RunCommand.Start(newer, port = 0))
            runCurrent()

            // Nur der neueste Start wartet. Der ersetzte Space geht zurück auf Entwurf, nicht in den Lauf.
            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(newer, env.host.queued)

            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(2, env.servers.size)
            assertNull(env.host.queued)
        }

    @Test
    fun aStartAfterACancelDuringTheGraceQueuesAgainAndRuns() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            env.submit(RunCommand.Stop(StopReason.USER))
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(spaceId, env.host.queued)

            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertEquals(2, env.servers.size)
            assertNull(env.host.queued)
        }

    @Test
    fun aStartAfterTheGraceStartsAtOnce() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.USER))
            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertEquals(2, env.servers.size)
            assertEquals(1, env.host.locksHeldNow)
        }

    @Test
    fun shutdownReleasesLocksAndStopsTheServerButKeepsTheSpaceActive() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.runner.shutdown()
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(1, env.servers.single().stops)
            assertEquals(1, env.host.locksReleased)
            assertTrue(
                "Der Space bleibt aktiv und wird nicht beendet, auch nicht bei Prozess-Tod.",
                env.host.ended.isEmpty(),
            )
            assertEquals(START, env.beats.load()?.startedAtMillis)
        }

    @Test
    fun aRestartAfterAProcessDeathResumesTheSpaceOnTheSamePortAndRecordsTheInterruption() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            clock.advance(MINUTE)
            env.submit(RunCommand.Heartbeat)
            runCurrent()

            // Der Prozess stirbt. Zehn Minuten ohne Herzschlag. Der Neustart findet den Lauf im Speicher.
            env.runner.shutdown()
            runCurrent()
            clock.skip(10 * MINUTE)
            env.restartRunner(this).submit(RunCommand.Restart)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(spaceId, running.spaceId)
            assertEquals(FAKE_PORT, running.port)
            assertEquals(2, env.servers.size)
            assertEquals(1, env.servers.last().starts)
            val (pausedSpace, event) = env.host.pauses.single()
            assertEquals(spaceId, pausedSpace)
            assertEquals(START + MINUTE, event.startedAtMillis)
            assertEquals(10 * MINUTE, event.durationMillis)
            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun aRestartWithoutTheBatteryExemptionLeavesTheSpaceActiveAndIdle() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()
            env.host.exempt = false
            clock.skip(10 * MINUTE)

            env.submit(RunCommand.Restart)
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(1, env.servers.size)
            assertTrue(env.host.ended.isEmpty())
            assertTrue(env.host.pauses.isEmpty())
            assertNotNull(env.beats.load())
        }

    @Test
    fun aRestartOfAnExpiredSpaceEndsItAtItsPlannedEnd() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()
            clock.skip(HOUR + 5 * MINUTE)

            env.submit(RunCommand.Restart)
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(spaceId to expires), env.host.ended)
            assertNull(env.beats.load())
            assertEquals(1, env.servers.size)
        }

    @Test
    fun aRestartWithoutAnActiveSpaceOnlyStopsTheService() =
        runTest {
            val env = Env(this)
            env.submit(RunCommand.Restart)
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(1, env.host.idles)
            assertTrue(env.servers.isEmpty())
        }

    @Test
    fun aResumeWithoutWifiDoesNotRevertTheSpaceToDraft() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()
            env.wifiNow = null

            env.submit(RunCommand.Restart)
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(RunEvent.NoWifi), env.host.events)
            assertTrue("Der Space bleibt aktiv, er ist nur unterbrochen.", env.host.aborted.isEmpty())
            assertNotNull(env.beats.load())
        }

    @Test
    fun aWakeUpWhileIdleNotifiesAboutAnOpenInterruptedSpaceOnly() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()

            env.submit(RunCommand.Expire)
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(RunEvent.Interrupted), env.host.events)
            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun aWakeUpWhileIdleEndsAnExpiredSpace() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()
            clock.skip(HOUR + 1)

            env.submit(RunCommand.Expire)
            runCurrent()

            assertEquals(listOf(spaceId to expires), env.host.ended)
            assertEquals(emptyList<RunEvent>(), env.host.events)
            assertNull(env.beats.load())
        }

    @Test
    fun anEarlyWakeUpWhileRunningDoesNotEndTheSpace() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.submit(RunCommand.Expire)
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertEquals(0, env.servers.single().stops)
            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun aUserStopClearsTheSavedRunSoNothingIsResumedLater() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertNull(env.beats.load())
        }

    @Test
    fun aResumeFromTheScreenKeepsTheSpaceActiveIfTheServerCannotStart() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()
            env.failStart = true

            env.submit(RunCommand.Start(spaceId, port = 0, resume = true))
            runCurrent()

            assertEquals(listOf(RunEvent.StartFailed), env.host.events)
            assertTrue(env.host.aborted.isEmpty())
        }

    @Test
    fun aSetupWithoutPersistenceNeverWritesToTheDatabase() =
        runTest {
            val env = Env(this)
            env.setup = ServerSetup(spaceId = spaceId, spaceName = "Debug", expiresAtMillis = null, persisted = false)
            env.submit(RunCommand.Start(spaceId, port = 0))
            runCurrent()
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertTrue(env.host.ended.isEmpty())
            assertTrue(env.host.aborted.isEmpty())
            assertTrue(env.host.pauses.isEmpty())
        }

    /** Ein laufender, gespeicherter Space. Die Zeit steht am Start. */
    @Test
    fun anExtensionMovesTheEndTheAlarmAndTheRunningStateAndKeepsTheServer() =
        runTest {
            val env = runningEnv()
            val newEnd = expires + HOUR

            env.submit(RunCommand.Extend(spaceId, newEnd))
            runCurrent()

            assertEquals(newEnd, (env.state.value as RunState.Running).expiresAtMillis)
            assertEquals(newEnd, env.host.expiries.last())
            assertEquals(1, env.host.expiryCancelled.size)
            assertEquals(listOf(spaceId to newEnd), env.host.extended)
            assertEquals(0, env.servers.single().stops)
        }

    @Test
    fun theExtendedSpaceEndsAtTheLaterPlannedEndAndTheMeasuredRunTimeStillCounts() =
        runTest {
            val env = runningEnv()
            env.submit(RunCommand.Extend(spaceId, START + 3 * HOUR))
            runCurrent()

            clock.advance(3 * HOUR - 1)
            assertFalse(env.runner.isClosed())

            // Die Wand-Uhr wird zurückgestellt. Die gemessene Laufzeit seit dem Start reicht weiter (ADR 0017).
            clock.turnBackWall(2 * HOUR)
            assertFalse(env.runner.isClosed())
            clock.advance(1)
            assertTrue(env.runner.isClosed())
        }

    @Test
    fun aRefusedExtensionChangesNothingAndTheDatabaseCanRefuseToo() =
        runTest {
            val env = runningEnv()

            env.submit(RunCommand.Extend(spaceId, expires))
            env.submit(RunCommand.Extend(spaceId, START + 31 * DAY))
            runCurrent()
            assertEquals(expires, (env.state.value as RunState.Running).expiresAtMillis)
            assertEquals(0, env.host.extended.size)

            env.host.refuseExtensions = true
            env.submit(RunCommand.Extend(spaceId, expires + HOUR))
            runCurrent()
            assertEquals(expires, (env.state.value as RunState.Running).expiresAtMillis)
            assertEquals(0, env.host.extended.size)
        }

    @Test
    fun aStopRightAfterAnExtensionEndsWithTheNewStateInTheSameOrder() =
        runTest {
            val env = runningEnv()
            clock.advance(10 * MINUTE)

            env.submit(RunCommand.Extend(spaceId, expires + 2 * HOUR))
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            assertEquals(listOf(spaceId to START + 10 * MINUTE), env.host.ended)
            assertEquals(listOf(spaceId to expires + 2 * HOUR), env.host.extended)
            assertGraceAfter(env, endedAt = START + 10 * MINUTE)
        }

    @Test
    fun anExtensionDuringTheGraceIsIgnoredAndTheEndStands() =
        runTest {
            val env = runningEnv()
            clock.advance(5 * MINUTE)
            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()

            env.submit(RunCommand.Extend(spaceId, expires + HOUR))
            runCurrent()

            assertEquals(0, env.host.extended.size)
            assertEquals(listOf(spaceId to START + 5 * MINUTE), env.host.ended)
            assertGraceAfter(env, endedAt = START + 5 * MINUTE)
        }

    @Test
    fun aPausedSpaceIsExtendedAndTheServerStaysOff() =
        runTest {
            val env = runningEnv()
            env.wifiNow = null
            env.wifiFlow.emit(null)
            runCurrent()

            env.submit(RunCommand.Extend(spaceId, expires + HOUR))
            runCurrent()

            assertEquals(expires + HOUR, (env.state.value as RunState.Paused).expiresAtMillis)
            assertEquals(1, env.servers.single().stops)
            assertEquals(listOf(spaceId to expires + HOUR), env.host.extended)
            assertEquals(expires + HOUR, env.host.expiries.last())
        }

    @Test
    fun anExtensionWhileIdleOnlyStoresTheEndAndMovesTheAlarm() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()

            env.submit(RunCommand.Extend(spaceId, expires + HOUR))
            runCurrent()

            assertEquals(listOf(expires + HOUR), env.host.expiries)
            assertEquals(listOf(spaceId to expires + HOUR), env.host.extended)
            assertEquals(RunState.Idle, env.state.value)
            assertEquals(0, env.servers.size)
        }

    private fun TestScope.runningEnv(): Env {
        val env = Env(this)
        env.setup = persistedSetup()
        env.submit(RunCommand.Start(spaceId, port = 0))
        runCurrent()
        return env
    }

    /**
     * Prüft den Nachlauf nach einem Ende (ADR 0017, Nachtrag 21.10.2026): Der Space ist sofort beendet, die Stoppzeit gilt
     * für jede Anfrage, der Server läuft bis zum Ablauf der Frist und stoppt dann, die Sperren fallen erst danach.
     */
    private fun TestScope.assertGraceAfter(
        env: Env,
        endedAt: Long,
    ) {
        assertEquals(listOf(spaceId to endedAt), env.host.ended)
        assertEquals(RunState.Idle, env.state.value)
        assertEquals(1, env.host.closings)
        assertTrue(env.runner.isClosed())
        assertEquals(endedAt, env.runner.endedAtMillis())
        assertEquals(0, env.servers.single().stops)
        assertEquals(0, env.host.locksReleased)

        advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS - 1)
        runCurrent()
        assertEquals(0, env.servers.single().stops)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, env.servers.single().stops)
        assertEquals(1, env.host.locksReleased)
        assertEquals(1, env.host.idles)
    }

    private fun persistedSetup(expiresAt: Long = expires) =
        ServerSetup(
            spaceId = spaceId,
            spaceName = "Test",
            startedAtMillis = START,
            expiresAtMillis = expiresAt,
            persisted = true,
        )

    /** Umgebung eines Tests: Verarbeiter, Fakes und ein kleiner Zustandsspiegel. */
    private fun hotspotRunning(passphrase: String = "geheim123") =
        HotspotState.Running(
            HotspotCredentials("Testnetz", passphrase, HotspotEncryption.WPA2),
            HotspotAddress("ap0", "192.168.43.1", 24),
        )

    private fun TestScope.hotspotEnv(prepare: Env.() -> Unit = {}): Env {
        val env = Env(this)
        env.setup = persistedSetup()
        env.prepare()
        env.submit(RunCommand.Start(spaceId, port = 0, mode = HostMode.HOTSPOT))
        runCurrent()
        return env
    }

    @Test
    fun aHotspotStartNeedsNoWifiAndBindsToTheHotspotSubnet() =
        runTest {
            val env = hotspotEnv { wifiNow = null }

            val running = env.state.value as RunState.Running
            assertEquals("192.168.43.1", running.address.ipv4)
            assertEquals("geheim123", running.hotspot?.passphrase)
            assertFalse(running.ownWifiLost)
            assertEquals(HostMode.HOTSPOT, env.host.modes[spaceId])
            assertFalse(running.toString().contains("geheim123"))
        }

    @Test
    fun aFailedHotspotRevertsTheDraftAndNeverFallsBackToWifi() =
        runTest {
            val env = hotspotEnv { host.hotspotResult = HotspotState.Failed(HotspotFailure.NO_CHANNEL) }

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(RunEvent.HotspotFailed(spaceId, HotspotFailure.NO_CHANNEL)), env.host.events)
            assertEquals(listOf(spaceId), env.host.aborted)
            assertTrue(env.servers.isEmpty())
        }

    @Test
    fun aLostHotspotPausesAndARestartShowsNewCredentials() =
        runTest {
            val env = hotspotEnv()

            env.host.hotspot.value = HotspotState.Lost
            runCurrent()
            val paused = env.state.value as RunState.Paused
            assertEquals(PauseCause.HOTSPOT_LOST, paused.cause)
            assertTrue(RunEvent.HotspotLost in env.host.events)

            val dismissedBefore = env.host.hotspotAlertDismissals
            env.host.hotspotResult = hotspotRunning("anders456")
            env.submit(RunCommand.RestartHotspot)
            runCurrent()
            assertEquals(dismissedBefore + 1, env.host.hotspotAlertDismissals)

            val running = env.state.value as RunState.Running
            assertEquals("anders456", running.hotspot?.passphrase)
            assertTrue(running.hotspotRestarted)
        }

    @Test
    fun aFailedRestartKeepsTheSpacePausedWithTheReason() =
        runTest {
            val env = hotspotEnv()
            env.host.hotspot.value = HotspotState.Lost
            runCurrent()

            val dismissedBefore = env.host.hotspotAlertDismissals
            env.host.hotspotResult = HotspotState.Failed(HotspotFailure.INCOMPATIBLE_MODE)
            env.submit(RunCommand.RestartHotspot)
            runCurrent()
            // Der Ausfall gilt weiter, der Hinweis bleibt stehen.
            assertEquals(dismissedBefore, env.host.hotspotAlertDismissals)

            val paused = env.state.value as RunState.Paused
            assertEquals(HotspotFailure.INCOMPATIBLE_MODE, paused.hotspotFailure)
        }

    @Test
    fun cancellingAHotspotStartRevertsTheDraftAndANewStartWorks() =
        runTest {
            val env = hotspotEnv { host.hotspotGate = CompletableDeferred() }
            assertTrue(env.state.value is RunState.Starting)

            env.runner.cancelHotspotStart()
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(listOf<RunEvent>(RunEvent.StartCancelled), env.host.events)
            assertTrue(env.servers.isEmpty())
            assertEquals(1, env.host.idles)

            env.host.hotspotGate = null
            env.host.aborted.clear()
            env.submit(RunCommand.Start(spaceId, port = 0, mode = HostMode.HOTSPOT))
            runCurrent()
            assertTrue(env.state.value is RunState.Running)
        }

    @Test
    fun cancellingAResumedHotspotStartLeavesTheSpaceActiveWithoutAMessage() =
        runTest {
            val env = Env(this)
            env.setup = persistedSetup()
            env.host.hotspotGate = CompletableDeferred()
            env.submit(RunCommand.Start(spaceId, port = 0, resume = true, mode = HostMode.HOTSPOT))
            runCurrent()

            env.runner.cancelHotspotStart()
            runCurrent()

            assertEquals(RunState.Idle, env.state.value)
            assertTrue(env.host.aborted.isEmpty())
            assertTrue(env.host.events.isEmpty())
            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun cancellingAHotspotRestartKeepsTheSpacePaused() =
        runTest {
            val env = hotspotEnv()
            env.host.hotspot.value = HotspotState.Lost
            runCurrent()
            env.host.hotspotGate = CompletableDeferred()
            env.submit(RunCommand.RestartHotspot)
            runCurrent()

            env.runner.cancelHotspotStart()
            runCurrent()

            assertEquals(PauseCause.HOTSPOT_LOST, (env.state.value as RunState.Paused).cause)
            env.host.hotspotGate = null
            env.submit(RunCommand.RestartHotspot)
            runCurrent()
            assertTrue(env.state.value is RunState.Running)
        }

    @Test
    fun cancellingWithoutAStartDoesNothing() =
        runTest {
            val env = hotspotEnv()

            env.runner.cancelHotspotStart()
            runCurrent()

            assertTrue(env.state.value is RunState.Running)
            assertTrue(env.host.ended.isEmpty())
        }

    @Test
    fun aLostHotspotContinuesInTheExistingWifiOnlyOnRequest() =
        runTest {
            val env = hotspotEnv()
            env.host.hotspot.value = HotspotState.Lost
            runCurrent()
            // Das WLAN ist da, trotzdem wechselt die App nicht von selbst.
            env.wifiFlow.emit(WIFI)
            runCurrent()
            assertTrue(env.state.value is RunState.Paused)

            env.submit(RunCommand.SwitchToWifi)
            runCurrent()

            val running = env.state.value as RunState.Running
            assertEquals(WIFI, running.address)
            assertNull(running.hotspot)
            assertTrue(running.switchedToWifi)
            assertEquals(HostMode.EXISTING_WIFI, env.host.modes[spaceId])
            // Derselbe Server und Speicher, also dieselben Teilnehmer und Medien.
            assertEquals(1, env.servers.size)
            assertEquals(0, env.host.released)
            assertTrue(env.host.ended.isEmpty())

            // Danach gilt das Verhalten des vorhandenen WLAN: ohne WLAN pausiert der Server.
            env.wifiFlow.emit(null)
            runCurrent()
            assertEquals(PauseCause.NETWORK_LOST, (env.state.value as RunState.Paused).cause)
        }

    @Test
    fun withoutWifiTheSwitchExplainsAndStaysPaused() =
        runTest {
            val env = hotspotEnv()
            env.host.hotspot.value = HotspotState.Lost
            runCurrent()
            env.wifiNow = null
            val starts = env.servers.single().starts

            env.submit(RunCommand.SwitchToWifi)
            runCurrent()

            val paused = env.state.value as RunState.Paused
            assertEquals(PauseCause.HOTSPOT_LOST, paused.cause)
            assertTrue(paused.wifiMissing)
            assertEquals(starts, env.servers.single().starts)
            assertEquals(HostMode.HOTSPOT, env.host.modes[spaceId])
        }

    @Test
    fun aFailedBindInTheWifiStaysInTheHotspotMode() =
        runTest {
            val env = hotspotEnv()
            env.host.hotspot.value = HotspotState.Lost
            runCurrent()
            env.servers.single().refuseStarts = true

            env.submit(RunCommand.SwitchToWifi)
            runCurrent()

            assertEquals(PauseCause.HOTSPOT_LOST, (env.state.value as RunState.Paused).cause)
            assertEquals(HostMode.HOTSPOT, env.host.modes[spaceId])
            assertTrue(RunEvent.ResumeFailed in env.host.events)
        }

    @Test
    fun losingTheOwnWifiIsOnlyAHint() =
        runTest {
            val env = hotspotEnv()

            env.wifiFlow.emit(null)
            runCurrent()
            assertTrue((env.state.value as RunState.Running).ownWifiLost)

            env.wifiFlow.emit(WIFI)
            runCurrent()
            assertFalse((env.state.value as RunState.Running).ownWifiLost)
            assertEquals(0, env.servers.single().stops)
        }

    @Test
    fun theHotspotStaysForTheGraceAndThenStops() =
        runTest {
            val env = hotspotEnv()

            env.submit(RunCommand.Stop(StopReason.USER))
            runCurrent()
            assertEquals(0, env.host.hotspotStops)

            advanceTimeBy(SpaceRunner.CLOSE_GRACE_MILLIS + 1)
            runCurrent()
            assertEquals(1, env.host.hotspotStops)
        }

    @Test
    fun theEndOfTheServiceStopsTheHotspot() =
        runTest {
            val env = hotspotEnv()

            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()

            assertEquals(1, env.host.hotspotStops)
        }

    @Test
    fun aRestartAfterProcessDeathNeitherOpensAHotspotNorSwitchesToWifi() =
        runTest {
            val env = hotspotEnv()

            env.restartRunner(this).submit(RunCommand.Restart)
            runCurrent()

            assertEquals(1, env.host.hotspotStarts)
            assertEquals(1, env.servers.size)
            assertTrue(RunEvent.Interrupted in env.host.events)
        }

    @Test
    fun aCancellationWhileOpeningTheServerIsPassedOn() =
        runTest {
            val env = hotspotEnv { host.cancelOpen = true }

            assertEquals(true, env.runJob?.isCancelled)
            assertEquals(listOf(spaceId), env.host.aborted)
            assertEquals(1, env.host.hotspotStops)
        }

    @Test
    fun aCancellationWhileStoppingForAPauseIsPassedOnAndReleases() =
        runTest {
            val env = hotspotEnv()
            env.servers.single().cancelStop = true

            env.host.hotspot.value = HotspotState.Lost
            runCurrent()

            assertEquals(true, env.runJob?.isCancelled)
            assertEquals(1, env.host.released)
        }

    @Test
    fun aCancellationWhileClosingIsPassedOnAndReleases() =
        runTest {
            val env = hotspotEnv()
            env.servers.single().cancelStop = true

            env.submit(RunCommand.Stop(StopReason.DESTROYED))
            runCurrent()

            assertEquals(true, env.runJob?.isCancelled)
            assertEquals(1, env.host.released)
        }

    private inner class Env(
        testScope: TestScope,
    ) {
        val host = FakeHost()
        val servers = mutableListOf<FakeServer>()
        val wifiFlow = FakeWifi()
        var wifiNow: WifiAddress? = WIFI
        var setup: ServerSetup? = null
        var failStart = false

        /** Ein Port, der belegt ist: Bindung schlägt fehl. */
        var busyPort: Int? = null

        /** Auf diesem Port kommt der Abbruch des Dienstes während des Öffnens an. */
        var cancelledPort: Int? = null
        var inviteRenewed: Boolean = false
        private val stateFlow = MutableStateFlow<RunState>(RunState.Idle)
        val state: StateFlow<RunState> get() = stateFlow.asStateFlow()
        val beats = MemoryRunBeatStore()
        var runner: SpaceRunner

        /** Der Verarbeiter-Job. Wird er durch einen Abbruch beendet, ist er `cancelled`. */
        var runJob: Job? = null

        init {
            host.env = this
            runner = newRunner(testScope)
        }

        /** Ein neuer Verarbeiter auf denselben Fakes und demselben Speicher, wie nach einem Neustart des Dienstes. */
        fun restartRunner(testScope: TestScope): SpaceRunner {
            runner = newRunner(testScope)
            return runner
        }

        private fun newRunner(testScope: TestScope): SpaceRunner =
            SpaceRunner(
                scope = testScope.backgroundScope,
                clock = clock,
                host = host,
                state = stateFlow,
                beats = beats,
                heartbeatMillis = SpaceRunPolicy.HEARTBEAT_INTERVAL_MS,
                closeGraceMillis = SpaceRunner.CLOSE_GRACE_MILLIS,
            ).also { runJob = it.run() }

        fun submit(command: RunCommand) = runner.submit(command)

        fun newServer(): FakeServer = FakeServer(this).also { servers += it }
    }

    /** Wifi-Fake: der Verlauf der Netzsignale. */
    private class FakeWifi {
        private val flow = MutableSharedFlow<WifiAddress?>(replay = 0, extraBufferCapacity = 16)

        fun flow(): Flow<WifiAddress?> = flow.asSharedFlow()

        suspend fun emit(address: WifiAddress?) {
            flow.emit(address)
        }
    }

    private inner class FakeHost : RunHost {
        lateinit var env: Env
        val savedPorts = mutableListOf<Int>()

        /** Wird gesetzt, lässt das Speichern des Ports mit dieser Ausnahme scheitern. */
        var saveFailure: Exception? = null

        override suspend fun savePort(
            spaceId: SpaceId,
            port: Int,
        ) {
            saveFailure?.let { throw it }
            savedPorts += port
        }

        var locksAcquired = 0
        var locksReleased = 0
        var locksHeldNow = 0
        var idles = 0
        val expiries = mutableListOf<Long>()
        val expiryCancelled = mutableListOf<Unit>()
        val ended = mutableListOf<Pair<SpaceId, Long>>()
        val aborted = mutableListOf<SpaceId>()
        val pauses = mutableListOf<Pair<SpaceId, PauseEvent>>()
        val events = mutableListOf<RunEvent>()

        var exempt = true

        override suspend fun setupFor(
            spaceId: SpaceId,
            resuming: Boolean,
        ): ServerSetup? = env.setup?.takeIf { it.spaceId == spaceId }

        /** Der aktive Space der Datenbank: der Einrichtungsstand, solange er nicht beendet oder abgebrochen wurde. */
        override suspend fun activeSpan(): ActiveSpan? {
            val setup = env.setup?.takeIf { it.persisted } ?: return null
            if (ended.any { it.first == setup.spaceId } || setup.spaceId in aborted) return null
            return ActiveSpan(setup.spaceId, setup.startedAtMillis, setup.expiresAtMillis)
        }

        override fun batteryExempt(): Boolean = exempt

        override suspend fun openServer(
            setup: ServerSetup,
            closure: SpaceClosure,
        ): OpenedServer {
            if (cancelOpen) throw CancellationException("Dienst beendet.")
            return OpenedServer(env.newServer(), release = { released++ }, inviteRenewed = env.inviteRenewed)
        }

        var cancelOpen = false
        var released = 0

        val hotspot = MutableStateFlow<HotspotState>(HotspotState.Off)
        var hotspotResult: HotspotState = hotspotRunning()
        var hotspotStarts = 0
        var hotspotStops = 0
        var hotspotGate: CompletableDeferred<Unit>? = null
        var hotspotAlertDismissals = 0
        var alertDismissals = 0

        override fun dismissAlert() {
            alertDismissals++
        }

        override fun dismissHotspotAlert() {
            hotspotAlertDismissals++
        }

        val modes = mutableMapOf<SpaceId, HostMode>()

        override suspend fun startHotspot(): HotspotState {
            hotspotStarts++
            // Ein offenes Gate hält den Start an, wie ein Gerät, das sich Zeit lässt.
            hotspotGate?.await()
            hotspot.value = hotspotResult
            return hotspotResult
        }

        override fun stopHotspot() {
            hotspotStops++
            hotspot.value = HotspotState.Off
        }

        override fun hotspotState(): StateFlow<HotspotState> = hotspot

        override fun rememberMode(
            spaceId: SpaceId,
            mode: HostMode,
        ) {
            modes[spaceId] = mode
        }

        override fun savedMode(spaceId: SpaceId): HostMode = modes[spaceId] ?: HostMode.EXISTING_WIFI

        override fun currentWifi(): WifiAddress? = env.wifiNow

        var verdictFor: (WifiAddress) -> WifiVerdict = { WifiVerdict.Allowed }

        override fun wifiVerdict(address: WifiAddress): WifiVerdict = verdictFor(address)

        override fun wifiChanges(): Flow<WifiAddress?> = env.wifiFlow.flow()

        override fun acquireLocks() {
            locksAcquired++
            locksHeldNow++
        }

        override fun releaseLocks() {
            locksReleased++
            locksHeldNow = 0
        }

        override fun scheduleExpiry(atMillis: Long) {
            expiries += atMillis
        }

        val extended = mutableListOf<Pair<SpaceId, Long>>()
        var refuseExtensions = false

        override suspend fun extendSpace(
            spaceId: SpaceId,
            endsAtMillis: Long,
        ): Boolean = !refuseExtensions

        override fun onExtended(
            spaceId: SpaceId,
            endsAtMillis: Long,
        ) {
            extended += spaceId to endsAtMillis
        }

        override fun cancelExpiry() {
            expiryCancelled += Unit
        }

        override suspend fun endSpace(
            spaceId: SpaceId,
            endedAtMillis: Long,
        ) {
            ended += spaceId to endedAtMillis
        }

        override suspend fun abortStart(spaceId: SpaceId) {
            aborted += spaceId
        }

        /** Die Merkung des wartenden Start, wie sie die Einstellungsdatei des Dienstes hält. */
        var queued: SpaceId? = null
        val marks = mutableListOf<SpaceId>()

        override fun markQueued(spaceId: SpaceId) {
            queued = spaceId
            marks += spaceId
        }

        override fun clearQueued() {
            queued = null
        }

        override fun queuedStart(): SpaceId? = queued

        override suspend fun recordPause(
            spaceId: SpaceId,
            event: PauseEvent,
        ) {
            pauses += spaceId to event
        }

        override fun onEvent(event: RunEvent) {
            events += event
        }

        override fun onRunningTick(state: RunState.Running) = Unit

        var closings = 0

        override fun onClosing() {
            closings++
        }

        override fun onIdle() {
            idles++
        }
    }

    /** Server-Fake mit Zählern. [refuseStarts] lässt jeden weiteren Start scheitern. */
    private inner class FakeServer(
        private val env: Env,
    ) : LocalServer {
        private val running = MutableStateFlow<ServerState>(ServerState.Stopped)
        private val startCount = AtomicInteger()
        private val stopCount = AtomicInteger()
        var refuseStarts = false
        var cancelStop = false
        val requestedPorts = mutableListOf<Int>()
        val starts: Int get() = startCount.get()
        val stops: Int get() = stopCount.get()

        override val state: StateFlow<ServerState> = running.asStateFlow()

        override suspend fun start(config: ServerConfig): Int {
            startCount.incrementAndGet()
            requestedPorts += config.port
            if (env.failStart || refuseStarts) throw IllegalStateException("Bindung verweigert")
            if (config.port != 0 && config.port == env.busyPort) throw IllegalStateException("Port belegt")
            if (config.port != 0 && config.port == env.cancelledPort) throw CancellationException("Dienst beendet.")
            val port = if (config.port != 0) config.port else FAKE_PORT
            running.value = ServerState.Running(port)
            return port
        }

        override suspend fun stop() {
            stopCount.incrementAndGet()
            if (cancelStop) throw CancellationException("Dienst beendet.")
            running.value = ServerState.Stopped
        }
    }

    /** Uhr des Tests. [skip] lässt die Zeit springen, ohne dass der Verarbeiter Herzschläge sieht. */
    private inner class FakeClock : RunClock {
        private var wall = START
        private var elapsed = 1_000_000L
        private var uptime = 1_000_000L

        override fun wallMillis(): Long = wall

        override fun elapsedMillis(): Long = elapsed

        override fun uptimeMillis(): Long = uptime

        fun advance(millis: Long) {
            wall += millis
            elapsed += millis
            uptime += millis
        }

        /** Der Dienst pausiert: Die Wand-Uhr und die Laufzeit gehen weiter, der Herzschlag fehlt. */
        fun skip(millis: Long) = advance(millis)

        /** Die Wand-Uhr wird zurückgestellt, die Laufzeit läuft unverändert weiter. */
        fun turnBackWall(millis: Long) {
            wall -= millis
        }
    }

    private companion object {
        const val START = 1_800_000_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
        const val FAKE_PORT = 8787
        const val FIXED_PORT = 5_000
        val WIFI = WifiAddress("192.168.1.20", 24, gateway = "192.168.1.1")
    }
}
