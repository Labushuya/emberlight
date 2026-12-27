package io.github.labushuya.emberlight.netlab.automat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.MainActivity
import io.github.labushuya.emberlight.netlab.NetlabViewModel
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dauertests. Beide Seiten laufen selbstständig auf dem Gerät weiter (losgelöst gestartet, Status in eine Datei), auch
 * wenn adb abreißt. Ausgaben nur als Zahlen, feste Wörter und ja/nein. Der Beitritts-Text geht ausschließlich als
 * Ergebnis einer geordneten Broadcast an das PC-Skript und nie in den Status.
 */
@RunWith(AndroidJUnit4::class)
class DauerTest {
    @Volatile private var losMs = 0L

    @Volatile private var ende = false

    /** Gastgeber: `vornS` Sekunden mit Netlab vorn, danach `hintenS` Sekunden hinter dem Homescreen. */
    @Test
    fun host() {
        val vornS = Automat.argLong("vornS", 60)
        val hintenS = Automat.argLong("hintenS", 0)
        check(!Automat.isLocked()) { "Bildschirm gesperrt" }
        Automat.wake()
        val ui = Ui()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val model = Automat.viewModelOf(scenario)
            ui.tap(listOf(HostAutomationTest.HOST_ROLE), timeoutMs = 3_000)
            ui.tap(listOf(HostAutomationTest.HOST_START), timeoutMs = 15_000)
            Automat.waitUntil(60_000, stepMs = 100) {
                ui.tap(Ui.PERMISSION_TEXTS, timeoutMs = 0)
                model.state.value.hostActive || model.state.value.hotspot
                    ?.started == false
            }
            Automat.report("hotspot.gestartet", Automat.yesNo(model.state.value.hostActive))
            Automat.report(
                "hotspot.adresse",
                Automat.yesNo(
                    model.state.value.hotspot
                        ?.hostAddress != null,
                ),
            )
            val receiver = steuerung(model)
            Automat.context.registerReceiver(receiver, IntentFilter(ACTION), Context.RECEIVER_EXPORTED)
            try {
                SystemClock.sleep(1_500)
                Systemfenster.bild("hostLaeuft")
                hostSchleife(model, vornS, hintenS)
            } finally {
                Automat.context.unregisterReceiver(receiver)
                Automat.report("hotspot.aktivAmEnde", Automat.yesNo(model.state.value.hostActive))
                Automat.instrumentation.runOnMainSync { if (model.state.value.hostActive) model.stopHost() }
                Automat.waitUntil(15_000) { !model.state.value.hostActive }
                Automat.report("fertig", "host")
            }
        }
    }

    private fun steuerung(model: NetlabViewModel) =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                when (intent.getStringExtra("cmd")) {
                    "join" -> {
                        resultData =
                            model.state.value.hostPayload
                                ?.encode()
                                .orEmpty()
                    }

                    "los" -> {
                        losMs = SystemClock.elapsedRealtime()
                    }

                    "ende" -> {
                        ende = true
                    }
                }
            }
        }

    private fun hostSchleife(
        model: NetlabViewModel,
        vornS: Long,
        hintenS: Long,
    ) {
        val bereit = SystemClock.elapsedRealtime()
        var hinten = false
        var aktivVorher = true
        var naechste = 0L
        while (!ende) {
            val jetzt = SystemClock.elapsedRealtime()
            val los = losMs
            // Ohne Startsignal höchstens 6 min, sonst geplante Dauer plus 3 min Nachlauf.
            if (los == 0L && jetzt - bereit > 360_000) break
            if (los != 0L && jetzt - los > (vornS + hintenS + 180) * 1000) break
            if (!hinten && hintenS > 0 && los != 0L && jetzt - los >= vornS * 1000) {
                hinten = true
                Automat.report("home", "${uhr()};ok=${Automat.yesNo(Automat.device.pressHome())}")
                SystemClock.sleep(2_000)
            }
            val aktiv = model.state.value.hostActive
            if (aktiv != aktivVorher || jetzt >= naechste) {
                aktivVorher = aktiv
                naechste = jetzt + 15_000
                Automat.report(
                    "h",
                    "uhr=${uhr()};s=${if (los == 0L) -1 else (jetzt - los) / 1000};aktiv=${Automat.yesNo(aktiv)};" +
                        "system=${Automat.yesNo(model.state.value.hostStoppedBySystem)};" +
                        "vorn=${Automat.yesNo(Systemfenster.vordergrund() == Automat.context.packageName)};" +
                        "temp=${temperatur()};adj=${File("/proc/self/oom_score_adj").readText().trim()}",
                )
            }
            SystemClock.sleep(1_000)
        }
    }

    /** Gast: beitreten, dann `dauerS` Sekunden lang alle 30 s die Netlab-Messung (10 MB Upload). */
    @Test
    fun gast() {
        val dauerS = Automat.argLong("dauerS", 60)
        check(!Automat.isLocked()) { "Bildschirm gesperrt" }
        Automat.wake()
        val ui = Ui()
        val join =
            (JoinPayload.decode(checkNotNull(Automat.arg("joinText"))) as JoinPayload.DecodeResult.Success).payload
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val model = Automat.viewModelOf(scenario)
            val vergleich = VergleichTest()
            vergleich.uebergeben(scenario, model, join)
            Systemfenster.schliessen()
            vergleich.anfragen(ui, model, join)
            Automat.report("beigetreten", Automat.yesNo(model.state.value.guestConnected))
            try {
                if (model.state.value.guestConnected) gastSchleife(ui, model, join, dauerS)
            } finally {
                Automat.instrumentation.runOnMainSync { if (model.state.value.guestConnected) model.disconnectGuest() }
                Automat.report("ende.keinFenster", Automat.yesNo(Systemfenster.schliessen()))
                Automat.report("fertig", "gast")
            }
        }
    }

    private fun gastSchleife(
        ui: Ui,
        model: NetlabViewModel,
        join: JoinPayload,
        dauerS: Long,
    ) {
        val start = SystemClock.elapsedRealtime()
        var takt = 0L
        var verlorenSeit = 0L
        var bilder = 0L

        fun s() = (SystemClock.elapsedRealtime() - start) / 1000

        fun verlustPruefen() {
            if (!model.state.value.guestConnected && verlorenSeit == 0L) {
                verlorenSeit = SystemClock.elapsedRealtime()
                Automat.report("verbindungVerloren", "uhr=${uhr()};s=${s()}")
            }
        }
        while (s() < dauerS) {
            while (SystemClock.elapsedRealtime() < start + takt * TAKT_MS) {
                verlustPruefen()
                SystemClock.sleep(500)
            }
            if (s() >= dauerS) break
            verlustPruefen()
            if (!model.state.value.guestConnected) {
                Systemfenster.schliessen()
                VergleichTest().anfragen(ui, model, join)
                if (model.state.value.guestConnected) {
                    val laenge = (SystemClock.elapsedRealtime() - verlorenSeit) / 1000
                    Automat.report("wiederDa", "uhr=${uhr()};s=${s()};laengeS=$laenge")
                    verlorenSeit = 0L
                }
            }
            messen(model, s())
            if (s() >= bilder) {
                Systemfenster.bild("min${bilder / 60}")
                bilder += 600
            }
            takt = (SystemClock.elapsedRealtime() - start) / TAKT_MS + 1
        }
    }

    private fun messen(
        model: NetlabViewModel,
        sekunde: Long,
    ) {
        val vorher = model.state.value.guestRun
        val beginn = SystemClock.elapsedRealtime()
        Automat.instrumentation.runOnMainSync { model.runGuestTests() }
        Automat.waitUntil(90_000, stepMs = 50) { !model.state.value.busy }
        val run =
            model.state.value.guestRun
                ?.takeIf { it !== vorher }
        val upload = run?.upload
        Automat.report(
            "m",
            "uhr=${uhr()};s=$sekunde;verbunden=${Automat.yesNo(model.state.value.guestConnected)};" +
                "ping=${Automat.yesNo(
                    run?.bound?.firstOrNull()?.ok == true,
                )};ok=${Automat.yesNo(upload?.ok == true)};" +
                "uploadMs=${upload?.millis ?: -1};gesamtMs=${SystemClock.elapsedRealtime() - beginn};" +
                "fehler=${upload?.error?.name ?: "keinErgebnis"};temp=${temperatur()};${funk()}",
        )
    }

    /** Frequenz und Linkrate der Hotspot-Verbindung. Keine Namen und Adressen. */
    @Suppress("DEPRECATION")
    private fun funk(): String {
        val cm = Automat.connectivity()
        val caps =
            cm.allNetworks
                .mapNotNull { cm.getNetworkCapabilities(it) }
                .firstOrNull {
                    it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        !it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                } ?: return "mhz=-;link=-;tx=-"
        val info =
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) caps.transportInfo as? WifiInfo else null)
                ?: Automat.context.getSystemService(WifiManager::class.java)?.connectionInfo
                ?: return "mhz=-;link=-;tx=-"
        val tx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.txLinkSpeedMbps else -1
        return "mhz=${info.frequency};link=${info.linkSpeed};tx=$tx"
    }

    private fun temperatur(): String {
        val akku = Automat.context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return ((akku?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -10) ?: -10) / 10.0).toString()
    }

    private fun uhr(): String = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())

    private companion object {
        const val ACTION = "io.github.labushuya.emberlight.netlab.automat.DAUER"
        const val TAKT_MS = 30_000L
    }
}
