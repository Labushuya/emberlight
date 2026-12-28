package io.github.labushuya.emberlight.share.space.invite

/**
 * Verschlüsselung des Hotspots, so wie der Gastgeber sie meldet. [code] steht im QR-Code. Die Netze sind mindestens
 * WPA2. [UNKNOWN] heißt: Das Gerät verrät das Verfahren nicht.
 */
enum class HotspotSecurity(
    val code: Int,
) {
    UNKNOWN(0),
    WPA2(1),
    WPA3(2),
    WPA2_WPA3(3),
}

/**
 * Inhalt einer Einladung (ADR 0023). [ssid], [passphrase] und [inviteSecret] sind geheim: nie loggen, nie in
 * Fehlermeldungen. [toString] nennt deshalb keine Werte.
 *
 * [hostIpv4] und [port] sind die Adresse des Servers im Hotspot, [inviteSecret] hat die Form aus ADR 0018.
 */
class InviteContent(
    val hostIpv4: String,
    val port: Int,
    val ssid: String,
    val passphrase: String,
    val security: HotspotSecurity,
    val inviteSecret: String,
    val spaceName: String,
    val hostName: String,
    val endsAtEpochSeconds: Long,
) {
    override fun toString(): String = "InviteContent(***)"
}

/**
 * Gelesene Einladung mit gültiger Signatur. [hostFingerprint] ist der SHA-256 des öffentlichen Gastgeber-Schlüssels
 * (SubjectPublicKeyInfo) als Hex. An ihm soll Paket 4.3 das TLS-Zertifikat festmachen.
 */
class Invite(
    val content: InviteContent,
    val hostFingerprint: String,
) {
    override fun toString(): String = "Invite(***)"
}

/** Ergebnis des Lesens eines QR-Codes. Außer [Valid] führt keines zum Beitritt. */
sealed interface InviteResult {
    class Valid(
        val invite: Invite,
    ) : InviteResult {
        override fun toString(): String = "Valid(***)"
    }

    /** Kein Einladungslink von emberlight. */
    data object NotAnInvite : InviteResult

    /** Browser-Einladung `#i=` aus Meilenstein 3. Sie enthält weder WLAN noch Vorschau. */
    data object LegacyLink : InviteResult

    /** Neueres Format: Die App muss aktualisiert werden. */
    data class UpdateRequired(
        val version: Int,
    ) : InviteResult

    /** Unvollständig oder außerhalb der Grenzen. */
    data object Malformed : InviteResult

    /** Inhalt und Signatur passen nicht zusammen. */
    data object BadSignature : InviteResult

    /** Gültig signiert, aber das Ende liegt zurück. */
    data class Expired(
        val endsAtEpochSeconds: Long,
    ) : InviteResult
}
