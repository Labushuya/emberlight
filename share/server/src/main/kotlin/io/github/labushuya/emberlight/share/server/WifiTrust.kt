package io.github.labushuya.emberlight.share.server

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.net.Inet6Address
import java.net.InetAddress
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Wie ein WLAN geschützt ist (ADR 0028). */
enum class WifiSecurity {
    OPEN,

    /** „Enhanced Open“: verschlüsselt, aber ohne Passwort. Jeder kann beitreten. */
    OWE,
    WEP,

    /** Passwort, Firmen-Anmeldung oder Vergleichbares. */
    PROTECTED,
    UNKNOWN,
}

/** Die Werte von `WifiInfo.SECURITY_TYPE_*` (API 31). Unbekannte, auch künftige, gelten als [WifiSecurity.UNKNOWN]. */
internal fun wifiSecurityOf(type: Int): WifiSecurity =
    when (type) {
        // 0 offen, 10 OSEN (Anmelde-Netz eines Hotspot-Anbieters, ohne Zugangsprüfung).
        0, 10 -> WifiSecurity.OPEN

        1 -> WifiSecurity.WEP

        6 -> WifiSecurity.OWE

        2, 3, 4, 5, 7, 8, 9, 11, 12, 13 -> WifiSecurity.PROTECTED

        else -> WifiSecurity.UNKNOWN
    }

/** Darf der Server in diesem WLAN lauschen? */
sealed interface WifiVerdict {
    data object Allowed : WifiVerdict

    /** Ohne Passwortschutz. Hier startet nichts, auch nicht nach Bestätigung. */
    data object Blocked : WifiVerdict

    /** Der Gastgeber muss sagen, ob es sein WLAN ist. Bei [securityUnknown] gehört der Hinweis dazu. */
    data class Ask(
        val securityUnknown: Boolean,
    ) : WifiVerdict
}

/** Die reine Entscheidung. */
internal fun decideWifi(
    security: WifiSecurity,
    connectionApproved: Boolean,
    routerRemembered: Boolean,
): WifiVerdict =
    when {
        security == WifiSecurity.OPEN || security == WifiSecurity.OWE || security == WifiSecurity.WEP -> {
            WifiVerdict.Blocked
        }

        connectionApproved || routerRemembered -> {
            WifiVerdict.Allowed
        }

        else -> {
            WifiVerdict.Ask(securityUnknown = security == WifiSecurity.UNKNOWN)
        }
    }

/**
 * Merkmal des Routers aus den Gateways der Standard-Routen: seine IPv6-Link-Local-Adresse, wenn sie aus seiner
 * Hardware-Adresse oder zufällig gebildet ist. `fe80::1` und Ähnliches haben viele Router gemeinsam und zählen nicht.
 */
internal fun routerIdOf(gateways: List<InetAddress>): String? =
    gateways
        .filterIsInstance<Inet6Address>()
        .filter { it.isLinkLocalAddress && isDistinctive(it.address) }
        .mapNotNull { it.hostAddress?.substringBefore('%') }
        .distinct()
        .sorted()
        .joinToString(",")
        .ifEmpty { null }

private fun isDistinctive(address: ByteArray): Boolean {
    val id = address.copyOfRange(8, 16).map { it.toInt() and 0xff }
    // EUI-64: aus der Hardware-Adresse gebildet, erkennbar an ff:fe in der Mitte.
    if (id[3] == 0xff && id[4] == 0xfe) {
        val vendor = listOf(id[0], id[1], id[2])
        // Virtuelle Adressen der Ausfallsicherung (VRRP, HSRP) und leere Adressen sind überall gleich.
        return vendor != listOf(0x02, 0x00, 0x5e) &&
            vendor != listOf(0x02, 0x00, 0x0c) &&
            vendor != listOf(0x02, 0x00, 0x00)
    }
    // Zufällige Kennungen haben kaum Nullbytes, von Hand vergebene (::1, ::a:1) viele.
    return id.count { it != 0 } >= MIN_RANDOM_BYTES
}

private const val MIN_RANDOM_BYTES = 6

/** Welche WLANs der Gastgeber als seine bestätigt hat. */
interface WifiTrust {
    fun verdict(address: WifiAddress): WifiVerdict

    /** Der Gastgeber hat „Ja, mein WLAN“ geantwortet. „Nein“ wird nirgends festgehalten. */
    fun approve(address: WifiAddress)

    fun hasRemembered(): Boolean

    fun forgetAll()
}

/**
 * Gemerkt wird je Router nur ein HMAC mit einem zufälligen Salz aus diesem Gerät, nie eine Adresse. Ohne unverwechselbares
 * Merkmal gilt die Bestätigung nur für diese Verbindung und nur, solange der Prozess lebt.
 */
class PrefsWifiTrust internal constructor(
    private val prefs: SharedPreferences,
) : WifiTrust {
    private val connections = mutableSetOf<String>()

    @Synchronized
    override fun verdict(address: WifiAddress): WifiVerdict {
        val connectionApproved = connectionKey(address) in connections
        val verdict = decideWifi(address.security, connectionApproved, isRemembered(address))
        // Das Router-Merkmal trifft manchmal erst nach der Bestätigung ein. Dieselbe Verbindung ist dasselbe WLAN.
        if (verdict == WifiVerdict.Allowed && connectionApproved) remember(address)
        return verdict
    }

    @Synchronized
    override fun approve(address: WifiAddress) {
        if (decideWifi(address.security, connectionApproved = true, routerRemembered = false) != WifiVerdict.Allowed) {
            return
        }
        connections += connectionKey(address)
        remember(address)
    }

    @Synchronized
    override fun hasRemembered(): Boolean = prefs.getStringSet(KEY_ROUTERS, null)?.isNotEmpty() == true

    @Synchronized
    override fun forgetAll() {
        connections.clear()
        prefs.edit { remove(KEY_ROUTERS) }
    }

    private fun connectionKey(address: WifiAddress): String = "${address.connection}/${address.gateway}"

    private fun isRemembered(address: WifiAddress): Boolean {
        val hash = hashOf(address) ?: return false
        return prefs.getStringSet(KEY_ROUTERS, null)?.contains(hash) == true
    }

    private fun remember(address: WifiAddress) {
        val hash = hashOf(address) ?: return
        val known = prefs.getStringSet(KEY_ROUTERS, null).orEmpty()
        if (hash !in known) prefs.edit { putStringSet(KEY_ROUTERS, known + hash) }
    }

    private fun hashOf(address: WifiAddress): String? {
        val router = address.routerId ?: return null
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(salt(), ALGORITHM))
        return mac.doFinal("${address.gateway}/${address.prefixLength}/$router".toByteArray()).toHex()
    }

    private fun salt(): ByteArray {
        val stored = prefs.getString(KEY_SALT, null)
        val hex =
            stored ?: ByteArray(SALT_BYTES)
                .also(SecureRandom()::nextBytes)
                .toHex()
                .also { prefs.edit { putString(KEY_SALT, it) } }
        return hex.toByteArray()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        private const val FILE = "emberlight.wifi-trust"
        private const val KEY_SALT = "salt"
        private const val KEY_ROUTERS = "routers"
        private const val ALGORITHM = "HmacSHA256"
        private const val SALT_BYTES = 32

        @Volatile
        private var instance: PrefsWifiTrust? = null

        /** Eine Instanz je Prozess: Oberfläche und Dienst sehen dieselben Bestätigungen. */
        fun shared(context: Context): PrefsWifiTrust =
            instance ?: synchronized(this) {
                instance ?: PrefsWifiTrust(
                    context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
    }
}
