package io.github.labushuya.emberlight.feature.space.guest

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import io.github.labushuya.emberlight.feature.space.ConfirmDialogProperties
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.feature.space.formatDate
import io.github.labushuya.emberlight.feature.space.rememberTapGuard
import io.github.labushuya.emberlight.feature.space.run.FullscreenDialog
import io.github.labushuya.emberlight.feature.space.run.MediaPreview
import io.github.labushuya.emberlight.feature.space.run.Tag
import io.github.labushuya.emberlight.feature.space.run.UploaderCaption
import io.github.labushuya.emberlight.feature.space.run.VideoPlayerDetail
import io.github.labushuya.emberlight.feature.space.run.ZoomableImage
import io.github.labushuya.emberlight.feature.space.setup.ContextOemPort
import io.github.labushuya.emberlight.feature.space.setup.OemFamily
import io.github.labushuya.emberlight.feature.space.setup.OemOpenResult
import io.github.labushuya.emberlight.feature.space.setup.OemSettingsLauncher
import io.github.labushuya.emberlight.feature.space.setup.SetupStore
import io.github.labushuya.emberlight.feature.space.setup.oemTextRes
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.Transfer
import io.github.labushuya.emberlight.share.client.TransferKind
import io.github.labushuya.emberlight.share.client.TransferProblem
import io.github.labushuya.emberlight.share.client.TransferStatus
import java.io.File
import androidx.annotation.OptIn as AndroidOptIn

private const val SECONDS_PER_MINUTE = 60L
private const val MINUTES_PER_HOUR = 60L
private const val HOURS_PER_DAY = 24L
private const val TILE_DP = 110

private val MediaItem.isVideo: Boolean get() = type.startsWith("video/")

/** Aktionen der Ansicht, zusammengefasst für den Inhalt ohne Zustand. */
internal data class GuestSpaceActions(
    val onAdd: () -> Unit = {},
    val onLeave: () -> Unit = {},
    val onOpen: (MediaItem) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onDownload: (Set<String>) -> Unit = {},
    val onRemove: (Set<String>) -> Unit = {},
    val onCancel: (Long) -> Unit = {},
    val onRetry: (Long, Boolean) -> Unit = { _, _ -> },
    val onClearFinished: () -> Unit = {},
    val onPauseOpen: () -> Unit = {},
    val onPauseClose: () -> Unit = {},
)

