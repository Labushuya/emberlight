package io.github.labushuya.emberlight.netlab.automat

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.MainActivity
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.report.TimelineEvent
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Gast-Läufe (Netlab-Automat). Alle Funktionen liest der PC über den Instrumentation-Status. Der Beitritts-Text
 * kommt als Argument `joinText` und wird nie ausgegeben.
 */
@RunWith(AndroidJUnit4::class)
class GuestAutomationTest {
    /**
     * Verbinden über die Oberfläche, Systemdialog bestätigen, optional messen, optional auf den Verlust warten.
     *
     * Argumente: `joinText`, `repeats` (Standard 1), `measure` (1 = Messungen, 0 = nicht), `holdLossSec` (Standard 0).
     * Mit `holdLossSec` bleibt der Gast nach den Messungen verbunden und wartet auf den Verlust des Hotspots.
     */
    @Test
    fun guestJoin() {
        val join = requireJoin()
        val repeats = Automat.argInt("repeats", 1)
        val measure = Automat.argInt("measure", 1) == 1
        val holdLossSec = Automat.argLong("holdLossSec", 0)
        val pauseSec = Automat.argLong("pauseSec", 0)
        val altesFensterSchliessen = Automat.argInt("altesFensterSchliessen", 1) == 1
        val schliessenNachSec = Automat.argLong("schliessenNachSec", -1)
        val ui = Ui()
        for (rep in 1..repeats) {
            val prefix = "rep$rep."
            if (Automat.isLocked()) {
                Automat.report(prefix + "status", "gesperrt")
                throw AssertionError("Bildschirm gesperrt")
            }
            Automat.wake()
            val scenario = ActivityScenario.launch(MainActivity::class.java)
            try {
                val model = Automat.viewModelOf(scenario)
                Automat.report(prefix + "resumedStart", Automat.yesNo(scenario.state == Lifecycle.State.RESUMED))
                // Der Rollen-Tipp greift nach dem Start nicht immer (Startseite bleibt stehen). Bis zu dreimal wiederholen,
                // bis das Eingabefeld des Gastbildschirms erscheint.
                var rolleVersuche = 0
                while (rolleVersuche < 3 && !ui.waitForEditable(4_000)) {
                    rolleVersuche++
                    ui.tap(listOf(GUEST_ROLE))
                }
                Automat.report(prefix + "rolleWiederholt", rolleVersuche.toString())
                val eingabe = ui.typeText(join.encode())
                Automat.report(prefix + "eingabeGesetzt", Automat.yesNo(eingabe))
                // Erst nach bestätigter Eingabe übernehmen. Bleibt die Übergabe aus, den Tipp bis zu dreimal wiederholen.
                ui.waitForEditableText(join.encode(), 3_000)
                var uebernahmeVersuche = 0
                var payloadOk = false
                while (uebernahmeVersuche < 3 && !payloadOk) {
                    ui.hideKeyboard()
                    ui.tap(listOf(GUEST_USE_TEXT))
                    uebernahmeVersuche++
                    payloadOk = Automat.waitUntil(5_000) { model.state.value.guestPayload != null }
                }
                Automat.report(prefix + "uebernahmeVersuche", uebernahmeVersuche.toString())
                Automat.report(prefix + "textUebernommen", Automat.yesNo(payloadOk))
                if (!payloadOk) {
                    Automat.report(prefix + "zustand", ui.windowSummary())
                    continue
                }

                // Altes Fenster der Einstellungen (von einem früheren Versuch offen geblieben) schließen, nur auf Anweisung.
                if (altesFensterSchliessen) {
                    Automat.report(prefix + "knopfWoerter", ui.dialogWoerter())
                    val geschlossen = ui.dismissStaleSettingsDialog()
                    Automat.report(prefix + "altesFensterGeschlossen", Automat.yesNo(geschlossen))
                    SystemClock.sleep(1_000)
                }
                // Der Tipp zählt erst, wenn die App den Verbindungsablauf startet (busy). Sonst Tastatur schließen, neu tippen.
                var verbindenVersuche = 0
                var gestartet = false
                while (verbindenVersuche < 3 && !gestartet) {
                    ui.hideKeyboard()
                    ui.tap(listOf(GUEST_CONNECT), timeoutMs = 10_000)
                    verbindenVersuche++
                    gestartet = Automat.waitUntil(3_000) { model.state.value.busy }
                }
                Automat.report(prefix + "verbindenVersuche", verbindenVersuche.toString())
                Automat.report(prefix + "busyNachTipp", Automat.yesNo(gestartet))
                val startedAt = SystemClock.uptimeMillis()
                SystemClock.sleep(2_000)
                Automat.report(prefix + "resumedAnfrage", Automat.yesNo(scenario.state == Lifecycle.State.RESUMED))
                Automat.report(prefix + "fenster", ui.windowSummary())
                Automat.report(prefix + "settingsSchluessel", ui.settingsSchluessel())
                // Pause zwischen Anfrage und Suche nach dem Systemdialog (Messreihe Schritt 2.2).
                if (pauseSec > 0) SystemClock.sleep(pauseSec * 1_000)
                // Die App startet die Anfrage erst nach einer Mobilfunkmessung (bis etwa 10 s), das Zeitlimit ist 60 s.
                // Deshalb das Fenster über die volle Zeitspanne suchen und die Sekunden bis zum Fenster festhalten.
                val suchBeginn = SystemClock.uptimeMillis()
                // Zwei Wege: Text "Verbinden" in einem Fenster, sonst der positive Knopf (View-ID button1) des Systemdialogs.
                var dialogWeg = "keiner"
                // Verlauf des Knopfzustands (fehlt, aus, an) mit Sekunden seit der Suche. Nur feste Wörter.
                val knopfVerlauf = StringBuilder()
                var knopfLetzter = ""
                val dialog =
                    Automat.waitUntil(DIALOG_WAIT_MS) {
                        val zustand = ui.connectState()
                        if (zustand != knopfLetzter) {
                            knopfLetzter = zustand
                            knopfVerlauf.append("${(SystemClock.uptimeMillis() - suchBeginn) / 1000}s:$zustand|")
                        }
                        when {
                            ui.tap(Ui.CONNECT_TEXTS, timeoutMs = 300, requireEnabled = true) -> {
                                dialogWeg = "Text"
                                true
                            }

                            ui.tapDialogPositive() -> {
                                dialogWeg = "button1"
                                true
                            }

                            // Ergebnisfenster mit einem "OK"-Knopf: bestätigen, damit Netlab wieder in den Vordergrund kommt.
                            // Nur das Ergebnisfenster mit einem Knopf. Das laufende Fenster mit "Abbrechen" bleibt offen.
                            ui.dismissStaleSettingsDialog(mitAbbrechen = false) -> {
                                dialogWeg = "OK"
                                false
                            }

                            else -> {
                                false
                            }
                        }
                    }
                Automat.report(prefix + "systemdialog", Automat.yesNo(dialog))
                Automat.report(prefix + "dialogWeg", dialogWeg)
                Automat.report(prefix + "knopfVerlauf", knopfVerlauf.toString().ifEmpty { "keiner" })
                Automat.report(prefix + "positivLabel", ui.positivLabel() ?: "kein Dialog")
                if (dialog) {
                    Automat.report(
                        prefix + "fensterSek",
                        ((SystemClock.uptimeMillis() - suchBeginn) / 1_000).toString(),
                    )
                } else {
                    // Was liegt beim Ende der Suche oben? Nur Typ, Paket und feste Labels, keine Freitexte.
                    Automat.report(prefix + "fensterNachSuche", ui.windowSummary())
                    // Feste View-IDs klickbarer Knoten in Fremdfenstern (z. B. Systemdialog), ohne Texte.
                    Automat.report(prefix + "fremdIds", ui.foreignClickableIds())
                }
                Automat.report(prefix + "resumedSuche", Automat.yesNo(scenario.state == Lifecycle.State.RESUMED))
                if (schliessenNachSec >= 0) {
                    // Activity vom Automaten zu früh schließen (Messreihe Schritt 2.2).
                    SystemClock.sleep(schliessenNachSec * 1_000)
                    scenario.close()
                    Automat.report(prefix + "vorzeitigGeschlossen", "ja")
                }
                // Ergebnis der Anfrage: Zeitlimit 60 s plus Mobilfunkmessungen davor und danach.
                Automat.waitUntil(OUTCOME_WAIT_MS) { model.state.value.guestConnect != null }
                Automat.report(prefix + "wartMs", (SystemClock.uptimeMillis() - startedAt).toString())
                Automat.report(prefix + "zeitlinie", zeitlinie(model.state.value.guestTimeline))
                val outcome = model.state.value.guestConnect
                val connected = outcome?.ok == true
                Automat.report(prefix + "verbunden", Automat.yesNo(connected))
                Automat.report(prefix + "verbindungMs", outcome?.millis?.toString() ?: "")
                Automat.report(prefix + "ergebnis", if (outcome == null) "kein Ergebnis" else "da")
                Automat.report(prefix + "fehler", outcome?.error?.name ?: "kein Ergebnis")
                Automat.report(prefix + "abbruch", outcome?.abort?.name ?: "keiner")
                if (connected && measure) {
                    ui.tap(listOf(GUEST_TESTS), timeoutMs = 10_000)
                    Automat.waitUntil(120_000) { model.state.value.guestRun != null }
                    val run = model.state.value.guestRun
                    if (run != null) {
                        val bound = run.bound.firstOrNull()
                        Automat.report(prefix + "gebunden", Automat.yesNo(bound?.ok == true))
                        Automat.report(prefix + "gebundenMs", bound?.millis?.toString() ?: "")
                        Automat.report(prefix + "upload", Automat.yesNo(run.upload?.ok == true))
                        Automat.report(
                            prefix + "uploadMbit",
                            run.upload?.mbitPerSecond?.let { "%.2f".format(it) } ?: "",
                        )
                        Automat.report(prefix + "ungebunden", Automat.yesNo(run.unbound?.ok == true))
                        Automat.report(prefix + "vpn", Automat.yesNo(run.vpnActive == true))
                    } else {
                        Automat.report(prefix + "messung", "keine Ergebnisse")
                    }
                }
                // Netzzustand bei bestehender Verbindung: Standardnetz, Validierung (ohne Namen und Adressen).
                if (connected) Automat.report(prefix + "netz", NetProbe.snapshot().text())
                if (connected && holdLossSec > 0) {
                    watchLossAndReport(join, prefix, holdLossSec)
                }
                if (connected) ui.tap(listOf(GUEST_DISCONNECT), timeoutMs = 10_000)
                Automat.report(prefix + "getrennt", Automat.yesNo(!model.state.value.guestConnected))
            } finally {
                scenario.close()
            }
            SystemClock.sleep(3_000)
        }
    }

