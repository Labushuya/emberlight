package io.github.labushuya.emberlight.share.space.invite

import io.github.labushuya.emberlight.share.space.participants.Secrets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.random.Random

/** QR-Format 2 (ADR 0023). Alle Werte sind erfunden, der Schlüssel entsteht im Test (kein AndroidKeyStore). */
class InviteCodecTest {
    private val key = keyPair()
    private val secret = Secrets.generate()
    private val link = InviteWriter.write(content(), key)
    private val reader = InviteReader { NOW * 1000 }

    @Test
    fun allFieldsSurviveTheRoundTrip() {
        val invite = valid(link)
        with(invite.content) {
            assertEquals("192.168.43.1", hostIpv4)
            assertEquals(8787, port)
            assertEquals(8788, tlsPort)
            assertEquals("AndroidShare_0000", wifi?.ssid)
            assertEquals("testpass-123456", wifi?.passphrase)
            assertEquals(HotspotSecurity.WPA2_WPA3, wifi?.security)
            assertEquals(secret, inviteSecret)
            assertEquals("Grillabend", spaceName)
            assertEquals("Testhandy", hostName)
            assertEquals(NOW + 3600, endsAtEpochSeconds)
        }
        assertEquals(hostFingerprint(key.public), invite.hostFingerprint)
        assertEquals(64, invite.hostFingerprint.length)
    }

    @Test
    fun everySecurityValueSurvivesTheRoundTrip() {
        for (security in HotspotSecurity.entries) {
            val written = InviteWriter.write(content(wifi = wifi(security = security)), key)
            assertEquals(security, valid(written).content.wifi?.security)
        }
    }

    @Test
    fun anInviteWithoutWifiSurvivesTheRoundTrip() {
        val written = InviteWriter.write(content(wifi = null, port = 65_535, tlsPort = 65_535), key)

        with(valid(written).content) {
            assertNull(wifi)
            assertEquals("192.168.43.1", hostIpv4)
            assertEquals(65_535, port)
            assertEquals(65_535, tlsPort)
            assertEquals(secret, inviteSecret)
            assertEquals("Grillabend", spaceName)
        }
        assertEquals(0, payload(written)[0].toInt())
    }

    @Test
    fun halfFilledOrUnknownWifiBlocksAreRejectedEvenWithAValidSignature() {
        val without = payload(InviteWriter.write(content(wifi = null), key))
        val rest = body(without).copyOfRange(1, body(without).size)
        val ssid = byteArrayOf(1, 'n'.code.toByte())
        val passphrase = byteArrayOf(8) + "12345678".toByteArray()
        val empty = byteArrayOf(0)
        val blocks =
            listOf(
                byteArrayOf(1) + empty + passphrase + 1,
                byteArrayOf(1) + ssid + empty + 1,
                byteArrayOf(1) + ssid + passphrase + 9,
                byteArrayOf(1) + ssid + passphrase,
                byteArrayOf(1),
                byteArrayOf(2),
                byteArrayOf(0) + ssid,
            )
        // Die Blöcke 3, 4 und 6 verschieben alle folgenden Felder. Ob das Zerlegen dann scheitert oder erst die Signatur
        // nicht mehr passt, hängt von den zufälligen Schlüssel- und Signaturbytes ab. Beides ist eine Ablehnung.
        val shifting = setOf(3, 4, 6)
        for ((index, block) in blocks.withIndex()) {
            val result = reader.read(signed(block + rest))
            if (index in shifting) {
                assertTrue(
                    "Block $index: $result",
                    result == InviteResult.Malformed || result == InviteResult.BadSignature,
                )
            } else {
                assertEquals("Block $index", InviteResult.Malformed, result)
            }
        }
        // Am Ende abgeschnitten ist ein halb gefüllter Block immer fehlerhaft, die Signatur reicht als Rest nie aus.
        for (index in listOf(3, 4)) {
            assertEquals("Abgeschnitten $index", InviteResult.Malformed, reader.read(signed(blocks[index])))
        }
        assertTrue(reader.read(signed(byteArrayOf(1) + ssid + passphrase + 1 + rest)) is InviteResult.Valid)
        // TLS-Port 0 ist kein Port.
        val noPort = body(without).also { it[1] = 0 }.also { it[2] = 0 }
        assertEquals(InviteResult.Malformed, reader.read(signed(noPort)))
    }

