package io.github.labushuya.emberlight.debugserver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.labushuya.emberlight.feature.space.join.GuestInbox
import io.github.labushuya.emberlight.feature.space.join.ScanResult
import io.github.labushuya.emberlight.feature.space.run.SpaceHostActions
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.server.SpaceServerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Zugriff des Debug-Einstiegs auf die Teile des Beitritts. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface DebugGuestEntry {
    fun inbox(): GuestInbox

    fun session(): GuestSession

    fun hostActions(): SpaceHostActions
}

/**
 * Debug-Einstieg für den automatischen Gerätetest des Beitritts (ADR 0032). Liegt nur im Source-Set `devtools`, nie im
 * Release, und verlangt `android.permission.DUMP`.
 *
 * INVITE (Gastgeber) liefert den Inhalt des QR-Codes als Ergebnis des Broadcasts. SCAN (Gast) nimmt ihn an wie die
 * Kamera. STATUS (Gast) liefert den Zustand. Der Code enthält Geheimnisse: Er geht nur an `adb`, nie ins Log.
 */
class DebugGuestReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val entry = EntryPointAccessors.fromApplication(context.applicationContext, DebugGuestEntry::class.java)
        when (intent.action) {
            ACTION_INVITE -> {
                invite(entry.hostActions())
            }

            ACTION_SCAN -> {
                val result = entry.inbox().offer(intent.getStringExtra(EXTRA_LINK).orEmpty())
                if (isOrderedBroadcast) resultData = describe(result)
            }

            ACTION_STATUS -> {
                if (isOrderedBroadcast) resultData = describe(entry.session().state.value)
            }

            else -> {
                Log.w(TAG, "Unbekannte Aktion ignoriert.")
            }
        }
    }

    private fun invite(actions: SpaceHostActions) {
        val running = SpaceServerService.runState.value as? RunState.Running
        if (!isOrderedBroadcast) return
        if (running == null) {
            resultData = "aus"
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                pending.resultData =
                    actions.inviteLink(running, actions.participants(running.spaceId)) ?: "kein-code"
            } finally {
                pending.finish()
            }
        }
    }

    private fun describe(result: ScanResult): String =
        when (result) {
            is ScanResult.Invitation -> "einladung"
            ScanResult.Foreign -> "fremd"
            ScanResult.Legacy -> "alt"
            ScanResult.UpdateRequired -> "neuer"
            ScanResult.Broken -> "kaputt"
            ScanResult.Expired -> "abgelaufen"
        }

    private fun describe(state: GuestState): String =
        when (state) {
            GuestState.Idle -> "ruht"
            is GuestState.Connecting -> "verbindet"
            is GuestState.Waiting -> if (state.full) "wartet-voll" else "wartet"
            is GuestState.Joined -> "drin"
            is GuestState.Reconnecting -> if (state.wifiOff) "weg-wlan-aus" else "weg"
            is GuestState.Failed -> "fehler ${state.problem.ordinal}"
            is GuestState.Ended -> "ende ${state.reason.ordinal}"
        }

    companion object {
        const val ACTION_INVITE = "io.github.labushuya.emberlight.DEBUG_HOST_INVITE"
        const val ACTION_SCAN = "io.github.labushuya.emberlight.DEBUG_GUEST_SCAN"
        const val ACTION_STATUS = "io.github.labushuya.emberlight.DEBUG_GUEST_STATUS"
        const val EXTRA_LINK = "link"
        private const val TAG = "EmberlightServer"
    }
}