    /**
     * Zeitlinie des Gasts als feste Ereignisnamen mit Sekunden, z. B. `3s:Mobilfunk vor dem Start`. Freie Texte mit
     * möglichen Netznamen werden verworfen, nur bekannte Präfixe kommen durch.
     */
    private fun zeitlinie(events: List<TimelineEvent>): String =
        events
            .filter { e -> ZEITLINIE_EREIGNISSE.any { e.text.startsWith(it) } }
            .joinToString("|") { e -> "${e.atMs / 1_000}s:${e.text.substringBefore(':')}" }

    /**
     * Beobachtet den Verlust des Hotspot-Netzes über einen eigenen Callback mit demselben WPA2-Specifier. Meldet den
     * Zeitpunkt in Epochen-Millisekunden, damit das PC-Skript ihn mit dem Stopp des Gastgebers vergleicht.
     */
    private fun watchLossAndReport(
        join: JoinPayload,
        prefix: String,
        holdSec: Long,
    ) {
        val cm = Automat.connectivity()
        val lost = CountDownLatch(1)
        var lostAtEpoch = 0L
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    lostAtEpoch = System.currentTimeMillis()
                    lost.countDown()
                }
            }
        val request = wpa2Request(join)
        cm.registerNetworkCallback(request, callback)
        try {
            // Erst nach der Registrierung meldet der Test "bereit". Das PC-Skript stoppt den Hotspot danach.
            Automat.report(prefix + "verlustBereit", "ja")
            val seen = lost.await(holdSec, TimeUnit.SECONDS)
            Automat.report(prefix + "verlustGesehen", Automat.yesNo(seen))
            Automat.report(prefix + "verlustEpochMs", if (seen) lostAtEpoch.toString() else "")
            Automat.report(prefix + "netzNachVerlust", NetProbe.snapshot().text())
        } finally {
            cm.unregisterNetworkCallback(callback)
        }
    }

    /** Sichtbarkeit des Ziels in den WLAN-Scans. Keine Namen im Ergebnis. */
    @Test
    fun scanVisibility() {
        val join = requireJoin()
        val timeoutSec = Automat.argLong("timeoutSec", 120)
        // Der Scan läuft nur für eine Vordergrund-App zuverlässig. Deshalb bleibt die Aktivität während der Messung offen.
        val outcome = ActivityScenario.launch(MainActivity::class.java).use { ScanProbe.run(join, timeoutSec) }
        Automat.report("scan.sichtbar", Automat.yesNo(outcome.visible))
        Automat.report("scan.sekunden", outcome.secondsUntilVisible?.toString() ?: "")
        Automat.report("scan.frequenzMhz", outcome.frequencyMhz?.toString() ?: "")
        Automat.report("scan.band", outcome.frequencyMhz?.let { ScanProbe.bandOf(it) } ?: "")
        Automat.report("scan.verschluesselung", outcome.encryption ?: "")
        Automat.report("scan.eintraege", outcome.freshEntries.toString())
        Automat.report("scan.gesamt", outcome.totalEntries.toString())
        Automat.report("scan.neuesteAlterSek", outcome.newestAgeSec?.toString() ?: "")
        Automat.report("scan.gestartet", outcome.startedScans.toString())
    }

    /** Netzzustand. Das Argument `label` (z. B. vor, waehrend, nach) kommt in den Schlüssel. */
    @Test
    fun networkState() {
        val label = Automat.arg("label") ?: "unbenannt"
        Automat.report("netz.$label", NetProbe.snapshot().text())
    }

    /**
     * Diagnose: dieselbe Anfrage zweimal mit Zeitlimit 90 s, einmal WPA2 und einmal mit setWpa3Passphrase. Trennt
     * die Verschlüsselung vom Zeitlimit des Verbindungsaufbaus. Vor API 31 gibt es setWpa3Passphrase nicht.
     */
    @Test
    fun diagnosisWpaVariants() {
        // Android zeigt den Bestätigungsdialog nur für eine Vordergrund-App. Deshalb läuft die Diagnose in einer Aktivität.
        ActivityScenario.launch(MainActivity::class.java).use { runDiagnosis() }
    }

    private fun runDiagnosis() {
        val join = requireJoin()
        val timeoutSec = Automat.argLong("timeoutSec", 90)
        val variants =
            listOf(
                "wpa2" to { b: WifiNetworkSpecifier.Builder -> b.setWpa2Passphrase(join.passphrase) },
                "wpa3" to { b: WifiNetworkSpecifier.Builder -> b.setWpa3Passphrase(join.passphrase) },
            )
        for ((name, configure) in variants) {
            if (name == "wpa3" && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                Automat.report("diag.$name", "nicht verfuegbar (API unter 31)")
                continue
            }
            val specifier = configure(WifiNetworkSpecifier.Builder().setSsid(join.ssid)).build()
            val startedAt = SystemClock.uptimeMillis()
            val outcome = requestWithTimeout(specifier, timeoutSec)
            Automat.report("diag.$name.verbunden", Automat.yesNo(outcome.first))
            Automat.report("diag.$name.ms", outcome.second?.toString() ?: "")
            Automat.report("diag.$name.dauerMs", (SystemClock.uptimeMillis() - startedAt).toString())
            Automat.report("diag.$name.zeitlimitSec", timeoutSec.toString())
            SystemClock.sleep(3_000)
        }
    }

    /** Eine Anfrage mit Zeitlimit. Liefert (verbunden, Millisekunden bis zur Verbindung). */
    private fun requestWithTimeout(
        specifier: WifiNetworkSpecifier,
        timeoutSec: Long,
    ): Pair<Boolean, Long?> {
        val cm = Automat.connectivity()
        val request =
            NetworkRequest
                .Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build()
        val done = CountDownLatch(1)
        var connected = false
        var millis: Long? = null
        val startedAt = SystemClock.elapsedRealtime()
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    connected = true
                    millis = SystemClock.elapsedRealtime() - startedAt
                    done.countDown()
                }

                override fun onUnavailable() {
                    done.countDown()
                }
            }
        cm.requestNetwork(request, callback, (timeoutSec * 1000).toInt())
        try {
            // Android verlangt die Bestätigung im Systemdialog. Ohne sie läuft die Anfrage bis zum Zeitlimit.
            val dialog = Ui().tap(Ui.CONNECT_TEXTS, timeoutMs = 90_000, requireEnabled = true)
            Automat.report("diag.dialog", Automat.yesNo(dialog))
            done.await(timeoutSec + 5, TimeUnit.SECONDS)
        } finally {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
        return connected to millis
    }

    private fun wpa2Request(join: JoinPayload): NetworkRequest {
        val specifier =
            WifiNetworkSpecifier
                .Builder()
                .setSsid(join.ssid)
                .setWpa2Passphrase(join.passphrase)
                .build()
        return NetworkRequest
            .Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
    }

    private fun requireJoin(): JoinPayload {
        val raw = Automat.arg("joinText") ?: throw AssertionError("Argument joinText fehlt")
        return when (val result = JoinPayload.decode(raw)) {
            is JoinPayload.DecodeResult.Success -> result.payload
            is JoinPayload.DecodeResult.Failure -> throw AssertionError("Beitritts-Text ungueltig")
        }
    }

    companion object {
        /** Suche nach dem Systemdialog nach dem Tipp auf "Mit Hotspot verbinden" (Mobilfunkmessung davor bis etwa 10 s). */
        const val DIALOG_WAIT_MS = 90_000L

        /** Feste Anfangswörter der Gast-Ereignisse, die in die Zeitlinie der Ausgabe dürfen (ohne Netznamen). */
        val ZEITLINIE_EREIGNISSE =
            listOf(
                "Auswahl",
                "Mobilfunk vor dem Start",
                "Mobilfunk während",
                "Mobilfunk nach",
                "Zielnetz sichtbar",
                "Hotspot verbunden",
                "Verbindung nicht zustande",
                "Hotspot-Verbindung verloren",
                "Zeitlimit",
                "Verbindung getrennt",
            )

        /** Wartezeit auf das Ergebnis: Zeitlimit 60 s plus Mobilfunkmessungen davor und danach, mit Reserve. */
        const val OUTCOME_WAIT_MS = 100_000L
        const val GUEST_ROLE = "Gast: Mit Hotspot verbinden"
        const val GUEST_USE_TEXT = "Text übernehmen"
        const val GUEST_CONNECT = "Mit Hotspot verbinden"
        const val GUEST_TESTS = "Messungen starten"
        const val GUEST_DISCONNECT = "Trennen"
    }
}
