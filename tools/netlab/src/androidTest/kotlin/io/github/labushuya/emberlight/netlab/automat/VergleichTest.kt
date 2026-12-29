package io.github.labushuya.emberlight.netlab.automat

import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.MainActivity
import io.github.labushuya.emberlight.netlab.NetlabViewModel
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.report.Role
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Vergleichsläufe mit dem echten Systemfenster. `weg=b` übergibt die Beitrittsdaten direkt an die ViewModel, `weg=c`
 * über das Textfeld. `nochmal=1` tippt bei "Keine Geräte" einmal auf "Noch einmal versuchen".
 */
@RunWith(AndroidJUnit4::class)
class VergleichTest {
    @Test
    fun zustand() {
        Automat.report("gesperrt", Automat.yesNo(Automat.isLocked()))
        Automat.report("netz", NetProbe.snapshot().text())
    }

    /** Sichtbarkeit des Ziels vor der Anfrage. Kanal und Signalstufe, keine Namen. */
    @Test
    @Suppress("DEPRECATION")
    fun sicht() {
        val join = requireJoin()
        ActivityScenario.launch(MainActivity::class.java).use {
            sichtbarkeit(join, Automat.argLong("timeoutSec", 10))
        }
    }

    @Suppress("DEPRECATION")
    internal fun sichtbarkeit(
        join: JoinPayload,
        timeoutSec: Long,
    ) {
        val wifi = checkNotNull(Automat.context.getSystemService(WifiManager::class.java))
        val automation = Automat.instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity()
        try {
            val beginn = SystemClock.elapsedRealtime()
            var gefunden = false
            var kontrolle = false
            val beginnMicros = SystemClock.elapsedRealtimeNanos() / 1000
            while (!gefunden && SystemClock.elapsedRealtime() - beginn < timeoutSec * 1000) {
                wifi.startScan()
                SystemClock.sleep(1_000)
                val jetzt = SystemClock.elapsedRealtimeNanos() / 1000
                // Kontrolle: Irgendein anderes Netz seit Suchbeginn zeigt, dass wirklich neu gesucht wurde.
                kontrolle =
                    kontrolle ||
                    wifi.scanResults.any { it.timestamp >= beginnMicros && !it.SSID.startsWith("AndroidShare") }
                val treffer =
                    wifi.scanResults.firstOrNull { it.SSID == join.ssid && jetzt - it.timestamp <= 20_000_000 }
                if (treffer != null) {
                    gefunden = true
                    Automat.report("sicht.sek", ((SystemClock.elapsedRealtime() - beginn) / 1000).toString())
                    Automat.report("sicht.mhz", treffer.frequency.toString())
                    Automat.report(
                        "sicht.signal",
                        when {
                            treffer.level >= -55 -> "stark"
                            treffer.level >= -70 -> "mittel"
                            else -> "schwach"
                        },
                    )
                    Automat.report("sicht.art", ScanProbe.encryptionOf(treffer.capabilities))
                }
            }
            Automat.report("sicht.ja", Automat.yesNo(gefunden))
            Automat.report("sicht.kontrolle", Automat.yesNo(kontrolle))
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    /**
     * Räumt ein liegen gebliebenes Fenster der Einstellungen ab. Liegt es im Hintergrund, holt erst eine Anfrage auf ein
     * nicht vorhandenes Netz (Argument `joinText`) seinen Task nach vorn.
     */
    @Test
    fun aufraeumen() {
        Automat.wake()
        Ui()
        val join = requireJoin()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val model = Automat.viewModelOf(scenario)
            uebergeben(scenario, model, join)
            Automat.instrumentation.runOnMainSync { model.connectGuest() }
            val da = Automat.waitUntil(30_000) { Systemfenster.zustand(null) != Fensterzustand.KEIN_FENSTER }
            SystemClock.sleep(1_500)
            Automat.report("rest.zustand", Systemfenster.zustand(join.ssid).name)
            Automat.report("rest.altesNetz", Automat.yesNo(Systemfenster.fremdesNetz(join.ssid)))
            Automat.report("rest.knoepfe", Systemfenster.knoepfe())
            Systemfenster.bild("rest")
            Automat.report("rest.fensterKam", Automat.yesNo(da))
            Automat.report("rest.geschlossen", Automat.yesNo(Systemfenster.schliessen()))
            SystemClock.sleep(2_000)
        }
    }

    /**
     * Stellt ein liegen gebliebenes Fenster gezielt her: Anfrage starten, warten, bis das Fenster den Zustand `bis`
     * zeigt, und den Test beenden (mit `home=1` vorher die Home-Taste drücken). Nur für den Nachweis des Fehlerbilds.
     */
    @Test
    fun restErzeugen() {
        Automat.wake()
        Ui()
        val join = requireJoin()
        val bis = Fensterzustand.valueOf(Automat.arg("bis") ?: Fensterzustand.KEINE_GERAETE.name)
        check(Systemfenster.schliessen()) { "altes Fenster offen" }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val model = Automat.viewModelOf(scenario)
            uebergeben(scenario, model, join)
            Automat.instrumentation.runOnMainSync { model.connectGuest() }
            val da = Automat.waitUntil(75_000) { Systemfenster.zustand(join.ssid) == bis }
            Automat.report("rest.erreicht", Automat.yesNo(da))
            Systemfenster.bild("restErzeugt")
            // Ohne `home=1` bleibt das Fenster offen, wenn der Testprozess endet. So entstand der Fehler im früheren Automaten.
            if (Automat.argInt("home", 0) == 1) Automat.device.pressHome()
            SystemClock.sleep(2_000)
        }
    }

