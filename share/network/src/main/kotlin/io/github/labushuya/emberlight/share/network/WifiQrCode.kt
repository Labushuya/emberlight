package io.github.labushuya.emberlight.share.network

/**
 * Inhalt eines WLAN-QR-Codes im verbreiteten Format `WIFI:T:…;S:…;P:…;;`, das die Kamera-Apps lesen. Reines WPA3 heißt
 * darin `SAE`, alles andere `WPA`. Die Zeichen `\ ; , : "` werden mit einem Backslash maskiert. Das Ergebnis enthält
 * das Passwort und darf nicht geloggt werden.
 */
object WifiQrCode {
    private const val SPECIAL = "\\;,:\""

    fun of(credentials: HotspotCredentials): String {
        val type = if (credentials.encryption == HotspotEncryption.WPA3) "SAE" else "WPA"
        return "WIFI:T:$type;S:${escape(credentials.ssid)};P:${escape(credentials.passphrase)};;"
    }

    private fun escape(value: String): String =
        buildString {
            value.forEach { char ->
                if (char in SPECIAL) append('\\')
                append(char)
            }
        }
}
