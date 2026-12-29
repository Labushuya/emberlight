package io.github.labushuya.emberlight.feature.space

import io.github.labushuya.emberlight.share.server.WifiAddress
import io.github.labushuya.emberlight.share.server.WifiTrust
import io.github.labushuya.emberlight.share.server.WifiVerdict

/** WLAN-Prüfung für Tests. Ohne Vorgabe ist alles erlaubt. Eine Bestätigung erlaubt danach, außer bei „ohne Passwort“. */
internal class WifiTrustFake(
    var verdict: WifiVerdict = WifiVerdict.Allowed,
) : WifiTrust {
    val approved = mutableListOf<WifiAddress>()
    var remembered = false

    override fun verdict(address: WifiAddress): WifiVerdict =
        if (address in approved && verdict != WifiVerdict.Blocked) WifiVerdict.Allowed else verdict

    override fun approve(address: WifiAddress) {
        approved += address
    }

    override fun hasRemembered(): Boolean = remembered

    override fun forgetAll() {
        approved.clear()
        remembered = false
    }
}