    @Test
    fun beitritt() {
        if (Automat.isLocked()) {
            Automat.report("status", "gesperrt")
            throw AssertionError("Bildschirm gesperrt")
        }
        Automat.wake()
        val ui = Ui()
        val join = requireJoin()
        val weg = Automat.arg("weg") ?: "b"
        Automat.report("vorher.zustand", Systemfenster.zustand(join.ssid).name)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val model = Automat.viewModelOf(scenario)
            try {
                if (weg == "c") {
                    eintippen(ui, model, join)
                } else {
                    uebergeben(scenario, model, join)
                }
                val verarbeitet = model.state.value.guestPayload
                Automat.report("daten.uebernommen", Automat.yesNo(verarbeitet != null))
                if (verarbeitet == null) return@use
                Automat.report("daten.nameGleich", Automat.yesNo(verarbeitet.ssid == join.ssid))
                Automat.report("daten.nameLaenge", verarbeitet.ssid.length.toString())
                Automat.report("daten.passGleich", Automat.yesNo(verarbeitet.passphrase == join.passphrase))
                Automat.report("daten.passLaenge", verarbeitet.passphrase.length.toString())
                SystemClock.sleep(1_000)
                if (Automat.argInt("restLassen", 0) != 1) {
                    Automat.report("vorTipp.keinFenster", Automat.yesNo(Systemfenster.schliessen()))
                }
                Automat.report(
                    "vorTipp.netlabVorn",
                    Automat.yesNo(Systemfenster.vordergrund() == Automat.context.packageName),
                )
                anfragen(ui, model, join)
            } finally {
                if (model.state.value.guestConnected) Automat.instrumentation.runOnMainSync { model.disconnectGuest() }
                Automat.report("ende.keinFenster", Automat.yesNo(Systemfenster.schliessen()))
                SystemClock.sleep(1_000)
            }
        }
    }

    internal fun uebergeben(
        scenario: ActivityScenario<MainActivity>,
        model: NetlabViewModel,
        join: JoinPayload,
    ) {
        scenario.onActivity {
            model.chooseRole(Role.GUEST)
            model.acceptJoinText(join.encode())
        }
        Automat.waitUntil(5_000) { model.state.value.guestPayload != null }
        SystemClock.sleep(1_000)
    }

    private fun eintippen(
        ui: Ui,
        model: NetlabViewModel,
        join: JoinPayload,
    ) {
        var versuche = 0
        while (versuche < 3 && !ui.waitForEditable(4_000)) {
            versuche++
            ui.tap(listOf(GuestAutomationTest.GUEST_ROLE))
        }
        Automat.report("feld.gesetzt", Automat.yesNo(ui.typeText(join.encode())))
        Automat.report("feld.textGleich", Automat.yesNo(ui.waitForEditableText(join.encode(), 3_000)))
        Automat.report("feld.fenster", Systemfenster.pakete())
        Systemfenster.bild("feld")
        ui.hideKeyboard()
        ui.tap(listOf(GuestAutomationTest.GUEST_USE_TEXT))
        Automat.waitUntil(5_000) { model.state.value.guestPayload != null }
    }

    internal fun anfragen(
        ui: Ui,
        model: NetlabViewModel,
        join: JoinPayload,
    ) {
        val nochmal = Automat.argInt("nochmal", 0) == 1
        val blind = Automat.argInt("blind", 0) == 1
        Systemfenster.bild("vorTipp")
        ui.hideKeyboard()
        ui.tap(listOf(GuestAutomationTest.GUEST_CONNECT), timeoutMs = 10_000)
        Automat.report("tipp.gestartet", Automat.yesNo(Automat.waitUntil(3_000) { model.state.value.busy }))
        val t0 = SystemClock.elapsedRealtime()

        fun ms() = SystemClock.elapsedRealtime() - t0
        var letzter = Fensterzustand.KEIN_FENSTER
        var bild3 = false
        var ersterFenster: Long? = null
        var ersterTreffer: Long? = null
        var getippt: Long? = null
        var nochmalGetippt = false
        var wechsel = 0
        val verlauf = StringBuilder()
        var pakete = ""
        while (ms() < 100_000 && model.state.value.guestConnect == null) {
            val jetzt = Systemfenster.zustand(join.ssid)
            if (jetzt != letzter) {
                letzter = jetzt
                wechsel++
                val zeit = ms()
                verlauf.append("${jetzt.name}@$zeit|")
                pakete = Systemfenster.pakete()
                Automat.report("wechsel$wechsel", "${jetzt.name};ms=$zeit;knoepfe=${Systemfenster.knoepfe()};$pakete")
                if (jetzt != Fensterzustand.KEIN_FENSTER) {
                    if (ersterFenster == null) ersterFenster = zeit
                    Automat.report("wechsel$wechsel.altesNetz", Automat.yesNo(Systemfenster.fremdesNetz(join.ssid)))
                }
                Systemfenster.bild("z$wechsel-${jetzt.name}")
            }
            if (!bild3 && ms() >= 3_000) {
                bild3 = true
                Systemfenster.bild("nach3s")
            }
            when (jetzt) {
                Fensterzustand.LISTE_MIT_ZIELNETZ -> {
                    if (ersterTreffer == null) ersterTreffer = ms()
                    if (getippt == null &&
                        (Systemfenster.tippe(Systemfenster.VERBINDEN) || Systemfenster.tippeNetz(join.ssid))
                    ) {
                        getippt = ms()
                        verlauf.append("TIPP@$getippt|")
                    }
                }

                Fensterzustand.KEINE_GERAETE -> {
                    if (nochmal && !nochmalGetippt) {
                        nochmalGetippt = Systemfenster.tippe(Systemfenster.NOCHMAL)
                        verlauf.append("NOCHMAL@${ms()}|")
                    } else {
                        Systemfenster.tippe(Systemfenster.SCHLIESSEN)
                    }
                }

                Fensterzustand.ABGEBROCHEN -> {
                    Systemfenster.tippe(Systemfenster.SCHLIESSEN)
                }

                else -> {
                    // Nachweis-Modus: wie der frühere Automat den aktiven Knopf drücken, ohne das Netz zu prüfen.
                    if (blind && getippt == null && Systemfenster.tippe(Systemfenster.VERBINDEN)) {
                        getippt = ms()
                        verlauf.append("BLINDTIPP@$getippt|")
                    }
                }
            }
            SystemClock.sleep(250)
        }
        val ergebnis = model.state.value.guestConnect
        Automat.report("verlauf", verlauf.toString().ifEmpty { "keiner" })
        Automat.report("fensterMs", ersterFenster?.toString() ?: "")
        Automat.report("trefferMs", ersterTreffer?.toString() ?: "")
        Automat.report("tippMs", getippt?.toString() ?: "")
        Automat.report("verbunden", Automat.yesNo(ergebnis?.ok == true))
        Automat.report("verbindungMs", ergebnis?.millis?.toString() ?: "")
        Automat.report("endeMs", ms().toString())
        Automat.report("abbruch", ergebnis?.abort?.name ?: "keiner")
        Systemfenster.bild("ende")
        if (ergebnis?.ok == true) {
            Automat.instrumentation.runOnMainSync { model.runGuestTests() }
            Automat.waitUntil(120_000) { model.state.value.guestRun != null }
            val run = model.state.value.guestRun
            Automat.report("server", Automat.yesNo(run?.bound?.firstOrNull()?.ok == true))
        }
    }

    private fun requireJoin(): JoinPayload {
        val raw = Automat.arg("joinText") ?: throw AssertionError("Argument joinText fehlt")
        return when (val result = JoinPayload.decode(raw)) {
            is JoinPayload.DecodeResult.Success -> result.payload
            is JoinPayload.DecodeResult.Failure -> throw AssertionError("Beitritts-Text ungueltig")
        }
    }
}
