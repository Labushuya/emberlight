package io.github.labushuya.emberlight.feature.space.run

import io.github.labushuya.emberlight.feature.space.join.ScanResult
import io.github.labushuya.emberlight.feature.space.join.readScan
import io.github.labushuya.emberlight.share.client.WifiSecurity
import io.github.labushuya.emberlight.share.network.HotspotAddress
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotEncryption
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.invite.hostFingerprint
import io.github.labushuya.emberlight.share.space.participants.Secrets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Der Code des Gastgebers: Was er anzeigt, liest der Gast genau so wieder (ADR 0023, ADR 0032). */
@RunWith(RobolectricTestRunner::class)
class HostInviteTest {
    private val invite = HostInvite(TestHostKeys)
    private val secret = Secrets.generate()

    private fun running(
        passphrase: String = "testpass-123456",
        tlsPort: Int? = 4443,
    ) = RunState.Running(
        spaceId = SpaceId.generate(),
        spaceName = "Grillabend",
        port = 8787,
        address = HotspotAddress("ap0", "192.168.43.1", 24),
        startedAtMillis = 0L,
        expiresAtMillis = System.currentTimeMillis() + 3_600_000,
        hotspot = HotspotCredentials("AndroidShare_0000", passphrase, HotspotEncryption.WPA2_WPA3),
        tlsPort = tlsPort,
    )

    private fun read(link: String?) = readScan(checkNotNull(link)) as ScanResult.Invitation

    @Test
    fun theCodeCarriesWhatTheGuestNeeds() {
        val link = invite.link(running(), secret, "Lena")

        val target = read(link).target

        assertEquals("AndroidShare_0000", target.ssid)
        assertEquals("testpass-123456", target.passphrase)
        assertEquals(WifiSecurity.TRANSITION, target.security)
        assertEquals("192.168.43.1", target.host)
        assertEquals("Der TLS-Port, nicht der für Browser", 4443, target.port)
        assertEquals(secret, target.inviteSecret)
        assertEquals("Grillabend", target.spaceName)
        assertEquals(hostFingerprint(testHostKeyPair.public), target.fingerprint)
        val visible = checkNotNull(link).substringBefore('#')
        assertFalse(secret in visible || "testpass" in visible)
    }

    @Test
    fun theCodeStaysTheSameUntilItsContentChanges() {
        val state = running()
        val first = invite.link(state, secret, "Lena")

        assertEquals(first, invite.link(state, secret, "Lena"))
        assertNotEquals(
            "Neuer Hotspot",
            first,
            invite.link(state.copy(hotspot = running("neu-98765432").hotspot), secret, "Lena"),
        )
        assertNotEquals("Neuer TLS-Port", first, invite.link(state.copy(tlsPort = 4444), secret, "Lena"))
        assertNotEquals("Neues Geheimnis", first, invite.link(state, Secrets.generate(), "Lena"))
    }

    @Test
    fun withoutSecureAccessThereIsNoCode() {
        assertNull(invite.link(running(tlsPort = null), secret, "Lena"))
    }
}