    @Test
    fun everySignedFieldChangedOnItsOwnIsRejected() {
        val bytes = payload(link)
        val bodyBytes = body(bytes)
        val signature = bytes.copyOfRange(bodyBytes.size, bytes.size)
        // Je ein Byte aus jedem Feld, die Änderung ergibt für sich wieder einen zulässigen Wert.
        val offsets =
            mapOf(
                "Netzname" to bodyBytes.indexOf("AndroidShare"),
                "Passwort" to bodyBytes.indexOf("testpass"),
                "Verschlüsselung" to bodyBytes.indexOf("testpass") + "testpass-123456".length,
                "TLS-Port" to bodyBytes.indexOf("testpass") + "testpass-123456".length + 2,
                "Einladungsgeheimnis" to bodyBytes.indexOf("testpass") + "testpass-123456".length + 3,
                "Ende" to bodyBytes.indexOf("Grillabend") - 2,
                "Space-Name" to bodyBytes.indexOf("Grillabend"),
                "Gastgeber" to bodyBytes.indexOf("Testhandy"),
            )
        for ((field, offset) in offsets) {
            val changed = bodyBytes.copyOf().also { it[offset] = (it[offset].toInt() xor 0x01).toByte() }
            assertEquals(field, InviteResult.BadSignature, reader.read(withPayload(changed + signature)))
        }
        val foreign = payload(InviteWriter.write(content(), keyPair()))
        assertEquals("Schlüssel", InviteResult.BadSignature, reader.read(withPayload(body(foreign) + signature)))
        assertEquals("WLAN entfernt", InviteResult.BadSignature, reader.read(withoutWifi(bodyBytes, signature)))
    }

    @Test
    fun everythingSecretStaysInTheFragment() {
        val visible = link.substringBefore('#')
        assertEquals("http://192.168.43.1:8787/", visible)
        assertTrue(link.substringAfter('#').startsWith("e2="))
    }

    @Test
    fun everyChangedPayloadByteIsRejected() {
        for (written in listOf(link, InviteWriter.write(content(wifi = null), key))) {
            val bytes = payload(written)
            for (index in bytes.indices) {
                for (mask in listOf(0x01, 0x80)) {
                    val changed = bytes.copyOf().also { it[index] = (it[index].toInt() xor mask).toByte() }
                    val result = reader.read(withPayload(changed))
                    assertTrue(
                        "Byte $index, Maske $mask: $result",
                        result == InviteResult.BadSignature || result == InviteResult.Malformed,
                    )
                }
            }
        }
    }

    @Test
    fun aChangedAddressOrPortIsRejected() {
        assertEquals(InviteResult.BadSignature, reader.read(link.replace("192.168.43.1:", "192.168.43.2:")))
        assertEquals(InviteResult.BadSignature, reader.read(link.replace(":8787/", ":8788/")))
    }

    @Test
    fun aChangedFieldWithAForeignSignatureDoesNotKeepTheFingerprint() {
        // Grenze der Signatur: Ein neu erzeugter Code ist gültig, hat aber einen anderen Schlüssel.
        val forged = InviteWriter.write(content(), keyPair())
        assertNotEquals(hostFingerprint(key.public), valid(forged).hostFingerprint)
    }

    @Test
    fun appendedAndTruncatedPayloadsAreRejected() {
        val bytes = payload(link)
        assertEquals(InviteResult.BadSignature, reader.read(withPayload(bytes + 0)))
        for (length in 0 until bytes.size) {
            val result = reader.read(withPayload(bytes.copyOf(length)))
            assertFalse("Länge $length", result is InviteResult.Valid)
        }
        for (length in link.indices) {
            assertFalse("Zeichen $length", reader.read(link.take(length)) is InviteResult.Valid)
        }
    }

    @Test
    fun randomInputNeverThrowsAndNeverPasses() {
        val random = Random(1)
        val prefix = link.substringBefore('=') + "="
        repeat(2000) {
            val noise = random.nextBytes(random.nextInt(400))
            assertFalse(reader.read(withPayload(noise)) is InviteResult.Valid)
            assertFalse(reader.read(String(noise, Charsets.ISO_8859_1)) is InviteResult.Valid)
            assertFalse(reader.read(prefix + String(noise, Charsets.UTF_8)) is InviteResult.Valid)
        }
    }

    @Test
    fun foreignTextsAreNoInvite() {
        for (text in listOf(
            "",
            "WIFI:T:WPA;S:x;P:y;;",
            "https://example.org/",
            "http://10.0.0.1:1/#e=x",
            "x".repeat(5000),
        )) {
            assertEquals(InviteResult.NotAnInvite, reader.read(text))
        }
    }

