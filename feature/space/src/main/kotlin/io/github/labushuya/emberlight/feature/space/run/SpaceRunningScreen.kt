package io.github.labushuya.emberlight.feature.space.run

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.labushuya.emberlight.feature.space.ConfirmDialogProperties
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.feature.space.formatDate
import io.github.labushuya.emberlight.feature.space.formatGib
import io.github.labushuya.emberlight.feature.space.media.HostMediaItem
import io.github.labushuya.emberlight.feature.space.media.HostMediaUiState
import io.github.labushuya.emberlight.feature.space.media.HostMediaViewModel
import io.github.labushuya.emberlight.feature.space.media.MediaFilter
import io.github.labushuya.emberlight.feature.space.rememberTapGuard
import io.github.labushuya.emberlight.feature.space.setup.AndroidSetupEnvironment
import io.github.labushuya.emberlight.feature.space.setup.CheckKind
import io.github.labushuya.emberlight.feature.space.setup.SetupChecks
import io.github.labushuya.emberlight.feature.space.setup.SetupStore
import io.github.labushuya.emberlight.feature.space.upload.HostUploadUiState
import io.github.labushuya.emberlight.feature.space.upload.HostUploadViewModel
import io.github.labushuya.emberlight.share.network.HotspotFailure
import io.github.labushuya.emberlight.share.server.PendingJoin
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import io.github.labushuya.emberlight.share.space.participants.ParticipantInfo
import io.github.labushuya.emberlight.share.space.run.ExtendProblem
import io.github.labushuya.emberlight.share.space.run.PauseEvent
import io.github.labushuya.emberlight.share.space.run.StartProblem

