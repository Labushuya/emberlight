package io.github.labushuya.emberlight.feature.space.run

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.share.network.HotspotFailure

/** Die Einladung im eigenen Hotspot: genau ein QR-Code. Nach einem Neustart des Hotspots ist es ein neuer. */
@Composable
internal fun HotspotInviteSection(
    link: String,
    restarted: Boolean,
    addressChanged: Boolean,
    inviteRenewed: Boolean,
    onRotate: () -> Unit,
    onAcknowledgeInvite: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
        InviteSection(
            link = link,
            addressChanged = addressChanged,
            inviteRenewed = inviteRenewed,
            onRotate = onRotate,
            onAcknowledgeInvite = onAcknowledgeInvite,
        )
    }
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
) {
    HotspotCard(title = stringResource(R.string.space_hotspot_failed_title)) {
        Text(
            text = stringResource(failureRes(failure)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onRetry) { Text(stringResource(R.string.space_hotspot_retry)) }
    }
}

@Composable
internal fun HotspotLostCard(
    failure: HotspotFailure?,
    onRestart: () -> Unit,
    onSetup: (() -> Unit)? = null,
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
        if (onSetup != null) {
            TextButton(onClick = onSetup) { Text(stringResource(R.string.space_running_pause_setup)) }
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