    @Test
    fun publicAndMisspelledAddressesAreRefused() {
        for (host in listOf("8.8.8.8", "172.32.0.1", "192.168.043.1", "192.168.1.256", "192.168.1.1.1")) {
            assertEquals(host, InviteResult.Malformed, reader.read(link.replace("192.168.43.1", host)))
        }
        assertEquals(InviteResult.Malformed, reader.read(link.replace(":8787/", ":65536/")))
    }

    @Test
    fun sharedAddressSpaceIsOnlyAllowedWithoutWifiAccess() {
        for (host in listOf("100.64.0.1", "100.127.255.254")) {
            val written = InviteWriter.write(content(ipv4 = host, wifi = null), key)
            assertEquals(host, valid(written).content.hostIpv4)
            assertThrows(IllegalArgumentException::class.java) { InviteWriter.write(content(ipv4 = host), key) }
            assertEquals(InviteResult.Malformed, reader.read(link.replace("192.168.43.1", host)))
        }
        for (host in listOf("8.8.8.8", "100.63.0.1", "100.128.0.1", "169.254.1.1", "127.0.0.1")) {
            assertThrows(host, IllegalArgumentException::class.java) {
                InviteWriter.write(content(ipv4 = host, wifi = null), key)
            }
        }
    }

    @Test
    fun theOldBrowserLinkIsRecognisedAsLegacy() {
        assertEquals(InviteResult.LegacyLink, reader.read("http://192.168.1.20:8787/#i=$secret"))
    }

    @Test
    fun aNewerVersionAsksForAnUpdate() {
        assertEquals(InviteResult.UpdateRequired(3), reader.read("http://192.168.43.1:8787/#e3=abc"))
        assertEquals(InviteResult.UpdateRequired(12), reader.read("https://10.0.0.1/#e12=a.b&c"))
        assertEquals(InviteResult.Malformed, reader.read("http://192.168.43.1:8787/#e1=abc"))
    }

    @Test
    fun anInviteExpiresAfterTheEndPlusTolerance() {
        val end = NOW + 3600
        val last = end + InviteReader.CLOCK_TOLERANCE_SECONDS
        assertTrue(InviteReader { last * 1000 }.read(link) is InviteResult.Valid)
        assertEquals(InviteResult.Expired(end), InviteReader { (last + 1) * 1000 }.read(link))
    }

    @Test
    fun unicodeNamesSurvive() {
        val written = InviteWriter.write(content(spaceName = "Geburtstag 🎉 Ζωή 東京", hostName = "Jürgen 👨‍👩‍👧"), key)
        with(valid(written).content) {
            assertEquals("Geburtstag 🎉 Ζωή 東京", spaceName)
            assertEquals("Jürgen 👨‍👩‍👧", hostName)
        }
    }

    @Test
    fun controlAndDirectionCharactersInNamesAreDefused() {
        val written = InviteWriter.write(content(spaceName = "a\u202Eb\nc\u0000d\u2066e", hostName = " x\u200F "), key)
        with(valid(written).content) {
            assertEquals("a b c d e", spaceName)
            assertEquals("x", hostName)
        }
    }

    @Test
    fun longNamesAreCutAtCodePointBoundaries() {
        val written = InviteWriter.write(content(spaceName = "🎉".repeat(40), hostName = "n".repeat(60)), key)
        with(valid(written).content) {
            assertEquals("🎉".repeat(20), spaceName)
            assertEquals("n".repeat(24), hostName)
        }
    }