/**
 * Gastgeber-Ansicht des laufenden Space. Die Hülle lädt den Zustand, der Inhalt zeigt ihn ([SpaceRunningContent]). Das
 * Ende geht nur nach Bestätigung.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpaceRunningScreen(
    id: String?,
    confirmEnd: Boolean,
    onBack: () -> Unit,
    onSetup: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenList: () -> Unit = {},
    viewModel: SpaceRunningViewModel = hiltViewModel(),
    uploadViewModel: HostUploadViewModel = hiltViewModel(),
    mediaViewModel: HostMediaViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val upload by uploadViewModel.state.collectAsStateWithLifecycle()
    val media by mediaViewModel.state.collectAsStateWithLifecycle()
    var showEndDialog by rememberSaveable { mutableStateOf(false) }
    var showExtendDialog by rememberSaveable { mutableStateOf(false) }
    // Nur das Beenden in dieser Ansicht führt danach zum Detail. Ein schon beendeter Space bleibt hier.
    var endRequested by rememberSaveable { mutableStateOf(false) }
    // Beim Bestätigen gemerkt: Bei „Sofort“ geht es nach dem Ende in die Liste, nicht ins Detail.
    var endedImmediately by rememberSaveable { mutableStateOf(false) }
    var extendProblem by remember { mutableStateOf<ExtendProblem?>(null) }
    var removing by remember { mutableStateOf<ParticipantInfo?>(null) }
    var rotating by rememberSaveable { mutableStateOf(false) }
    var openMediaId by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    // Nur Berechtigung und Standort zählen hier, die Nachfrage-Angabe spielt dafür keine Rolle.
    val setup = remember(context) { AndroidSetupEnvironment(context, SetupStore(context)) { false } }
    var returns by remember { mutableIntStateOf(0) }
    val missingForHotspot =
        remember(returns, state.hotspotFailure, state.runState) { SetupChecks.missingForHotspot(setup) }
    // Zurück aus der Einrichtung: neu prüfen. Fehlt nichts mehr, verschwindet die Meldung. Gestartet wird nichts.
    // Die Menge ist die, die beim letzten Zeigen galt: Nur was damals fehlte, kann hier erledigt sein.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.recheckHotspotSetup(setup, shownMissing = missingForHotspot)
        returns++
    }
    // Ein Tippen auf „Beenden“ in der Benachrichtigung öffnet nur die Bestätigung, nie das Ende selbst.
    LaunchedEffect(confirmEnd) {
        if (confirmEnd) showEndDialog = true
    }
    val currentOnOpenDetail by rememberUpdatedState(onOpenDetail)
    val currentOnOpenList by rememberUpdatedState(onOpenList)
    // Nach dem Beenden: Frist führt ins Detail, „Sofort“ in die Liste. Ist der Space schon gelöscht, geht es auch in die Liste,
    // damit die Ansicht nicht hängt. „Noch nicht geladen“ löst nichts aus.
    LaunchedEffect(state.record?.status, state.loaded) {
        if (!endRequested || !state.loaded) return@LaunchedEffect
        val record = state.record
        if (record != null && !endedOpensDetail(endRequested, record.status)) return@LaunchedEffect
        endRequested = false
        when {
            record == null || endedImmediately -> currentOnOpenList()
            else -> currentOnOpenDetail(record.id.value)
        }
    }
    // Die Medienansicht folgt dem Space, der gerade angezeigt wird (auch ohne Kennung aus der Benachrichtigung).
    val spaceId = state.record?.id
    LaunchedEffect(spaceId) {
        spaceId?.let(mediaViewModel::show)
    }
    val pickMedia =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            val space = spaceId ?: return@rememberLauncherForActivityResult
            uploadViewModel.enqueue(space, uris.map { it.toString() })
        }
    val canUpload = state.record?.status == SpaceStatus.ACTIVE && state.runState is RunState.Running
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {},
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
        SpaceRunningContent(
            state = state,
            onEnd = { showEndDialog = true },
            onCancelStart = viewModel::cancelStart,
            onAcknowledgePause = viewModel::acknowledgePauses,
            onResume = viewModel::resume,
            onSetup = {
                state.record
                    ?.id
                    ?.value
                    ?.let(onSetup)
            },
            onRemoveRequest = { removing = it },
            onRotateRequest = { rotating = true },
            onAcknowledgeInvite = viewModel::acknowledgeInvite,
            upload = upload,
            media = media,
            onPickMedia =
                if (canUpload) {
                    { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                } else {
                    null
                },
            onUploadCancel = uploadViewModel::cancel,
            onMediaFilter = mediaViewModel::setFilter,
            onMediaOpen = { openMediaId = it.id },
            onExtend = { showExtendDialog = true },
            onRestartHotspot = viewModel::restartHotspot,
            onStartAgain = viewModel::startAgain,
            onAdmit = viewModel::admit,
            onReject = viewModel::reject,
            missingForHotspot = missingForHotspot,
            modifier = Modifier.padding(padding),
        )
    }
    val currentEnd = state.record?.expiresAt
    if (showExtendDialog && currentEnd != null) {
        ExtendDialog(
            currentEndsAtMillis = currentEnd,
            problem = extendProblem,
            onChoose = { choice ->
                // Gilt die Wahl, schließt der Dialog. Sonst bleibt er offen und sagt den Grund.
                val problem = viewModel.extend(choice)
                extendProblem = problem
                if (problem == null) showExtendDialog = false
            },
            onDismiss = {
                showExtendDialog = false
                extendProblem = null
            },
        )
    }
    // Endet der Space während der Dialog offen ist, gibt es nichts mehr zu verlängern.
    LaunchedEffect(state.record?.status) {
        if (state.record?.status != SpaceStatus.ACTIVE) {
            showExtendDialog = false
            extendProblem = null
        }
    }
    upload.locationQuestion?.let { name ->
        LocationQuestionDialog(
            fileName = name,
            onKeep = { uploadViewModel.answerLocation(true) },
            onSkip = { uploadViewModel.answerLocation(false) },
        )
    }
    openMediaId?.let { mediaId ->
        media.items.firstOrNull { it.id == mediaId }?.let { item ->
            HostMediaDetail(
                item = item,
                loadDetail = { mediaViewModel.detailOf(mediaId) },
                // Entfernen gilt bis zum Ende, auch in einer Pause. Nach dem Ende bleibt die Ansicht nur lesbar (ADR 0019).
                editable = state.record?.status == SpaceStatus.ACTIVE,
                onDelete = {
                    mediaViewModel.delete(mediaId)
                    openMediaId = null
                },
                onDismiss = { openMediaId = null },
            )
        }
    }
    removing?.let { target ->
        RemoveParticipantDialog(
            participant = target,
            onConfirm = { deleteUploads, newInvite ->
                viewModel.removeGuest(target, deleteUploads, newInvite)
                removing = null
            },
            onDismiss = { removing = null },
        )
    }
    if (rotating) {
        RotateInviteDialog(
            onConfirm = {
                viewModel.rotateInvite()
                rotating = false
            },
            onDismiss = { rotating = false },
        )
    }
    if (showEndDialog) {
        AlertDialog(
            onDismissRequest = { showEndDialog = false },
            properties = ConfirmDialogProperties,
            title = { Text(stringResource(R.string.space_running_end_title)) },
            text = { EndDialogText(sofort = state.record?.settings?.retentionDays == 0) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEndDialog = false
                        endedImmediately = state.record?.settings?.retentionDays == 0
                        endRequested = true
                        viewModel.end()
                    },
                ) { Text(stringResource(R.string.space_running_end_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showEndDialog = false }) { Text(stringResource(R.string.space_cancel)) }
            },
        )
    }
}

/**
 * Inhalt des laufenden Space ohne Zustand. Die Goldens rufen diesen Teil direkt auf. [upload] und [media] sind die Zustände
 * des Gastgeber-Uploads und der Medienansicht (Paket 3.5c). [onPickMedia] ist `null`, wenn gerade nicht hochgeladen werden
 * darf. Dann fehlt der Knopf.
 */
