package io.github.labushuya.emberlight.netlab.automat

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.github.labushuya.emberlight.netlab.MainActivity
import io.github.labushuya.emberlight.netlab.NetlabViewModel

/**
 * Gemeinsame Hilfen des Netlab-Automaten (Gerätetests, nur androidTest).
 *
 * Ausgabe ausschließlich über [report] als Instrumentation-Status mit festen Schlüsseln. Keine Rohausgaben, keine
 * WLAN-Namen, Passwörter oder BSSIDs. Das PC-Skript filtert die Statuszeilen.
 */
internal object Automat {
    private const val KEY_PREFIX = "automat."

    val instrumentation: Instrumentation get() = InstrumentationRegistry.getInstrumentation()
    val context: Context get() = instrumentation.targetContext
    private val arguments: Bundle get() = InstrumentationRegistry.getArguments()
    val device: UiDevice get() = UiDevice.getInstance(instrumentation)

    fun report(
        key: String,
        value: String,
    ) {
        instrumentation.sendStatus(0, Bundle().apply { putString(KEY_PREFIX + key, value) })
    }

    fun yesNo(value: Boolean): String = if (value) "ja" else "nein"

    fun arg(name: String): String? = arguments.getString(name)?.takeIf { it.isNotBlank() }

    fun argLong(
        name: String,
        default: Long,
    ): Long = arg(name)?.toLongOrNull() ?: default

    fun argInt(
        name: String,
        default: Int,
    ): Int = arg(name)?.toIntOrNull() ?: default

    /** Gesperrter Bildschirm. Der Automat entsperrt nie, er bricht ab. */
    fun isLocked(): Boolean = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** Schaltet nur die Anzeige ein, entsperrt nicht. */
    fun wake() {
        if (!device.isScreenOn) device.wakeUp()
    }

    /** Wartet auf die Bedingung. Liefert `false` nach Ablauf von [timeoutMs]. */
    fun waitUntil(
        timeoutMs: Long,
        stepMs: Long = 300,
        condition: () -> Boolean,
    ): Boolean {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            if (condition()) return true
            if (SystemClock.uptimeMillis() >= end) return false
            SystemClock.sleep(stepMs)
        }
    }

    /** Die ViewModel der laufenden Netlab-Aktivität. Derselbe Prozess, dieselbe Instanz wie in der Oberfläche. */
    fun viewModelOf(scenario: ActivityScenario<MainActivity>): NetlabViewModel {
        var model: NetlabViewModel? = null
        scenario.onActivity { activity -> model = ViewModelProvider(activity)[NetlabViewModel::class.java] }
        return checkNotNull(model) { "Netlab-Aktivität nicht erreichbar" }
    }

    fun connectivity(): ConnectivityManager = checkNotNull(context.getSystemService(ConnectivityManager::class.java))

    /** Art des Standardnetzes als Kurzwort. */
    fun transportName(caps: NetworkCapabilities?): String =
        when {
            caps == null -> "keins"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WLAN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobilfunk"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Sonstige"
        }
}

/**
 * Bedienung der Oberfläche über alle Fenster hinweg (App und Systemdialoge). Suche nach Text oder
 * Beschreibung, exakt, Deutsch und Englisch. Keine festen Koordinaten: angeklickt wird die Mitte des gefundenen
 * Knotens.
 */
internal class Ui {
    private val automation = Automat.instrumentation.uiAutomation

    init {
        // Ohne dieses Flag liefert UiAutomation keine Systemfenster (z. B. den WLAN-Verbindungsdialog).
        automation.serviceInfo?.let { info ->
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
        }
    }

    /**
     * Frische Wurzeln aller Fenster. Ohne `refresh()` liefert der Baum veraltete Stände (z. B. Zustand vor dem Start).
     */
    private fun roots(): List<AccessibilityNodeInfo> {
        val active = automation.rootInActiveWindow?.let { listOf(it) } ?: emptyList()
        val windows = automation.windows.mapNotNull { it.root }
        return (active + windows).onEach { it.refresh() }
    }

    private fun findIn(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (index in 0 until node.childCount) {
            val found = findIn(node.getChild(index), predicate)
            if (found != null) return found
        }
        return null
    }

