package io.github.labushuya.emberlight.feature.space.setup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.share.server.HostMode

/** Wahl des Netzes vor dem Start. Kann das Gerät keinen Hotspot, ist er gesperrt und erklärt. */
@Composable
internal fun HostModeChoice(
    mode: HostMode,
    hotspotSupported: Boolean,
    onMode: (HostMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().selectableGroup()) {
        Text(
            text = stringResource(R.string.space_setup_mode_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        ModeRow(
            title = stringResource(R.string.space_setup_mode_hotspot),
            text =
                stringResource(
                    if (hotspotSupported) {
                        R.string.space_setup_mode_hotspot_text
                    } else {
                        R.string.space_setup_mode_hotspot_unsupported
                    },
                ),
            selected = mode == HostMode.HOTSPOT,
            enabled = hotspotSupported,
            onClick = { onMode(HostMode.HOTSPOT) },
        )
        ModeRow(
            title = stringResource(R.string.space_setup_mode_wifi),
            text = stringResource(R.string.space_setup_mode_wifi_text),
            selected = mode == HostMode.EXISTING_WIFI,
            enabled = true,
            onClick = { onMode(HostMode.EXISTING_WIFI) },
        )
    }
}

@Composable
private fun ModeRow(
    title: String,
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