/** Der Space aus Sicht des Gasts: Raster, Vollbild, Hinzufügen, Herunterladen, Zurückziehen, Verlassen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuestSpaceScreen(
    onBack: () -> Unit,
    onLeave: () -> Unit,
    viewModel: GuestSpaceViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val family = remember { OemFamily.detect(Build.MANUFACTURER, Build.BRAND) }
    var pauseOemFailed by rememberSaveable { mutableStateOf(false) }
    // Für die Meldung des Dienstes mit „Verlassen“. Ohne sie läuft alles, nur ohne sichtbare Meldung.
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    // Von selbst nur einmal überhaupt, dauerhaft gemerkt wie beim Gastgeber: Zurück wäre sonst jedes Mal neu zu drücken.
    val permissionMemory = remember(context) { SetupStore(context.applicationContext) }
    LaunchedEffect(Unit) {
        if (!permissionMemory.wasAsked(Manifest.permission.POST_NOTIFICATIONS) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permissionMemory.markAsked(Manifest.permission.POST_NOTIFICATIONS)
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Die Fotoauswahl des Systems: Die App sieht nur, was der Nutzer dort auswählt.
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { viewModel.upload(it) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var toRemove by rememberSaveable { mutableStateOf(emptyList<String>()) }
    BackHandler(enabled = state.selection.isNotEmpty()) { viewModel.clearSelection() }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(state.spaceName) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.space_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        GuestSpaceContent(
            state = state,
            notice = notice,
            actions =
                GuestSpaceActions(
                    onAdd = {
                        viewModel.noticeShown()
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    onLeave = { confirmLeave = true },
                    onOpen = { openId = it.id },
                    onToggle = viewModel::toggle,
                    onClearSelection = viewModel::clearSelection,
                    onDownload = viewModel::download,
                    onRemove = { toRemove = it.toList() },
                    onCancel = viewModel::cancel,
                    onRetry = viewModel::retry,
                    onClearFinished = viewModel::clearFinished,
                    onPauseOpen = {
                        // Derselbe Weg wie in der Einrichtung des Gastgebers: Herstellerseite, sonst App-Info.
                        val result = OemSettingsLauncher(ContextOemPort(context.applicationContext)).open(family)
                        pauseOemFailed = result == OemOpenResult.Failed
                    },
                    onPauseClose = viewModel::closePauseNotice,
                ),
            preview = { item, modifier ->
                val file by produceState<File?>(null, item.id, item.previewState) {
                    value = if (item.previewState == "ready") viewModel.preview(item.id) else null
                }
                MediaPreview(source = file, previewState = item.previewState?.uppercase(), modifier = modifier)
            },
            pauseFamily = family,
            pauseOemFailed = pauseOemFailed,
            modifier = Modifier.padding(padding),
        )
    }
    openId?.let { id ->
        state.media.items.firstOrNull { it.id == id }?.let { item ->
            GuestMediaDialog(
                item = item,
                content = viewModel::content,
                original = viewModel::original,
                onDownload = { viewModel.download(setOf(item.id)) },
                onRemove = { toRemove = listOf(item.id) },
                onDismiss = { openId = null },
            )
        }
    }
    if (toRemove.isNotEmpty()) {
        RemoveConfirmDialog(
            count = toRemove.size,
            onConfirm = {
                viewModel.remove(toRemove.toSet())
                toRemove = emptyList()
                openId = null
            },
            onDismiss = { toRemove = emptyList() },
        )
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            properties = ConfirmDialogProperties,
            title = { Text(stringResource(R.string.space_join_leave_title)) },
            text = { Text(stringResource(R.string.space_guest_leave_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        onLeave()
                    },
                ) { Text(stringResource(R.string.space_join_leave)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.space_cancel)) }
            },
        )
    }
}

/** Rückfrage vor dem Zurückziehen eigener Medien. */
@Composable
internal fun RemoveConfirmDialog(
    count: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = ConfirmDialogProperties,
        title = { Text(pluralStringResource(R.plurals.space_guest_remove_title, count, count)) },
        text = { Text(pluralStringResource(R.plurals.space_guest_remove_text, count)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.space_media_remove_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.space_cancel)) }
        },
    )
}