    @Test
    fun theWriterRefusesValuesOutsideTheLimitsWithoutQuotingThem() {
        val bad =
            listOf(
                content(wifi = wifi(ssid = "")),
                content(wifi = wifi(ssid = "s".repeat(33))),
                content(wifi = wifi(ssid = "ä".repeat(17))),
                content(wifi = wifi(ssid = "a\nb")),
                content(wifi = wifi(passphrase = "")),
                content(wifi = wifi(passphrase = "kurz")),
                content(wifi = wifi(passphrase = "p".repeat(64))),
                content(wifi = wifi(passphrase = "umlaut-ä-123")),
                content(tlsPort = 0),
                content(tlsPort = 65_536),
                content(spaceName = "\u200D \u202E"),
                content(hostName = ""),
                content(ipv4 = "8.8.8.8"),
                content(port = 0),
                content(end = 0),
                content(inviteSecret = "zu-kurz"),
            )
        for (entry in bad) {
            val failure = assertThrows(IllegalArgumentException::class.java) { InviteWriter.write(entry, key) }
            assertFalse(failure.message.orEmpty().contains("testpass"))
            assertFalse(failure.message.orEmpty().contains(secret))
        }
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }
        assertThrows(IllegalArgumentException::class.java) { InviteWriter.write(content(), other.generateKeyPair()) }
    }

    @Test
    fun theLimitsThemselvesAreAccepted() {
        val written = InviteWriter.write(content(wifi = wifi("s".repeat(32), "p".repeat(63))), key)
        assertEquals(
            63,
            valid(written)
                .content.wifi
                ?.passphrase
                ?.length,
        )
    }

    @Test
    fun toStringNeverShowsSecrets() {
        val result = reader.read(link) as InviteResult.Valid
        val texts = listOf(result, result.invite, result.invite.content, content(), wifi()).joinToString()
        for (value in listOf("AndroidShare_0000", "testpass-123456", secret)) {
            assertFalse(texts.contains(value))
        }
    }

    private fun content(
        ipv4: String = "192.168.43.1",
        port: Int = 8787,
        tlsPort: Int = 8788,
        wifi: WifiAccess? = wifi(),
        inviteSecret: String = secret,
        spaceName: String = "Grillabend",
        hostName: String = "Testhandy",
        end: Long = NOW + 3600,
    ) = InviteContent(ipv4, port, tlsPort, wifi, inviteSecret, spaceName, hostName, end)

    private fun wifi(
        ssid: String = "AndroidShare_0000",
        passphrase: String = "testpass-123456",
        security: HotspotSecurity = HotspotSecurity.WPA2_WPA3,
    ) = WifiAccess(ssid, passphrase, security)

    /** Nutzlast ohne Signatur. Deren DER-Länge füllt genau den Rest. */
    private fun body(payload: ByteArray): ByteArray {
        // Die ganze DER-Struktur prüfen: 0x30 mit passender Länge kommt gelegentlich auch innerhalb der Signatur vor.
        val start = (payload.size - 2 downTo 0).first { isSignatureAt(payload, it) }
        return payload.copyOf(start)
    }

    /** ECDSA in DER: `30 L 02 a r 02 b s`, bis genau zum Ende. */
    private fun isSignatureAt(
        bytes: ByteArray,
        at: Int,
    ): Boolean {
        fun byte(index: Int) = if (index < bytes.size) bytes[index].toInt() else -1
        val second = at + 4 + byte(at + 3)
        return byte(at) == 0x30 &&
            byte(at + 1) == bytes.size - at - 2 &&
            byte(at + 2) == 0x02 &&
            byte(at + 3) > 0 &&
            byte(second) == 0x02 &&
            second + 2 + byte(second + 1) == bytes.size
    }

    private fun ByteArray.indexOf(text: String): Int {
        val needle = text.toByteArray()
        return (0..size - needle.size).first { copyOfRange(it, it + needle.size).contentEquals(needle) }
    }

    /** Link mit echter Signatur über eine beliebige Nutzlast, um die Prüfungen nach der Signatur zu erreichen. */
    private fun signed(body: ByteArray): String {
        val address = byteArrayOf(192.toByte(), 168.toByte(), 43, 1)
        val data =
            "emberlight-invite/2\u0000".toByteArray() + address + byteArrayOf((8787 shr 8).toByte(), 8787.toByte()) +
                body
        val signature =
            Signature.getInstance("SHA256withECDSA").run {
                initSign(key.private)
                update(data)
                sign()
            }
        return withPayload(body + signature)
    }

    private fun withoutWifi(
        body: ByteArray,
        signature: ByteArray,
    ): String {
        val afterWifi = body.indexOf("testpass") + "testpass-123456".length + 1
        return withPayload(byteArrayOf(0) + body.copyOfRange(afterWifi, body.size) + signature)
    }

    private fun valid(text: String): Invite = (reader.read(text) as InviteResult.Valid).invite

    private fun payload(text: String): ByteArray = Base64.getUrlDecoder().decode(text.substringAfter("#e2="))

    private fun withPayload(bytes: ByteArray): String =
        link.substringBefore("#e2=") + "#e2=" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun keyPair(): KeyPair =
        KeyPairGenerator
            .getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()

    private companion object {
        const val NOW = 1_800_000_000L
    }
}
