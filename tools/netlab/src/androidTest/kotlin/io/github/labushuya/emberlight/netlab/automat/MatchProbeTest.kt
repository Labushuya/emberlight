package io.github.labushuya.emberlight.netlab.automat

import android.app.UiAutomation
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Handler
import android.os.Looper
import android.os.PatternMatcher
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.MainActivity
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Zuordnungs-Diagnose und Verbindungsmessung im normalen WLAN (Netlab-Automat, Paket 4.0).
 *
 * Alle Ausgaben laufen über den Instrumentation-Status mit festen Schlüsseln. Keine WLAN-Namen, BSSIDs oder Passwörter.
 * Die Systemschnittstellen (NetworkRequestMatchCallback, UserSelectionCallback) sind versteckt und werden über
 * Reflection und java.lang.reflect.Proxy angesprochen.
 */
@RunWith(AndroidJUnit4::class)
class MatchProbeTest {
    /**
     * Eine Zuordnungs-Anfrage. Argumente: `joinText`, `variant` (a, b, c, d), `timeoutSec` (Standard 90).
     * a = wie Netlab heute (exakter Name, WPA2), b = exakter Name plus BSSID aus dem Scan, c = WPA3-SAE,
     * d = Namensmuster (Präfix) statt exaktem Namen, WPA2.
     */
    @Test
    @Suppress("DEPRECATION")
    fun matchProbe() {
        val join = requireJoin()
        val variant = Automat.arg("variant") ?: "a"
        val timeoutSec = Automat.argLong("timeoutSec", 90)
        val p = "m.$variant."
        if (Automat.isLocked()) {
            Automat.report(p + "status", "gesperrt")
            throw AssertionError("Bildschirm gesperrt")
        }
        Automat.wake()
        // Ui() setzt das Flag für Systemfenster. Die Instanz liefert auch die Fensterdiagnose.
        val ui = Ui()
        val automation = Automat.instrumentation.uiAutomation
        val wifi = checkNotNull(Automat.context.getSystemService(WifiManager::class.java))
        val cm = Automat.connectivity()

        // Netlab bleibt während der gesamten Anfrage im Vordergrund.
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            val t0 = SystemClock.elapsedRealtime()
            var bssid: MacAddress? = null
            if (variant == "b") {
                bssid = withPermissions(automation) { bssidOf(wifi, join.ssid, 60) }
                Automat.report(p + "bssidAusScan", Automat.yesNo(bssid != null))
                if (bssid == null) return
            }
            val specifier =
                try {
                    specifierFor(variant, join, bssid)
                } catch (e: RuntimeException) {
                    Automat.report(p + "spezifikator", "fehler:" + e.javaClass.simpleName)
                    return
                }
            Automat.report(p + "spezifikator", "ok")

            val log = ProbeLog(t0)
            val matchCls = Class.forName("android.net.wifi.WifiManager\$NetworkRequestMatchCallback")
            val selCls = Class.forName("android.net.wifi.WifiManager\$NetworkRequestUserSelectionCallback")
            val matchCb =
                Proxy.newProxyInstance(matchCls.classLoader, arrayOf(matchCls)) { proxy, method, args ->
                    log.handle(proxy, method, args)
                }
            val request =
                NetworkRequest
                    .Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(specifier)
                    .build()
            val netCb =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        log.mark("net.onAvailable")
                    }

