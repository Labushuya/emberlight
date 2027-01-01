package io.github.labushuya.emberlight.feature.space.join

import io.github.labushuya.emberlight.feature.space.run.testHostKeyPair
import io.github.labushuya.emberlight.share.space.invite.HotspotSecurity
import io.github.labushuya.emberlight.share.space.invite.InviteContent
import io.github.labushuya.emberlight.share.space.invite.InviteReader
import io.github.labushuya.emberlight.share.space.invite.InviteWriter
import io.github.labushuya.emberlight.share.space.invite.WifiAccess
import io.github.labushuya.emberlight.share.space.participants.Secrets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Base64

private const val END = 2_000_000_000L

/** Jeder gelesene Code führt zu einer Einladung oder zu einer verständlichen Meldung, nie zu einem Absturz. */
@RunWith(RobolectricTestRunner::class)
class ReadScanTest {
    private fun code(wifi: WifiAccess? = WifiAccess("netz", "passwort123", HotspotSecurity.WPA2)) =
        InviteWriter.write(
            InviteContent("192.168.43.1", 8787, 4443, wifi, Secrets.generate(), "Grillabend", "Lena", END),
            testHostKeyPair,
        )

    private val reader = InviteReader { 1_900_000_000_000L }

    private fun read(text: String) = readScan(text, reader)

    @Test
    fun aValidCodeIsAnInvitation() {
        val invitation = read(code()) as ScanResult.Invitation

        assertEquals("Grillabend", invitation.target.spaceName)
        assertEquals(END, invitation.endsAtEpochSeconds)
    }

    @Test
    fun foreignCodesSaySo() {
        for (text in listOf("", "https://example.org", "WIFI:S:netz;P:passwort;;", "x".repeat(5_000))) {
            assertEquals(text.take(20), ScanResult.Foreign, read(text))
        }
    }

    @Test
    fun theOldBrowserInvitationIsRecognised() {
        assertEquals(ScanResult.Legacy, read("http://192.168.43.1:8787/#i=${Secrets.generate()}"))
    }

    @Test
    fun aTruncatedCodeIsBroken() {
        val code = code()
        for (length in listOf(code.indexOf("#e2=") + 4, code.length / 2, code.length - 3)) {
            assertEquals("Länge $length", ScanResult.Broken, read(code.take(length)))
        }
    }

    @Test
    fun aManipulatedCodeIsBroken() {
        val code = code()
        val payload = Base64.getUrlDecoder().decode(code.substringAfter('='))
        // Ein Byte im Netznamen: Die Signatur passt nicht mehr.
        payload[2] = 'x'.code.toByte()
        val changed = code.substringBefore('=') + "=" + Base64.getUrlEncoder().withoutPadding().encodeToString(payload)

        assertEquals(ScanResult.Broken, read(changed))
    }

    @Test
    fun aCodeWithoutWifiCannotBeJoined() {
        assertEquals(ScanResult.Broken, read(code(wifi = null)))
    }

    @Test
    fun anExpiredCodeAndANewerFormatSaySo() {
        assertEquals(ScanResult.Expired, readScan(code(), InviteReader { (END + 3_600) * 1_000 }))
        assertEquals(ScanResult.UpdateRequired, read("http://192.168.43.1:8787/#e9=abc"))
    }

    @Test
    fun nothingSecretShowsUpInText() {
        val inbox = GuestInbox()

        val result = inbox.offer(code(WifiAccess("netz", "sehr-geheim-1", HotspotSecurity.WPA2)))

        assertTrue("sehr-geheim" !in result.toString())
    }
}