    private fun findAnywhere(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        roots().firstNotNullOfOrNull { findIn(it, predicate) }

    private fun findText(texts: Collection<String>): AccessibilityNodeInfo? =
        findAnywhere { node ->
            val text = node.text?.toString()
            val description = node.contentDescription?.toString()
            texts.any { it == text || it == description }
        }

    private fun clickableOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) return current
            current = current.parent
        }
        return null
    }

    /**
     * Klickt den ersten klickbaren Knoten mit einem der Texte. Liegt er außerhalb des sichtbaren Bereichs, wird im
     * scrollbaren Container weitergeblättert, bis er sichtbar ist. `true`, wenn ein Klick ausgeführt wurde.
     */
    fun tap(
        texts: Collection<String>,
        timeoutMs: Long = 15_000,
        requireEnabled: Boolean = false,
    ): Boolean =
        Automat.waitUntil(timeoutMs) {
            // Nicht im Baum: liegt unterhalb des Bildschirms. Dann im scrollbaren Container weiterblättern.
            val found = findText(texts)
            if (found == null) {
                scrollForward()
                return@waitUntil false
            }
            val target = clickableOf(found) ?: return@waitUntil false
            // Deaktivierter Knopf: Der Tipp hätte keine Wirkung. Warten, bis er aktiv ist.
            if (requireEnabled && !target.isEnabled) return@waitUntil false
            // Erst die Accessibility-Aktion: sie trifft den Knoten selbst. Eine Bildschirmkoordinate kann unter der
            // Navigationsleiste liegen, dort wird die Geste "Zurück" ausgelöst statt des Knopfes.
            if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@waitUntil true
            val bounds = Rect()
            target.getBoundsInScreen(bounds)
            val screenHeight = Automat.device.displayHeight
            val visible = bounds.top >= 0 && bounds.bottom <= screenHeight && bounds.height() > 0
            if (!visible) {
                scrollForward()
                return@waitUntil false
            }
            Automat.device.click(bounds.centerX(), bounds.centerY())
            true
        }

    /**
     * Zustand des positiven Knopfs (`button1`) im Einstellungsfenster: "fehlt", "aus" (deaktiviert, Zielnetz noch nicht
     * gefunden) oder "an". Nur ein fester Wort, nie ein Text.
     */
    fun connectState(): String {
        val node =
            roots().firstNotNullOfOrNull {
                findIn(
                    it,
                ) { n -> n.viewIdResourceName == "com.android.settings:id/button1" }
            }
                ?: return "fehlt"
        return if (node.isEnabled) "an" else "aus"
    }

    /**
     * Fallback für den Zustimmungsdialog von Android (Fenster der Einstellungen): Der positive Knopf hat die feste
     * View-ID `button1` (AlertDialog: BUTTON_POSITIVE), der Knopf "Abbrechen" ist `button2`. Die Suche nach dem Text
     * greift hier nicht zuverlässig. Liefert `true`, wenn ein Klick ausgeführt wurde.
     */
    fun tapDialogPositive(): Boolean {
        // Erkennung am Aufbau: ein Einstellungsfenster mit beiden Knöpfen (button1 positiv, button2 negativ). Der
        // Text wird nicht ausgewertet, weil er einen Netznamen enthalten kann. Ohne beide Knöpfe nichts anfassen.
        val hatBeide =
            roots()
                .any { r ->
                    findIn(r) { n -> n.viewIdResourceName == "com.android.settings:id/button2" } != null &&
                        findIn(r) { n -> n.viewIdResourceName == "com.android.settings:id/button1" } != null
                }
        if (!hatBeide) return false
        val node =
            roots()
                .firstNotNullOfOrNull { findIn(it) { n -> n.viewIdResourceName == "com.android.settings:id/button1" } }
                ?: return false
        // Der Knopf ist bis zum Treffer des Zielnetzes deaktiviert. Ein Tipp darauf wirkt nicht, also nicht zählen.
        if (!node.isEnabled) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.height() <= 0) return false
        Automat.device.click(bounds.centerX(), bounds.centerY())
        return true
    }

    /**
     * Welche Wörter aus einer festen Liste kommen in den Texten der Einstellungsfenster vor? Nur die Treffer werden
     * ausgegeben, nie der Text. Netznamen können so nicht in die Ausgabe gelangen.
     */
    fun settingsSchluessel(): String {
        val texte =
            roots()
                .flatMap { collect(it) { true } }
                .filter { it.packageName?.toString() == "com.android.settings" }
                .mapNotNull { it.text?.toString() }
        val treffer = SCHLUESSELWOERTER.filter { k -> texte.any { it.contains(k, ignoreCase = true) } }
        return if (treffer.isEmpty()) "keine" else treffer.joinToString("|")
    }

    /**
     * Feste Wörter der Knöpfe `button1` und `button2` im Einstellungsfenster, als `button1=<Wort>;button2=<Wort>`. Ein
     * Text außerhalb der festen Liste wird nur als "fremd" gemeldet, nie ausgegeben.
     */
    fun dialogWoerter(): String {
        val nodes =
            roots()
                .flatMap { r ->
                    listOf("button1", "button2").mapNotNull { id ->
                        findIn(r) { n ->
                            n.viewIdResourceName ==
                                "com.android.settings:id/$id"
                        }
                    }
                }

        fun wort(id: String): String {
            val node = nodes.firstOrNull { it.viewIdResourceName?.endsWith(":id/$id") == true } ?: return "fehlt"
            val text = labelOf(node) ?: return "leer"
            return if (text in FESTE_WOERTER) text else "fremd"
        }
        return "button1=${wort("button1")};button2=${wort("button2")}"
    }

    /**
     * Beschriftung eines Knotens. Der Text sitzt oft im untergeordneten TextView des Knopfs, deshalb wird der erste Text
     * im Knoten oder seinen Kindern genommen. Nur der Text selbst, nie eine Ausgabe der Beschriftung über Dritte.
     */
    private fun labelOf(node: AccessibilityNodeInfo): String? =
        (listOf(node) + collect(node) { true }).firstNotNullOfOrNull { it.text?.toString() }

    /**
     * Schließt ein altes Fenster der Einstellungen (Negativknopf, View-ID `button2`), das eine spätere Anfrage verdeckt.
     * Nur, wenn der Knopf "Abbrechen" oder "Cancel" heißt. Liefert `true`, wenn ein Klick ausgeführt wurde.
     */
    fun dismissStaleSettingsDialog(mitAbbrechen: Boolean = true): Boolean {
        // Ergebnisfenster mit nur einem Knopf (z. B. "OK" nach einem abgelehnten oder gescheiterten Verbindungsaufbau).
        val einKnopf =
            roots()
                .firstNotNullOfOrNull { r ->
                    val b1 = findIn(r) { n -> n.viewIdResourceName == "com.android.settings:id/button1" }
                    val b2 = findIn(r) { n -> n.viewIdResourceName == "com.android.settings:id/button2" }
                    if (b1 != null && b2 == null) b1 else null
                }
        if (einKnopf != null) {
            val text = labelOf(einKnopf)
            val bounds = Rect()
            einKnopf.getBoundsInScreen(bounds)
            if (text in OK_WOERTER && bounds.height() > 0) {
                Automat.device.click(bounds.centerX(), bounds.centerY())
                return true
            }
        }
        // Ein Fenster mit "Abbrechen" und "Verbinden" ist die laufende Anfrage. Dort darf nichts geschlossen werden.
        if (!mitAbbrechen) return false
        for (id in listOf("button2", "button1")) {
            val node =
                roots()
                    .firstNotNullOfOrNull { findIn(it) { n -> n.viewIdResourceName == "com.android.settings:id/$id" } }
                    ?: continue
            val text = labelOf(node) ?: continue
            if (text !in ABBRECHEN_WOERTER) continue
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.height() <= 0) continue
            Automat.device.click(bounds.centerX(), bounds.centerY())
            return true
        }
        return false
    }

    /**
     * Beschriftung des positiven Knopfs (`button1`) des Zustimmungsdialogs, aber nur als festes Wort aus
     * [POSITIV_BESCHRIFTUNGEN]. Liegt der Text nicht in der Liste, kommt "unbekannt". Kein freier Text, kein Netzname.
     * `null`, wenn der Dialog nicht da ist.
     */
    fun positivLabel(): String? {
        val node =
            roots()
                .firstNotNullOfOrNull { findIn(it) { n -> n.viewIdResourceName == "com.android.settings:id/button1" } }
                ?: return null
        val text = labelOf(node) ?: return "leer"
        return POSITIV_BESCHRIFTUNGEN.firstOrNull { it == text } ?: "unbekannt"
    }

    /**
     * Feste Bezeichner (View-IDs) der klickbaren Knoten in Fremdfenstern, z. B. des Systemdialogs. Die IDs stammen aus
     * den Ressourcen des Systems und enthalten keine Texte oder Netznamen. Nur die Endung nach dem Doppelpunkt.
     */
    fun foreignClickableIds(): String {
        val ids =
            roots()
                .filter { it.packageName?.toString()?.startsWith("io.github.labushuya.") != true }
                .flatMap { collect(it) { n -> n.isClickable && n.viewIdResourceName != null } }
                .map { "${it.packageName}:${it.viewIdResourceName?.substringAfter(':')}" }
                .distinct()
        return ids.joinToString("|").ifEmpty { "keine" }
    }

    /**
     * Fensterzustand ohne Inhalte: je Fenster Typ, Paket, Zahl der Knoten und klickbaren Knoten, dazu bekannte feste
     * Schaltflächen. Keine freien Texte, damit keine Netznamen in die Ausgabe gelangen.
     */
    fun windowSummary(): String {
        val windows = automation.windows
        val details =
            windows.map { w ->
                val root = w.root
                val nodes = root?.let { collect(it) { true } }.orEmpty()
                val clickable = nodes.count { it.isClickable }
                "t${w.type}:${root?.packageName ?: "-"}:n${nodes.size}:k$clickable"
            }
        val labels =
            roots()
                .flatMap { collect(it) { true } }
                .mapNotNull { it.text?.toString() }
                .filter { it in knownLabels }
                .distinct()
        return "fenster=${windows.size};details=${details.joinToString("|")};bekannt=${labels.joinToString("|")}"
    }

    /** Feste Schaltflächen- und Überschrifts-Texte. Nur diese werden in Fensterdiagnosen ausgegeben. */
    private val knownLabels =
        setOf(
            "Gastgeber",
            "Gast",
            "Hotspot starten",
            "Hotspot beenden",
            "Hotspot läuft",
            "Messbericht erstellen",
            "Zurück",
            "Gastgeber: Hotspot starten",
            "Gast: Mit Hotspot verbinden",
            "Verlauf",
            "Hotspot startet …",
            "Fähigkeiten dieses Geräts",
            "Verbinden",
            "Zulassen",
            "Allow",
            "Abbrechen",
            "Connect",
            "Cancel",
            "Verbindung herstellen",
            "Trotzdem verbinden",
            "Jetzt verbinden",
            "Nicht verbinden",
            "OK",
            "Ja",
            "Nein",
            "Weiter",
            "Next",
            "Yes",
            "No",
            "Bestätigen",
            "Erlauben",
        )

    private fun collect(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): List<AccessibilityNodeInfo> {
        if (node == null) return emptyList()
        val own = if (predicate(node)) listOf(node) else emptyList()
        return own + (0 until node.childCount).flatMap { collect(node.getChild(it), predicate) }
    }

    /** Blättert im ersten scrollbaren Container nach unten. */
    private fun scrollForward() {
        findAnywhere { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        SystemClock.sleep(400)
    }

    fun waitForText(
        texts: Collection<String>,
        timeoutMs: Long,
    ): Boolean = Automat.waitUntil(timeoutMs) { findText(texts) != null }

    /**
     * Nimmt dem editierbaren Feld den Fokus, damit die Bildschirmtastatur verschwindet. Sie verdeckt sonst Schaltflächen
     * am unteren Rand, und der Tipp ginge daneben. Liefert `false`, wenn kein Feld da ist.
     */
    fun hideKeyboard(): Boolean {
        val field = findAnywhere { it.isEditable } ?: return false
        field.performAction(AccessibilityNodeInfo.ACTION_CLEAR_FOCUS)
        SystemClock.sleep(600)
        return true
    }

    /** Wartet, bis das editierbare Feld genau den Text [value] enthält. Der Text selbst wird nie ausgegeben. */
    fun waitForEditableText(
        value: String,
        timeoutMs: Long,
    ): Boolean = Automat.waitUntil(timeoutMs) { findAnywhere { it.isEditable }?.text?.toString() == value }

    /** Wartet, bis irgendwo ein editierbares Feld sichtbar ist (Gastbildschirm mit Beitritts-Text). */
    fun waitForEditable(timeoutMs: Long): Boolean =
        Automat.waitUntil(timeoutMs) {
            findAnywhere { it.isEditable } !=
                null
        }

    /** Setzt den Text in das erste editierbare Feld des Fensters, das gerade sichtbar ist. */
    fun typeText(
        value: String,
        timeoutMs: Long = 10_000,
    ): Boolean =
        Automat.waitUntil(timeoutMs) {
            val field = findAnywhere { it.isEditable } ?: return@waitUntil false
            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            field.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                },
            )
        }

    /** Bestätigt Berechtigungsdialoge für [seconds] Sekunden. Liefert die Zahl der Klicks. */
    fun grantPermissionDialogs(seconds: Long): Int {
        var clicks = 0
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (SystemClock.uptimeMillis() < end) {
            if (tap(PERMISSION_TEXTS, timeoutMs = 800)) clicks++ else SystemClock.sleep(400)
        }
        return clicks
    }

    companion object {
        val PERMISSION_TEXTS =
            listOf(
                "Zulassen",
                "Allow",
                "Während der Nutzung der App",
                "Nur während der Nutzung der App",
                "While using the app",
                "Only while using the app",
                "Erlauben",
            )
        val CONNECT_TEXTS = listOf("Verbinden", "Connect")

        /** Feste Wörter für die Knopfdiagnose im Einstellungsfenster. Alles andere wird als "fremd" gemeldet. */
        val FESTE_WOERTER =
            listOf(
                "Abbrechen",
                "Cancel",
                "Verbinden",
                "Connect",
                "Verbindung herstellen",
                "Jetzt verbinden",
                "Trotzdem verbinden",
                "Nicht verbinden",
                "Zulassen",
                "Allow",
                "Erlauben",
                "OK",
                "Ja",
                "Nein",
                "Yes",
                "No",
                "Weiter",
                "Next",
                "Schließen",
                "Close",
                "Verstanden",
                "Fertig",
                "Done",
                "Erneut versuchen",
                "Retry",
                "Einstellungen",
                "Settings",
                "Vergessen",
                "Forget",
            )

        /** Wörter, mit denen ein altes Fenster der Einstellungen per Negativknopf geschlossen werden darf. */
        val ABBRECHEN_WOERTER = listOf("Abbrechen", "Cancel", "Nicht verbinden", "Schließen", "Close", "Nein", "No")

        /** Feste Schlüsselwörter für Fehlerursachen in Texten der Einstellungsfenster. Es werden nur Treffer gemeldet. */
        val SCHLUESSELWOERTER =
            listOf(
                "WPA3",
                "WPA2",
                "WLAN",
                "Netzwerk",
                "nicht",
                "gefunden",
                "verfügbar",
                "Zeit",
                "abgelehnt",
                "Standort",
                "Berechtigung",
                "fehlgeschlagen",
                "Verbindung",
                "Sicherheit",
                "Passwort",
                "Fehler",
                "Hotspot",
            )

        /** Wörter eines Ergebnisfensters mit einem Knopf, das nur bestätigt wird. */
        val OK_WOERTER = listOf("OK", "Schließen", "Close", "Verstanden", "Fertig", "Done")

        /** Feste Zustimmungs-Beschriftungen für den positiven Knopf des Systemdialogs. Nur diese Wörter werden angeklickt. */
        val POSITIV_BESCHRIFTUNGEN =
            listOf(
                "Verbinden",
                "Connect",
                "Verbindung herstellen",
                "Jetzt verbinden",
                "Trotzdem verbinden",
                "Zulassen",
                "Allow",
                "Erlauben",
                "Bestätigen",
                "Akzeptieren",
                "Accept",
                "Zustimmen",
                "Ja",
                "Yes",
                "OK",
                "Weiter",
                "Next",
            )
    }
}
