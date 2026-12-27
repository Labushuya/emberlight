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
    ): Boolean =
        Automat.waitUntil(timeoutMs) {
            // Nicht im Baum: liegt unterhalb des Bildschirms. Dann im scrollbaren Container weiterblättern.
            val found = findText(texts)
            if (found == null) {
                scrollForward()
                return@waitUntil false
            }
            val target = clickableOf(found) ?: return@waitUntil false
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
    }
}
