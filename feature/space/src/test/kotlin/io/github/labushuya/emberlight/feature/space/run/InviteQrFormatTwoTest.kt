package io.github.labushuya.emberlight.feature.space.run

import android.graphics.Bitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.labushuya.emberlight.share.space.invite.HotspotSecurity
import io.github.labushuya.emberlight.share.space.invite.InviteContent
import io.github.labushuya.emberlight.share.space.invite.InviteReader
import io.github.labushuya.emberlight.share.space.invite.InviteResult
import io.github.labushuya.emberlight.share.space.invite.InviteWriter
import io.github.labushuya.emberlight.share.space.invite.WifiAccess
import io.github.labushuya.emberlight.share.space.participants.Secrets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

/** Größe und Rundlauf des QR-Formats 2 (ADR 0023) mit den Einstellungen der Oberfläche. Erfundene Werte. */
@RunWith(RobolectricTestRunner::class)
class InviteQrFormatTwoTest {
    private val key =
        KeyPairGenerator
            .getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()

    @Test
    fun aTypicalInviteStaysSmallAndReadable() {
        val link = link(wifi("AndroidShare_0000", "testpass-123456"), "Grillabend Sommer", "Testhandy")

        println("QR typisch: ${describe(link)}")
        assertRoundTrip(link, "Grillabend Sommer")
        assertTrue("typisch: ${describe(link)}", version(link) <= 15)
    }

    @Test
    fun theLongestInviteStillFits() {
        val link = link(wifi("s".repeat(32), "p".repeat(63)), "ä".repeat(40), "ö".repeat(24))

        println("QR längster Fall: ${describe(link)}")
        assertRoundTrip(link, "ä".repeat(40))
        assertTrue("längster: ${describe(link)}", version(link) <= 19)
    }

    @Test
    fun anInviteWithoutWifiIsSmaller() {
        val link = link(null, "Grillabend Sommer", "Testhandy")

        println("QR ohne WLAN: ${describe(link)}")
        assertRoundTrip(link, "Grillabend Sommer")
        assertTrue("ohne WLAN: ${describe(link)}", version(link) <= 13)
    }

    @Test
    fun theOldBrowserLinkIsUnchanged() {
        val secret = Secrets.generate()
        val old = InviteLink.of("192.168.1.20", 8787, secret)

        assertEquals("http://192.168.1.20:8787/#i=$secret", old)
        assertEquals(InviteResult.LegacyLink, InviteReader().read(old))
    }

    private fun wifi(
        ssid: String,
        passphrase: String,
    ) = WifiAccess(ssid, passphrase, HotspotSecurity.WPA2_WPA3)

    private fun link(
        wifi: WifiAccess?,
        spaceName: String,
        hostName: String,
    ): String {
        val end = System.currentTimeMillis() / 1000 + 3600
        val content =
            InviteContent(
                "192.168.255.254",
                65535,
                65535,
                wifi,
                Secrets.generate(),
                spaceName,
                hostName,
                end,
            )
        return InviteWriter.write(content, key)
    }

    private fun assertRoundTrip(
        link: String,
        spaceName: String,
    ) {
        val decoded = decode(InviteQr.bitmap(link))
        assertEquals(link, decoded)
        assertEquals(spaceName, (InviteReader().read(decoded) as InviteResult.Valid).invite.content.spaceName)
    }

    private fun modules(link: String): Int = InviteQr.matrix(link).width - 2 * InviteQr.QUIET_ZONE_MODULES

    private fun version(link: String): Int = (modules(link) - 17) / 4

    private fun describe(link: String) = "${link.length} Zeichen, Version ${version(link)}, ${modules(link)} Module"

    private fun decode(bitmap: Bitmap): String {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        val hints = mapOf<DecodeHintType, Any>(DecodeHintType.PURE_BARCODE to true)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    }
}
