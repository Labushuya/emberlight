package io.github.labushuya.emberlight.share.space.invite

import io.github.labushuya.emberlight.share.space.participants.Secrets
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/*
 * QR-Format 2 der Einladung (ADR 0023): `http://<ipv4>:<port>/#e2=<base64url ohne Padding>`.
 *
 * Nutzlast, in fester Reihenfolge (L = 1 Byte Länge): 1 Byte WLAN-Kennzeichen (0 oder 1), nur bei 1: L Netzname,
 * L Passwort, 1 Byte Verschlüsselung. Danach 2 Byte TLS-Port, 32 Byte Einladungsgeheimnis, 65 Byte öffentlicher Schlüssel (P-256, unkomprimiert), 4 Byte Ende (Unix-Sekunden),
 * L Space-Name, L Gastgeber, danach bis zum Ende die Signatur (ECDSA mit SHA-256, DER).
 *
 * Signiert sind Kennung mit Version, IPv4, Port des Links und alle Felder. Die Signatur prüft gegen den mitgelieferten Schlüssel:
 * Sie erkennt veränderte Felder, aber keinen vollständig neu erzeugten fremden QR-Code. Echtheit entsteht erst, wenn
 * der Fingerprint anders bekannt ist (bekannter Gastgeber, Paket 4.8).
 */
private const val VERSION = 2
private const val SECRET_BYTES = 32
private const val POINT_BYTES = 65
private const val SSID_MAX_BYTES = 32
private const val PASSPHRASE_MIN = 8
private const val PASSPHRASE_MAX = 63
private const val SPACE_NAME_MAX_CODEPOINTS = 40
private const val SPACE_NAME_MAX_BYTES = 80
private const val HOST_NAME_MAX_CODEPOINTS = 24
private const val HOST_NAME_MAX_BYTES = 48
private const val MAX_PORT = 65_535
private const val MAX_END = 0xFFFF_FFFFL

/** Längstmöglicher Link von Format 2 liegt darunter. Die Grenze gilt auch für neuere Versionen. */
private const val MAX_LINK_CHARS = 2048

private const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
private val SIGNATURE_DOMAIN = "emberlight-invite/$VERSION\u0000".toByteArray(Charsets.US_ASCII)

/** DER-Kopf eines SubjectPublicKeyInfo für P-256. Danach folgt der unkomprimierte Punkt. */
private val SPKI_PREFIX =
    "3059301306072a8648ce3d020106082a8648ce3d030107034200"
        .chunked(2)
        .map { it.toInt(16).toByte() }
        .toByteArray()

private val VERSION_LINK = Regex("https?://[^/#]*/#e([0-9]{1,4})=.*")
private val LEGACY_LINK = Regex("http://[^/#]+/#i=[A-Za-z0-9_-]{43}")
private val CURRENT_LINK = Regex("http://([0-9.]{7,15}):([1-9][0-9]{0,4})/#e$VERSION=([A-Za-z0-9_-]+)")
private val OCTET = Regex("0|[1-9][0-9]{0,2}")