/** Inhalt ohne Zustand. Die Goldens rufen ihn direkt auf. */
@Composable
internal fun GuestSpaceContent(
    state: GuestSpaceUi,
    actions: GuestSpaceActions,
    preview: @Composable (MediaItem, Modifier) -> Unit,
    modifier: Modifier = Modifier,
    notice: GuestNotice? = null,
    pauseFamily: OemFamily = OemFamily.OTHER,
    pauseOemFailed: Boolean = false,
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            text = stringResource(R.string.space_join_joined, state.spaceName),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        state.remainingSeconds?.let {
            Text(
                text = remainingText(it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.pauseNotice) {
            Spacer(Modifier.height(8.dp))
            GuestPauseCard(
                family = pauseFamily,
                oemFailed = pauseOemFailed,
                onOpen = actions.onPauseOpen,
                onClose = actions.onPauseClose,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (state.selection.isEmpty()) {
                Button(onClick = actions.onAdd) { Text(stringResource(R.string.space_guest_add)) }
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = actions.onLeave) { Text(stringResource(R.string.space_join_leave)) }
            } else {
                Button(onClick = { actions.onDownload(state.selection) }) {
                    Text(stringResource(R.string.space_guest_download_count, state.selection.size))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = actions.onClearSelection) { Text(stringResource(R.string.space_cancel)) }
            }
        }
        // Zurückziehen nur für „von dir“: Aus einer gemischten Auswahl zählen nur die eigenen.
        val own =
            state.media.items
                .filter { it.mine && it.id in state.selection }
                .map { it.id }
                .toSet()
        if (own.isNotEmpty()) {
            OutlinedButton(onClick = { actions.onRemove(own) }) {
                Text(stringResource(R.string.space_guest_remove_count, own.size))
            }
        }
        if (notice != null) {
            if (notice.notRemoved > 0) {
                Hint(
                    pluralStringResource(
                        R.plurals.space_guest_remove_failed,
                        notice.notRemoved,
                        notice.notRemoved,
                    ),
                )
            }
            if (notice.unreadable > 0) {
                Hint(pluralStringResource(R.plurals.space_guest_unreadable, notice.unreadable, notice.unreadable))
            }
            if (notice.alreadySaved > 0) {
                Hint(
                    pluralStringResource(
                        R.plurals.space_guest_already_saved,
                        notice.alreadySaved,
                        notice.alreadySaved,
                    ),
                )
            }
        }
        if (state.transfers.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            TransferList(state.transfers, actions)
        }
        Spacer(Modifier.height(8.dp))
        MediaArea(state, actions, preview)
    }
}

/**
 * Ruhiger Hinweis nach einem Anhalten der App (ADR 0033, Nachtrag Pausenhinweis). Keine Fehlerfarbe: Die Übertragungen
 * laufen weiter. Der Hersteller-Hinweis kommt aus der Einrichtung des Gastgebers, der Knopf öffnet denselben Weg.
 */
@Composable
internal fun GuestPauseCard(
    family: OemFamily,
    oemFailed: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.space_guest_pause_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = stringResource(R.string.space_guest_pause_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(oemTextRes(family)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = onOpen,
                    colors =
                        ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSecondaryContainer),
                ) { Text(stringResource(R.string.space_setup_oem_open)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text(stringResource(R.string.space_guest_pause_close)) }
            }
            if (oemFailed) {
                Text(
                    text = stringResource(R.string.space_setup_oem_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun remainingText(seconds: Long): String {
    val minutes = seconds / SECONDS_PER_MINUTE
    val hours = minutes / MINUTES_PER_HOUR
    return when {
        hours >= HOURS_PER_DAY -> {
            val days = (hours / HOURS_PER_DAY).toInt()
            pluralStringResource(R.plurals.space_guest_remaining_days, days, days)
        }

        hours > 0 -> {
            stringResource(R.string.space_guest_remaining_hours, hours, minutes % MINUTES_PER_HOUR)
        }

        else -> {
            stringResource(R.string.space_guest_remaining_minutes, maxOf(minutes, 1))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaArea(
    state: GuestSpaceUi,
    actions: GuestSpaceActions,
    preview: @Composable (MediaItem, Modifier) -> Unit,
) {
    val media = state.media
    Column(Modifier.fillMaxSize()) {
        when {
            !media.loaded -> {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    if (media.failed) Hint(stringResource(R.string.space_guest_list_failed))
                }
            }

            media.items.isEmpty() -> {
                Column(Modifier.fillMaxWidth()) {
                    Hint(stringResource(R.string.space_guest_empty))
                    Hint(stringResource(R.string.space_join_joined_hint))
                }
            }

            else -> {
                Hint(stringResource(R.string.space_guest_select_hint))
                Spacer(Modifier.height(4.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(TILE_DP.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(media.items, key = { it.id }) { item ->
                        GuestTile(item, state.selection, actions, preview)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuestTile(
    item: MediaItem,
    selection: Set<String>,
    actions: GuestSpaceActions,
    preview: @Composable (MediaItem, Modifier) -> Unit,
) {
    val chosen = item.id in selection
    val label = uploaderText(item)
    val video = stringResource(R.string.space_media_video)
    val description = listOfNotNull(label, video.takeIf { item.isVideo }).joinToString(", ")
    Box(
        modifier =
            Modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.space_guest_select),
                    onLongClick = { actions.onToggle(item.id) },
                    onClick = { if (selection.isEmpty()) actions.onOpen(item) else actions.onToggle(item.id) },
                ).semantics {
                    contentDescription = description
                    selected = chosen
                }.then(
                    if (chosen) {
                        Modifier.border(4.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    } else {
                        Modifier
                    },
                ),
    ) {
        preview(item, Modifier.fillMaxSize())
        if (item.isVideo) {
            Tag(
                text = video,
                color = MaterialTheme.colorScheme.secondaryContainer,
                textColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
            )
        }
        if (chosen) {
            Tag(
                text = "✓",
                color = MaterialTheme.colorScheme.primary,
                textColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
            )
        }
        UploaderCaption(
            name = if (item.mine) null else item.uploader,
            removed = item.uploaderRemoved,
            label = label,
            modifier = Modifier.align(Alignment.BottomStart),
        )
    }
}

/** Beschreibung des Fotos im Vollbild. Die Zeile darunter („von dir“) taugt dafür nicht: „Bild von von dir“. */
@Composable
internal fun guestImageDescription(item: MediaItem): String {
    if (item.mine) return stringResource(R.string.space_guest_image_mine)
    if (item.fromHost) return stringResource(R.string.space_guest_image_host)
    val name = item.uploader?.takeIf { it.isNotBlank() }
    return stringResource(
        R.string.space_media_detail_image,
        when {
            name == null -> stringResource(R.string.space_running_media_unknown)
            item.uploaderRemoved -> stringResource(R.string.space_running_media_uploader_removed, name)
            else -> name
        },
    )
}

@Composable
private fun uploaderText(item: MediaItem): String {
    val name = item.uploader?.takeIf { it.isNotBlank() }
    return when {
        item.mine -> stringResource(R.string.space_guest_from_me)
        item.fromHost -> stringResource(R.string.space_guest_from_host)
        name == null -> stringResource(R.string.space_running_media_unknown)
        item.uploaderRemoved -> stringResource(R.string.space_running_media_uploader_removed, name)
        else -> stringResource(R.string.space_media_from, name)
    }
}

@Composable
private fun TransferList(
    transfers: List<Transfer>,
    actions: GuestSpaceActions,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
            transfers.forEach { TransferRow(it, actions) }
            if (transfers.none { it.active }) {
                TextButton(onClick = actions.onClearFinished) {
                    Text(stringResource(R.string.space_guest_transfers_clear))
                }
            }
        }
    }
}

@Composable
private fun TransferRow(
    transfer: Transfer,
    actions: GuestSpaceActions,
) {
    val upload = transfer.kind == TransferKind.UPLOAD
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = transfer.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = transferStatusText(transfer),
            style = MaterialTheme.typography.bodySmall,
            color =
                if (transfer.status == TransferStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
        )
        if (transfer.status == TransferStatus.RUNNING && !transfer.preparing && transfer.total > 0) {
            LinearProgressIndicator(
                progress = { (transfer.done.toFloat() / transfer.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        Row {
            if (transfer.active) {
                val description = stringResource(R.string.space_guest_cancel_transfer, transfer.name)
                // Rückt an die Stelle von „Erneut versuchen“.
                TextButton(
                    onClick = rememberTapGuard(transfer.id) { actions.onCancel(transfer.id) },
                    modifier = Modifier.semantics { contentDescription = description },
                ) { Text(stringResource(R.string.space_cancel)) }
            }
            if (transfer.status == TransferStatus.FAILED) {
                val location =
                    upload &&
                        (
                            transfer.problem == TransferProblem.LOCATION ||
                                transfer.problem == TransferProblem.LOCATION_UNSENT
                        )
                TextButton(onClick = { actions.onRetry(transfer.id, location) }) {
                    Text(
                        stringResource(
                            if (location) R.string.space_guest_send_with_location else R.string.space_join_retry,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun transferStatusText(transfer: Transfer): String {
    val context = LocalContext.current
    val upload = transfer.kind == TransferKind.UPLOAD
    return when (transfer.status) {
        TransferStatus.WAITING -> {
            stringResource(
                if (upload) R.string.space_guest_waiting_upload else R.string.space_guest_waiting_download,
            )
        }

        TransferStatus.RUNNING -> {
            if (transfer.preparing) return stringResource(R.string.space_guest_preparing)
            stringResource(
                if (upload) R.string.space_guest_uploading else R.string.space_guest_downloading,
                Formatter.formatShortFileSize(context, transfer.done),
                Formatter.formatShortFileSize(context, transfer.total),
            )
        }

        TransferStatus.DONE -> {
            stringResource(
                when {
                    !upload -> R.string.space_guest_saved
                    transfer.duplicate -> R.string.space_guest_duplicate
                    else -> R.string.space_guest_uploaded
                },
            )
        }

        TransferStatus.CANCELLED -> {
            stringResource(R.string.space_guest_cancelled)
        }

        TransferStatus.FAILED -> {
            stringResource(problemText(transfer.problem ?: TransferProblem.FAILED))
        }
    }
}

private fun problemText(problem: TransferProblem): Int =
    when (problem) {
        TransferProblem.STORAGE_FULL -> R.string.space_guest_problem_full
        TransferProblem.HOST_DEVICE_FULL -> R.string.space_guest_problem_host_full
        TransferProblem.TOO_LARGE -> R.string.space_guest_problem_large
        TransferProblem.UNSUPPORTED -> R.string.space_guest_problem_unsupported
        TransferProblem.LOCATION -> R.string.space_guest_problem_location
        TransferProblem.LOCATION_UNSENT -> R.string.space_guest_problem_location_unsent
        TransferProblem.SOURCE_UNREADABLE -> R.string.space_guest_problem_source
        TransferProblem.LOCAL_WRITE -> R.string.space_guest_problem_write
        TransferProblem.SIZE_MISMATCH -> R.string.space_guest_problem_size
        TransferProblem.GONE -> R.string.space_guest_problem_gone
        TransferProblem.ENDED -> R.string.space_join_end_space
        TransferProblem.FAILED -> R.string.space_guest_problem_failed
    }

@AndroidOptIn(UnstableApi::class)
@Composable
private fun GuestMediaDialog(
    item: MediaItem,
    content: () -> GuestContent?,
    original: suspend (MediaItem) -> File?,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    FullscreenDialog(onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.space_media_close)) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (item.isVideo) {
                    VideoPlayerDetail(key = item.id) {
                        val source = ProgressiveMediaSource.Factory(GuestDataSource.Factory(content))
                        setMediaSource(
                            source.createMediaSource(
                                androidx.media3.common.MediaItem
                                    .fromUri(guestMediaUri(item.id)),
                            ),
                        )
                    }
                } else {
                    GuestPhoto(item, original)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(uploaderText(item), color = MaterialTheme.colorScheme.onSurface)
            Text(
                text =
                    formatDate(item.createdAt) + " · " + Formatter.formatShortFileSize(context, item.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    onDownload()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.space_guest_download)) }
            if (item.mine) {
                OutlinedButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.space_guest_remove))
                }
            }
        }
    }
}

@Composable
private fun GuestPhoto(
    item: MediaItem,
    original: suspend (MediaItem) -> File?,
) {
    var loaded by remember(item.id) { mutableStateOf(false) }
    val load by rememberUpdatedState(original)
    val file by produceState<File?>(null, item.id) {
        value = load(item)
        loaded = true
    }
    val current = file
    when {
        current != null -> {
            ZoomableImage(current, contentDescription = guestImageDescription(item))
        }

        loaded -> {
            Text(
                text = stringResource(R.string.space_guest_photo_failed),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }

        else -> {
            CircularProgressIndicator()
        }
    }
}
