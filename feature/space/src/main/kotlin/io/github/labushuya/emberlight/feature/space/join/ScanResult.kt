package io.github.labushuya.emberlight.feature.space.join

import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.WifiSecurity
import io.github.labushuya.emberlight.share.space.invite.HotspotSecurity
import io.github.labushuya.emberlight.share.space.invite.InviteContent
import io.github.labushuya.emberlight.share.space.invite.InviteReader
import io.github.labushuya.emberlight.share.space.invite.InviteResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Was ein gelesener QR-Code für den Beitritt bedeutet. */
sealed interface ScanResult {
    class Invitation(
        val target: GuestTarget,
        val endsAtEpochSeconds: Long,
    ) : ScanResult {
        override fun toString(): String = "Invitation(***)"
    }

    data object Foreign : ScanResult

    /** Alte Browser-Einladung `#i=`. */
    data object Legacy : ScanResult

    data object UpdateRequired : ScanResult

    /** Unvollständig oder verändert. */
    data object Broken : ScanResult

    data object Expired : ScanResult
}

fun readScan(
    text: String,
    reader: InviteReader = InviteReader(),
): ScanResult =
    when (val result = reader.read(text)) {
        is InviteResult.Valid -> {
            invitationOf(result.invite.content, result.invite.hostFingerprint)
        }

        InviteResult.NotAnInvite -> {
            ScanResult.Foreign
        }

        InviteResult.LegacyLink -> {
            ScanResult.Legacy
        }

        is InviteResult.UpdateRequired -> {
            ScanResult.UpdateRequired
        }

        InviteResult.Malformed, InviteResult.BadSignature -> {
            ScanResult.Broken
        }

        is InviteResult.Expired -> {
            ScanResult.Expired
        }
    }

private fun invitationOf(
    content: InviteContent,
    fingerprint: String,
): ScanResult {
    // Ein Code ohne WLAN-Zugang stammt nicht von einem Gastgeber im eigenen Hotspot.
    val wifi = content.wifi ?: return ScanResult.Broken
    val security =
        when (wifi.security) {
            HotspotSecurity.UNKNOWN -> WifiSecurity.UNKNOWN
            HotspotSecurity.WPA2 -> WifiSecurity.WPA2
            HotspotSecurity.WPA3 -> WifiSecurity.WPA3
            HotspotSecurity.WPA2_WPA3 -> WifiSecurity.TRANSITION
        }
    return ScanResult.Invitation(
        GuestTarget(
            ssid = wifi.ssid,
            passphrase = wifi.passphrase,
            security = security,
            host = content.hostIpv4,
            port = content.tlsPort,
            fingerprint = fingerprint,
            inviteSecret = content.inviteSecret,
            spaceName = content.spaceName,
        ),
        content.endsAtEpochSeconds,
    )
}

/**
 * Der zuletzt gelesene Code, nur im Arbeitsspeicher. Kamera und Debug-Einstieg geben ihn hier ab. Der Text selbst wird
 * nicht aufbewahrt und nie geloggt.
 */
@Singleton
class GuestInbox
    @Inject
    constructor() {
        private val mutable = MutableStateFlow<ScanResult?>(null)
        val scan: StateFlow<ScanResult?> = mutable.asStateFlow()

        fun offer(text: String): ScanResult = readScan(text).also { mutable.value = it }

        fun put(result: ScanResult?) {
            mutable.value = result
        }
    }
