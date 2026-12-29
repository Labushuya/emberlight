package io.github.labushuya.emberlight.feature.space.run

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.share.network.HotspotCredentials
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.network.WifiQrCode

/** Schritte der Einladung im eigenen Hotspot. Es steht immer nur ein QR-Code auf dem Bildschirm. */
internal enum class HotspotStep {
    WIFI,
    INVITE,
}

/**
 * Einladung im eigenen Hotspot: zuerst der WLAN-QR-Code mit Netzname und Passwort zum Abtippen, dann die Einladung
 * (`#i=`). Neue Zugangsdaten beginnen wieder beim WLAN.
 */
@Composable
internal fun HotspotInviteSection(
    credentials: HotspotCredentials,
    link: String,
    restarted: Boolean,
    addressChanged: Boolean,
    inviteRenewed: Boolean,
    onRotate: () -> Unit,
    onAcknowledgeInvite: () -> Unit,
    modifier: Modifier = Modifier,
    initialStep: HotspotStep = HotspotStep.WIFI,
) {
    var step by remember(credentials) { mutableStateOf(initialStep) }
    Column(modifier = modifier.fillMaxWidth()) {
        if (restarted) {
            Text(
                text = stringResource(R.string.space_hotspot_restarted),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.height(8.dp))
        }
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            HotspotStep.entries.forEachIndexed { index, entry ->
                SegmentedButton(
                    selected = step == entry,
                    onClick = { step = entry },
                    shape = SegmentedButtonDefaults.itemShape(index, HotspotStep.entries.size),
                ) {
                    Text(
                        stringResource(
                            if (entry == HotspotStep.WIFI) {
                                R.string.space_hotspot_step_wifi
                            } else {
                                R.string.space_hotspot_step_invite
                            },
                        ),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (step == HotspotStep.WIFI) {
            WifiStep(credentials)
        } else {
            InviteSection(
                link = link,
                addressChanged = addressChanged,
                inviteRenewed = inviteRenewed,
                onRotate = onRotate,
                onAcknowledgeInvite = onAcknowledgeInvite,
            )
        }
    }
}

@Composable
private fun WifiStep(credentials: HotspotCredentials) {
    KeepScreenBrightWhileShown()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            InviteQrImage(
                content = remember(credentials) { WifiQrCode.of(credentials) },
                description = stringResource(R.string.space_hotspot_qr_description),
                modifier = Modifier.fillMaxWidth(WIFI_QR_WIDTH_FRACTION),
            )
        }
        Spacer(Modifier.height(12.dp))
        SelectionContainer {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.space_hotspot_ssid, credentials.ssid),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.space_hotspot_passphrase, credentials.passphrase),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.space_hotspot_wifi_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        GuestPageHint()
    }
}

/** Hinweis ohne Blockade, wenn der Gastgeber beim Hosten sein eigenes WLAN verliert. */
@Composable
internal fun OwnWifiLostHint() {
    Text(
        text = stringResource(R.string.space_hotspot_own_wifi_lost),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Hinweis nach dem Wechsel vom Hotspot ins vorhandene WLAN. */
@Composable
internal fun SwitchedToWifiHint() {
    Text(
        text = stringResource(R.string.space_hotspot_switched),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun HotspotFailureText(failure: HotspotFailure) {
    Text(
        text = stringResource(failureRes(failure)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
internal fun HotspotFailedCard(
    failure: HotspotFailure,
    onRetry: () -> Unit,
    onUseWifi: () -> Unit,
) {
    HotspotCard(title = stringResource(R.string.space_hotspot_failed_title)) {
        Text(
            text = stringResource(failureRes(failure)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onUseWifi) { Text(stringResource(R.string.space_hotspot_use_wifi)) }
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.space_hotspot_retry)) }
    }
}

@Composable
internal fun HotspotLostCard(
    failure: HotspotFailure?,
    onRestart: () -> Unit,
    onUseWifi: () -> Unit = {},
    wifiMissing: Boolean = false,
) {
    HotspotCard(title = stringResource(R.string.space_hotspot_lost_title)) {
        Text(
            text = stringResource(R.string.space_hotspot_lost_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        failure?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(failureRes(it)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onRestart) { Text(stringResource(R.string.space_hotspot_restart)) }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.space_hotspot_switch_text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        // Auf der farbigen Karte sähe der Standard-Umriss wie ein gesperrter Knopf aus.
        OutlinedButton(
            onClick = onUseWifi,
            colors =
                ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSecondaryContainer),
        ) { Text(stringResource(R.string.space_hotspot_switch)) }
        if (wifiMissing) {
            Text(
                text = stringResource(R.string.space_hotspot_switch_no_wifi),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun HotspotCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

private fun failureRes(failure: HotspotFailure): Int =
    when (failure) {
        HotspotFailure.NO_CHANNEL -> R.string.space_hotspot_error_no_channel

        HotspotFailure.INCOMPATIBLE_MODE -> R.string.space_hotspot_error_incompatible

        HotspotFailure.TETHERING_DISALLOWED -> R.string.space_hotspot_error_disallowed

        HotspotFailure.PERMISSION_DENIED -> R.string.space_hotspot_error_permission

        HotspotFailure.ALREADY_ACTIVE -> R.string.space_hotspot_error_already_active

        HotspotFailure.UNSUPPORTED -> R.string.space_hotspot_error_unsupported

        HotspotFailure.NO_ADDRESS,
        HotspotFailure.TIMEOUT,
        HotspotFailure.GENERIC,
        -> R.string.space_hotspot_error_generic
    }

private const val WIFI_QR_WIDTH_FRACTION = 0.8f
