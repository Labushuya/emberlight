package io.github.labushuya.emberlight.feature.space.run

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.feature.space.rememberTapGuard
import io.github.labushuya.emberlight.share.server.PendingJoin

/**
 * Wartende Beitrittsanfragen (ADR 0031). Der Name stammt vom Gast selbst, die Oberfläche behauptet keine Prüfung. Bei
 * vielen Anfragen scrollt der Block, damit der Space darunter sichtbar bleibt.
 */
@Composable
internal fun JoinRequestsSection(
    requests: List<PendingJoin>,
    full: Boolean,
    onAdmit: (PendingJoin) -> Unit,
    onReject: (PendingJoin) -> Unit,
    modifier: Modifier = Modifier,
    /** Nur gesetzt, wenn sich Ablehnungen häufen. */
    onRotate: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, end = 16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(
            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.space_request_hint),
                style = MaterialTheme.typography.bodySmall,
            )
            if (full) {
                Text(
                    text = stringResource(R.string.space_request_full),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (onRotate != null) {
                Text(
                    text = stringResource(R.string.space_request_repeated),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = onRotate,
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                ) { Text(stringResource(R.string.space_invite_rotate)) }
            }
            requests.forEach { request ->
                key(request.key) {
                    val admit = stringResource(R.string.space_request_admit_description, request.name)
                    val reject = stringResource(R.string.space_request_reject_description, request.name)
                    // Nach einer Antwort rückt die nächste Anfrage nach: Ein Doppeltipp darf nie einen zweiten Gast
                    // zulassen. Jede Änderung an der Liste oder an den Zeilen darüber startet die Frist neu.
                    val shown = requests.map { it.key }
                    val rotatable = onRotate != null
                    val onAdmitTap = rememberTapGuard(shown, full, rotatable) { onAdmit(request) }
                    val onRejectTap = rememberTapGuard(shown, full, rotatable) { onReject(request) }
                    Column {
                        Text(
                            text = stringResource(R.string.space_request_title, request.name),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onAdmitTap,
                                modifier = Modifier.semantics { contentDescription = admit },
                            ) { Text(stringResource(R.string.space_request_admit)) }
                            OutlinedButton(
                                onClick = onRejectTap,
                                // Auf dem farbigen Block wäre die Standardfarbe kaum lesbar und wirkte abgeschaltet.
                                colors =
                                    ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSecondaryContainer),
                                modifier = Modifier.semantics { contentDescription = reject },
                            ) { Text(stringResource(R.string.space_request_reject)) }
                        }
                    }
                }
            }
        }
    }
}
