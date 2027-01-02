package io.github.labushuya.emberlight.feature.space

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.labushuya.emberlight.share.space.guest.GuestAccessStore
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.retention.RetentionRules
import java.io.File
import io.github.labushuya.emberlight.core.design.R as DesignR

/**
 * Ab dieser Breite des Inhalts stehen Liste und Detail nebeneinander (wie die Navigationsleiste der App, ADR 0002). Die App
 * braucht dieselbe Grenze, um Benachrichtigungen richtig zu öffnen.
 */
val SPACES_WIDE_LAYOUT_MIN_WIDTH = 600.dp

/** Testmarke für die Liste. Die Oberflächentests suchen darüber die Karten. */
internal const val SPACES_LIST_TAG = "spaces-list"

/**
 * Spaces-Liste mit Zustand. Auf dem Handy öffnet Antippen das Detail als eigenes Ziel. Ab 600 dp Breite steht das
 * Detail neben der Liste. Der gewählte Space bleibt über Drehungen erhalten.
 */
@Composable
internal fun SpacesScreen(
    onStart: (String) -> Unit,
    onSetup: (String) -> Unit,
    onOpenRunning: (String) -> Unit,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onEdit: (String) -> Unit,
    onTemplate: (String) -> Unit,
    onExport: (String) -> Unit,
    modifier: Modifier = Modifier,
    onJoin: () -> Unit = {},
    /** Space, der auf großen Displays im Detail daneben stehen soll (Benachrichtigung). `null` heißt: der erste. */
    initialSelectedId: String? = null,
    viewModel: SpacesListViewModel = hiltViewModel(),
    detailViewModel: SpaceDetailViewModel = hiltViewModel(),
) {
    val spaces by viewModel.spaces.collectAsStateWithLifecycle()
    val detail by detailViewModel.state.collectAsStateWithLifecycle()
    val live by viewModel.live.collectAsStateWithLifecycle()
    val purgeFailed by detailViewModel.failure.collectAsStateWithLifecycle()
    val purgeRunning by detailViewModel.purgeInProgress.collectAsStateWithLifecycle()
    val problem by detailViewModel.problem.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val context = LocalContext.current
    var guestSpace by remember { mutableStateOf<String?>(null) }
    // Der Name ist nicht geheim, gelesen wird ohne Entschlüsseln.
    LifecycleResumeEffect(Unit) {
        guestSpace = GuestAccessStore.of(context).spaceName()
        onPauseOrDispose {}
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        DetailProblemEffect(problem = problem, onConsume = detailViewModel::consumeProblem, hostState = snackbarHost)
        val wide = maxWidth >= SPACES_WIDE_LAYOUT_MIN_WIDTH
        var selectedId by rememberSaveable { mutableStateOf(initialSelectedId) }
        LaunchedEffect(initialSelectedId) {
            if (initialSelectedId != null) selectedId = initialSelectedId
        }

        LaunchedEffect(wide, spaces) {
            // Auf großen Displays ist immer ein Space gewählt, solange es einen gibt.
            if (wide && spaces.none { it.id.value == selectedId }) selectedId = spaces.firstOrNull()?.id?.value
        }
        LaunchedEffect(selectedId, wide) {
            if (wide) detailViewModel.select(selectedId)
        }

        if (wide) {
            Row(modifier = Modifier.fillMaxSize()) {
                SpacesListContent(
                    spaces = spaces,
                    selectedId = selectedId,
                    live = live,
                    coverFile = viewModel::coverFile,
                    onSelect = { selectedId = it.id.value },
                    onCreate = onCreate,
                    onJoin = onJoin,
                    guestSpace = guestSpace,
                    deleting = deleting,
                    onRetryDelete = { viewModel.retryDelete(it.id) },
                    modifier = Modifier.weight(0.4f).fillMaxHeight(),
                )
                VerticalDivider(modifier = Modifier.fillMaxHeight())
                Column(modifier = Modifier.weight(0.6f).fillMaxHeight()) {
                    SpaceDetailPane(
                        state = detail,
                        live = live,
                        coverFile = detailViewModel::coverFile,
                        onEdit = onEdit,
                        onDelete = { detailViewModel.delete(onDone = {}) },
                        onChangeRetention = { days -> detailViewModel.changeRetention(days) },
                        onPurge = { detailViewModel.purge() },
                        purgeRunning = purgeRunning,
                        onTemplate = onTemplate,
                        onExport = onExport,
                        notificationsAllowed = detailViewModel.notificationsAllowed,
                        purgeFailed = purgeFailed,
                        confirmPurgeOnOpen = detailViewModel.confirmPurgeRequested,
                        onStart = onStart,
                        onSetup = onSetup,
                        onOpenRunning = onOpenRunning,
                    )
                }
            }
        } else {
            SpacesListContent(
                spaces = spaces,
                selectedId = null,
                live = live,
                coverFile = viewModel::coverFile,
                onSelect = { onOpen(it.id.value) },
                onCreate = onCreate,
                onJoin = onJoin,
                guestSpace = guestSpace,
                deleting = deleting,
                onRetryDelete = { viewModel.retryDelete(it.id) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        SnackbarHost(hostState = snackbarHost, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * Liste der Spaces ohne Zustand, damit Goldens und Tests sie direkt aufrufen können. Ohne Einträge erklärt der
 * Leerzustand, was ein Space ist, und bietet das Anlegen an.
 */
@Composable
internal fun SpacesListContent(
    spaces: List<SpaceRecord>,
    selectedId: String?,
    coverFile: (SpaceRecord) -> File?,
    onSelect: (SpaceRecord) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
    live: LiveRun = LiveRun(),
    onJoin: () -> Unit = {},
    /** Name des Space, in dem dieses Handy Gast ist. */
    guestSpace: String? = null,
    /** Kennungen der Löschungen, die gerade laufen. Ein Eintrag mit Rest, der hier fehlt, ist nicht vollständig gelöscht. */
    deleting: Set<String> = emptySet(),
    /** Erneutes Löschen eines Eintrags, der nicht vollständig gelöscht ist. */
    onRetryDelete: (SpaceRecord) -> Unit = {},
    /** Uhr für „heute“ im Löschdatum. Tests setzen eine feste Zeit. */
    nowMillis: () -> Long = System::currentTimeMillis,
) {
    val listState = rememberLazyListState()
    ShowNewEntry(spaces, listState, headerItems = if (guestSpace != null) 1 else 0)
    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            if (spaces.isNotEmpty()) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ListAction(R.drawable.ic_qr_scan, R.string.space_join, onJoin)
                    ListAction(R.drawable.ic_add, R.string.space_create, onCreate)
                }
            }
        },
    ) { padding ->
        if (spaces.isEmpty()) {
            SpacesEmptyState(
                onCreate = onCreate,
                onJoin = onJoin,
                guestSpace = guestSpace,
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(padding).testTag(SPACES_LIST_TAG),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 160.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (guestSpace != null) {
                    item { GuestCard(name = guestSpace, onOpen = onJoin) }
                }
                items(spaces, key = { it.id.value }) { record ->
                    SpaceCard(
                        record = record,
                        live = live,
                        coverFile = coverFile(record),
                        selected = record.id.value == selectedId,
                        onClick = { onSelect(record) },
                        deletingNow = record.id.value in deleting,
                        onRetryDelete = { onRetryDelete(record) },
                        nowMillis = nowMillis(),
                    )
                }
            }
        }
    }
}

/**
 * Die Liste hält ihre Position am obersten sichtbaren Eintrag fest, ein neuer Space davor bliebe also verborgen. Kommt ein
 * Eintrag dazu, scrollt sie zu ihm, auch nach der Rückkehr aus dem Formular. Sonst bleibt die Position.
 */
@Composable
private fun ShowNewEntry(
    spaces: List<SpaceRecord>,
    listState: LazyListState,
    headerItems: Int,
) {
    var known by rememberSaveable { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(spaces) {
        // Leer ist die Liste auch, bevor sie geladen ist. Der gemerkte Stand bleibt dann.
        if (spaces.isEmpty()) return@LaunchedEffect
        val ids = spaces.map { it.id.value }
        val before = known
        known = ids
        if (before == null) return@LaunchedEffect
        val added = ids.indexOfFirst { it !in before }
        // Beim ersten Eintrag ganz nach oben, damit auch die Gastkarte davor sichtbar bleibt.
        if (added >= 0) listState.scrollToItem(if (added == 0) 0 else added + headerItems)
    }
}

@Composable
private fun ListAction(
    icon: Int,
    label: Int,
    onClick: () -> Unit,
) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        // Material 3 entfernt den Text dieses Knopfs aus der Semantik, den Namen für Bedienhilfen trägt das Icon.
        icon = { Icon(painter = painterResource(icon), contentDescription = stringResource(label)) },
        text = { Text(stringResource(label)) },
    )
}

/** Hinweis, solange dieses Handy Gast in einem fremden Space ist. */
@Composable
private fun GuestCard(
    name: String,
    onOpen: () -> Unit,
) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.space_guest_banner, name),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = stringResource(R.string.space_guest_open),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

