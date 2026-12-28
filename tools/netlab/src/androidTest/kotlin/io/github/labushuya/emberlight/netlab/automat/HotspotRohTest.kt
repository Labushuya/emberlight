package io.github.labushuya.emberlight.netlab.automat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.netlab.android.AndroidHotspotPlatform
import io.github.labushuya.emberlight.netlab.android.HotspotHost
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import org.junit.runner.RunWith
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Eingrenzung "nur der erste Hotspot eines Prozesses ist sichtbar": `hotspot` ruft ohne Aktivität, Server,
 * NetworkCallbacks und Netzbindung nur `startLocalOnlyHotspot` auf (`art=roh`) oder nur `HotspotHost` ohne Server
 * (`art=host`). `gc=nach` räumt erst nach dem Start auf statt nach dem Schließen: Android ruft beim Aufräumen einer
 * alten, schon geschlossenen Reservation erneut `close()` und beendet damit den neuen Hotspot. Der Befehl `gc` räumt
 * später in der laufenden Sitzung auf. `sucher` sucht auf dem zweiten Gerät. Netzname und Passwort werden nie ausgegeben, der Netzname geht nur als Ergebnis einer geordneten
 * Broadcast an das PC-Skript.
 */
@RunWith(AndroidJUnit4::class)
class HotspotRohTest {
    private val befehle = LinkedBlockingQueue<Intent>()

    @Volatile private var ssid = ""
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var callback: WifiManager.LocalOnlyHotspotCallback? = null
    private var host: HotspotHost? = null

    /** Gehaltene Referenzen früherer Starts (`freigeben=0`). */
    private val gehalten = mutableListOf<Any?>()

    private val wifi: WifiManager get() = checkNotNull(Automat.context.getSystemService(WifiManager::class.java))

    @Test
    fun hotspot() {
        steuern { cmd, intent ->
            val roh = intent.getStringExtra("art") != "host"
            val gcNach = intent.getStringExtra("gc") == "nach"
            when (cmd) {
                "start" -> {
                    if (roh) startRoh() else startHost()
                    if (gcNach) aufraeumen()
                    SystemClock.sleep(2_000)
                    Automat.report("schnittstellen", schnittstellen())
                }

                // Spätes Aufräumen mitten in der Sitzung: Schnittstellen davor und danach.
                "gc" -> {
                    Automat.report("vorGc", schnittstellen())
                    aufraeumen()
                    SystemClock.sleep(3_000)
                    Automat.report("nachGc", schnittstellen())
                }

                "stop" -> {
                    stop(
                        intent.getStringExtra("freigeben") != "0",
                        intent.getStringExtra("warteWeg") == "1",
                        sofortGc = !gcNach,
                    )
                }
            }
        }
        stop(freigeben = true, warteWeg = false, sofortGc = true)
    }

    /** Erzwingt Speicherbereinigung samt Finalizern, so wie sie in der App jederzeit laufen kann. */
    private fun aufraeumen() {
        System.gc()
        System.runFinalization()
        System.gc()
    }

