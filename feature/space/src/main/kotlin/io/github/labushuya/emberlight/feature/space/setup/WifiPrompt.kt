package io.github.labushuya.emberlight.feature.space.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.window.Dialog
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.share.server.WifiVerdict

/** Frage „Ist das dein WLAN?“ oder Hinweis „ohne Passwort“ (ADR 0028). Schließen startet nichts. */
@Composable
internal fun WifiPromptDialog(
    verdict: WifiVerdict,
    onConfirm: () -> Unit,
    onHotspot: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            WifiPromptContent(verdict, onConfirm, onHotspot, onDismiss)
        }
    }
}

/** Inhalt ohne Dialogfenster, damit die Goldens ihn direkt prüfen. */
@Composable
internal fun WifiPromptContent(
    verdict: WifiVerdict,
    onConfirm: () -> Unit,
    onHotspot: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ask = verdict as? WifiVerdict.Ask
    Column(modifier = modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text(
            text =
                stringResource(
                    if (ask !=
                        null
                    ) {
                        R.string.space_wifi_ask_title
                    } else {
                        R.string.space_wifi_blocked_title
                    },
                ),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(if (ask != null) R.string.space_wifi_ask_text else R.string.space_wifi_blocked_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ask?.securityUnknown == true) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.space_wifi_ask_unknown),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (ask != null) {
                Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.space_wifi_ask_yes))
                }
            }
            onHotspot?.let {
                OutlinedButton(onClick = it, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(
                            if (ask !=
                                null
                            ) {
                                R.string.space_wifi_ask_no
                            } else {
                                R.string.space_wifi_use_hotspot
                            },
                        ),
                    )
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.space_cancel))
            }
        }
    }
}

/** „Gemerkte WLANs vergessen“, nur wenn es welche gibt. */
@Composable
internal fun ForgetWifiRow(
    remembered: Boolean,
    forgotten: Boolean,
    onForget: () -> Unit,
) {
    if (remembered) {
        TextButton(onClick = onForget) { Text(stringResource(R.string.space_wifi_forget)) }
    } else if (forgotten) {
        Text(
            text = stringResource(R.string.space_wifi_forgotten),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
