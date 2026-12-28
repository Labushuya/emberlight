package io.github.labushuya.emberlight.share.network

/**
 * Wählt die Adresse der Hotspot-Schnittstelle. Android nennt sie nicht. Zulässig sind nur private IPv4-Adressen auf
 * WLAN-artigen Schnittstellen, die zu keinem Netz mit Internet gehören. Eine vorher schon vorhandene `wlan`-Adresse wird
 * nie gewählt, damit der Server nicht versehentlich im fremden WLAN lauscht. Lieber keine Adresse als eine falsche.
 */
object HotspotAddressPicker {
    private val HOTSPOT_PREFIXES = listOf("ap", "swlan", "softap")
    private const val WLAN_PREFIX = "wlan"

    fun pick(
        before: List<InterfaceAddress4>,
        now: List<InterfaceAddress4>,
        internetAddresses: Set<String>,
    ): HotspotAddress? {
        val known = before.map { it.interfaceName to it.ipv4 }.toSet()

        fun isNew(candidate: InterfaceAddress4) = (candidate.interfaceName to candidate.ipv4) !in known
        return now
            .filter { it.ipv4 !in internetAddresses && isPrivate(it.ipv4) }
            .filter { isHotspotName(it) || (it.interfaceName.lowercase().startsWith(WLAN_PREFIX) && isNew(it)) }
            .sortedWith(
                compareByDescending<InterfaceAddress4> { isNew(it) }
                    .thenByDescending { isHotspotName(it) }
                    .thenByDescending { it.ipv4.endsWith(".1") },
            ).firstOrNull()
            ?.let { HotspotAddress(it.interfaceName, it.ipv4, it.prefixLength) }
    }

    private fun isHotspotName(candidate: InterfaceAddress4): Boolean {
        val name = candidate.interfaceName.lowercase()
        return HOTSPOT_PREFIXES.any(name::startsWith)
    }

    /** Private Bereiche nach RFC 1918. */
    private fun isPrivate(address: String): Boolean {
        val parts = address.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return parts[0] == 10 || (parts[0] == 172 && parts[1] in 16..31) || (parts[0] == 192 && parts[1] == 168)
    }
}
