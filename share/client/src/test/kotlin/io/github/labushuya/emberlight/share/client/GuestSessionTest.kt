package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.URL
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

private const val SPACE = "Grillabend"
private const val FINGERPRINT = "ab"

internal class FakeRequest(
    val wpa3: Boolean,
    val timeoutMillis: Int,
    val emit: (WifiEvent) -> Unit,
) {
    var closed = false
}

internal class FakeWifi(
    override val wpa3Supported: Boolean = true,
) : GuestWifi {
    override val enabled = MutableStateFlow(true)
    val requests = mutableListOf<FakeRequest>()
    val open get() = requests.count { !it.closed }
    val last get() = requests.last()
    var mostOpen = 0

    override fun request(
        ssid: String,
        passphrase: String,
        wpa3: Boolean,
        timeoutMillis: Int,
        onEvent: (WifiEvent) -> Unit,
    ): AutoCloseable {
        val request = FakeRequest(wpa3, timeoutMillis, onEvent)
        requests += request
        mostOpen = maxOf(mostOpen, open)
        return AutoCloseable { request.closed = true }
    }

    fun connect() = last.emit(WifiEvent.Available(BoundNetwork { throw IOException("Kein echtes Netz.") }))

    fun lose() = last.emit(WifiEvent.Lost)

    fun refuse() = last.emit(WifiEvent.Unavailable)
}

internal class FakeVault : GuestVault {
    var stored: GuestMembership? = null

    /** Das bekannte Ende ist vorbei: kein Zugang mehr nach der Uhr, aber noch gemerkt. */
    var expired = false

    override fun load() = stored.takeUnless { expired }

    override fun remembered() = stored

    override fun save(membership: GuestMembership) {
        stored = membership
    }

    override fun extend(endsAtEpochSeconds: Long) = Unit

    override fun clear() {
        stored = null
    }
}

internal class FakeRole : GuestRole {
    var free = true
    var held = 0

    override suspend fun claim(): Boolean {
        if (free) held++
        return free
    }

    override fun release() {
        held--
    }
}

/** Der Gastgeber im Test: Antworten setzt der Test, Aufrufe zählt er. */
internal class FakeHost : GuestLinks {
    var answer = CompletableDeferred<JoinResult>()
    var joinFailure: Exception? = null
    var meFailure: Exception? = null
    var spaceFailure: Exception? = null

    /** Antwortet der Gastgeber langsam, verzögert sich jede Auskunft um so viel. */
    var spaceDelayMillis = 0L
    var joins = 0
    var cancelled = 0
    var mes = 0
    var spaces = 0
    var leaves = 0

    /** Solange offen, hängt die Abmeldung. */
    var leaveGate: CompletableDeferred<Unit>? = null
    var full: ((Boolean) -> Unit)? = null
    val networks = mutableListOf<BoundNetwork>()

    val calls get() = joins + mes + spaces + leaves

    fun admit() {
        answer.complete(JoinResult.Admitted("token", "p1", "Anna", "space-1"))
    }

    override fun open(
        network: BoundNetwork,
        target: GuestTarget,
        token: String?,
    ): GuestLink {
        networks += network
        return object : GuestLink {
            override suspend fun join(
                inviteSecret: String,
                displayName: String,
                onWaiting: () -> Unit,
                onFull: (Boolean) -> Unit,
            ): JoinResult {
                joins++
                joinFailure?.let { throw it }
                onWaiting()
                full = onFull
                try {
                    return answer.await()
                } finally {
                    if (!answer.isCompleted) cancelled++
                }
            }

            override suspend fun me(): Member {
                mes++
                meFailure?.let { throw it }
                return Member("space-1", "p1", "Anna", "guest")
            }

            override suspend fun space(): SpaceInfo {
                spaces++
                if (spaceDelayMillis > 0) delay(spaceDelayMillis)
                spaceFailure?.let { throw it }
                return SpaceInfo(SPACE, 1, 0, 3_600, null, 1, UploadLimits(1, 1))
            }

            override suspend fun leave() {
                leaves++
                leaveGate?.await()
            }

            override fun close() = Unit
        }
    }
}