@Composable
internal fun SpaceRunningContent(
    state: SpaceRunningUiState,
    onEnd: () -> Unit,
    onAcknowledgePause: () -> Unit,
    onSetup: () -> Unit,
    onResume: () -> Unit,
    onRemoveRequest: (ParticipantInfo) -> Unit,
    onRotateRequest: () -> Unit,
    onAcknowledgeInvite: () -> Unit,
    onUploadCancel: () -> Unit,
    onMediaFilter: (MediaFilter) -> Unit,
    onMediaOpen: (HostMediaItem) -> Unit,
    onExtend: () -> Unit,
    onCancelStart: () -> Unit,
    modifier: Modifier = Modifier,
    upload: HostUploadUiState = HostUploadUiState(),
    media: HostMediaUiState = HostMediaUiState(),
    onPickMedia: (() -> Unit)? = null,
    onRestartHotspot: () -> Unit = {},
    onStartAgain: () -> Unit = {},
    onAdmit: (PendingJoin) -> Unit = {},
    onReject: (PendingJoin) -> Unit = {},
    missingForHotspot: Set<CheckKind> = emptySet(),
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val record = state.record
        if (!state.loaded) return@Surface
        if (record == null) {
            Text(
                text = stringResource(R.string.space_running_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            return@Surface
        }
        val running = record.status == SpaceStatus.ACTIVE
        val starting = (state.runState as? RunState.Starting)?.spaceId == record.id
        // Der Start ist ausgelöst, der Dienst hat ihn noch nicht übernommen: weder beenden noch abbrechen.
        val handover = state.startPending && state.runState is RunState.Idle && !state.startQueued
        Column(Modifier.fillMaxSize()) {
            // Wartende Gäste stehen fest oben, auch wenn die Ansicht darunter gescrollt ist (ADR 0031).
            if (state.requests.isNotEmpty() && state.runState is RunState.Running) {
                JoinRequestsSection(
                    requests = state.requests,
                    full = state.requestsFull,
                    onAdmit = onAdmit,
                    onReject = onReject,
                    onRotate = onRotateRequest.takeIf { state.repeatedRejections },
                )
            }
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
            ) {
                Text(
                    text = record.settings.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = statusLine(record, state),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))

                // Der Hotspot-Start kann lange dauern. Der Abbruch steht oben, damit er ohne Scrollen erreichbar ist.
                if (starting) {
                    // Rückt an die Stelle von „Space starten“: Der zweite Tipp eines Doppeltipps darf nicht abbrechen.
                    OutlinedButton(
                        onClick = rememberTapGuard(action = onCancelStart),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.space_running_cancel_queued))
                    }
                    Spacer(Modifier.height(16.dp))
                }

                if (state.startQueued && state.runState !is RunState.Running) {
                    QueuedStartCard(seconds = SpaceServerService.closeGraceSeconds)
                    Spacer(Modifier.height(16.dp))
                }

                // Ein gescheiterter oder abgebrochener Start lässt den Entwurf zurück. Von hier startet man erneut.
                if (record.status == SpaceStatus.DRAFT) {
                    val failure = state.hotspotFailure
                    if (failure != null) {
                        HotspotFailedCard(failure = failure, onRetry = onStartAgain, missing = missingForHotspot)
                    } else if (!starting) {
                        // Nach „Start abbrechen“ steht hier wieder „Space starten“.
                        Button(
                            onClick = rememberTapGuard(action = onStartAgain),
                            enabled = !state.startPending,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.space_detail_start))
                        }
                    }
                    failureTextRes(state.resumeFailure)?.let {
                        Text(
                            text = stringResource(it),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    return@Column
                }

                if (state.interrupted) {
                    state.hotspotFailure?.let { HotspotFailureText(it, missingForHotspot) }
                    InterruptedCard(
                        failure = state.resumeFailure,
                        onResume = onResume,
                        // Ohne Berechtigung oder Standort hilft nur die Einrichtung, etwa bei einem Space aus einer früheren Version.
                        onSetup = onSetup.takeIf { state.hotspotFailure == HotspotFailure.PERMISSION_DENIED },
                    )
                    Spacer(Modifier.height(16.dp))
                }

                state.pause?.let { pause ->
                    PauseBanner(pause = pause, onSetup = onSetup, onAcknowledge = onAcknowledgePause)
                    Spacer(Modifier.height(16.dp))
                }

                val paused = state.runState as? RunState.Paused
                if (paused != null) {
                    HotspotLostCard(
                        failure = paused.hotspotFailure,
                        onRestart = onRestartHotspot,
                        onSetup = onSetup.takeIf { paused.hotspotFailure == HotspotFailure.PERMISSION_DENIED },
                        missing = missingForHotspot,
                    )
                    Spacer(Modifier.height(16.dp))
                }

                val address = (state.runState as? RunState.Running)
                if (address != null) {
                    val link = state.invite
                    if (link != null) {
                        HotspotInviteSection(
                            link = link,
                            restarted = address.hotspotRestarted,
                            addressChanged = state.addressChanged,
                            inviteRenewed = state.inviteRenewed,
                            onRotate = onRotateRequest,
                            onAcknowledgeInvite = onAcknowledgeInvite,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.space_invite_unavailable),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    ParticipantsSection(
                        participants = state.participants,
                        absent = state.absent,
                        onRemove = onRemoveRequest,
                    )
                    Spacer(Modifier.height(16.dp))
                }

                Text(
                    text = stringResource(R.string.space_running_storage_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text =
                        stringResource(
                            R.string.space_running_storage_value,
                            stringResource(R.string.space_storage_gib, formatGib(state.usedBytes)),
                            stringResource(R.string.space_storage_gib, formatGib(record.settings.storageLimitBytes)),
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { state.usedPercent / PERCENT_SCALE },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.storageWarning) {
                    Text(
                        text = stringResource(R.string.space_running_storage_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(24.dp))

                Text(
                    text = stringResource(R.string.space_running_media_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                if (onPickMedia != null) {
                    HostUploadAddRow(onAdd = onPickMedia)
                    Spacer(Modifier.height(8.dp))
                }
                if (upload.items.isNotEmpty()) {
                    HostUploadSection(state = upload, onCancel = onUploadCancel)
                    Spacer(Modifier.height(12.dp))
                }
                HostMediaSection(state = media, onFilter = onMediaFilter, onOpen = onMediaOpen)
                Spacer(Modifier.height(24.dp))

                // Verlängern gilt nur für einen aktiven Space, nicht im Nachlauf. Der Nachlauf hat den Status „beendet“ (Paket 3.6a).
                if (record.status == SpaceStatus.ACTIVE && record.expiresAt != null) {
                    OutlinedButton(
                        onClick = onExtend,
                        enabled = !state.startQueued,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.space_running_extend))
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (state.startQueued && state.runState !is RunState.Running) {
                    // Der Start wartet im Nachlauf: Es gibt nichts zu beenden, der wartende Start lässt sich aber abbrechen (ADR 0017).
                    OutlinedButton(
                        onClick = rememberTapGuard(action = onCancelStart),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.space_running_cancel_queued))
                    }
                } else if (running && !starting && !handover) {
                    OutlinedButton(
                        onClick = onEnd,
                        modifier = Modifier.fillMaxWidth(),
                        colors =
                            androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                    ) {
                        Text(stringResource(R.string.space_running_end))
                    }
                } else if (record.status == SpaceStatus.ENDED) {
                    Text(
                        text = stringResource(R.string.space_running_ended_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PauseBanner(
    pause: PauseEvent,
    onSetup: () -> Unit,
    onAcknowledge: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.space_running_pause_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = stringResource(R.string.space_running_pause_text, minutesOf(pause.durationMillis)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.height(8.dp))
            Row {
                OutlinedButton(
                    onClick = onSetup,
                    colors =
                        androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSecondaryContainer),
                ) { Text(stringResource(R.string.space_running_pause_setup)) }
                Spacer(Modifier.height(0.dp))
                TextButton(onClick = onAcknowledge) { Text(stringResource(R.string.space_running_pause_ack)) }
            }
        }
    }
}

/**
 * Hinweis, solange der Start im Nachlauf des vorigen Space wartet (ADR 0017, Nachtrag 21.10.2026). Verschwindet, sobald der
 * Server läuft. Die Ankündigung ist höflich (Polite), damit Vorlesegeräte sie einmal ansagen.
 */
@Composable
private fun QueuedStartCard(seconds: Int) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = pluralStringResource(R.plurals.space_running_start_queued, seconds, seconds),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/**
 * Hinweis, wenn der Lauf unterbrochen ist (ADR 0017). „Fortsetzen“ startet den Dienst aus der sichtbaren Oberfläche neu.
 * Scheitert das, bleibt der Space aktiv, und der Grund steht hier.
 */
@Composable
private fun InterruptedCard(
    failure: StartOutcome?,
    onResume: () -> Unit,
    onSetup: (() -> Unit)?,
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.space_interrupted_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.space_interrupted_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            failureTextRes(failure)?.let { res ->
                Text(
                    text = stringResource(res),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onResume) { Text(stringResource(R.string.space_interrupted_resume)) }
            if (onSetup != null) {
                TextButton(onClick = onSetup) { Text(stringResource(R.string.space_running_pause_setup)) }
            }
        }
    }
}

/** Text zum Scheitern von Start oder Fortsetzen, dieselben Texte wie in der Einrichtung. */
private fun failureTextRes(failure: StartOutcome?): Int? =
    when (failure) {
        null, StartOutcome.Started -> {
            null
        }

        StartOutcome.ServiceRefused -> {
            R.string.space_setup_error_service
        }

        StartOutcome.GuestActive -> {
            R.string.space_setup_error_guest
        }

        is StartOutcome.Refused -> {
            when (failure.problem) {
                StartProblem.ANOTHER_ACTIVE -> R.string.space_setup_error_another_active
                StartProblem.STORAGE_ABOVE_FREE -> R.string.space_setup_error_storage
                StartProblem.END_IN_PAST -> R.string.space_setup_error_end_past
                StartProblem.NOT_A_DRAFT -> R.string.space_setup_error_not_draft
                StartProblem.NOT_FOUND -> R.string.space_setup_error_not_found
            }
        }
    }

/**
 * Ob nach dem Beenden das Detail des Space öffnet: nur, wenn in dieser Ansicht beendet wurde und der Space jetzt beendet ist.
 * Dort stehen Löschdatum, „In Galerie übernehmen“ und „Jetzt löschen“.
 */
internal fun endedOpensDetail(
    endRequested: Boolean,
    status: SpaceStatus?,
): Boolean = endRequested && status == SpaceStatus.ENDED

@Composable
private fun statusLine(
    record: SpaceRecord,
    state: SpaceRunningUiState,
): String =
    when {
        record.status == SpaceStatus.ENDED -> {
            stringResource(R.string.space_running_status_ended, formatDate(record.endedAt ?: record.updatedAt))
        }

        state.interrupted -> {
            stringResource(R.string.space_running_status_interrupted)
        }

        state.startQueued && state.runState !is RunState.Running -> {
            stringResource(R.string.space_running_status_queued)
        }

        state.runState is RunState.Starting ||
            (state.startPending && record.status == SpaceStatus.ACTIVE && state.runState is RunState.Idle) -> {
            stringResource(R.string.space_running_status_starting_hotspot)
        }

        record.status == SpaceStatus.DRAFT -> {
            stringResource(R.string.space_running_status_not_started)
        }

        state.runState is RunState.Paused -> {
            stringResource(R.string.space_running_status_paused)
        }

        else -> {
            val expires = record.expiresAt
            if (expires != null) {
                stringResource(R.string.space_running_status_running, remainingText(expires - state.nowMillis))
            } else {
                stringResource(R.string.space_detail_summary)
            }
        }
    }

/**
 * Text des Beenden-Dialogs (Paket 3.5a-3): Folgen für Gäste, dazu was Gäste ohne offene Seite sehen. Eigene Funktion,
 * damit die Goldens dieselben Zeilen zeigen wie die App.
 */
@Composable
internal fun EndDialogText(sofort: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.space_running_end_text))
        Text(stringResource(R.string.space_running_end_notice))
        // Bei „Sofort löschen“ (ADR 0021) löscht das Beenden alle Medien gleich: das muss vor dem Bestätigen klar sein.
        if (sofort) {
            Text(
                text = stringResource(R.string.space_running_end_sofort),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun remainingText(millis: Long): String {
    val minutes = millis / MILLIS_PER_MINUTE
    return when {
        millis < MILLIS_PER_MINUTE -> {
            stringResource(R.string.space_running_remaining_under_minute)
        }

        minutes < MINUTES_PER_HOUR -> {
            stringResource(R.string.space_running_remaining_m, minutes)
        }

        else -> {
            stringResource(
                R.string.space_running_remaining_hm,
                minutes / MINUTES_PER_HOUR,
                minutes % MINUTES_PER_HOUR,
            )
        }
    }
}

private fun minutesOf(millis: Long): Long = (millis + MILLIS_PER_MINUTE / 2) / MILLIS_PER_MINUTE

private const val MILLIS_PER_MINUTE = 60_000L
private const val MINUTES_PER_HOUR = 60L
private const val PERCENT_SCALE = 100f