    private fun startRoh() {
        val fertig = CountDownLatch(1)
        var fehler = "keiner"
        val cb =
            object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(started: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = started
                    fertig.countDown()
                }

                override fun onFailed(reason: Int) {
                    fehler = reason.toString()
                    fertig.countDown()
                }

                override fun onStopped() {
                    Automat.report("vomSystemBeendet", "ja")
                }
            }
        callback = cb
        try {
            wifi.startLocalOnlyHotspot(cb, Handler(Looper.getMainLooper()))
            fertig.await(20, TimeUnit.SECONDS)
        } catch (e: IllegalStateException) {
            fehler = e.javaClass.simpleName
        } catch (e: SecurityException) {
            fehler = e.javaClass.simpleName
        }
        Automat.report("gestartet", Automat.yesNo(reservation != null))
        Automat.report("fehler", fehler)
        reservation?.let { merkmale(it) }
    }

    private fun startHost() {
        val neu =
            HotspotHost(
                platform = AndroidHotspotPlatform(Automat.context),
                onEvent = {},
                onSystemStop = { Automat.report("vomSystemBeendet", "ja") },
                startServer = { _, _, _ -> null },
            )
        host = neu
        val outcome = runBlocking { withTimeoutOrNull(30_000) { neu.start("aaaaaaaaaaaaaaaa") } }
        ssid = outcome?.ssid.orEmpty()
        Automat.report("gestartet", Automat.yesNo(outcome?.started == true))
        Automat.report("fehler", outcome?.failure?.name ?: "keiner")
    }

    /** Nur Merkmale der Konfiguration, nie Netzname oder Passwort. */
    @Suppress("DEPRECATION")
    private fun merkmale(r: WifiManager.LocalOnlyHotspotReservation) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val soft = r.softApConfiguration
            ssid = soft.ssid.orEmpty()
            Automat.report("merkmale", "versteckt=${soft.isHiddenSsid};art=${soft.securityType}")
            return
        }
        val c: WifiConfiguration = r.wifiConfiguration ?: return
        ssid = c.SSID.orEmpty().removeSurrounding("\"")

        fun verborgen(name: String): String =
            runCatching {
                WifiConfiguration::class.java
                    .getField(name)
                    .get(c)!!
                    .toString()
            }.getOrDefault("gesperrt")
        Automat.report(
            "merkmale",
            "versteckt=${c.hiddenSSID};apBand=${verborgen("apBand")};apChannel=${verborgen("apChannel")};" +
                "keyMgmt=${c.allowedKeyManagement};nameLaenge=${ssid.length};passLaenge=${c.preSharedKey?.length}",
        )
    }

    private fun stop(
        freigeben: Boolean,
        warteWeg: Boolean,
        sofortGc: Boolean,
    ) {
        Automat.instrumentation.runOnMainSync {
            reservation?.close()
            host?.stop()
        }
        if (!freigeben) gehalten.addAll(listOf(reservation, callback, host))
        reservation = null
        callback = null
        host = null
        ssid = ""
        if (freigeben) {
            gehalten.clear()
            if (sofortGc) System.gc()
        }
        val beginn = SystemClock.elapsedRealtime()
        if (warteWeg) {
            Automat.waitUntil(30_000, stepMs = 100) { schnittstellen() == "keine" && apAus() }
            Automat.report("wegMs", (SystemClock.elapsedRealtime() - beginn).toString())
            SystemClock.sleep(2_000)
        }
        Automat.report("nachStop", "schnittstellen=${schnittstellen()};apAus=${Automat.yesNo(apAus())}")
    }

    /** `isWifiApEnabled` ist versteckt. Nicht lesbar zählt als aus. */
    private fun apAus(): Boolean =
        runCatching { WifiManager::class.java.getMethod("isWifiApEnabled").invoke(wifi) != true }.getOrDefault(true)

    /** Namen der aktiven Hotspot-Schnittstellen mit IPv4-Adresse. `wlan0` ist die normale WLAN-Verbindung. */
    private fun schnittstellen(): String =
        NetworkInterface
            .getNetworkInterfaces()
            .toList()
            .filter { n ->
                (n.name.startsWith("swlan") || n.name.startsWith("ap") || n.name == "wlan1") &&
                    n.isUp && n.inetAddresses.toList().any { it is Inet4Address }
            }.joinToString("|") { it.name }
            .ifEmpty { "keine" }

    /** Zweites Gerät: sucht den Netznamen aus `ssid` mit frischen Scans; ein bekanntes Netz dient als Kontrolle. */
    @Test
    @Suppress("DEPRECATION")
    fun sucher() {
        var kontrolle: String? = null
        steuern { cmd, intent ->
            if (cmd != "sicht") return@steuern
            val ziel = intent.getStringExtra("ssid").orEmpty()
            val automation = Automat.instrumentation.uiAutomation
            automation.adoptShellPermissionIdentity()
            try {
                val beginn = SystemClock.elapsedRealtime()
                val beginnMicros = SystemClock.elapsedRealtimeNanos() / 1000
                var scans = 0
                var neuestes = 0L
                var mhz: Int? = null
                var sek = 0L
                var kontrolleGesehen = false
                while (SystemClock.elapsedRealtime() - beginn < SUCHE_MS && mhz == null) {
                    wifi.startScan()
                    SystemClock.sleep(4_000)
                    val frisch = wifi.scanResults.filter { it.timestamp >= beginnMicros }
                    val max = frisch.maxOfOrNull { it.timestamp } ?: 0L
                    if (max > neuestes + 1_000_000) {
                        scans++
                        neuestes = max
                    }
                    if (kontrolle == null) {
                        kontrolle =
                            frisch
                                .filter { it.SSID.isNotEmpty() && !it.SSID.startsWith("AndroidShare") }
                                .maxByOrNull { it.level }
                                ?.SSID
                    }
                    kontrolleGesehen = kontrolleGesehen || frisch.any { it.SSID == kontrolle }
                    frisch.firstOrNull { it.SSID == ziel }?.let {
                        mhz = it.frequency
                        sek = (SystemClock.elapsedRealtime() - beginn) / 1000
                    }
                }
                Automat.report("sicht.ja", Automat.yesNo(mhz != null))
                Automat.report("sicht.mhz", mhz?.toString() ?: "-")
                Automat.report("sicht.sek", if (mhz != null) sek.toString() else "-")
                Automat.report("sicht.scans", scans.toString())
                Automat.report("sicht.kontrolle", Automat.yesNo(kontrolleGesehen))
            } finally {
                automation.dropShellPermissionIdentity()
            }
        }
    }

    private fun steuern(ausfuehren: (String, Intent) -> Unit) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    if (intent.getStringExtra("cmd") == "ssid") resultData = ssid else befehle.add(intent)
                }
            }
        // Eigener Empfangs-Thread: der Hauptthread bleibt für die Hotspot-Rückrufe frei.
        Automat.context.registerReceiver(receiver, IntentFilter(ACTION), Context.RECEIVER_EXPORTED)
        try {
            Automat.report("fertig", "bereit")
            while (true) {
                val intent = befehle.poll(8, TimeUnit.MINUTES) ?: break
                val cmd = intent.getStringExtra("cmd") ?: continue
                if (cmd == "ende") break
                ausfuehren(cmd, intent)
                Automat.report("fertig", cmd)
            }
        } finally {
            Automat.context.unregisterReceiver(receiver)
        }
    }

    private companion object {
        const val ACTION = "io.github.labushuya.emberlight.netlab.automat.ROH"
        const val SUCHE_MS = 48_000L
    }
}
