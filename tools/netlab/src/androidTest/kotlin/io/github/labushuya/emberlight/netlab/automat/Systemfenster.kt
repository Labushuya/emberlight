package io.github.labushuya.emberlight.netlab.automat

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream

/** Zustand des Systemfensters für die Netzwahl (Einstellungen), Deutsch und Englisch. */
internal enum class Fensterzustand {
    SUCHE,
    LISTE_MIT_ZIELNETZ,
    VERBINDET,
    KEINE_GERAETE,
    ABGEBROCHEN,
    KEIN_FENSTER,
}

/**
 * Erkennt und bedient das Systemfenster über Titel, Text und Knöpfe. Ausgaben nur als feste Wörter; Texte, die einen
 * Netznamen enthalten können, verlassen diese Klasse nicht.
 */
internal object Systemfenster {
    private const val SETTINGS = "com.android.settings"
    private val automation get() = Automat.instrumentation.uiAutomation

    private val KEINE_TEXTE = listOf("Keine Geräte gefunden", "No devices found")
    private val ABBRUCH_TEXTE = listOf("Ein Fehler ist aufgetreten", "Something came up")
    private val VERBINDET_TEXTE = listOf("Verbindung wird", "wird hergestellt", "Connecting")

    val SCHLIESSEN = listOf("Abbrechen", "Cancel", "OK", "Ok", "Okay")
    val VERBINDEN = listOf("Verbinden", "Connect")
    val NOCHMAL = listOf("Noch einmal versuchen", "Erneut versuchen", "Try again", "Retry")

    private fun nodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (root == null) {
            emptyList()
        } else {
            listOf(root) + (0 until root.childCount).flatMap { nodes(root.getChild(it)) }
        }

    private fun roots(): List<AccessibilityNodeInfo> =
        (listOfNotNull(automation.rootInActiveWindow) + automation.windows.mapNotNull { it.root })
            .onEach { it.refresh() }

    private fun settingsNodes(): List<AccessibilityNodeInfo> =
        roots().filter { it.packageName?.toString() == SETTINGS }.flatMap { nodes(it) }

    fun zustand(ssid: String?): Fensterzustand {
        val settings = settingsNodes()
        if (settings.isEmpty()) return Fensterzustand.KEIN_FENSTER
        val texte = settings.mapNotNull { it.text?.toString() }

        fun enthaelt(liste: List<String>) = texte.any { t -> liste.any { t.contains(it, ignoreCase = true) } }
        return when {
            enthaelt(KEINE_TEXTE) -> Fensterzustand.KEINE_GERAETE
            enthaelt(ABBRUCH_TEXTE) -> Fensterzustand.ABGEBROCHEN
            enthaelt(VERBINDET_TEXTE) -> Fensterzustand.VERBINDET
            ssid != null && texte.any { it == ssid } -> Fensterzustand.LISTE_MIT_ZIELNETZ
            else -> Fensterzustand.SUCHE
        }
    }

    /** Feste Knopfwörter mit Zustand, z. B. `Abbrechen:an|Verbinden:aus`. */
    fun knoepfe(): String =
        settingsNodes()
            .mapNotNull { node ->
                val wort = node.text?.toString()
                if (wort != null && wort in SCHLIESSEN + VERBINDEN + NOCHMAL) {
                    "$wort:${if (node.isEnabled) "an" else "aus"}"
                } else {
                    null
                }
            }.joinToString("|")
            .ifEmpty { "keine" }

    /** Zeigt das Fenster irgendein Netz mit dem Namensmuster eines Hotspots, das nicht das Ziel ist (altes Fenster)? */
    fun fremdesNetz(ssid: String): Boolean =
        settingsNodes().any { n ->
            val t = n.text?.toString() ?: return@any false
            t.startsWith("AndroidShare_") && t != ssid
        }

    private fun klick(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null && !current.isClickable) current = current.parent
        return current != null && current.isEnabled && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /** Klickt im Systemfenster den ersten aktiven Knopf mit einem der Wörter. */
    fun tippe(woerter: List<String>): Boolean =
        settingsNodes().filter { it.text?.toString() in woerter }.any { klick(it) }

    /** Android 10 ohne aktiven Knopf: den Listeneintrag des Zielnetzes antippen. */
    fun tippeNetz(ssid: String): Boolean = settingsNodes().filter { it.text?.toString() == ssid }.any { klick(it) }

    /**
     * Schließt jedes offene Systemfenster. Das Suchfenster ohne Knöpfe läuft erst in "Keine Geräte" (30 s) ab, deshalb
     * wird bis zu [timeoutMs] gewartet. Liefert `true`, wenn danach keines mehr da ist.
     */
    fun schliessen(timeoutMs: Long = 45_000): Boolean =
        Automat.waitUntil(timeoutMs, stepMs = 700) {
            val weg = zustand(null) == Fensterzustand.KEIN_FENSTER
            if (!weg) tippe(SCHLIESSEN)
            weg
        }

    /** Pakete aller sichtbaren Fenster, ohne Inhalte. */
    fun pakete(): String =
        roots()
            .mapNotNull { it.packageName?.toString() }
            .distinct()
            .sorted()
            .joinToString("|")

    fun vordergrund(): String = automation.rootInActiveWindow?.packageName?.toString() ?: "-"

    /**
     * Verkleinertes Bildschirmfoto ohne Statusleiste als Instrumentation-Status (`bild.<Name>`). Es entsteht keine Datei
     * auf dem Gerät. Nur, wenn Netlab oder die Einstellungen vorn sind, sonst nie (Homescreen, andere Apps).
     */
    fun bild(name: String) {
        val vorn = vordergrund()
        if (vorn != SETTINGS && vorn != Automat.context.packageName) {
            Automat.report("ohnebild.$name", "fremdes Fenster vorn")
            return
        }
        val voll = automation.takeScreenshot() ?: return
        val oben = voll.height / 25
        val schnitt = Bitmap.createBitmap(voll, 0, oben, voll.width, voll.height - oben)
        val klein = Bitmap.createScaledBitmap(schnitt, 360, schnitt.height * 360 / schnitt.width, true)
        val out = ByteArrayOutputStream()
        klein.compress(Bitmap.CompressFormat.JPEG, 60, out)
        Automat.report("bild.$name", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        SystemClock.sleep(50)
    }
}
