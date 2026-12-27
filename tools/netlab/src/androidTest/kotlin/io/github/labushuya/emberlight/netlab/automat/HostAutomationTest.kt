package io.github.labushuya.emberlight.netlab.automat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Gastgeber-Lauf (Netlab-Automat). Startet den Hotspot über die Oberfläche, bestätigt die Berechtigungen, liest den
 * Beitritts-Text aus dem App-Zustand und gibt ihn nur als Instrumentation-Status an das PC-Skript.
 *
 * Argumente:
 * - `holdSec` (Standard 600): Haltezeit, wenn kein Stopp-Signal kommt.
 * - `dwellSec` (Standard 0): mit Wert größer 0 wird statt Haltezeit alle 10 s der Netzzustand geprüft (D-Fall).
 *
 * Stopp-Signal: `am broadcast -a io.github.labushuya.emberlight.netlab.automat.STOP_HOST -p io.github.labushuya.emberlight.netlab`.
 */
@RunWith(AndroidJUnit4::class)
class HostAutomationTest {
    @Test
    fun hostRun() {
        if (Automat.isLocked()) {
            Automat.report("status", "gesperrt")
            throw AssertionError("Bildschirm gesperrt")
        }
        Automat.wake()
        val ui = Ui()
        val stopSignal = CountDownLatch(1)
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    stopSignal.countDown()
                }
            }
        val context = Automat.context
        context.registerReceiver(receiver, IntentFilter(STOP_ACTION), Context.RECEIVER_EXPORTED)
        var scenario: ActivityScenario<io.github.labushuya.emberlight.netlab.MainActivity>? = null
        try {
            Automat.report("netz.vorStart", NetProbe.snapshot().text())
            scenario = ActivityScenario.launch(MainActivity::class.java)
            val model = Automat.viewModelOf(scenario)

            ui.tap(listOf(HOST_ROLE))
            ui.tap(listOf(HOST_START), timeoutMs = 15_000)
            ui.grantPermissionDialogs(seconds = 15)
            val ready =
                Automat.waitUntil(60_000) {
                    model.state.value.hostActive ||
                        model.state.value.hotspot
                            ?.started == false
                }
            val state = model.state.value
            Automat.report("hotspot.gestartet", Automat.yesNo(state.hostActive))
            Automat.report("hotspot.fehler", state.hotspot?.failure?.name ?: "keiner")
            Automat.report("hotspot.verschluesselung", state.hotspot?.securityType ?: "unbekannt")
            Automat.report("hotspot.band", state.hotspot?.bands?.joinToString(",") ?: "unbekannt")
            Automat.report("hotspot.bereit", Automat.yesNo(ready))
            val payload = state.hostPayload
            // Der Beitritts-Text bleibt im Status. Das PC-Skript gibt ihn nicht aus.
            Automat.report("joinText", payload?.encode() ?: "fehlt")
            if (!state.hostActive) throw AssertionError("Hotspot nicht gestartet")
            Automat.report("netz.hotspotLaeuft", NetProbe.snapshot().text())

            val dwellSec = Automat.argLong("dwellSec", 0)
            if (dwellSec > 0) {
                val end = System.currentTimeMillis() + dwellSec * 1000
                var samples = 0
                var cellularValidated = 0
                var defaultValidated = 0
                while (System.currentTimeMillis() < end && stopSignal.count > 0) {
                    val snap = NetProbe.snapshot()
                    samples++
                    if (snap.cellularValidated) cellularValidated++
                    if (snap.defaultValidated) defaultValidated++
                    if (stopSignal.await(10, TimeUnit.SECONDS)) break
                }
                Automat.report("dwell.proben", samples.toString())
                Automat.report("dwell.mobilfunkValidiert", "$cellularValidated von $samples")
                Automat.report("dwell.internetStandardnetz", "$defaultValidated von $samples")
            } else {
                stopSignal.await(Automat.argLong("holdSec", 600), TimeUnit.SECONDS)
            }

            Automat.report("stopEpochMs", System.currentTimeMillis().toString())
            ui.tap(listOf(HOST_STOP))
            val stopped = Automat.waitUntil(15_000) { !model.state.value.hostActive }
            Automat.report("hotspot.beendet", Automat.yesNo(stopped))
            Automat.report("netz.nachStop", NetProbe.snapshot().text())
            val reported = ui.tap(listOf(REPORT_BUILD))
            Automat.report("bericht.erstellt", Automat.yesNo(reported))
            assertTrue("Hotspot nicht beendet", stopped)
        } finally {
            // Hotspot in jedem Fall aus, auch bei Fehlern.
            scenario?.let { s ->
                val model = Automat.viewModelOf(s)
                if (model.state.value.hostActive) ui.tap(listOf(HOST_STOP), timeoutMs = 5_000)
                s.close()
            }
            context.unregisterReceiver(receiver)
        }
    }

    companion object {
        const val STOP_ACTION = "io.github.labushuya.emberlight.netlab.automat.STOP_HOST"
        const val HOST_ROLE = "Gastgeber: Hotspot starten"
        const val HOST_START = "Hotspot starten"
        const val HOST_STOP = "Hotspot beenden"
        const val REPORT_BUILD = "Messbericht erstellen"
    }
}
