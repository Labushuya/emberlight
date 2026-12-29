package io.github.labushuya.emberlight.share.server

/** WLAN-Prüfung für Tests mit festem Urteil. */
internal class WifiTrustFake(
    var verdict: WifiVerdict = WifiVerdict.Allowed,
) : WifiTrust {
    override fun verdict(address: WifiAddress): WifiVerdict = verdict

    override fun approve(address: WifiAddress) = Unit

    override fun hasRemembered(): Boolean = false

    override fun forgetAll() = Unit
}