/** Erzeugt den Link für den QR-Code. Der Link enthält Geheimnisse und darf nicht geloggt werden. */
object InviteWriter {
    /**
     * [hostKey] ist das P-256-Schlüsselpaar des Gastgebers. Namen werden entschärft und auf die Grenzen des QR-Codes
     * gekürzt. Alles andere außerhalb der Grenzen ist ein Fehler der App und wirft [IllegalArgumentException] ohne Werte.
     */
    fun write(
        content: InviteContent,
        hostKey: KeyPair,
    ): String {
        val wifi = content.wifi
        val ipv4 = requireNotNull(hostAddress(content.hostIpv4, hasWifi = wifi != null)) { "hostIpv4" }
        require(content.port in 1..MAX_PORT) { "port" }
        require(content.tlsPort in 1..MAX_PORT) { "tlsPort" }
        if (wifi != null) {
            require(isSsid(wifi.ssid)) { "ssid" }
            require(isPassphrase(wifi.passphrase)) { "passphrase" }
        }
        require(Secrets.isWellFormed(content.inviteSecret)) { "inviteSecret" }
        require(content.endsAtEpochSeconds in 1..MAX_END) { "endsAtEpochSeconds" }
        val spaceName = fitName(content.spaceName, SPACE_NAME_MAX_CODEPOINTS, SPACE_NAME_MAX_BYTES)
        val hostName = fitName(content.hostName, HOST_NAME_MAX_CODEPOINTS, HOST_NAME_MAX_BYTES)
        require(spaceName.isNotEmpty()) { "spaceName" }
        require(hostName.isNotEmpty()) { "hostName" }
        val spki = hostKey.public.encoded
        require(isP256(spki)) { "hostKey" }

        val body = ByteArrayOutputStream()
        if (wifi == null) {
            body.write(0)
        } else {
            body.write(1)
            body.writeText(wifi.ssid)
            body.writeText(wifi.passphrase)
            body.write(wifi.security.code)
        }
        body.write(content.tlsPort shr Byte.SIZE_BITS)
        body.write(content.tlsPort)
        body.write(Base64.getUrlDecoder().decode(content.inviteSecret))
        body.write(spki, SPKI_PREFIX.size, POINT_BYTES)
        body.write(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(content.endsAtEpochSeconds.toInt()).array())
        body.writeText(spaceName)
        body.writeText(hostName)

        val signature =
            Signature.getInstance(SIGNATURE_ALGORITHM).run {
                initSign(hostKey.private)
                update(signedBytes(ipv4, content.port, body.toByteArray()))
                sign()
            }
        body.write(signature)
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(body.toByteArray())
        return "http://${content.hostIpv4}:${content.port}/#e$VERSION=$payload"
    }

    private fun ByteArrayOutputStream.writeText(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        write(bytes.size)
        write(bytes)
    }
}

/**
 * Liest einen gescannten Text ohne Netz. Wirft nie, jede Eingabe ergibt ein [InviteResult].
 *
 * Eine Einladung gilt bis [CLOCK_TOLERANCE_SECONDS] nach ihrem Ende, weil die Uhren zweier Handys abweichen. Über das
 * tatsächliche Ende entscheidet der Server.
 */
class InviteReader(
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun read(text: String): InviteResult {
        if (text.length > MAX_LINK_CHARS) return InviteResult.NotAnInvite
        if (LEGACY_LINK.matches(text)) return InviteResult.LegacyLink
        val version =
            VERSION_LINK
                .matchEntire(text)
                ?.groupValues
                ?.get(1)
                ?.toInt() ?: return InviteResult.NotAnInvite
        return when {
            version > VERSION -> InviteResult.UpdateRequired(version)
            version < VERSION -> InviteResult.Malformed
            else -> readCurrent(text)
        }
    }

    private fun readCurrent(text: String): InviteResult {
        val (host, portText, payload) = CURRENT_LINK.matchEntire(text)?.destructured ?: return InviteResult.Malformed
        val port = portText.toInt().takeIf { it <= MAX_PORT } ?: return InviteResult.Malformed
        val bytes = decodeCanonical(payload) ?: return InviteResult.Malformed
        val fields = parse(ByteBuffer.wrap(bytes)) ?: return InviteResult.Malformed
        val ipv4 = hostAddress(host, hasWifi = fields.wifi != null) ?: return InviteResult.Malformed

        val body = bytes.copyOfRange(0, fields.bodyLength)
        val signature = bytes.copyOfRange(fields.bodyLength, bytes.size)
        val spki = SPKI_PREFIX + fields.point
        if (!verifies(spki, signedBytes(ipv4, port, body), signature)) return InviteResult.BadSignature

        val content = fields.toContent(host, port) ?: return InviteResult.Malformed
        if (nowMillis() / MILLIS > content.endsAtEpochSeconds + CLOCK_TOLERANCE_SECONDS) {
            return InviteResult.Expired(content.endsAtEpochSeconds)
        }
        return InviteResult.Valid(Invite(content, fingerprint(spki)))
    }

    companion object {
        /** Zulässige Abweichung der Uhren beim Ablauf. */
        const val CLOCK_TOLERANCE_SECONDS = 300L
        private const val MILLIS = 1000L
    }
}

/** SHA-256 über den öffentlichen Schlüssel (SubjectPublicKeyInfo), Hex in Kleinbuchstaben. */
fun hostFingerprint(publicKey: PublicKey): String = fingerprint(publicKey.encoded)