/** Leerzustand: Erklärung und die beiden Wege, anlegen oder beitreten. */
@Composable
private fun SpacesEmptyState(
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    guestSpace: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_groups_filled),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.space_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.space_empty_text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onCreate) {
            Text(stringResource(R.string.space_create))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onJoin) {
            Text(stringResource(R.string.space_join))
        }
        if (guestSpace != null) {
            Spacer(Modifier.height(16.dp))
            GuestCard(name = guestSpace, onOpen = onJoin)
        }
    }
}

/**
 * Hinweis und Knopf für einen Rest. Nicht vollständig gelöscht: Chip und „Nochmal löschen“, ein Tipp startet sofort. Läuft
 * die Löschung gerade, ist der Knopf gesperrt und zeigt „Wird gelöscht …“.
 */
@Composable
private fun LeftoverAction(
    deletingNow: Boolean,
    onRetry: () -> Unit,
) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        if (!deletingNow) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Text(
                    text = stringResource(R.string.space_retention_interrupted),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        OutlinedButton(
            onClick = onRetry,
            enabled = !deletingNow,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(
                text =
                    stringResource(
                        if (deletingNow) R.string.space_leftover_running else R.string.space_retention_retry,
                    ),
            )
        }
    }
}

/** Karte eines Space: Titelbild oder Farbe, Name, Status, Laufzeit und Speicherlimit. Antippen wählt den Space. */
@Composable
private fun SpaceCard(
    record: SpaceRecord,
    live: LiveRun,
    coverFile: File?,
    selected: Boolean,
    onClick: () -> Unit,
    deletingNow: Boolean,
    onRetryDelete: () -> Unit,
    nowMillis: Long,
) {
    val name = record.settings.name
    // Ein Rest ist ein Space mit `purging` oder im Zwischenzustand `DELETED`. Läuft seine Löschung in diesem Prozess, ist
    // sie nicht unterbrochen und bekommt keinen Hinweis.
    val leftover = record.purging || record.status == SpaceStatus.DELETED
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected },
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
            ),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverImage(
                file = coverFile,
                colorIndex = record.settings.colorIndex,
                contentDescription = stringResource(R.string.space_card_cover_description, name),
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusLabel(record, live),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.space_card_lifetime, lifetimeText(record.settings.lifetime)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.space_card_limit, limitText(record.settings.storageLimitBytes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Beendete Spaces zeigen das Löschdatum, sobald die Aufbewahrung läuft (Paket 3.6b, ADR 0021).
                if (record.status == SpaceStatus.ENDED && !record.purging) {
                    val until =
                        record.endedAt?.let {
                            RetentionRules.effectiveUntil(it, record.settings.retentionDays, record.retentionUntil)
                        }
                    if (until != null) {
                        Text(
                            text = deletionText(until, nowMillis),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (leftover) {
                    LeftoverAction(deletingNow = deletingNow, onRetry = onRetryDelete)
                }
            }
        }
    }
}
