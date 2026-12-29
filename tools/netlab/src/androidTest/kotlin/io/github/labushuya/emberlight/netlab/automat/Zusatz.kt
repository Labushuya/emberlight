package io.github.labushuya.emberlight.netlab.automat

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import io.github.labushuya.emberlight.netlab.NetlabViewModel
import io.github.labushuya.emberlight.netlab.R
import kotlin.concurrent.thread

/** Zusätzliche Schritte der gesteuerten Sitzung: neue Netlab-Oberfläche und Internet-Proben. */
internal class Zusatz(
    private val model: NetlabViewModel,
    private val ui: Ui,
) {
    @Volatile private var probenLaufen = false
    private var proben: Thread? = null

    private fun text(id: Int): String = Automat.context.getString(id)

    /** Knoten mit diesem Text, ausschließlich in Netlab-Fenstern (nie im Systemfenster). */
    private fun netlabKnoten(wort: String): AccessibilityNodeInfo? {
        val automation = Automat.instrumentation.uiAutomation

        fun suche(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.text?.toString() == wort) return node
            for (i in 0 until node.childCount) suche(node.getChild(i))?.let { return it }
            return null
        }
        return (listOfNotNull(automation.rootInActiveWindow) + automation.windows.mapNotNull { it.root })
            .onEach { it.refresh() }
            .filter { it.packageName?.toString() == Automat.context.packageName }
            .firstNotNullOfOrNull { suche(it) }
    }

    private fun tippeNetlab(wort: String): Boolean {
        var node = netlabKnoten(wort)
        while (node != null && !node.isClickable) node = node.parent
        return node != null && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /** Sucht blätternd nach unten. */
    private fun sichtbar(wort: String): Boolean {
        repeat(4) {
            if (netlabKnoten(wort) != null) return true
            val w = Automat.device.displayWidth
            val h = Automat.device.displayHeight
            Automat.device.swipe(w / 2, h * 3 / 4, w / 2, h / 2, 20)
            SystemClock.sleep(600)
        }
        return false
    }

    /** Netlab-Diagnosezeilen des Gastgebers als feste Wörter. */
    fun diagnose() {
        val zeilen =
            model.state.value.hostTimeline
                .map { it.text }
        val sitzung = zeilen.lastOrNull { it.startsWith("Sitzung ") }.orEmpty()

        fun feld(name: String) = Regex("$name=(ja|nein)").find(sitzung)?.groupValues?.get(1) ?: "-"
        Automat.report("diag.sitzung", Regex("^Sitzung (\\d+)").find(sitzung)?.groupValues?.get(1) ?: "-")
        Automat.report("diag.nameGeaendert", feld("Netzname geändert"))
        Automat.report("diag.passGeaendert", feld("Passwort geändert"))
        Automat.report(
            "diag.qrPasst",
            zeilen.lastOrNull { it.startsWith("QR-Text passt") }?.substringAfterLast(' ') ?: "-",
        )
    }

    /** WLAN ist aus: Verbinden tippen und prüfen, was die Oberfläche zeigt. */
    fun wifiAus() {
        val getippt = ui.tap(listOf(GuestAutomationTest.GUEST_CONNECT), timeoutMs = 10_000)
        var busy = false
        val beginn = SystemClock.elapsedRealtime()
        var fehlerMs: Long? = null
        while (SystemClock.elapsedRealtime() - beginn < 4_000) {
            val state = model.state.value
            busy = busy || state.busy
            if (fehlerMs == null && state.guestConnect?.error != null) {
                fehlerMs = SystemClock.elapsedRealtime() - beginn
            }
            SystemClock.sleep(50)
        }
        Automat.report("w.getippt", Automat.yesNo(getippt))
        Automat.report(
            "w.fehler",
            model.state.value.guestConnect
                ?.error
                ?.name ?: "keiner",
        )
        Automat.report("w.fehlerMs", fehlerMs?.toString() ?: "-")
        Automat.report("w.busyJe", Automat.yesNo(busy))
        Automat.report("w.fenster", Systemfenster.zustand(null).name)
        Automat.report("w.hinweis", Automat.yesNo(sichtbar(text(R.string.guest_wifi_off))))
        val knopf = sichtbar(text(R.string.guest_wifi_settings))
        Automat.report("w.knopf", Automat.yesNo(knopf))
        Systemfenster.bild("wlanAusHinweis")
        if (knopf && tippeNetlab(text(R.string.guest_wifi_settings))) {
            SystemClock.sleep(2_000)
            val vorn = Systemfenster.vordergrund()
            Automat.report("w.panelOffen", Automat.yesNo(vorn != Automat.context.packageName))
            Automat.report("w.panelPaket", vorn)
            Automat.device.pressBack()
            SystemClock.sleep(1_500)
        }
        Automat.report("w.netlabVornDanach", Automat.yesNo(Systemfenster.vordergrund() == Automat.context.packageName))
    }

    fun wlanHinweis() {
        SystemClock.sleep(1_500)
        Automat.report(
            "w.hinweisNoch",
            Automat.yesNo(
                model.state.value.guestConnect
                    ?.error
                    ?.name == "WIFI_OFF",
            ),
        )
        Systemfenster.bild("wlanWiederAn")
    }

    /**
     * Verbinden und dann "Abbrechen". `sofort`: Netlab-Knopf, bevor das Systemfenster da ist. Sonst: Fenster abwarten,
     * wie der Nutzer im Fenster abbrechen und, falls Netlab noch wartet, dort "Abbrechen" tippen.
     */
    fun abbrechen(sofort: Boolean) {
        val cancel = text(R.string.guest_connect_cancel)
        Automat.report("x.getippt", Automat.yesNo(ui.tap(listOf(GuestAutomationTest.GUEST_CONNECT), 10_000)))
        if (!sofort) {
            val da = Automat.waitUntil(30_000) { Systemfenster.zustand(null) != Fensterzustand.KEIN_FENSTER }
            SystemClock.sleep(1_500)
            Automat.report("x.fensterKam", Automat.yesNo(da))
            Automat.report("x.netlabKnopfHinterFenster", Automat.yesNo(netlabKnoten(cancel) != null))
            Systemfenster.bild("abbruchFenster")
            // Das Suchfenster hat auf manchen Geräten erst später einen Knopf.
            val zu = Automat.waitUntil(20_000) { Systemfenster.tippe(Systemfenster.SCHLIESSEN) }
            Automat.report("x.fensterAbgebrochen", Automat.yesNo(zu))
            SystemClock.sleep(2_500)
            Automat.report("x.busyNachFenster", Automat.yesNo(model.state.value.busy))
            Systemfenster.bild("abbruchNachFenster")
        }
        if (model.state.value.busy) {
            Automat.report("x.netlabAbbrechen", Automat.yesNo(Automat.waitUntil(3_000, 50) { tippeNetlab(cancel) }))
        }
        SystemClock.sleep(2_000)
        Automat.report("x.busy", Automat.yesNo(model.state.value.busy))
        Automat.report("x.verbunden", Automat.yesNo(model.state.value.guestConnected))
        Automat.report("x.fenster", Systemfenster.zustand(null).name)
        Systemfenster.bild("abbruchEnde")
    }

    fun dialogSichtbar(): Boolean = netlabKnoten(text(R.string.host_leave_title)) != null

    fun zurueck(marke: String) {
        Automat.device.pressBack()
        SystemClock.sleep(1_500)
        Automat.report("d.dialog", Automat.yesNo(dialogSichtbar()))
        Automat.report("d.hostAktiv", Automat.yesNo(model.state.value.hostActive))
        Automat.report("d.netlabVorn", Automat.yesNo(Systemfenster.vordergrund() == Automat.context.packageName))
        Systemfenster.bild(marke)
    }

    fun antwort(verlassen: Boolean) {
        val wort = text(if (verlassen) R.string.host_leave_confirm else R.string.host_leave_stay)
        Automat.report("d.getippt", Automat.yesNo(tippeNetlab(wort)))
        SystemClock.sleep(2_000)
        Automat.report("d.dialog", Automat.yesNo(dialogSichtbar()))
        Automat.report("d.hostAktiv", Automat.yesNo(model.state.value.hostActive))
        Automat.report("d.rolle", model.state.value.role.name)
        Systemfenster.bild(if (verlassen) "nachVerlassen" else "nachBleiben")
    }

    /** Internet-Proben im Hintergrund, eine Zeile je Probe im Status `p`. */
    fun probenStart(intervallS: Long) {
        probenStopp()
        probenLaufen = true
        val cm = Automat.connectivity()
        proben =
            thread {
                var naechste = SystemClock.elapsedRealtime()
                while (probenLaufen) {
                    val a = InternetProbe.viaDefault()
                    val b = InternetProbe.viaCellular(cm)
                    val netz = NetProbe.snapshot()
                    val state = model.state.value
                    Automat.report(
                        "p",
                        "t=${System.currentTimeMillis()};a=${Automat.yesNo(a)};b=${b?.let(Automat::yesNo) ?: "kein"};" +
                            "std=${netz.defaultTransport};val=${Automat.yesNo(netz.defaultValidated)};" +
                            "wlan=${Automat.yesNo(netz.wifi)};mob=${Automat.yesNo(netz.cellular)};" +
                            "hs=${Automat.yesNo(state.hostActive)};gv=${Automat.yesNo(state.guestConnected)};" +
                            "gesperrt=${Automat.yesNo(Automat.isLocked())}",
                    )
                    naechste += intervallS * 1_000
                    while (probenLaufen && SystemClock.elapsedRealtime() < naechste) SystemClock.sleep(200)
                }
            }
    }

    fun probenStopp() {
        probenLaufen = false
        proben?.join(30_000)
        proben = null
    }
}