private fun fingerprint(spki: ByteArray): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(spki)
        .joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

private class WifiFields(
    val ssid: ByteArray,
    val passphrase: ByteArray,
    val security: Int,
) {
    fun toAccess(): WifiAccess? {
        val ssidText = utf8(ssid)?.takeIf(::isSsid) ?: return null
        val passphraseText = utf8(passphrase)?.takeIf(::isPassphrase) ?: return null
        val securityValue = HotspotSecurity.entries.firstOrNull { it.code == security } ?: return null
        return WifiAccess(ssidText, passphraseText, securityValue)
    }
}

private class Fields(
    val wifi: WifiFields?,
    val tlsPort: Int,
    val secret: ByteArray,
    val point: ByteArray,
    val end: Long,
    val spaceName: ByteArray,
    val hostName: ByteArray,
    val bodyLength: Int,
) {
    /** Prüft die Werte. `null`, wenn einer außerhalb der Grenzen liegt. */
    fun toContent(
        host: String,
        port: Int,
    ): InviteContent? {
        val access = if (wifi == null) null else wifi.toAccess() ?: return null
        if (tlsPort == 0) return null
        val space = readName(spaceName, SPACE_NAME_MAX_CODEPOINTS, SPACE_NAME_MAX_BYTES) ?: return null
        val gastgeber = readName(hostName, HOST_NAME_MAX_CODEPOINTS, HOST_NAME_MAX_BYTES) ?: return null
        return InviteContent(
            hostIpv4 = host,
            port = port,
            tlsPort = tlsPort,
            wifi = access,
            inviteSecret = Base64.getUrlEncoder().withoutPadding().encodeToString(secret),
            spaceName = space,
            hostName = gastgeber,
            endsAtEpochSeconds = end,
        )
    }
}

/** Zerlegt die Nutzlast. `null`, wenn sie zu kurz ist oder keine Signatur folgt. */
private fun parse(buffer: ByteBuffer): Fields? {
    fun take(count: Int): ByteArray? =
        if (buffer.remaining() <
            count
        ) {
            null
        } else {
            ByteArray(count).also { buffer.get(it) }
        }

    fun unsigned(): Int? = take(1)?.let { it[0].toInt() and 0xFF }

    fun block(): ByteArray? = unsigned()?.let(::take)

    fun wifiFields(): WifiFields? {
        val ssid = block() ?: return null
        val passphrase = block() ?: return null
        val security = unsigned() ?: return null
        return WifiFields(ssid, passphrase, security)
    }

    val wifi =
        when (unsigned()) {
            0 -> null
            1 -> wifiFields() ?: return null
            else -> return null
        }
    val tlsPort = take(Short.SIZE_BYTES)?.let { ByteBuffer.wrap(it).short.toInt() and MAX_PORT } ?: return null
    val secret = take(SECRET_BYTES) ?: return null
    val point = take(POINT_BYTES) ?: return null
    val end = take(Int.SIZE_BYTES)?.let { ByteBuffer.wrap(it).int.toLong() and MAX_END } ?: return null
    val spaceName = block() ?: return null
    val hostName = block() ?: return null
    if (!buffer.hasRemaining()) return null
    return Fields(wifi, tlsPort, secret, point, end, spaceName, hostName, buffer.position())
}

private fun signedBytes(
    ipv4: ByteArray,
    port: Int,
    body: ByteArray,
): ByteArray = SIGNATURE_DOMAIN + ipv4 + byteArrayOf((port shr Byte.SIZE_BITS).toByte(), port.toByte()) + body

private fun verifies(
    spki: ByteArray,
    data: ByteArray,
    signature: ByteArray,
): Boolean =
    try {
        // Die DER-Länge muss den Rest genau füllen, angehängte Bytes zählen nicht zur Signatur.
        signature.size > 2 &&
            signature[1].toInt() == signature.size - 2 &&
            Signature.getInstance(SIGNATURE_ALGORITHM).run {
                initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki)))
                update(data)
                verify(signature)
            }
    } catch (_: GeneralSecurityException) {
        false
    } catch (_: RuntimeException) {
        // Provider werfen bei kaputten Punkten oder Signaturen teils auch ungeprüfte Fehler.
        false
    }

