package io.github.labushuya.emberlight.netlab.automat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.MainActivity
import io.github.labushuya.emberlight.netlab.NetlabViewModel
import io.github.labushuya.emberlight.netlab.R
import io.github.labushuya.emberlight.netlab.android.DeviceProbe
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.report.GuestRun
import io.github.labushuya.emberlight.netlab.server.NetlabServer
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Sitzung für die Messmatrix: Netlab bleibt über mehrere Schritte offen, das PC-Skript steuert sie per Broadcast
 * ([ACTION] mit den Extras `cmd`, `join`, `host`, `marke`). Jeder Befehl endet mit dem Status `fertig=<cmd>`.
 * Ausgaben nur als feste Wörter, Zahlen und ja/nein; `joinText` liest das Skript und gibt ihn nie aus.
 */
@RunWith(AndroidJUnit4::class)
class SzenarioTest {
    private val befehle = LinkedBlockingQueue<Intent>()
    private val ui = Ui()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var model: NetlabViewModel
    private var netzId = -1
    private var netzeVorher = -1
    private lateinit var zusatz: Zusatz

    @Test
    fun sitzung() {
        if (Automat.isLocked()) {
            Automat.report("status", "gesperrt")
            throw AssertionError("Bildschirm gesperrt")
        }
        Automat.wake()
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    befehle.add(intent)
                }
            }
        Automat.context.registerReceiver(receiver, IntentFilter(ACTION), Context.RECEIVER_EXPORTED)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            model = Automat.viewModelOf(scenario)
            zusatz = Zusatz(model, ui)
            Automat.report("fertig", "bereit")
            while (true) {
                val intent = befehle.poll(LEERLAUF_MIN, TimeUnit.MINUTES) ?: break
                val cmd = intent.getStringExtra("cmd") ?: continue
                if (cmd == "ende") break
                ausfuehren(cmd, intent)
                Automat.report("fertig", cmd)
            }
        } finally {
            aufraeumen()
            Automat.context.unregisterReceiver(receiver)
        }
    }

    private fun aufraeumen() {
        if (::zusatz.isInitialized) zusatz.probenStopp()
        netzEntfernen()
        Automat.instrumentation.runOnMainSync {
            if (model.state.value.guestConnected) model.disconnectGuest()
            if (model.state.value.hostActive) model.stopHost()
        }
        Automat.report("ende.keinFenster", Automat.yesNo(Systemfenster.schliessen()))
        // Nach "Zurück" ist die Aktivität eventuell schon zerstört.
        runCatching { scenario.close() }
    }

    private fun ausfuehren(
        cmd: String,
        intent: Intent,
    ) {
        val marke = intent.getStringExtra("marke") ?: cmd
        when (cmd) {
            "hostStart" -> hostStart()
            "hostStop" -> hostStop()
            "beitritt" -> beitritt(join(intent))
            "transfer" -> transfer("t")
            "last" -> last(join(intent))
            "trennen" -> trennen()
            "warteHeim" -> warteHeim()
            "netz" -> Automat.report("netz", NetProbe.snapshot().text() + "; Heim=" + Automat.yesNo(heimWlan()))
            "zustand" -> zustand(marke)
            "home" -> Automat.report("home", Automat.yesNo(Automat.device.pressHome()))
            "back" -> Automat.report("back", Automat.yesNo(Automat.device.pressBack()))
            "restBeitritt" -> restBeitritt(join(intent))
            "browser" -> browser(intent.getStringExtra("host").orEmpty(), marke)
            "wlanAn" -> wlanAn(join(intent))
            "wlanWeg" -> netzEntfernen()
            "wlanVergessen" -> wlanVergessen(join(intent))
            "kandidaten" -> kandidaten()
            "netzeZaehlen" -> netzeZaehlen(join(intent))
            "sicht" -> VergleichTest().sichtbarkeit(join(intent), 20)
            "vorbereiten" -> VergleichTest().uebergeben(scenario, model, join(intent))
            "wifiAus" -> zusatz.wifiAus()
            "wlanHinweis" -> zusatz.wlanHinweis()
            "abbrechen" -> zusatz.abbrechen(marke == "sofort")
            "zurueck" -> zusatz.zurueck(marke)
            "antwort" -> zusatz.antwort(marke == "verlassen")
            "probenStart" -> zusatz.probenStart(intent.getStringExtra("sekunden")?.toLongOrNull() ?: 10)
            "probenStopp" -> zusatz.probenStopp()
        }
    }

    private fun join(intent: Intent): JoinPayload =
        when (val result = JoinPayload.decode(intent.getStringExtra("join").orEmpty())) {
            is JoinPayload.DecodeResult.Success -> result.payload
            is JoinPayload.DecodeResult.Failure -> throw AssertionError("Beitritts-Text ungueltig")
        }

    private fun hostStart() {
        ui.tap(listOf(HostAutomationTest.HOST_ROLE), timeoutMs = 3_000)
        ui.tap(listOf(HostAutomationTest.HOST_START), timeoutMs = 15_000)
        val beginn = SystemClock.elapsedRealtime()
        // Berechtigungen sind nach den früheren Läufen erteilt; Dialoge nur, solange der Hotspot noch nicht steht.
        var adressSuche = false
        Automat.waitUntil(60_000, stepMs = 100) {
            ui.tap(Ui.PERMISSION_TEXTS, timeoutMs = 0)
            adressSuche = adressSuche || model.state.value.hostResolvingAddress
            model.state.value.hostActive || model.state.value.hotspot
                ?.started == false
        }
        val state = model.state.value
        Automat.report("hotspot.gestartet", Automat.yesNo(state.hostActive))
        Automat.report("hotspot.fehler", state.hotspot?.failure?.name ?: "keiner")
        Automat.report("hotspot.startMs", (SystemClock.elapsedRealtime() - beginn).toString())
        Automat.report("hotspot.adressSuche", Automat.yesNo(adressSuche))
        Automat.report("hotspot.adresse", Automat.yesNo(state.hotspot?.hostAddress != null))
        Automat.report("hotspot.verschluesselung", state.hotspot?.securityType ?: "unbekannt")
        Automat.report("hotspot.band", state.hotspot?.bands?.joinToString(",") ?: "unbekannt")
        zusatz.diagnose()
        state.hostPayload?.let { Automat.report("joinText", it.encode()) }
        SystemClock.sleep(1_500)
        Systemfenster.bild("hostLaeuft")
    }

    /** Schnittstellen mit privater IPv4-Adresse, wie Netlab sie sieht. Nur Namen, keine Adressen. */
    private fun kandidaten() {
        val namen = DeviceProbe.interfaceCandidates().map { it.interfaceName }
        Automat.report("kandidaten", namen.joinToString("|").ifEmpty { "keine" })
    }

    private fun hostStop() {
        Automat.report("stopEpochMs", System.currentTimeMillis().toString())
        if (!ui.tap(listOf(HostAutomationTest.HOST_STOP), timeoutMs = 8_000)) {
            Automat.instrumentation.runOnMainSync { model.stopHost() }
            Automat.report("stop.ohneKnopf", "ja")
        }
        Automat.report("hotspot.beendet", Automat.yesNo(Automat.waitUntil(15_000) { !model.state.value.hostActive }))
    }

    private fun beitritt(join: JoinPayload) {
        val vergleich = VergleichTest()
        vergleich.uebergeben(scenario, model, join)
        Systemfenster.schliessen()
        if (model.state.value.guestConnected) {
            Automat.report("schonVerbunden", "ja")
            return
        }
        // `Ui.tap` blättert nur nach unten; steht die Ansicht unten, fände es den Knopf darüber nicht.
        nachOben()
        vergleich.anfragen(ui, model, join)
        SystemClock.sleep(1_000)
        Automat.waitUntil(90_000) { !model.state.value.busy }
        Automat.report("netlabVorn", Automat.yesNo(Systemfenster.vordergrund() == Automat.context.packageName))
        Systemfenster.bild("nachBeitritt")
    }

    /** Ping und Upload (10 MB) über Netlab. Netlab prüft keine Prüfsumme und kennt keinen Download. */
    private fun transfer(prefix: String): Boolean {
        if (!model.state.value.guestConnected) {
            Automat.report("$prefix.moeglich", "nein")
            return false
        }
        val beginn = SystemClock.elapsedRealtime()
        val vorher = model.state.value.guestRun
        Automat.instrumentation.runOnMainSync { model.runGuestTests() }
        Automat.waitUntil(90_000, stepMs = 100) { !model.state.value.busy }
        // Ohne neues Ergebnis zählt das alte nicht.
        return melde(prefix, SystemClock.elapsedRealtime() - beginn, vorher)
    }

    private fun melde(
        prefix: String,
        ms: Long,
        vorher: GuestRun?,
    ): Boolean {
        val run =
            model.state.value.guestRun
                ?.takeIf { it !== vorher }
        val ping =
            run
                ?.bound
                ?.firstOrNull()
                ?.ok == true
        val upload = run?.upload?.ok == true
        Automat.report("$prefix.ping", Automat.yesNo(ping))
        Automat.report("$prefix.upload", Automat.yesNo(upload))
        Automat.report("$prefix.ms", ms.toString())
        return ping && upload
    }

    private fun verluste(): Int =
        model.state.value.guestTimeline
            .count { it.text.startsWith(VERLOREN) }

    /**
     * Hält einen gebremsten Upload auf den Testserver offen (damit beim Stopp des Gastgebers sicher gerade übertragen
     * wird), bis Netlab den Verlust meldet. Danach 20 s Beobachtung und eine Messung, wie sie der Nutzer antippt.
     */
    private fun last(join: JoinPayload) {
        val vorher = verluste()
        val cm = Automat.connectivity()

        @Suppress("DEPRECATION")
        val netz =
            cm.allNetworks.firstOrNull { network ->
                val caps = cm.getNetworkCapabilities(network)
                caps != null &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        if (netz == null) {
            Automat.report("last.netz", "nein")
            Automat.report("last.bereit", "ja")
            return
        }
        val upload = DauerUpload(netz, join)
        upload.start()
        Automat.waitUntil(15_000, stepMs = 100) { upload.bytes >= BEREIT_BYTES }
        Automat.report("last.bereit", "ja")
        var verlustEpoch: Long? = null
        Automat.waitUntil(60_000, stepMs = 100) {
            if (verluste() > vorher) verlustEpoch = System.currentTimeMillis()
            verlustEpoch != null
        }
        Systemfenster.bild("verlust")
        upload.join(30_000)
        Automat.report("last.bytesVorAbbruch", upload.bytes.toString())
        Automat.report("last.verlustGesehen", Automat.yesNo(verlustEpoch != null))
        Automat.report("last.verlustEpochMs", verlustEpoch?.toString() ?: "")
        Automat.report("last.fehlerEpochMs", upload.fehlerEpoch?.toString() ?: "")
        SystemClock.sleep(20_000)
        zustand("verlust20s")
        transfer("nachVerlust")
        Systemfenster.bild("verlustMessung")
        wischen()
        Systemfenster.bild("verlustUnten")
    }

    private class DauerUpload(
        private val netz: Network,
        private val join: JoinPayload,
    ) : Thread() {
        @Volatile var bytes = 0L

        @Volatile var fehlerEpoch: Long? = null

        override fun run() {
            val ende = SystemClock.elapsedRealtime() + 90_000
            val block = ByteArray(BLOCK)
            try {
                while (SystemClock.elapsedRealtime() < ende) {
                    val verbindung =
                        netz.openConnection(URL("http://${join.host}:${join.port}/upload")) as HttpURLConnection
                    verbindung.requestMethod = "POST"
                    verbindung.doOutput = true
                    verbindung.connectTimeout = 5_000
                    verbindung.readTimeout = 10_000
                    verbindung.setRequestProperty(NetlabServer.TOKEN_HEADER, join.token)
                    verbindung.setFixedLengthStreamingMode(BLOCK * BLOECKE)
                    verbindung.outputStream.use { out ->
                        repeat(BLOECKE) {
                            out.write(block)
                            out.flush()
                            bytes += BLOCK
                            sleep(100)
                        }
                    }
                    check(verbindung.responseCode == HttpURLConnection.HTTP_OK)
                    verbindung.disconnect()
                }
            } catch (_: IOException) {
                fehlerEpoch = System.currentTimeMillis()
            } catch (_: IllegalStateException) {
                fehlerEpoch = System.currentTimeMillis()
            }
        }
    }

    private fun zustand(marke: String) {
        val state = model.state.value
        Automat.report("z.gastVerbunden", Automat.yesNo(state.guestConnected))
        Automat.report("z.hostAktiv", Automat.yesNo(state.hostActive))
        Automat.report("z.gastVerloren", Automat.yesNo(state.guestLost))
        Automat.report("z.busy", Automat.yesNo(state.busy))
        Automat.report("z.gesperrt", Automat.yesNo(Automat.isLocked()))
        Automat.report("z.verlustImVerlauf", Automat.yesNo(verluste() > 0))
        Automat.report("z.fenster", Systemfenster.zustand(null).name)
        Automat.report("z.netlabVorn", Automat.yesNo(Systemfenster.vordergrund() == Automat.context.packageName))
        Systemfenster.bild(marke)
    }

    private fun wischen() {
        if (Systemfenster.vordergrund() != Automat.context.packageName) return
        val w = Automat.device.displayWidth
        val h = Automat.device.displayHeight
        repeat(3) { Automat.device.swipe(w / 2, h * 3 / 4, w / 2, h / 4, 20) }
        SystemClock.sleep(800)
    }

    private fun nachOben() {
        if (Systemfenster.vordergrund() != Automat.context.packageName) return
        val w = Automat.device.displayWidth
        val h = Automat.device.displayHeight
        repeat(5) { Automat.device.swipe(w / 2, h / 3, w / 2, h * 5 / 6, 10) }
        SystemClock.sleep(800)
    }

    private fun trennen() {
        // Nach einem Verlust gibt es den Knopf nicht mehr.
        if (!model.state.value.guestConnected) {
            Automat.report("trennen.knopf", "entfaellt")
            Automat.instrumentation.runOnMainSync { model.disconnectGuest() }
            Automat.report("getrennt", "ja")
            return
        }
        val getippt = ui.tap(listOf(GuestAutomationTest.GUEST_DISCONNECT), timeoutMs = 8_000)
        Automat.report("trennen.knopf", Automat.yesNo(getippt))
        if (!getippt) Automat.instrumentation.runOnMainSync { model.disconnectGuest() }
        Automat.report("getrennt", Automat.yesNo(Automat.waitUntil(5_000) { !model.state.value.guestConnected }))
        Automat.report("trennenEpochMs", System.currentTimeMillis().toString())
    }

    /**
     * Heim-WLAN: WLAN mit Internet-Fähigkeit und Validierung. `validiert` allein reicht nicht: Das Netz einer
     * `WifiNetworkSpecifier`-Anfrage hat keine Internet-Fähigkeit und gilt trotzdem als validiert.
     */
    @Suppress("DEPRECATION")
    private fun heimWlan(): Boolean {
        val cm = Automat.connectivity()
        return cm.allNetworks.any { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@any false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }

    /** Wartet bis 120 s auf das Heim-WLAN. */
    private fun warteHeim() {
        val beginn = SystemClock.elapsedRealtime()
        val da = Automat.waitUntil(120_000, stepMs = 500) { heimWlan() }
        Automat.report("heim", Automat.yesNo(da))
        Automat.report("heimMs", (SystemClock.elapsedRealtime() - beginn).toString())
    }

    /** Netzwahl-Fenster eines früheren Versuchs liegt noch: Folgt der Nutzer dem Hinweis, kommt er weiter? */
    private fun restBeitritt(join: JoinPayload) {
        val vergleich = VergleichTest()
        vergleich.uebergeben(scenario, model, join)
        ui.hideKeyboard()
        ui.tap(listOf(GuestAutomationTest.GUEST_CONNECT), timeoutMs = 10_000)
        val alt = Automat.waitUntil(30_000) { Systemfenster.zustand(join.ssid) == Fensterzustand.KEINE_GERAETE }
        Automat.report("rest.altesFensterSichtbar", Automat.yesNo(alt))
        SystemClock.sleep(1_000)
        Systemfenster.bild("restFenster")
        // Der Nutzer tippt wie im Hinweis beschrieben auf "Abbrechen" oder "OK".
        Automat.report("rest.getippt", Automat.yesNo(Systemfenster.tippe(Systemfenster.SCHLIESSEN)))
        SystemClock.sleep(3_000)
        Automat.report("rest.danach", Systemfenster.zustand(join.ssid).name)
        Automat.report("rest.netlabBusy", Automat.yesNo(model.state.value.busy))
        Automat.report("rest.hinweisSichtbar", Automat.yesNo(hinweisSuchen()))
        Systemfenster.bild("restHinweis")
        // Neues Fenster der laufenden Anfrage bedienen, sonst deren Ende abwarten.
        Automat.waitUntil(75_000) {
            if (Systemfenster.zustand(join.ssid) == Fensterzustand.LISTE_MIT_ZIELNETZ) {
                if (!Systemfenster.tippe(Systemfenster.VERBINDEN)) Systemfenster.tippeNetz(join.ssid)
            }
            model.state.value.guestConnect != null
        }
        Automat.report("rest.ersterVersuch", Automat.yesNo(model.state.value.guestConnected))
        if (!model.state.value.guestConnected) {
            Automat.report("rest.hinweisNachFehler", Automat.yesNo(hinweisSuchen()))
            Systemfenster.bild("restNachFehler")
            Systemfenster.schliessen()
            nachOben()
            vergleich.anfragen(ui, model, join)
            Automat.waitUntil(90_000) { !model.state.value.busy }
        }
        Automat.report("rest.amEndeVerbunden", Automat.yesNo(model.state.value.guestConnected))
    }

    private fun hinweisSuchen(): Boolean {
        val hinweis = Automat.context.getString(R.string.guest_stale_window_hint)

        fun da(node: AccessibilityNodeInfo?): Boolean =
            node != null &&
                (node.text?.toString() == hinweis || (0 until node.childCount).any { da(node.getChild(it)) })
        repeat(4) {
            if (da(Automat.instrumentation.uiAutomation.rootInActiveWindow)) return true
            val h = Automat.device.displayHeight
            Automat.device.swipe(Automat.device.displayWidth / 2, h * 3 / 4, Automat.device.displayWidth / 2, h / 2, 20)
            SystemClock.sleep(600)
        }
        return false
    }

    /** Ist die Testseite im Browser geladen? Bild nur, wenn die Testseite oder ihre Adresse vorn ist. */
    private fun browser(
        hostPort: String,
        marke: String,
    ) {
        val automation = Automat.instrumentation.uiAutomation
        var geladen = false
        var unsereSeite = false

        fun texte(node: AccessibilityNodeInfo?): List<String> =
            if (node == null) {
                emptyList()
            } else {
                listOfNotNull(node.text?.toString()) + (0 until node.childCount).flatMap { texte(node.getChild(it)) }
            }
        val beginn = SystemClock.elapsedRealtime()
        var knoten = 0
        var fehlerCode = "keiner"
        var woerter = "keine"
        var warnungGesehen = false
        Automat.waitUntil(25_000, stepMs = 700) {
            val alle = texte(automation.rootInActiveWindow?.also { it.refresh() })
            knoten = alle.size
            // Nur Treffer aus der festen Liste, nie die Texte selbst.
            woerter =
                BROWSER_WOERTER
                    .filter { w -> alle.any { it.contains(w, ignoreCase = true) } }
                    .joinToString("|")
                    .ifEmpty { "keine" }
            alle.firstNotNullOfOrNull { BROWSER_FEHLER.find(it)?.value }?.let { fehlerCode = it }
            // Chrome warnt bei http ("nicht sicher"). Der Nutzer tippt dann einmal auf "Weiter zur Website".
            if (!warnungGesehen && alle.any { it == BROWSER_WEITER }) {
                warnungGesehen = true
                foto("${marke}Warnung")
                ui.tap(listOf(BROWSER_WEITER), timeoutMs = 2_000)
            }
            unsereSeite = unsereSeite || (hostPort.isNotEmpty() && alle.any { it.contains(hostPort) })
            geladen = alle.any { it.contains("emberlight-Netlab-Testserver") }
            geladen
        }
        Automat.report("browser.httpWarnung", Automat.yesNo(warnungGesehen))
        Automat.report("browser.texte", knoten.toString())
        Automat.report("browser.fehlerCode", fehlerCode)
        Automat.report("browser.woerter", woerter)
        Automat.report("browser.geladen", Automat.yesNo(geladen))
        Automat.report("browser.ms", (SystemClock.elapsedRealtime() - beginn).toString())
        Automat.report("browser.adresseSichtbar", Automat.yesNo(unsereSeite))
        // Bild nur bei unserer Seite, ihrer Adresse, ihrer Fehlerseite oder einem kurzen Hinweisfenster des Browsers.
        val hinweisDialog = knoten <= 6 && woerter != "keine"
        if (!geladen && !unsereSeite && !hinweisDialog && fehlerCode == "keiner") return
        SystemClock.sleep(500)
        foto(marke)
    }

    /** Bild des Browsers ohne Statusleiste. Nur aus [browser], wenn unsere Seite oder ihr Hinweis vorn ist. */
    private fun foto(marke: String) {
        val voll = Automat.instrumentation.uiAutomation.takeScreenshot() ?: return
        val oben = voll.height / 25
        val schnitt = Bitmap.createBitmap(voll, 0, oben, voll.width, voll.height - oben)
        val klein = Bitmap.createScaledBitmap(schnitt, 360, schnitt.height * 360 / schnitt.width, true)
        val out = ByteArrayOutputStream()
        klein.compress(Bitmap.CompressFormat.JPEG, 60, out)
        Automat.report("bild.$marke", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
    }

    private fun <T> alsShell(block: (WifiManager) -> T): T {
        val wifi = checkNotNull(Automat.context.getSystemService(WifiManager::class.java))
        val automation = Automat.instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity()
        try {
            return block(wifi)
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    /** Gespeicherte Netze zählen. Nur Anzahl und ob der Test-Eintrag darunter ist. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun netzeZaehlen(join: JoinPayload) =
        alsShell { wifi ->
            val netze = wifi.configuredNetworks.orEmpty()
            Automat.report("netze.anzahl", netze.size.toString())
            Automat.report("netze.testEintrag", netze.count { it.SSID == "\"${join.ssid}\"" }.toString())
        }

    /** Gast ohne App (Android 10): Test-Hotspot als normales WLAN speichern und verbinden. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun wlanAn(join: JoinPayload) =
        alsShell { wifi ->
            netzeVorher = wifi.configuredNetworks.orEmpty().size
            val config =
                WifiConfiguration().apply {
                    SSID = "\"${join.ssid}\""
                    preSharedKey = "\"${join.passphrase}\""
                }
            netzId = wifi.addNetwork(config)
            Automat.report("wlan.gespeichert", Automat.yesNo(netzId >= 0))
            if (netzId >= 0) Automat.report("wlan.aktiviert", Automat.yesNo(wifi.enableNetwork(netzId, true)))
        }

    /** Sucht den über `cmd wifi connect-network` angelegten Test-Eintrag und entfernt nur ihn. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun wlanVergessen(join: JoinPayload) {
        alsShell { wifi ->
            val netze = wifi.configuredNetworks.orEmpty()
            netzId = netze.firstOrNull { it.SSID == "\"${join.ssid}\"" }?.networkId ?: -1
            netzeVorher = netze.size - 1
        }
        Automat.report("wlan.eintragGefunden", Automat.yesNo(netzId >= 0))
        netzEntfernen()
    }

    /** Entfernt genau den selbst angelegten Eintrag und aktiviert die übrigen wieder. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun netzEntfernen() {
        if (netzId < 0) return
        alsShell { wifi ->
            Automat.report("wlan.entfernt", Automat.yesNo(wifi.removeNetwork(netzId)))
            wifi.reconnect()
            Automat.report("wlan.anzahlGleich", Automat.yesNo(wifi.configuredNetworks.orEmpty().size == netzeVorher))
        }
        netzId = -1
    }

    private companion object {
        const val ACTION = "io.github.labushuya.emberlight.netlab.automat.SZENARIO"
        const val LEERLAUF_MIN = 8L
        const val BLOCK = 64 * 1024
        const val BLOECKE = 256
        const val BEREIT_BYTES = 1L * 1024 * 1024
        const val VERLOREN = "Hotspot-Verbindung verloren"
        const val BROWSER_WEITER = "Weiter zur Website"
        val BROWSER_FEHLER = Regex("ERR_[A-Z_]+")
        val BROWSER_WOERTER =
            listOf(
                "Willkommen",
                "Welcome",
                "Akzeptieren",
                "Anmelden",
                "Benachrichtigung",
                "nicht erreichbar",
                "Kein Internet",
                "Verbunden",
                "HTTPS",
                "nicht sicher",
                "Weiter",
                "Zulassen",
            )
    }
}
