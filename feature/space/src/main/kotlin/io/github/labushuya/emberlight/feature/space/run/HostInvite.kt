package io.github.labushuya.emberlight.feature.space.run

import io.github.labushuya.emberlight.share.network.HotspotEncryption
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.space.invite.HotspotSecurity
import io.github.labushuya.emberlight.share.space.invite.InviteContent
import io.github.labushuya.emberlight.share.space.invite.InviteWriter
import io.github.labushuya.emberlight.share.space.invite.WifiAccess
import java.security.GeneralSecurityException
import java.security.KeyPair

/** Schlüssel, mit dem der Gastgeber den Code signiert. Die App nimmt den aus dem Keystore (ADR 0023). */
fun interface HostKeySource {
    fun keyPair(): KeyPair
}

private const val FALLBACK_HOST_NAME = "emberlight"
private const val MILLIS = 1_000L

/**
 * Der eine QR-Code des Gastgebers (`#e2=`): Netz, Port, Geheimnis, Schlüssel und Signatur. Eine Signatur fällt jedes
 * Mal anders aus, deshalb bleibt der Code gleich, solange sich sein Inhalt nicht ändert. Nach jedem Hotspot-Start und
 * nach „Einladung erneuern“ entsteht ein neuer.
 */
internal class HostInvite(
    private val keys: HostKeySource,
) {
    private var cachedFor: List<Any?>? = null
    private var cached: String? = null

    /** `null` ohne festes Ende oder ohne Schlüssel. Der Code enthält Geheimnisse und darf nicht geloggt werden. */
    @Synchronized
    fun link(
        running: RunState.Running,
        secret: String,
        hostName: String?,
    ): String? {
        val endsAt = running.expiresAtMillis ?: return null
        val inputs =
            listOf(
                running.address.ipv4,
                running.port,
                running.hotspot.ssid,
                running.hotspot.passphrase,
                running.hotspot.encryption,
                secret,
                running.spaceName,
                hostName,
                endsAt,
            )
        if (inputs == cachedFor) return cached
        val content =
            InviteContent(
                hostIpv4 = running.address.ipv4,
                port = running.port,
                // Das Format kennt zwei Ports, seit es nur noch TLS gibt, sind sie gleich (ADR 0034).
                tlsPort = running.port,
                wifi =
                    WifiAccess(
                        running.hotspot.ssid,
                        running.hotspot.passphrase,
                        securityOf(running.hotspot.encryption),
                    ),
                inviteSecret = secret,
                spaceName = running.spaceName,
                hostName = hostName?.takeIf { it.isNotBlank() } ?: FALLBACK_HOST_NAME,
                endsAtEpochSeconds = endsAt / MILLIS,
            )
        val link =
            try {
                InviteWriter.write(content, keys.keyPair())
            } catch (invalid: IllegalArgumentException) {
                null
            } catch (unavailable: GeneralSecurityException) {
                null
            } catch (unavailable: RuntimeException) {
                null
            }
        cachedFor = inputs.takeIf { link != null }
        cached = link
        return link
    }

    private fun securityOf(encryption: HotspotEncryption): HotspotSecurity =
        when (encryption) {
            HotspotEncryption.UNKNOWN -> HotspotSecurity.UNKNOWN
            HotspotEncryption.WPA2 -> HotspotSecurity.WPA2
            HotspotEncryption.WPA3 -> HotspotSecurity.WPA3
            HotspotEncryption.WPA2_WPA3 -> HotspotSecurity.WPA2_WPA3
        }
}
