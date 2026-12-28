package io.github.labushuya.emberlight.share.space.invite

import io.github.labushuya.emberlight.share.space.participants.Secrets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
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
            assertEquals("AndroidShare_0000", ssid)
            assertEquals("testpass-123456", passphrase)
            assertEquals(HotspotSecurity.WPA2_WPA3, security)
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
            val written = InviteWriter.write(content(security = security), key)
            assertEquals(security, valid(written).content.security)
        }
    }

    @Test
    fun everythingSecretStaysInTheFragment() {
        val visible = link.substringBefore('#')
        assertEquals("http://192.168.43.1:8787/", visible)
        assertTrue(link.substringAfter('#').startsWith("e2="))
    }

    @Test
    fun everyChangedPayloadByteIsRejected() {
        val bytes = payload(link)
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
                content(ssid = ""),
                content(ssid = "s".repeat(33)),
                content(ssid = "ä".repeat(17)),
                content(ssid = "a\nb"),
                content(passphrase = "kurz"),
                content(passphrase = "p".repeat(64)),
                content(passphrase = "umlaut-ä-123"),
                content(spaceName = "\u200D \u202E"),
                content(hostName = ""),
                content(ipv4 = "8.8.8.8"),
                content(port = 0),
                content(end = 0),
                content(inviteSecret = "zu-kurz"),
            )
        for (entry in bad) {
            val failure = assertThrows(IllegalArgumentException::class.java) { InviteWriter.write(entry, key) }
            assertFalse(failure.message.orEmpty().contains(entry.passphrase))
        }
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }
        assertThrows(IllegalArgumentException::class.java) { InviteWriter.write(content(), other.generateKeyPair()) }
    }

    @Test
    fun theLimitsThemselvesAreAccepted() {
        val written = InviteWriter.write(content(ssid = "s".repeat(32), passphrase = "p".repeat(63)), key)
        assertEquals(63, valid(written).content.passphrase.length)
    }

    @Test
    fun toStringNeverShowsSecrets() {
        val result = reader.read(link) as InviteResult.Valid
        val texts = listOf(result, result.invite, result.invite.content, content()).joinToString()
        for (value in listOf("AndroidShare_0000", "testpass-123456", secret)) {
            assertFalse(texts.contains(value))
        }
    }

    private fun content(
        ipv4: String = "192.168.43.1",
        port: Int = 8787,
        ssid: String = "AndroidShare_0000",
        passphrase: String = "testpass-123456",
        security: HotspotSecurity = HotspotSecurity.WPA2_WPA3,
        inviteSecret: String = secret,
        spaceName: String = "Grillabend",
        hostName: String = "Testhandy",
        end: Long = NOW + 3600,
    ) = InviteContent(ipv4, port, ssid, passphrase, security, inviteSecret, spaceName, hostName, end)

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
