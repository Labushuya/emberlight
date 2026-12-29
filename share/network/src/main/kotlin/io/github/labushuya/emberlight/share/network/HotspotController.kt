package io.github.labushuya.emberlight.share.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Lebenszyklus des LocalOnlyHotspot (ADR 0024). Jeder Start und Stopp zählt [generation] hoch. Rückrufe einer früheren
 * Sitzung ändern nichts mehr, eine verspätet eintreffende Reservierung wird sofort geschlossen.
 *
 * Auf `onStopped` ist kein Verlass: Solange der Hotspot läuft, prüft der Controller die Schnittstelle selbst.
 */
class HotspotController(
    private val platform: HotspotPlatform,
    private val interfaces: InterfaceSource,
    private val scope: CoroutineScope,
    private val startTimeoutMillis: Long = START_TIMEOUT_MILLIS,
    private val addressTimeoutMillis: Long = ADDRESS_TIMEOUT_MILLIS,
    private val addressPollMillis: Long = ADDRESS_POLL_MILLIS,
    private val watchMillis: Long = WATCH_MILLIS,
) : Hotspot {
    private val lock = Any()
    private val mutableState = MutableStateFlow<HotspotState>(HotspotState.Off)
    private var generation = 0
    private var reservation: HotspotReservation? = null
    private var watch: Job? = null

    /** Der letzte Auftrag an Android, erledigt mit dessen erster Antwort. Er lässt sich nicht zurückziehen. */
    private var openRequest: CompletableDeferred<Unit>? = null

    override val state: StateFlow<HotspotState> = mutableState.asStateFlow()

    override suspend fun start(): HotspotState {
        val own =
            synchronized(lock) {
                release(HotspotState.Starting)
                generation
            }
        try {
            // Nach einem Abbruch ist der alte Auftrag noch offen. Android nimmt erst nach seiner Antwort einen neuen an.
            synchronized(lock) { openRequest }?.let { withTimeoutOrNull(startTimeoutMillis) { it.await() } }
            if (synchronized(lock) { own != generation }) return HotspotState.Failed(HotspotFailure.GENERIC)
            val before = interfaces.addresses().orEmpty()
            val failure =
                withTimeoutOrNull(startTimeoutMillis) { Box(awaitReservation(own)) }
                    ?: return fail(own, HotspotFailure.TIMEOUT)
            failure.value?.let { return fail(own, it) }
            val current = synchronized(lock) { reservation.takeIf { own == generation } }
            val credentials = current?.credentials() ?: return fail(own, HotspotFailure.GENERIC)
            val address = awaitAddress(before) ?: return fail(own, HotspotFailure.NO_ADDRESS)
            return synchronized(lock) {
                // Das System kann den Hotspot während des Wartens beendet haben.
                if (own != generation || reservation !== current) {
                    HotspotState.Failed(HotspotFailure.GENERIC)
                } else {
                    val running = HotspotState.Running(credentials, address)
                    mutableState.value = running
                    watch = scope.launch { watch(own, address) }
                    running
                }
            }
        } catch (cancelled: CancellationException) {
            synchronized(lock) { if (own == generation) release(HotspotState.Off) }
            throw cancelled
        }
    }

    override fun stop() {
        synchronized(lock) { release(HotspotState.Off) }
    }

    /** Nur unter [lock]. Beendet die Sitzung und setzt [next]. */
    private fun release(next: HotspotState) {
        generation += 1
        watch?.cancel()
        watch = null
        reservation?.let(::closeQuietly)
        reservation = null
        mutableState.value = next
    }

    private fun closeQuietly(target: HotspotReservation) {
        try {
            target.close()
        } catch (_: RuntimeException) {
            // Ein Fehler beim Schließen ändert nichts am eigenen Zustand.
        }
    }

    private fun fail(
        own: Int,
        failure: HotspotFailure,
    ): HotspotState {
        val failed = HotspotState.Failed(failure)
        synchronized(lock) { if (own == generation) release(failed) }
        return failed
    }

    /** `null` bei Erfolg, dann steht die Reservierung in [reservation]. */
    private suspend fun awaitReservation(own: Int): HotspotFailure? =
        suspendCancellableCoroutine { continuation ->
            val answered = CompletableDeferred<Unit>()
            synchronized(lock) { openRequest = answered }
            platform.start(
                object : HotspotCallback {
                    override fun onStarted(reservation: HotspotReservation) {
                        synchronized(lock) {
                            val wanted =
                                own == generation && continuation.isActive && this@HotspotController.reservation == null
                            if (wanted) {
                                this@HotspotController.reservation = reservation
                                continuation.resume(null)
                            } else if (this@HotspotController.reservation !== reservation) {
                                // Zu spät: abgebrochen, abgelaufen oder schon eine neue Sitzung.
                                closeQuietly(reservation)
                            }
                            answered.complete(Unit)
                        }
                    }

                    override fun onFailed(failure: HotspotFailure) {
                        synchronized(lock) {
                            answered.complete(Unit)
                            if (continuation.isActive) continuation.resume(failure)
                        }
                    }

                    override fun onStopped() {
                        synchronized(lock) {
                            answered.complete(Unit)
                            if (own != generation) return
                            val wasRunning = mutableState.value is HotspotState.Running
                            release(if (wasRunning) HotspotState.Lost else HotspotState.Failed(HotspotFailure.GENERIC))
                            if (continuation.isActive) continuation.resume(HotspotFailure.GENERIC)
                        }
                    }
                },
            )
        }

    private suspend fun awaitAddress(before: List<InterfaceAddress4>): HotspotAddress? =
        withTimeoutOrNull(addressTimeoutMillis) {
            var found = readAddress(before)
            while (found == null) {
                delay(addressPollMillis)
                found = readAddress(before)
            }
            found
        }

    private fun readAddress(before: List<InterfaceAddress4>): HotspotAddress? =
        interfaces.addresses()?.let { HotspotAddressPicker.pick(before, it, interfaces.internetAddresses()) }

    /** Meldet den Verlust, sobald die Adresse an der Schnittstelle fehlt. Nicht lesbar zählt nicht als Verlust. */
    private suspend fun CoroutineScope.watch(
        own: Int,
        address: HotspotAddress,
    ) {
        while (isActive) {
            delay(watchMillis)
            val now = interfaces.addresses() ?: continue
            if (now.none { it.interfaceName == address.interfaceName && it.ipv4 == address.ipv4 }) {
                synchronized(lock) { if (own == generation) release(HotspotState.Lost) }
                return
            }
        }
    }

    /** Unterscheidet in `withTimeoutOrNull` den Erfolg (`value == null`) vom Ablauf. */
    private class Box(
        val value: HotspotFailure?,
    )

    companion object {
        const val START_TIMEOUT_MILLIS = 30_000L
        const val ADDRESS_TIMEOUT_MILLIS = 10_000L
        const val ADDRESS_POLL_MILLIS = 250L
        const val WATCH_MILLIS = 2_000L
    }
}
