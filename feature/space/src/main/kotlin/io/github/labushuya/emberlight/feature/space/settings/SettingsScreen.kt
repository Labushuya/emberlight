package io.github.labushuya.emberlight.feature.space.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.labushuya.emberlight.feature.space.ConfirmDialogProperties
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.feature.space.deletionText

/**
 * Bildschirm „Einstellungen“ (ADR 0035): Speicher der App, beendete Spaces und Reste zum Aufräumen. Jedes Mal, wenn der
 * Bildschirm sichtbar wird, rechnet er neu.
 */
@Composable
internal fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSpace: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    SettingsContent(
        state = state,
        onBack = onBack,
        onOpenSpace = onOpenSpace,
        onRetry = viewModel::refresh,
        onClean = viewModel::clean,
    )
}

/** Der Inhalt ohne ViewModel, damit Tests und Goldens feste Zustände zeigen können. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsContent(
    state: SettingsUiState,
    onBack: () -> Unit,
    onOpenSpace: (String) -> Unit,
    onRetry: () -> Unit,
    onClean: () -> Unit,
) {
    val context = LocalContext.current
    var confirmOpen by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            storageSection(state.app, context, onRetry)
            spacesSection(state.spaces, onOpenSpace, context, onRetry)
            cleanupSection(
                leftovers = state.leftovers,
                block = state.block,
                phase = state.cleanup,
                context = context,
                onRetry = onRetry,
                onAskClean = { confirmOpen = true },
            )
        }
    }

    if (confirmOpen) {
        AlertDialog(
            onDismissRequest = { confirmOpen = false },
            properties = ConfirmDialogProperties,
            title = { Text(text = stringResource(R.string.settings_cleanup_confirm_title)) },
            text = { Text(text = stringResource(R.string.settings_cleanup_confirm_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmOpen = false
                        onClean()
                    },
                ) { Text(text = stringResource(R.string.settings_cleanup_confirm_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmOpen = false }) { Text(text = stringResource(R.string.space_cancel)) }
            },
        )
    }
}

private fun LazyListScope.storageSection(
    app: Load<AppStorage>,
    context: Context,
    onRetry: () -> Unit,
) {
    item { SectionHeading(text = stringResource(R.string.settings_storage_title)) }
    when (app) {
        Load.Loading -> {
            item { StatusLine(text = stringResource(R.string.settings_storage_loading), busy = true) }
        }

        Load.Failed -> {
            item {
                StatusLine(text = stringResource(R.string.settings_storage_failed))
                RetryButton(onRetry)
            }
        }

        is Load.Ready -> {
            val value = app.value
            item { ValueRow(R.string.settings_storage_app, Formatter.formatShortFileSize(context, value.app)) }
            item { ValueRow(R.string.settings_storage_data, Formatter.formatShortFileSize(context, value.data)) }
            item { ValueRow(R.string.settings_storage_cache, Formatter.formatShortFileSize(context, value.cache)) }
            item {
                ValueRow(
                    R.string.settings_storage_total,
                    Formatter.formatShortFileSize(context, value.total),
                    bold = true,
                )
            }
        }
    }
    item { BodyText(text = stringResource(R.string.settings_storage_note)) }
    item {
        OutlinedButton(
            onClick = { openAppInfo(context) },
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.settings_storage_app_info))
        }
    }
}

private fun LazyListScope.spacesSection(
    spaces: Load<List<SpaceStorageRow>>,
    onOpenSpace: (String) -> Unit,
    context: Context,
    onRetry: () -> Unit,
) {
    item { SectionHeading(text = stringResource(R.string.settings_spaces_title)) }
    when (spaces) {
        Load.Loading -> {
            item { StatusLine(text = stringResource(R.string.settings_storage_loading), busy = true) }
        }

        Load.Failed -> {
            item {
                StatusLine(text = stringResource(R.string.settings_spaces_failed))
                RetryButton(onRetry)
            }
        }

        is Load.Ready -> {
            if (spaces.value.isEmpty()) {
                item { BodyText(text = stringResource(R.string.settings_spaces_none)) }
            } else {
                item { BodyText(text = stringResource(R.string.settings_spaces_hint)) }
                items(spaces.value, key = { it.id }) { row -> SpaceRow(row, onOpenSpace, context) }
            }
        }
    }
}

private fun LazyListScope.cleanupSection(
    leftovers: Load<LeftoverSummary>,
    block: Load<CleanupBlock?>,
    phase: CleanupPhase,
    context: Context,
    onRetry: () -> Unit,
    onAskClean: () -> Unit,
) {
    item { SectionHeading(text = stringResource(R.string.settings_cleanup_title)) }
    when (leftovers) {
        Load.Loading -> {
            item { StatusLine(text = stringResource(R.string.settings_storage_loading), busy = true) }
        }

        Load.Failed -> {
            item {
                StatusLine(text = stringResource(R.string.settings_cleanup_failed))
                RetryButton(onRetry)
            }
        }

        is Load.Ready -> {
            val summary = leftovers.value
            item {
                BodyText(
                    text =
                        if (summary.files == 0) {
                            stringResource(R.string.settings_cleanup_none)
                        } else {
                            stringResource(
                                R.string.settings_cleanup_summary,
                                summary.files,
                                Formatter.formatShortFileSize(context, summary.bytes),
                            )
                        },
                )
            }
        }
    }
    // Sperrgründe zählen nur, wenn es Reste gibt. Ohne Reste steht nur „nichts aufzuräumen“.
    val hasLeftovers = (leftovers as? Load.Ready)?.value?.files?.let { it > 0 }
    val reason = (block as? Load.Ready)?.value
    if (block is Load.Failed && hasLeftovers != false) {
        item { BodyText(text = stringResource(R.string.settings_cleanup_block_unknown)) }
    }
    if (reason != null && hasLeftovers == true) {
        item { BodyText(text = stringResource(blockText(reason))) }
    }
    if (phase is CleanupPhase.Blocked && hasLeftovers == true) {
        item { BodyText(text = stringResource(blockText(phase.reason))) }
    }
    // Ohne Reste gibt es nichts aufzuräumen. Dann fehlt der Knopf ganz, statt deaktiviert zu erscheinen.
    if (leftovers is Load.Ready && leftovers.value.files > 0) {
        item {
            val canClean =
                block is Load.Ready && block.value == null && phase !is CleanupPhase.Running
            OutlinedButton(
                onClick = onAskClean,
                enabled = canClean,
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.settings_cleanup_button))
            }
        }
    }
    when (phase) {
        CleanupPhase.Running -> {
            item { StatusLine(text = stringResource(R.string.settings_cleanup_running), busy = true) }
        }

        is CleanupPhase.Done -> {
            item {
                BodyText(
                    text =
                        if (phase.failed == 0) {
                            stringResource(R.string.settings_cleanup_done, phase.removed)
                        } else {
                            stringResource(R.string.settings_cleanup_partial, phase.removed, phase.failed)
                        },
                )
            }
        }

        CleanupPhase.Failed -> {
            item { BodyText(text = stringResource(R.string.settings_cleanup_failed)) }
        }

        CleanupPhase.Idle, is CleanupPhase.Blocked -> {}
    }
}

@Composable
private fun SpaceRow(
    row: SpaceStorageRow,
    onOpenSpace: (String) -> Unit,
    context: Context,
) {
    val size = Formatter.formatShortFileSize(context, row.bytes)
    val running = row.state == SpaceStorageState.RUNNING
    // Der laufende Space hat hier keinen Weg zum Löschen. Nur beendete Spaces führen zu ihrer Detailseite.
    val openModifier =
        if (running) {
            Modifier
        } else {
            Modifier.clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.settings_spaces_open),
                onClick = { onOpenSpace(row.id) },
            )
        }
    ListItem(
        headlineContent = { Text(text = row.name) },
        supportingContent = {
            val until = row.deletionUntil
            Text(
                text =
                    when {
                        running -> {
                            stringResource(R.string.settings_spaces_running_size, size)
                        }

                        until != null -> {
                            stringResource(
                                R.string.settings_spaces_ended_size_until,
                                size,
                                deletionText(until, System.currentTimeMillis()),
                            )
                        }

                        else -> {
                            stringResource(R.string.settings_spaces_ended_size, size)
                        }
                    },
            )
        },
        modifier = openModifier,
    )
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun BodyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** Eine Zeile „Bezeichnung: Wert“. Beides wird zusammen vorgelesen. */
@Composable
private fun ValueRow(
    labelRes: Int,
    value: String,
    bold: Boolean = false,
) {
    ListItem(
        headlineContent = { Text(text = stringResource(labelRes)) },
        trailingContent = {
            Text(
                text = value,
                style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
            )
        },
        modifier = Modifier.semantics(mergeDescendants = true) {},
    )
}

@Composable
private fun StatusLine(
    text: String,
    busy: Boolean = false,
) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.padding(end = 12.dp))
        }
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RetryButton(onRetry: () -> Unit) {
    OutlinedButton(
        onClick = onRetry,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
    ) {
        Text(text = stringResource(R.string.settings_storage_retry))
    }
}

private fun blockText(reason: CleanupBlock): Int =
    when (reason) {
        CleanupBlock.GUEST_SESSION -> R.string.settings_cleanup_blocked_guest
        CleanupBlock.TRANSFER -> R.string.settings_cleanup_blocked_transfer
        CleanupBlock.EXPORT -> R.string.settings_cleanup_blocked_export
    }

/** Systemseite „App-Info“ dieser App. Ohne passende Seite bleibt alles still, wie im Beitritt. */
private fun openAppInfo(context: Context) {
    val intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (missing: ActivityNotFoundException) {
        // Keine Einstellungsseite vorhanden: nichts zu öffnen.
    }
}
