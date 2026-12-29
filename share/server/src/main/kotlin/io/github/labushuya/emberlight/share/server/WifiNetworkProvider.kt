package io.github.labushuya.emberlight.share.server

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.net.Inet4Address

/**
 * IPv4-Adresse der WLAN-Schnittstelle mit Präfixlänge und Standard-Gateway. Daraus ergibt sich das Subnetz des Servers.
 * Das Gateway gehört zur Erkennung „dasselbe Netz“ (ADR 0017, WLAN).
 */
data class WifiAddress(
    val ipv4: String,
    val prefixLength: Int,
    val gateway: String? = null,
    /** Kennung der Verbindung (`Network.getNetworkHandle`). Ein neuer Verbindungsaufbau hat eine neue. */
    val connection: Long = 0L,
    val security: WifiSecurity = WifiSecurity.UNKNOWN,
    /** Unverwechselbares Merkmal des Routers ([routerIdOf]), `null` wenn er keines verrät. Nie loggen. */
    val routerId: String? = null,
) {
    val subnet: Ipv4Subnet get() = Ipv4Subnet(ipv4, prefixLength)

    /** Ohne [routerId], damit das Merkmal nicht versehentlich in ein Log gelangt. */
    override fun toString(): String = "WifiAddress($ipv4/$prefixLength, gateway=$gateway, security=$security)"
}

/**
 * Liefert die WLAN-Adresse. Abstrakt, damit Netzwechsel im Test ohne Gerät ausgelöst werden können (ADR 0013, Netz).
 */
interface WifiNetworkProvider {
    /** Aktuelle IPv4-Adresse des WLAN oder `null`, wenn kein WLAN mit Adresse steht. */
    fun currentAddress(): WifiAddress?

    /**
     * Zustand über die Zeit. Der erste Wert ist der aktuelle Stand. Danach kommt jeder Wechsel der Adresse oder der
     * Verlust des WLAN als `null`.
     */
    fun changes(): Flow<WifiAddress?>
}

/** Wählt die IPv4-Adresse aus den Adressen einer Schnittstelle. Loopback und Link-Local zählen nicht. */
internal fun pickIpv4(addresses: Iterable<Pair<java.net.InetAddress, Int>>): WifiAddress? =
    addresses
        .firstOrNull { (address, _) ->
            address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress
        }?.let { (address, prefix) -> WifiAddress(address.hostAddress.orEmpty(), prefix) }

/** Implementierung über [ConnectivityManager]. Braucht `ACCESS_NETWORK_STATE` (ADR 0013, Android-API-Fakten). */
class ConnectivityWifiNetworkProvider(
    context: Context,
) : WifiNetworkProvider {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)

    // allNetworks ist seit API 31 veraltet. Der Server braucht das WLAN auch dann, wenn es nicht das Standardnetz ist
    // (etwa bei aktiven Mobildaten). Das Standardnetz (activeNetwork) würde es dort verfehlen.
    @Suppress("DEPRECATION")
    override fun currentAddress(): WifiAddress? {
        val network =
            connectivity.allNetworks.firstOrNull { candidate ->
                connectivity.getNetworkCapabilities(candidate)?.let(::isPlainWifi) == true
            } ?: return null
        return connectivity.getLinkProperties(network)?.let { addressOf(network, it) }
    }

    // Ein VPN über WLAN trägt ebenfalls TRANSPORT_WIFI. Seine Adresse führt aus dem lokalen Netz heraus, der Server darf
    // dort nie lauschen. [changes] braucht den Filter nicht: NetworkRequest verlangt von sich aus NET_CAPABILITY_NOT_VPN.
    private fun isPlainWifi(capabilities: NetworkCapabilities): Boolean =
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)

    override fun changes(): Flow<WifiAddress?> =
        callbackFlow {
            val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onLinkPropertiesChanged(
                        network: Network,
                        linkProperties: LinkProperties,
                    ) {
                        trySend(addressOf(network, linkProperties))
                    }

                    override fun onLost(network: Network) {
                        trySend(null)
                    }
                }
            trySend(currentAddress())
            connectivity.registerNetworkCallback(request, callback)
            awaitClose { connectivity.unregisterNetworkCallback(callback) }
        }.distinctUntilChanged()

    private fun addressOf(
        network: Network,
        properties: LinkProperties,
    ): WifiAddress? {
        val address =
            pickIpv4(properties.linkAddresses.map { link: LinkAddress -> link.address to link.prefixLength })
                ?: return null
        val gateway =
            properties.routes
                .firstOrNull { route -> route.isDefaultRoute && route.gateway is Inet4Address }
                ?.gateway
                ?.hostAddress
        val routerId = routerIdOf(properties.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway })
        return address.copy(
            gateway = gateway,
            connection = network.networkHandle,
            security = securityOf(network),
            routerId = routerId,
        )
    }

    /**
     * Sicherheitsart ohne Standortrecht. Ab API 31 steht sie in [WifiInfo] und wird nicht geschwärzt. Auf API 26 bis 28
     * liefert die Liste der gespeicherten WLANs sie noch. API 29 und 30 verraten sie nicht.
     */
    private fun securityOf(network: Network): WifiSecurity =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val info = connectivity.getNetworkCapabilities(network)?.transportInfo as? WifiInfo
                info?.let { wifiSecurityOf(it.currentSecurityType) } ?: WifiSecurity.UNKNOWN
            }

            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P -> {
                savedSecurity()
            }

            else -> {
                WifiSecurity.UNKNOWN
            }
        }

    // Lint verlangt den Standort, weil Android 10 ihn für diese Liste fordert. Der Aufruf läuft nur bis API 28, dort reicht
    // ACCESS_WIFI_STATE (ADR 0028). Verweigert ein Gerät ihn trotzdem, bleibt die Sicherheitsart unbekannt.
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun savedSecurity(): WifiSecurity =
        try {
            val id = wifiManager.connectionInfo?.networkId ?: -1
            val saved = wifiManager.configuredNetworks?.firstOrNull { id >= 0 && it.networkId == id }
            when {
                saved == null -> WifiSecurity.UNKNOWN
                !saved.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.NONE) -> WifiSecurity.PROTECTED
                saved.wepKeys.any { it != null } -> WifiSecurity.WEP
                else -> WifiSecurity.OPEN
            }
        } catch (failure: SecurityException) {
            WifiSecurity.UNKNOWN
        }
}