                    override fun onUnavailable() {
                        log.mark("net.onUnavailable")
                    }
                }
            cm.requestNetwork(request, netCb, (timeoutSec * 1000).toInt())

            // Erst die Anfrage, dann die Registrierung. Ohne aktive Anfrage verwirft das System die Registrierung
            // sofort mit onAbort (addCallback). Deshalb nach jeder Registrierung kurz warten und onAbort zählen.
            var registriert = false
            var regFehler: String? = null
            var versuche = 0
            while (!registriert && regFehler == null && versuche < 5 &&
                !log.has("net.onAvailable") && !log.has("net.onUnavailable")
            ) {
                versuche++
                val abbruchVorher = log.abortCount.get()
                try {
                    withPermissions(automation) { registerMatch(wifi, matchCb) }
                } catch (e: Exception) {
                    regFehler = "fehler:" + (e.cause ?: e).javaClass.simpleName
                    break
                }
                SystemClock.sleep(1_000)
                if (log.abortCount.get() == abbruchVorher) {
                    registriert = true
                } else {
                    withPermissions(automation) { runCatching { unregisterMatch(wifi, matchCb) } }
                    SystemClock.sleep(500)
                }
            }
            Automat.report(p + "registrierung", regFehler ?: Automat.yesNo(registriert))
            Automat.report(p + "registrierungVersuche", versuche.toString())

            var selectResult = "nicht aufgerufen"
            var selectedAt: Long? = null
            var afterSelect: Long? = null
            var zielErstMs: Long? = null
            var eintraegeMax = 0
            var naechsteProbe = 0L
            val end = SystemClock.elapsedRealtime() + if (registriert) timeoutSec * 1000 else 0L
            while (SystemClock.elapsedRealtime() < end) {
                val now = SystemClock.elapsedRealtime()
                if (now >= naechsteProbe) {
                    val f = fensterFacts(ui, join.ssid)
                    if (f.zielSichtbar && zielErstMs == null) zielErstMs = now - t0
                    eintraegeMax = maxOf(eintraegeMax, f.eintraege)
                    naechsteProbe = now + 2_000
                }
                if (log.has("net.onAvailable") || log.has("net.onUnavailable")) break
                val matchedAt = log.matchedAt
                if (selectedAt == null && matchedAt != null && log.hasMatches() && log.selection != null &&
                    now - matchedAt >= 2_500
                ) {
                    selectedAt = now
                    selectResult = selectNetwork(automation, log.selection!!, selCls, join, variant)
                }
                if (log.has("onUserSelectionConnectSuccess") || log.has("onUserSelectionConnectFailure")) {
                    if (afterSelect == null) afterSelect = now
                    if (now - afterSelect >= 5_000) break
                }
                SystemClock.sleep(200)
            }
            val abschluss = fensterFacts(ui, join.ssid)
            eintraegeMax = maxOf(eintraegeMax, abschluss.eintraege)

            withPermissions(automation) { runCatching { unregisterMatch(wifi, matchCb) } }
            runCatching { cm.unregisterNetworkCallback(netCb) }
            // Nach Verbindung bleibt das Netz zunächst bestehen. Bis zur Trennung warten, damit die nächste Variante
            // nicht auf der Verbindung der vorigen aufsetzt. Die Zeit bis zur Trennung wird gemessen.
            var trennungMs: Long? = null
            if (log.has("net.onAvailable")) {
                val ziel = "\"${join.ssid}\""
                val trennStart = SystemClock.elapsedRealtime()
                trennungMs =
                    withPermissions(automation) {
                        val ende = trennStart + 25_000
                        while (SystemClock.elapsedRealtime() < ende &&
                            runCatching { wifi.connectionInfo?.ssid == ziel }.getOrDefault(false)
                        ) {
                            SystemClock.sleep(500)
                        }
                        if (runCatching { wifi.connectionInfo?.ssid == ziel }.getOrDefault(false)) {
                            null
                        } else {
                            SystemClock.elapsedRealtime() - trennStart
                        }
                    }
            }
            Automat.report(p + "trennungMs", trennungMs?.toString() ?: "nicht getrennt")

            val matches = log.matches
            Automat.report(p + "onMatch", Automat.yesNo(matches != null))
            Automat.report(p + "onMatchMs", log.firstMs("onMatch")?.minus(t0)?.toString() ?: "")
            Automat.report(p + "treffer", (matches?.size ?: 0).toString())
            val erster = matches?.firstOrNull()
            Automat.report(p + "verschluesselung", erster?.let { ScanProbe.encryptionOf(it.capabilities) } ?: "")
            Automat.report(p + "band", erster?.let { ScanProbe.bandOf(it.frequency) } ?: "")
            Automat.report(p + "auswahl", selectResult)
            Automat.report(p + "userErfolg", Automat.yesNo(log.has("onUserSelectionConnectSuccess")))
            Automat.report(p + "userFehler", Automat.yesNo(log.has("onUserSelectionConnectFailure")))
            Automat.report(p + "verbunden", Automat.yesNo(log.has("net.onAvailable")))
            Automat.report(p + "verbundenMs", log.firstMs("net.onAvailable")?.minus(t0)?.toString() ?: "")
            Automat.report(p + "nichtVerfuegbar", Automat.yesNo(log.has("net.onUnavailable")))
            Automat.report(p + "requestFehler", log.requestFailure?.toString() ?: "keiner")
            Automat.report(p + "ereignisse", log.summary(t0))
            Automat.report(p + "fenster.zielErstMs", zielErstMs?.toString() ?: "")
            Automat.report(p + "fenster.zielEnde", Automat.yesNo(abschluss.zielSichtbar))
            Automat.report(p + "fenster.eintraegeMax", eintraegeMax.toString())
            Automat.report(p + "fenster.verbindenSichtbar", Automat.yesNo(abschluss.verbindenSichtbar))
            Automat.report(p + "fenster.verbindenAktiv", Automat.yesNo(abschluss.verbindenAktiv))
            Automat.report(p + "fenster.zusammenfassung", ui.windowSummary())
            Automat.report(p + "dauerMs", (SystemClock.elapsedRealtime() - t0).toString())
        } finally {
            scenario.close()
        }
    }

    /**
     * Verbindung im normalen WLAN beobachten (kein Specifier). Argumente: `mode` (`verfuegbar` endet, sobald das
     * Netz da ist; `verlust` wartet auf den Verlust), `holdSec` (Standard 300), `joinText` (zum Erkennen des Netzes).
     * Die Zeitpunkte kommen als Epochen-Millisekunden, damit das PC-Skript sie mit eigenen Zeitpunkten vergleicht.
     */
    @Test
    fun wlanWatch() {
        val join = requireJoin()
        val mode = Automat.arg("mode") ?: "verfuegbar"
        val holdSec = Automat.argLong("holdSec", 300)
        val automation = Automat.instrumentation.uiAutomation
        val wifi = checkNotNull(Automat.context.getSystemService(WifiManager::class.java))
        val cm = Automat.connectivity()
        val target = "\"${join.ssid}\""
        val available = CountDownLatch(1)
        val lost = CountDownLatch(1)
        var targetHandle: Long? = null
        val lock = Any()

        @Suppress("DEPRECATION")
        fun isTarget(network: Network): Boolean {
            synchronized(lock) {
                if (targetHandle == network.networkHandle) return true
                if (targetHandle != null) return false
            }
            val ssid = runCatching { wifi.connectionInfo?.ssid }.getOrNull()
            return ssid == target
        }

        val cb =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!isTarget(network)) return
                    synchronized(lock) {
                        if (targetHandle == null) {
                            targetHandle = network.networkHandle
                            Automat.report("wlan.verfuegbarEpoch", System.currentTimeMillis().toString())
                        }
                    }
                    available.countDown()
                }

                override fun onLost(network: Network) {
                    val handle = synchronized(lock) { targetHandle }
                    if (handle != null && network.networkHandle == handle) {
                        Automat.report("wlan.verlorenEpoch", System.currentTimeMillis().toString())
                        lost.countDown()
                    }
                }
            }
        automation.adoptShellPermissionIdentity(*PERMS)
        try {
            cm.registerNetworkCallback(
                NetworkRequest
                    .Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build(),
                cb,
            )
            Automat.report("wlan.bereit", "ja")
            if (mode == "verlust") {
                // Bereits verbundenes Netz: Android meldet es beim Registrieren als verfügbar.
                lost.await(holdSec, TimeUnit.SECONDS)
                Automat.report("wlan.verlustGesehen", Automat.yesNo(lost.count == 0L))
            } else {
                available.await(holdSec, TimeUnit.SECONDS)
                Automat.report("wlan.verfuegbar", Automat.yesNo(available.count == 0L))
                // Kurz warten, damit der Netzzustand nach der Verbindung stabil ist.
                SystemClock.sleep(3_000)
            }
        } finally {
            runCatching { cm.unregisterNetworkCallback(cb) }
            automation.dropShellPermissionIdentity()
        }
    }

    private fun specifierFor(
        variant: String,
        join: JoinPayload,
        bssid: MacAddress?,
    ): WifiNetworkSpecifier {
        val builder = WifiNetworkSpecifier.Builder()
        when (variant) {
            "d" -> builder.setSsidPattern(PatternMatcher(join.ssid.dropLast(1), PatternMatcher.PATTERN_PREFIX))
            else -> builder.setSsid(join.ssid)
        }
        if (variant == "b" && bssid != null) builder.setBssid(bssid)
        if (variant == "c") builder.setWpa3Passphrase(join.passphrase) else builder.setWpa2Passphrase(join.passphrase)
        return builder.build()
    }

    @Suppress("DEPRECATION")
    private fun bssidOf(
        wifi: WifiManager,
        ssid: String,
        timeoutSec: Long,
    ): MacAddress? {
        val end = SystemClock.elapsedRealtime() + timeoutSec * 1000
        while (SystemClock.elapsedRealtime() < end) {
            wifi.startScan()
            val hit = wifi.scanResults.firstOrNull { it.SSID == ssid }
            if (hit != null) return MacAddress.fromString(hit.BSSID)
            SystemClock.sleep(2_000)
        }
        return null
    }

    private fun registerMatch(
        wifi: WifiManager,
        cb: Any,
    ) {
        val method = WifiManager::class.java.methods.first { it.name == "registerNetworkRequestMatchCallback" }
        val handler = Handler(Looper.getMainLooper())
        val args: Array<Any> =
            if (method.parameterTypes[0] == Executor::class.java) {
                arrayOf(Executor { handler.post(it) }, cb)
            } else {
                arrayOf(cb, handler)
            }
        method.invoke(wifi, *args)
    }

    private fun unregisterMatch(
        wifi: WifiManager,
        cb: Any,
    ) {
        val method: Method =
            WifiManager::class.java.methods.first {
                it.name == "unregisterNetworkRequestMatchCallback"
            }
        method.invoke(wifi, cb)
    }

    /** Wählt das erste Netz der Liste über die Auswahl-Schnittstelle des Systems. Liefert nur das Ergebnis. */
    private fun selectNetwork(
        automation: UiAutomation,
        selection: Any,
        selCls: Class<*>,
        join: JoinPayload,
        variant: String,
    ): String {
        val config =
            WifiConfiguration().apply {
                SSID = "\"${join.ssid}\""
                preSharedKey = "\"${join.passphrase}\""
                allowedKeyManagement.set(
                    if (variant == "c") WifiConfiguration.KeyMgmt.SAE else WifiConfiguration.KeyMgmt.WPA_PSK,
                )
            }
        return withPermissions(automation) {
            try {
                selCls.getMethod("select", WifiConfiguration::class.java).invoke(selection, config)
                "ja"
            } catch (e: Exception) {
                "fehler:" + (e.cause ?: e).javaClass.simpleName
            }
        }
    }

    /** Fensterdiagnose ohne Inhalte. Das Ziel wird nur als Ja/Nein gemeldet. */
    private fun fensterFacts(
        ui: Ui,
        ssid: String,
    ): Fenster {
        val automation = Automat.instrumentation.uiAutomation
        val roots = (listOfNotNull(automation.rootInActiveWindow) + automation.windows.mapNotNull { it.root })
        roots.forEach { it.refresh() }
        val nodes = ArrayList<AccessibilityNodeInfo>()

        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            nodes += node
            for (index in 0 until node.childCount) walk(node.getChild(index))
        }
        roots.forEach { walk(it) }
        val ziel = nodes.any { textOf(it) == ssid || it.contentDescription?.toString() == ssid }
        val eintraege =
            nodes.count {
                val klasse = it.className?.toString().orEmpty()
                it.isCheckable || klasse.contains("CheckedTextView") || klasse.contains("RadioButton")
            }
        val verbinden = nodes.filter { textOf(it)?.let { t -> t in Ui.CONNECT_TEXTS } == true }
        return Fenster(
            zielSichtbar = ziel,
            eintraege = eintraege,
            verbindenSichtbar = verbinden.isNotEmpty(),
            verbindenAktiv = verbinden.any { it.isEnabled },
        )
    }

    private fun textOf(node: AccessibilityNodeInfo): String? = node.text?.toString()

    private fun <T> withPermissions(
        automation: UiAutomation,
        block: () -> T,
    ): T {
        automation.adoptShellPermissionIdentity(*PERMS)
        try {
            return block()
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    private fun requireJoin(): JoinPayload {
        val raw = Automat.arg("joinText") ?: throw AssertionError("Argument joinText fehlt")
        return when (val result = JoinPayload.decode(raw)) {
            is JoinPayload.DecodeResult.Success -> result.payload
            is JoinPayload.DecodeResult.Failure -> throw AssertionError("Beitritts-Text ungueltig")
        }
    }

    /** Fensterbefund eines Zeitpunkts. Ohne Text, nur Kennzahlen und Ja/Nein. */
    private data class Fenster(
        val zielSichtbar: Boolean,
        val eintraege: Int,
        val verbindenSichtbar: Boolean,
        val verbindenAktiv: Boolean,
    )

    /** Ereignisse der Zuordnung mit Zeitstempeln (ms seit Start). Nur feste Methodennamen. */
    private class ProbeLog(
        private val startMs: Long,
    ) {
        private val firstMarks = ConcurrentHashMap<String, Long>()
        private val order = java.util.Collections.synchronizedList(ArrayList<String>())

        @Volatile var matches: List<ScanResult>? = null

        @Volatile var matchedAt: Long? = null

        @Volatile var selection: Any? = null

        @Volatile var requestFailure: Int? = null

        val abortCount = AtomicInteger()

        fun mark(name: String) {
            val now = SystemClock.elapsedRealtime()
            if (firstMarks.putIfAbsent(name, now) == null) order += name
        }

        fun has(name: String): Boolean = firstMarks.containsKey(name)

        fun firstMs(name: String): Long? = firstMarks[name]

        fun hasMatches(): Boolean = matches?.isNotEmpty() == true

        fun summary(t0: Long): String =
            synchronized(order) { order.joinToString("|") { "$it@${(firstMarks[it] ?: t0) - t0}ms" } }

        fun handle(
            proxy: Any,
            method: Method,
            args: Array<out Any?>?,
        ): Any? {
            when (method.name) {
                "hashCode" -> return System.identityHashCode(proxy)
                "equals" -> return proxy === args?.getOrNull(0)
                "toString" -> return "MatchProbe"
            }
            mark(method.name)
            when (method.name) {
                "onUserSelectionCallbackRegistration" -> {
                    selection = args?.getOrNull(0)
                }

                "onMatch" -> {
                    matches = (args?.getOrNull(0) as? List<*>)?.filterIsInstance<ScanResult>().orEmpty()
                    if (matchedAt == null) matchedAt = SystemClock.elapsedRealtime()
                }

                "onRequestFailed" -> {
                    requestFailure = args?.getOrNull(0) as? Int
                }

                "onAbort" -> {
                    abortCount.incrementAndGet()
                }
            }
            return null
        }
    }

    private companion object {
        val PERMS =
            arrayOf(
                "android.permission.NETWORK_SETTINGS",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.ACCESS_WIFI_STATE",
                "android.permission.CHANGE_WIFI_STATE",
            )
    }
}
