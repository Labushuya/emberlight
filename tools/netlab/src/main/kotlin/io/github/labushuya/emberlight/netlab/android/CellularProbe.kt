package io.github.labushuya.emberlight.netlab.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import android.telephony.TelephonyManager
import io.github.labushuya.emberlight.netlab.report.CellularPhase
import io.github.labushuya.emberlight.netlab.report.CellularRules
import io.github.labushuya.emberlight.netlab.report.CellularSample
import io.github.labushuya.emberlight.netlab.report.CellularState
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Mobilfunk-Messung (Funktion E, M5). Ablauf: SIM-Status lesen, dann ein Mobilfunknetz anfordern und auf die
 * Validierung durch Android warten.
 *
 * Netlab sendet dabei selbst keinen Testverkehr. Die Validierung macht Android auf dem Mobilfunknetz selbst, Netlab liest
 * nur das Ergebnis. Damit gibt es kein externes Testziel, das die Vorgabe „keine Verbindung zu externen Servern“ verletzt.
 * Der SIM-Status ist ohne zusätzliche Berechtigung lesbar.
 */
internal class CellularProbe(
    context: Context,
) {
    private val connectivity: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)
    private val telephony: TelephonyManager? = context.getSystemService(TelephonyManager::class.java)

    /** SIM vorhanden? `null`, wenn Android den Status nicht meldet. Nie geraten. */
    fun simPresent(): Boolean? {
        val state = telephony?.simState ?: return null
        return when (state) {
            TelephonyManager.SIM_STATE_ABSENT -> false
            TelephonyManager.SIM_STATE_UNKNOWN -> null
            else -> true
        }
    }

    /** Eine Messung zu [phase]. Dauert höchstens etwa [TIMEOUT_MS] ms, ohne SIM sofort. */
    suspend fun sample(phase: CellularPhase): CellularSample {
        val sim = simPresent()
        if (sim == false) return CellularSample(phase, CellularState.NO_SIM, millis = null, reason = null)
        val manager = connectivity
        if (manager == null) {
            return CellularSample(phase, CellularState.FAILED, millis = null, reason = "Verbindungsdienst fehlt")
        }
        val startedAt = SystemClock.elapsedRealtime()
        val outcome = awaitValidated(manager)
        val millis = SystemClock.elapsedRealtime() - startedAt
        val validated = outcome == Outcome.VALIDATED
        val state = CellularRules.stateOf(sim, validated)
        return CellularSample(
            phase = phase,
            state = state,
            millis = if (validated) millis else null,
            reason =
                when (outcome) {
                    Outcome.VALIDATED -> null
                    Outcome.NOT_PROVIDED -> "Android stellt kein Mobilfunknetz bereit"
                    Outcome.NOT_VALIDATED -> "Netz da, aber nicht validiert innerhalb von ${TIMEOUT_MS / 1000} s"
                },
        )
    }

    private enum class Outcome { VALIDATED, NOT_PROVIDED, NOT_VALIDATED }

    /** Fordert das Mobilfunknetz an und meldet die Anfrage nach der Messung wieder ab. */
    private suspend fun awaitValidated(manager: ConnectivityManager): Outcome {
        val request =
            NetworkRequest
                .Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
        var callback: ConnectivityManager.NetworkCallback? = null
        var sawNetwork = false
        return try {
            withTimeoutOrNull(TIMEOUT_MS + SAFETY_MARGIN_MS) {
                suspendCancellableCoroutine { continuation ->
                    val listener =
                        object : ConnectivityManager.NetworkCallback() {
                            override fun onAvailable(network: Network) {
                                sawNetwork = true
                            }

                            override fun onCapabilitiesChanged(
                                network: Network,
                                capabilities: NetworkCapabilities,
                            ) {
                                if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                                    continuation.isActive
                                ) {
                                    continuation.resume(Outcome.VALIDATED)
                                }
                            }

                            override fun onUnavailable() {
                                if (continuation.isActive) {
                                    continuation.resume(if (sawNetwork) Outcome.NOT_VALIDATED else Outcome.NOT_PROVIDED)
                                }
                            }
                        }
                    callback = listener
                    try {
                        manager.requestNetwork(request, listener, TIMEOUT_MS.toInt())
                    } catch (_: SecurityException) {
                        if (continuation.isActive) continuation.resume(Outcome.NOT_PROVIDED)
                    }
                }
            } ?: if (sawNetwork) Outcome.NOT_VALIDATED else Outcome.NOT_PROVIDED
        } finally {
            callback?.let { runCatching { manager.unregisterNetworkCallback(it) } }
        }
    }

    private companion object {
        /** Wie lange auf die Validierung gewartet wird. Android selbst meldet den Ablauf zum selben Zeitpunkt. */
        const val TIMEOUT_MS = 8_000L
        const val SAFETY_MARGIN_MS = 2_000L
    }
}