/** Die Zustandsmaschine des Gasts gegen einen falschen WLAN-Rand, in virtueller Zeit. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestSessionTest {
    private val wifi = FakeWifi()
    private val host = FakeHost()
    private val vault = FakeVault()
    private val role = FakeRole()

    private fun target(security: WifiSecurity = WifiSecurity.TRANSITION) =
        GuestTarget("netz", "passwort", security, "192.168.43.1", 4443, FINGERPRINT, "geheim", SPACE)

    private fun TestScope.session(sdk: Int = 34) =
        GuestSession(backgroundScope, wifi, host, vault, role, sdk, nowMillis = { 0L }, elapsedMillis = { 0L })

    private fun TestScope.asking(
        sdk: Int = 34,
        security: WifiSecurity = WifiSecurity.TRANSITION,
    ): GuestSession {
        val session = session(sdk)
        session.join(target(security), "Anna")
        runCurrent()
        return session
    }

    private fun TestScope.waiting(sdk: Int = 34): GuestSession {
        val session = asking(sdk)
        wifi.connect()
        runCurrent()
        assertEquals(GuestState.Waiting(SPACE), session.state.value)
        return session
    }

    private fun TestScope.joined(sdk: Int = 34): GuestSession {
        val session = waiting(sdk)
        host.admit()
        runCurrent()
        assertEquals(GuestState.Joined(SPACE), session.state.value)
        return session
    }

    private fun TestScope.pass(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun aJoinByTheUserWaitsTwoMinutesAndThenOffersARetry() =
        runTest {
            val session = asking()
            assertEquals(120_000, wifi.last.timeoutMillis)

            pass(119_000)
            assertEquals(GuestState.Connecting(SPACE), session.state.value)
            pass(7_000)

            assertEquals(
                GuestState.Failed(SPACE, GuestProblem.WIFI_REFUSED, admitted = false, canRetry = true),
                session.state.value,
            )
            assertEquals(0, wifi.open)
            assertEquals(0, role.held)

            session.retry()
            runCurrent()
            assertEquals("Auch „Erneut versuchen“", 120_000, wifi.last.timeoutMillis)
        }

    @Test
    fun theReturnAfterALossWaitsOneMinutePerAttempt() =
        runTest {
            val session = joined()
            wifi.lose()
            runCurrent()
            pass(1_000)
            assertEquals(2, wifi.requests.size)
            assertEquals(60_000, wifi.last.timeoutMillis)

            // Ohne Meldung von Android endet der Versuch nach dem eigenen Zeitlimit, dann folgt die Pause.
            pass(64_999)
            assertEquals(1, wifi.open)
            pass(1)
            assertEquals(0, wifi.open)
            pass(5_000)
            assertEquals(3, wifi.requests.size)
            assertEquals(60_000, wifi.last.timeoutMillis)
            assertEquals(GuestState.Reconnecting(SPACE, wifiOff = false, admitted = true), session.state.value)
        }

    @Test
    fun cancelDuringTheLongWaitActsAtOnce() =
        runTest {
            val session = asking()
            pass(90_000)
            assertEquals(1, wifi.open)

            session.cancel()
            assertEquals(GuestState.Idle, session.state.value)
            runCurrent()

            assertEquals(0, wifi.open)
            assertEquals(0, role.held)
        }

    /** Verschlüsselung je Anfrage, wenn jede abgelehnt wird und jedes Mal „Erneut versuchen“ folgt. */
    private fun TestScope.kindsOfRetries(
        security: WifiSecurity,
        sdk: Int,
    ): List<Int> {
        val before = wifi.requests.size
        val session = asking(sdk, security)
        repeat(5) {
            wifi.refuse()
            runCurrent()
            session.retry()
            runCurrent()
        }
        val kinds = wifi.requests.drop(before).map { if (it.wpa3) 3 else 2 }
        session.cancel()
        runCurrent()
        return kinds
    }

    @Test
    fun theFirstRetryKeepsTheEncryptionOfATransitionNetwork() =
        runTest {
            assertEquals(listOf(3, 3, 2, 3, 3, 2), kindsOfRetries(WifiSecurity.TRANSITION, sdk = 29))
            assertEquals(listOf(2, 2, 3, 2, 2, 3), kindsOfRetries(WifiSecurity.TRANSITION, sdk = 34))
        }

    @Test
    fun anUnknownKindAlternatesWithEveryRetry() =
        runTest {
            assertEquals(listOf(2, 3, 2, 3, 2, 3), kindsOfRetries(WifiSecurity.UNKNOWN, sdk = 29))
            assertEquals(listOf(2, 3, 2, 3, 2, 3), kindsOfRetries(WifiSecurity.UNKNOWN, sdk = 34))
        }

    @Test
    fun aKnownSingleKindNeverChanges() =
        runTest {
            assertEquals(List(6) { 3 }, kindsOfRetries(WifiSecurity.WPA3, sdk = 29))
            assertEquals(List(6) { 2 }, kindsOfRetries(WifiSecurity.WPA2, sdk = 34))
        }

    @Test
    fun withoutAFailureTapThereIsNoSecondRequest() =
        runTest {
            val session = asking(sdk = 29)
            assertTrue("Android 10 beginnt mit WPA3", wifi.last.wpa3)
            wifi.refuse()
            runCurrent()

            pass(600_000)
            assertEquals("Ohne Knopfdruck kein zweiter Dialog", 1, wifi.requests.size)

            session.retry()
            runCurrent()
            assertEquals(2, wifi.requests.size)
        }

    @Test
    fun aNewerDeviceStartsWithWpa2() =
        runTest {
            asking(sdk = 30)

            assertFalse(wifi.last.wpa3)
        }

    @Test
    fun wifiOffIsSaidAtOnce() =
        runTest {
            wifi.enabled.value = false

            val session = asking()

            assertEquals(
                GuestState.Failed(SPACE, GuestProblem.WIFI_OFF, admitted = false, canRetry = true),
                session.state.value,
            )
            assertTrue(wifi.requests.isEmpty())
        }

    @Test
    fun aSecondTapDoesNotAskTwice() =
        runTest {
            val session = asking()

            session.join(target(), "Anna")
            runCurrent()

            assertEquals(1, wifi.requests.size)
        }

    @Test
    fun cancelAndJoinAtOnceNeverLeaveTwoRequests() =
        runTest {
            val session = waiting()

            session.cancel()
            session.join(target(), "Anna")
            runCurrent()

            assertEquals(2, wifi.requests.size)
            assertEquals(1, wifi.open)
            assertEquals(1, wifi.mostOpen)
        }

    @Test
    fun aRunningSpaceOfOnesOwnBlocksTheJoin() =
        runTest {
            role.free = false

            val session = asking()

            assertEquals(GuestState.Ended(SPACE, GuestEnd.HOST_ACTIVE), session.state.value)
            assertTrue(wifi.requests.isEmpty())
        }

    @Test
    fun admittedMeansStoredAndJoined() =
        runTest {
            joined()

            assertEquals("token", vault.stored?.token)
            assertEquals("space-1", vault.stored?.spaceId)
            assertEquals(1, wifi.open)
        }

    @Test
    fun aFullSpaceIsShownWhileWaiting() =
        runTest {
            val session = waiting()

            host.full?.invoke(true)

            assertEquals(GuestState.Waiting(SPACE, full = true), session.state.value)
        }

    @Test
    fun everyAnswerHasItsOwnEnd() =
        runTest {
            val cases =
                mapOf(
                    JoinResult.Rejected to GuestEnd.REJECTED,
                    JoinResult.Expired to GuestEnd.REQUEST_EXPIRED,
                    JoinResult.Withdrawn to GuestEnd.REQUEST_WITHDRAWN,
                    JoinResult.SpaceEnded to GuestEnd.SPACE_ENDED,
                )
            val session = session()
            for ((answer, reason) in cases) {
                host.answer = CompletableDeferred(answer)
                session.join(target(), "Anna")
                runCurrent()
                wifi.connect()
                runCurrent()

                assertEquals(GuestState.Ended(SPACE, reason), session.state.value)
                assertEquals(0, wifi.open)
                session.acknowledge()
                assertEquals(GuestState.Idle, session.state.value)
            }
        }

    @Test
    fun aForeignKeyStopsWithItsOwnMessage() =
        runTest {
            host.joinFailure = SSLHandshakeException("x").apply { initCause(CertificateException("Fremd.")) }
            val session = asking()

            wifi.connect()
            runCurrent()

            assertEquals(GuestState.Ended(SPACE, GuestEnd.WRONG_KEY), session.state.value)
            assertEquals(0, wifi.open)
        }

    @Test
    fun anOldCodeAsksForANewScan() =
        runTest {
            host.joinFailure = SpaceApiException(403, "invite_invalid")
            val session = asking()

            wifi.connect()
            runCurrent()

            assertEquals(GuestState.Ended(SPACE, GuestEnd.CODE_INVALID), session.state.value)
        }

    @Test
    fun cancelWithdrawsAndReleasesInEveryState() =
        runTest {
            val connecting = asking()
            connecting.cancel()
            runCurrent()
            assertEquals(GuestState.Idle, connecting.state.value)
            assertEquals(0, wifi.open)

            val waiting = waiting()
            waiting.cancel()
            runCurrent()
            assertEquals(GuestState.Idle, waiting.state.value)
            assertEquals("Die Anfrage wird zurückgezogen", 1, host.cancelled)
            assertEquals(0, wifi.open)

            val failed = asking()
            wifi.refuse()
            runCurrent()
            failed.cancel()
            runCurrent()
            assertEquals(GuestState.Idle, failed.state.value)

            val lost = waiting()
            wifi.enabled.value = false
            wifi.lose()
            runCurrent()
            lost.cancel()
            runCurrent()
            wifi.enabled.value = true
            pass(60_000)
            assertEquals(GuestState.Idle, lost.state.value)
            assertEquals(0, wifi.open)
            assertEquals(0, role.held)
            assertEquals("Nie zwei Anfragen zugleich", 1, wifi.mostOpen)
        }

    @Test
    fun cancelWhileJoinedKeepsTheAccessAndLeaveDropsIt() =
        runTest {
            val session = joined()
            session.cancel()
            runCurrent()
            assertEquals(0, wifi.open)
            assertEquals("token", vault.stored?.token)

            session.leave()
            runCurrent()

            assertNull(vault.stored)
            assertEquals(GuestState.Idle, session.state.value)
        }

    @Test
    fun leavingTellsTheHostAndReleasesTheNetwork() =
        runTest {
            val session = joined()

            session.leave()
            runCurrent()

            assertEquals(1, host.leaves)
            assertEquals(GuestState.Idle, session.state.value)
            assertNull(vault.stored)
            assertEquals(0, wifi.open)
            assertEquals(0, role.held)
        }

    @Test
    fun aNetworkLostWhileLeavingNeverAsksAgain() =
        runTest {
            val session = joined()
            host.leaveGate = CompletableDeferred()
            session.leave()
            runCurrent()

            wifi.lose()
            pass(120_000)

            assertEquals(GuestState.Idle, session.state.value)
            assertEquals("Keine neue WLAN-Anfrage", 1, wifi.requests.size)
            assertEquals("Keine neue Anfrage beim Gastgeber", 1, host.joins)
            assertEquals(0, wifi.open)
            assertEquals(0, role.held)
        }

    @Test
    fun hiddenTheHostIsAskedRarelyAndHidingTriggersNothing() =
        runTest {
            val session = joined()
            val before = host.calls

            // Galerie oder Hintergrund: nur noch die seltene Nachfrage, alle 10 s.
            pass(60_000)
            assertEquals(before + 6, host.calls)

            session.setVisible(true)
            runCurrent()
            assertEquals("Beim Zeigen sofort", before + 7, host.calls)
            pass(11_000)
            assertEquals(before + 9, host.calls)

            val shown = host.calls
            session.setVisible(false)
            runCurrent()
            assertEquals("Das Verdecken löst nichts aus", shown, host.calls)
        }

    @Test
    fun anEndByTheClockWhileDisconnectedIsSaidAsEndedAndTheAccessStaysRemembered() =
        runTest {
            val session = joined()
            vault.expired = true

            wifi.lose()
            runCurrent()
            pass(1_000)
            repeat(4) {
                wifi.refuse()
                pass(60_000)
            }

            assertEquals(GuestState.Ended(SPACE, GuestEnd.SPACE_ENDED), session.state.value)
            assertTrue("Für den Fall, dass verlängert wurde", vault.stored != null)
        }

    @Test
    fun anExtensionDuringTheAbsenceBringsTheGuestBackWithoutAsking() =
        runTest {
            vault.stored = GuestMembership(FINGERPRINT, "space-1", SPACE, "token", 0)
            vault.expired = true
            val session = asking()

            wifi.connect()
            runCurrent()

            assertEquals(GuestState.Joined(SPACE), session.state.value)
            assertEquals(0, host.joins)
        }

    @Test
    fun removedAndEndedDropTheAccess() =
        runTest {
            for ((status, reason) in listOf(401 to GuestEnd.REMOVED, 410 to GuestEnd.SPACE_ENDED)) {
                host.spaceFailure = null
                host.answer = CompletableDeferred()
                vault.stored = null
                val session = joined()
                host.spaceFailure = SpaceApiException(status, "x")

                session.setVisible(true)
                runCurrent()

                assertEquals(GuestState.Ended(SPACE, reason), session.state.value)
                assertNull(vault.stored)
                assertEquals(0, wifi.open)
            }
        }

    @Test
    fun aLostNetworkSendsNothingMoreAndReleasesTheRequest() =
        runTest {
            joined()
            val used = host.networks.last()
            wifi.enabled.value = false

            wifi.lose()
            runCurrent()

            assertEquals(0, wifi.open)
            val refused = runCatching { used.open(URL("https://192.168.43.1:4443/api/v1/space")) }
            assertEquals("Netz verloren.", refused.exceptionOrNull()?.message)
        }

    @Test
    fun withWifiOffItWaitsAndThenAsksAnew() =
        runTest {
            val session = joined()
            wifi.enabled.value = false
            wifi.lose()
            runCurrent()

            pass(600_000)
            assertEquals(GuestState.Reconnecting(SPACE, wifiOff = true, admitted = true), session.state.value)
            assertEquals(1, wifi.requests.size)

            wifi.enabled.value = true
            pass(1_000)
            assertEquals(2, wifi.requests.size)
            wifi.connect()
            runCurrent()

            assertEquals(GuestState.Joined(SPACE), session.state.value)
            assertEquals("Ohne neue Zulassung", 1, host.joins)
            assertEquals(1, host.mes)
        }

    @Test
    fun whenWifiComesBackTheFirstAttemptFollowsWithoutAPause() =
        runTest {
            joined()
            wifi.enabled.value = false
            wifi.lose()
            runCurrent()

            wifi.enabled.value = true
            runCurrent()

            assertEquals(2, wifi.requests.size)
            // Die weiteren Versuche behalten ihre Pausen.
            wifi.refuse()
            runCurrent()
            pass(4_999)
            assertEquals(2, wifi.requests.size)
            pass(1)
            assertEquals(3, wifi.requests.size)
        }

    @Test
    fun aRequestIsOnlyMadeInTheForeground() =
        runTest {
            val session = joined()
            session.setForeground(false)
            wifi.lose()

            pass(600_000)
            assertEquals(1, wifi.requests.size)

            session.setForeground(true)
            pass(1_000)
            assertEquals(2, wifi.requests.size)
        }

    @Test
    fun outOfRangeItRetriesAFewTimesWithGrowingPauses() =
        runTest {
            val session = joined(sdk = 34)
            wifi.lose()
            runCurrent()

            for ((index, pause) in listOf(1_000L, 5_000L, 15_000L, 30_000L).withIndex()) {
                pass(pause - 1)
                assertEquals(index + 1, wifi.requests.size)
                pass(1)
                assertEquals(index + 2, wifi.requests.size)
                wifi.refuse()
                runCurrent()
            }
            // Danach lange Pausen: 1, 2 und sechsmal 5 Minuten.
            for ((index, pause) in (listOf(60_000L, 120_000L) + List(6) { 300_000L }).withIndex()) {
                assertEquals(
                    GuestState.Reconnecting(SPACE, wifiOff = false, admitted = true, waiting = true),
                    session.state.value,
                )
                pass(pause - 1)
                assertEquals(index + 5, wifi.requests.size)
                pass(1)
                assertEquals(index + 6, wifi.requests.size)
                wifi.refuse()
                runCurrent()
            }
            pass(3_600_000)

            assertEquals("Obergrenze", 13, wifi.requests.size)
            assertEquals("Immer dieselbe Verschlüsselung", setOf(false), wifi.requests.map { it.wpa3 }.toSet())
            assertEquals(0, wifi.open)
            assertEquals(
                GuestState.Failed(SPACE, GuestProblem.CONNECTION_LOST, admitted = true, canRetry = true),
                session.state.value,
            )
        }

    private fun TestScope.patient(session: GuestSession) {
        wifi.lose()
        runCurrent()
        for (pause in listOf(1_000L, 5_000L, 15_000L, 30_000L)) {
            pass(pause)
            wifi.refuse()
            runCurrent()
        }
        assertEquals(
            GuestState.Reconnecting(SPACE, wifiOff = false, admitted = true, waiting = true),
            session.state.value,
        )
    }

    @Test
    fun theButtonEndsALongPauseAndAsksExactlyLikeTheAutomaticAttempt() =
        runTest {
            val session = joined()
            patient(session)
            val automatic = wifi.last

            session.retry()
            session.retry()
            runCurrent()

            assertEquals("Ein Knopfdruck, eine Anfrage", 6, wifi.requests.size)
            assertEquals(automatic.wpa3, wifi.last.wpa3)
            assertEquals(automatic.timeoutMillis, wifi.last.timeoutMillis)
            assertEquals(1, wifi.mostOpen)
            wifi.connect()
            runCurrent()
            assertEquals(GuestState.Joined(SPACE), session.state.value)
        }

    @Test
    fun comingBackToTheForegroundEndsALongPause() =
        runTest {
            val session = joined()
            patient(session)

            session.setForeground(false)
            runCurrent()
            assertEquals(5, wifi.requests.size)
            session.setForeground(true)
            runCurrent()

            assertEquals(6, wifi.requests.size)
        }

    @Test
    fun wifiOffDuringALongPauseIsSaidAtOnce() =
        runTest {
            val session = joined()
            patient(session)

            wifi.enabled.value = false
            runCurrent()

            assertEquals(GuestState.Reconnecting(SPACE, wifiOff = true, admitted = true), session.state.value)
            assertEquals(5, wifi.requests.size)
        }

    @Test
    fun theTraceNamesTheTimesWithoutSecrets() =
        runTest {
            val trace = GuestTrace(nowMillis = { testScheduler.currentTime })
            val session =
                GuestSession(
                    backgroundScope,
                    wifi,
                    host,
                    vault,
                    role,
                    34,
                    nowMillis = { 0L },
                    elapsedMillis = { 0L },
                    trace = trace,
                )
            session.join(target(), "Anna")
            runCurrent()
            wifi.refuse()
            runCurrent()
            session.retry()
            runCurrent()
            pass(126_000)

            val texts = trace.entries().map { it.text }
            assertEquals("anfrage quelle=beitritt wpa=2 wlan=an vordergrund=an", texts[0])
            assertTrue(texts.any { it.startsWith("onUnavailable nach=") })
            assertTrue(texts.any { it.startsWith("anfrage quelle=knopf wpa=2") })
            assertTrue(texts.any { it.startsWith("eigenes-zeitlimit nach=") })
            assertTrue(texts.any { it.startsWith("geloest nach=") })
            for (secret in listOf("netz", "passwort", "192.168", "geheim", "Anna", SPACE)) {
                assertFalse(secret, texts.any { secret in it })
            }
        }

    @Test
    fun withoutTheDebugSwitchNothingIsRecordedOrAsked() {
        var asked = 0
        val trace = GuestTrace(surroundings = { "${asked++}" }, recording = false)

        trace.record("anfrage")

        assertTrue(trace.entries().isEmpty())
        assertEquals(0, asked)
    }

    @Test
    fun androidTenGetsOneDialogAndNoChain() =
        runTest {
            val session = joined(sdk = 29)
            wifi.lose()
            pass(1_000)
            assertEquals(2, wifi.requests.size)
            wifi.refuse()
            pass(600_000)

            assertEquals(2, wifi.requests.size)
            assertEquals(
                GuestState.Failed(SPACE, GuestProblem.CONNECTION_LOST, admitted = true, canRetry = true),
                session.state.value,
            )
        }

    @Test
    fun androidTenReturnWaitsTwoMinutesAndKeepsTheGuest() =
        runTest {
            val session = joined(sdk = 29)
            wifi.lose()
            runCurrent()
            pass(1_000)
            assertEquals(120_000, wifi.last.timeoutMillis)

            // Das Zeitlimit läuft wie beim Beitritt. Während der Wartezeit bleibt der Gast drin: kein Abmelden beim
            // Gastgeber, Zugang und Dienst bleiben.
            pass(124_999)
            assertEquals(1, wifi.open)
            assertEquals(GuestState.Reconnecting(SPACE, wifiOff = false, admitted = true), session.state.value)
            assertEquals(1, role.held)
            assertEquals(0, host.leaves)
            assertNotNull(vault.load())

            pass(1)
            assertEquals(0, wifi.open)
            assertEquals(
                GuestState.Failed(SPACE, GuestProblem.CONNECTION_LOST, admitted = true, canRetry = true),
                session.state.value,
            )
        }

    @Test
    fun androidElevenReturnStillWaitsOneMinute() =
        runTest {
            joined(sdk = 30)
            wifi.lose()
            runCurrent()
            pass(1_000)
            assertEquals(60_000, wifi.last.timeoutMillis)
        }

    @Test
    fun aRemovalDuringTheAbsenceIsReportedOnReturn() =
        runTest {
            val session = joined()
            wifi.lose()
            pass(1_000)
            host.meFailure = SpaceApiException(401, "unauthorized")

            wifi.connect()
            runCurrent()

            assertEquals(GuestState.Ended(SPACE, GuestEnd.REMOVED), session.state.value)
            assertNull(vault.stored)
        }

    @Test
    fun aFreshScanWithAnInvalidTokenSimplyAsksAgain() =
        runTest {
            vault.stored = GuestMembership(FINGERPRINT, "space-0", SPACE, "old", Long.MAX_VALUE)
            host.meFailure = SpaceApiException(401, "unauthorized")
            val session = session()
            session.join(target(), "Anna")
            runCurrent()

            wifi.connect()
            runCurrent()

            assertEquals(GuestState.Waiting(SPACE), session.state.value)
            assertNull(vault.stored)
        }

    @Test
    fun aStoredTokenComesBackWithoutAskingAfterARestartOfTheApp() =
        runTest {
            vault.stored = GuestMembership(FINGERPRINT, "space-1", SPACE, "token", Long.MAX_VALUE)
            val session = session()
            assertEquals(
                GuestState.Failed(SPACE, GuestProblem.SCAN_AGAIN, admitted = true, canRetry = false),
                session.state.value,
            )

            session.join(target(), "Anna")
            runCurrent()
            wifi.connect()
            runCurrent()

            assertEquals(GuestState.Joined(SPACE), session.state.value)
            assertEquals(0, host.joins)
        }

    @Test
    fun aSilentHostIsReported() =
        runTest {
            host.answer = CompletableDeferred(JoinResult.ConnectionLost)
            val session = asking()
            host.joinFailure = IOException("still")

            wifi.connect()
            pass(10_000)

            assertEquals(
                GuestState.Failed(SPACE, GuestProblem.HOST_UNREACHABLE, admitted = false, canRetry = true),
                session.state.value,
            )
            assertEquals(0, wifi.open)
        }
}