private fun isP256(spki: ByteArray): Boolean =
    spki.size == SPKI_PREFIX.size + POINT_BYTES && spki.copyOf(SPKI_PREFIX.size).contentEquals(SPKI_PREFIX)

/** Nur die eine gültige Schreibweise, damit sich kein Zeichen unbemerkt ändern lässt. */
private fun decodeCanonical(payload: String): ByteArray? {
    val bytes =
        try {
            Base64.getUrlDecoder().decode(payload)
        } catch (_: IllegalArgumentException) {
            return null
        }
    return bytes.takeIf { Base64.getUrlEncoder().withoutPadding().encodeToString(it) == payload }
}

/**
 * Die vier Bytes der Gastgeber-Adresse, sonst `null`. Eine Einladung führt nie ins Internet. Zulässig sind die privaten
 * Netze 10/8, 172.16/12 und 192.168/16. Ohne WLAN-Zugang (vorhandenes WLAN) zusätzlich 100.64/10, das manche Netze
 * intern vergeben. Ein LocalOnlyHotspot nutzt dieses Netz nicht.
 */
private fun hostAddress(
    text: String,
    hasWifi: Boolean,
): ByteArray? {
    val parts = text.split('.')
    if (parts.size != 4 || !parts.all(OCTET::matches)) return null
    val numbers = parts.map { it.toInt() }
    if (numbers.any { it > 0xFF }) return null
    val (first, second) = numbers
    val private = first == 10 || (first == 172 && second in 16..31) || (first == 192 && second == 168)
    val shared = !hasWifi && first == 100 && second in 64..127
    return if (private || shared) ByteArray(4) { numbers[it].toByte() } else null
}

private fun isSsid(value: String): Boolean =
    value.toByteArray(Charsets.UTF_8).size in 1..SSID_MAX_BYTES && value.codePoints().allMatch(::isPlain)

private fun isPassphrase(value: String): Boolean =
    value.length in PASSPHRASE_MIN..PASSPHRASE_MAX && value.all { it in ' '..'~' }

private fun utf8(bytes: ByteArray): String? =
    try {
        Charsets.UTF_8
            .newDecoder()
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

/** Kein Steuer-, Richtungs- oder Trennzeichen. ZWNJ und ZWJ bleiben, Schriften und Emoji brauchen sie. */
private fun isPlain(codePoint: Int): Boolean =
    codePoint == 0x200C ||
        codePoint == 0x200D ||
        when (Character.getType(codePoint).toByte()) {
            Character.CONTROL,
            Character.FORMAT,
            Character.LINE_SEPARATOR,
            Character.PARAGRAPH_SEPARATOR,
            Character.SURROGATE,
            -> false

            else -> true
        }

/**
 * Entschärft einen Namen für die Anzeige: unzulässige Zeichen werden zum Leerzeichen, Folgen zu einem. Bleibt nichts
 * Sichtbares, ist das Ergebnis leer.
 */
private fun cleanName(raw: String): String {
    val mapped =
        buildString {
            raw.codePoints().forEach { appendCodePoint(if (isPlain(it)) it else ' '.code) }
        }
    val name = mapped.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    return if (name.all { it == ' ' || it == '\u200C' || it == '\u200D' }) "" else name
}

private fun fitName(
    raw: String,
    maxCodePoints: Int,
    maxBytes: Int,
): String {
    val name = cleanName(raw)
    var end = 0
    var codePoints = 0
    var bytes = 0
    while (end < name.length && codePoints < maxCodePoints) {
        val count = Character.charCount(name.codePointAt(end))
        bytes += name.substring(end, end + count).toByteArray(Charsets.UTF_8).size
        if (bytes > maxBytes) break
        end += count
        codePoints++
    }
    return name.substring(0, end).trimEnd()
}

private fun readName(
    bytes: ByteArray,
    maxCodePoints: Int,
    maxBytes: Int,
): String? {
    if (bytes.size > maxBytes) return null
    val text = utf8(bytes) ?: return null
    if (text.codePointCount(0, text.length) > maxCodePoints) return null
    return cleanName(text).takeIf { it.isNotEmpty() }
}
