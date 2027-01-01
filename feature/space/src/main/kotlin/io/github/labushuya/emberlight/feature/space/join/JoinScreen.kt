package io.github.labushuya.emberlight.feature.space.join

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.labushuya.emberlight.feature.space.ConfirmDialogProperties
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.feature.space.formatDate
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceScreen
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceViewModel
import io.github.labushuya.emberlight.feature.space.rememberTapGuard
import io.github.labushuya.emberlight.share.client.GuestEnd
import io.github.labushuya.emberlight.share.client.GuestProblem
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.space.participants.ParticipantName

private const val LAST_SDK_DIALOG_EVERY_TIME = 29
private const val SDK_LOCAL_NETWORK = 37
private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
private const val MILLIS = 1_000L
private const val NAME_MAX_CHARS = 40

/** Aktionen des Beitritts, zusammengefasst für den Inhalt ohne Zustand. */
internal data class JoinActions(
    val onJoin: (ScanResult.Invitation, String) -> Unit = { _, _ -> },
    val onDiscard: () -> Unit = {},
    val onScanAgain: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onLeave: () -> Unit = {},
    val onAcknowledge: () -> Unit = {},
    val onBack: () -> Unit = {},
)

/** Beitritt als Gast: Kamera, Vorschau, Verbinden, Warten, im Space. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JoinScreen(
    onBack: () -> Unit,
    onFinish: () -> Unit = onBack,
    viewModel: JoinViewModel = hiltViewModel(),
    spaceViewModel: @Composable () -> GuestSpaceViewModel = { hiltViewModel() },
) {
    val page by viewModel.page.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Solange diese Ansicht zu sehen ist, fragt die Sitzung häufiger beim Gastgeber nach.
    LifecycleResumeEffect(Unit) {
        viewModel.setVisible(true)
        onPauseOrDispose { viewModel.setVisible(false) }
    }
    val finish by rememberUpdatedState(onFinish)
    if (page == JoinPage.Closed) LaunchedEffect(Unit) { finish() }
    var pending by remember { mutableStateOf<Pair<ScanResult.Invitation, String>?>(null) }
    var localNetworkDenied by rememberSaveable { mutableStateOf(false) }
    val localNetwork =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            localNetworkDenied = !granted
            val waiting = pending
            pending = null
            if (granted && waiting != null) viewModel.join(waiting.first, waiting.second)
        }
    // Der Stand der Kamera-Frage gehört zu diesem Öffnen des Scanners. Im [CameraStep] ginge er bei jedem Wechsel
    // der Seite verloren, etwa nach „Abbrechen“, und die Frage käme erneut.
    var cameraAsked by rememberSaveable { mutableStateOf(false) }
    var cameraDenied by rememberSaveable { mutableStateOf(false) }
    val actions =
        JoinActions(
            onJoin = { invitation, name ->
                if (needsLocalNetwork(context)) {
                    pending = invitation to name
                    localNetwork.launch(LOCAL_NETWORK)
                } else {
                    viewModel.join(invitation, name)
                }
            },
            onDiscard = {
                viewModel.discardScan()
                onBack()
            },
            onScanAgain = viewModel::scanAgain,
            onRetry = viewModel::retry,
            onCancel = viewModel::cancel,
            onLeave = viewModel::leave,
            onAcknowledge = viewModel::acknowledge,
            onBack = onBack,
        )
    val joined = (page as? JoinPage.Session)?.state is GuestState.Joined
    if (joined) {
        GuestSpaceScreen(
            onBack = onBack,
            onLeave = viewModel::leave,
            viewModel = spaceViewModel(),
        )
        return
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.space_join)) },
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
        JoinContent(
            page = page,
            actions = actions,
            sdk = Build.VERSION.SDK_INT,
            initialName = viewModel.lastName,
            localNetworkDenied = localNetworkDenied,
            scanner = {
                CameraStep(
                    asked = cameraAsked,
                    denied = cameraDenied,
                    onAsk = { cameraAsked = true },
                    onAnswer = { cameraDenied = !it },
                    onResult = viewModel::scanned,
                )
            },
            modifier = Modifier.padding(padding),
        )
    }
}

@SuppressLint("InlinedApi")
private fun needsLocalNetwork(context: Context): Boolean =
    Build.VERSION.SDK_INT >= SDK_LOCAL_NETWORK &&
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

/**
 * Kamera-Berechtigung erst hier, beim Scannen. Von selbst wird nur einmal gefragt ([asked]), danach steht der Hinweis
 * mit den Knöpfen da.
 */
@Composable
private fun CameraStep(
    asked: Boolean,
    denied: Boolean,
    onAsk: () -> Unit,
    onAnswer: (Boolean) -> Unit,
    onResult: (String) -> Unit,
) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(cameraGranted(context)) }
    var failed by remember { mutableStateOf(false) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            granted = it
            onAnswer(it)
        }
    // Der Effekt überlebt Neuzeichnungen. Er muss den heutigen Stand lesen, nicht den vom ersten Aufbau.
    val askedNow by rememberUpdatedState(asked)
    val markAsked by rememberUpdatedState(onAsk)
    // Nach der Rückkehr aus den Einstellungen neu prüfen.
    LifecycleResumeEffect(Unit) {
        granted = cameraGranted(context)
        if (!granted && !askedNow) {
            markAsked()
            permission.launch(Manifest.permission.CAMERA)
        }
        onPauseOrDispose {}
    }
    when {
        !granted -> {
            CameraPermissionContent(
                denied = denied,
                onAllow = { permission.launch(Manifest.permission.CAMERA) },
                onSettings = { openAppSettings(context) },
            )
        }

        failed -> {
            Message(stringResource(R.string.space_join_camera_failed))
        }

        else -> {
            ScannerContent {
                val description = stringResource(R.string.space_join_scan_description)
                QrScanner(
                    onResult = onResult,
                    onUnavailable = { failed = true },
                    modifier = Modifier.fillMaxSize().semantics { contentDescription = description },
                )
            }
        }
    }
}

private fun cameraGranted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun openAppSettings(context: Context) {
    val intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    try {
        context.startActivity(intent)
    } catch (missing: ActivityNotFoundException) {
        // Ohne Einstellungsseite bleibt die Erklärung stehen.
    }
}

@Composable
internal fun CameraPermissionContent(
    denied: Boolean,
    onAllow: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Message(
            stringResource(
                if (denied) R.string.space_join_camera_denied else R.string.space_join_camera_text,
            ),
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAllow, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.space_join_camera_allow))
        }
        if (denied) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.space_join_camera_settings))
            }
        }
    }
}

@Composable
internal fun ScannerContent(camera: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Message(stringResource(R.string.space_join_scan_hint))
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().aspectRatio(1f)) { camera() }
    }
}

/** Inhalt ohne Zustand. Die Goldens rufen ihn direkt auf, mit [scanner] als Platzhalter. */
@Composable
internal fun JoinContent(
    page: JoinPage,
    actions: JoinActions,
    sdk: Int,
    initialName: String,
    modifier: Modifier = Modifier,
    localNetworkDenied: Boolean = false,
    scanner: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (page) {
            JoinPage.Loading -> {
                CircularProgressIndicator()
            }

            JoinPage.Closed -> {}

            JoinPage.Scanner -> {
                scanner()
            }

            is JoinPage.Preview -> {
                PreviewContent(page.invitation, actions, sdk, initialName, localNetworkDenied)
            }

            is JoinPage.Problem -> {
                Message(stringResource(scanProblemText(page.result)), error = true)
                Spacer(Modifier.height(16.dp))
                Primary(R.string.space_join_scan_again, actions.onScanAgain)
            }

            JoinPage.HostActive -> {
                Message(stringResource(R.string.space_join_host_active), error = true)
                Spacer(Modifier.height(16.dp))
                Primary(R.string.space_join_ok, actions.onBack)
            }

            is JoinPage.Session -> {
                SessionContent(page.state, actions, sdk)
            }
        }
    }
}

@Composable
private fun ColumnScope.PreviewContent(
    invitation: ScanResult.Invitation,
    actions: JoinActions,
    sdk: Int,
    initialName: String,
    localNetworkDenied: Boolean,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    Title(invitation.target.spaceName)
    Text(
        text = stringResource(R.string.space_join_until, formatDate(invitation.endsAtEpochSeconds * MILLIS)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))
    // Dieselbe Regel wie beim Gastgeber, damit er den Namen nicht erst nach dem WLAN-Aufbau ablehnt.
    val checked = ParticipantName.normalize(name)
    val problem =
        when ((checked as? ParticipantName.Result.Invalid)?.reason) {
            ParticipantName.Reason.TOO_LONG -> R.string.space_join_name_too_long
            ParticipantName.Reason.FORBIDDEN_CHARACTER -> R.string.space_join_name_forbidden
            ParticipantName.Reason.RESERVED -> R.string.space_join_name_reserved
            ParticipantName.Reason.EMPTY, null -> null
        }
    val supporting: (@Composable () -> Unit)? = problem?.let { { Text(stringResource(it)) } }
    OutlinedTextField(
        value = name,
        onValueChange = { name = it.take(NAME_MAX_CHARS) },
        isError = problem != null,
        supportingText = supporting,
        label = { Text(stringResource(R.string.space_join_name)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Message(stringResource(R.string.space_join_dialog_hint))
    if (sdk <= LAST_SDK_DIALOG_EVERY_TIME) Message(stringResource(R.string.space_join_dialog_again))
    if (localNetworkDenied) Message(stringResource(R.string.space_join_local_network_denied), error = true)
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { actions.onJoin(invitation, name) },
        enabled = checked is ParticipantName.Result.Valid,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.space_join_action))
    }
    Spacer(Modifier.height(8.dp))
    Secondary(R.string.space_cancel, actions.onDiscard)
}

@Composable
private fun ColumnScope.SessionContent(
    state: GuestState,
    actions: JoinActions,
    sdk: Int,
) {
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    when (state) {
        GuestState.Idle -> {}

        is GuestState.Connecting -> {
            Progress(stringResource(R.string.space_join_connecting, state.spaceName))
            Message(stringResource(R.string.space_join_dialog_hint))
            if (sdk <= LAST_SDK_DIALOG_EVERY_TIME) Message(stringResource(R.string.space_join_dialog_again))
            Spacer(Modifier.height(16.dp))
            // Kann an der Stelle von „Beitreten“ oder „Erneut versuchen“ erscheinen.
            Secondary(R.string.space_cancel, rememberTapGuard(action = actions.onCancel))
        }

        is GuestState.Waiting -> {
            Title(state.spaceName)
            Progress(stringResource(R.string.space_join_waiting))
            if (state.full) Message(stringResource(R.string.space_join_full), error = true)
            Spacer(Modifier.height(16.dp))
            Secondary(R.string.space_cancel, rememberTapGuard(action = actions.onCancel))
        }

        // Die Ansicht des Space ist ein eigener Bildschirm ([GuestSpaceScreen]).
        is GuestState.Joined -> {}

        is GuestState.Reconnecting -> {
            Title(state.spaceName)
            // Auf Android 10 zeigt Android gleich ein Fenster zum Verbinden. Der Text dazu ersetzt den Hinweis darunter.
            val androidWindow = sdk <= LAST_SDK_DIALOG_EVERY_TIME && !state.wifiOff && !state.waiting
            Progress(
                stringResource(
                    when {
                        state.wifiOff -> R.string.space_join_lost_wifi_off
                        state.waiting -> R.string.space_join_lost_waiting
                        androidWindow -> R.string.space_join_lost_dialog
                        else -> R.string.space_join_lost
                    },
                ),
            )
            if (sdk <= LAST_SDK_DIALOG_EVERY_TIME && !androidWindow) {
                Message(stringResource(R.string.space_join_dialog_hint))
            }
            Spacer(Modifier.height(16.dp))
            // In den langen Pausen nicht warten müssen: Meist war nur die Verbindung weg.
            if (state.waiting) {
                Primary(R.string.space_join_retry, actions.onRetry)
                Spacer(Modifier.height(8.dp))
            }
            if (state.admitted) {
                // Nach einem Neustart des Hotspots hilft nur der neue Code, ohne auf die Versuche zu warten.
                Secondary(R.string.space_join_scan_again, actions.onScanAgain)
                Spacer(Modifier.height(8.dp))
                Secondary(R.string.space_join_leave) { confirmLeave = true }
            } else {
                Secondary(R.string.space_cancel, actions.onCancel)
            }
        }

        is GuestState.Failed -> {
            Title(state.spaceName)
            // Auf Android 10 liegt das Fenster zum Verbinden oft noch offen: Der Text sagt, es zuerst zu schließen.
            val lostWindow = sdk <= LAST_SDK_DIALOG_EVERY_TIME && state.problem == GuestProblem.CONNECTION_LOST
            val problem = if (lostWindow) R.string.space_join_problem_lost_dialog else problemText(state.problem)
            Message(stringResource(problem), error = true)
            Spacer(Modifier.height(16.dp))
            if (state.canRetry) {
                Primary(R.string.space_join_retry, actions.onRetry)
                Spacer(Modifier.height(8.dp))
            }
            Secondary(R.string.space_join_scan_again, actions.onScanAgain)
            Spacer(Modifier.height(8.dp))
            if (state.admitted) {
                Secondary(R.string.space_join_leave) { confirmLeave = true }
            } else {
                Secondary(R.string.space_cancel, actions.onCancel)
            }
        }

        is GuestState.Ended -> {
            Title(state.spaceName)
            Message(stringResource(endText(state.reason)), error = true)
            Spacer(Modifier.height(16.dp))
            Primary(R.string.space_join_ok, actions.onAcknowledge)
        }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            properties = ConfirmDialogProperties,
            title = { Text(stringResource(R.string.space_join_leave_title)) },
            text = { Text(stringResource(R.string.space_join_leave_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        actions.onLeave()
                    },
                ) { Text(stringResource(R.string.space_join_leave)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.space_cancel)) }
            },
        )
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).semantics { heading() },
    )
}

@Composable
private fun Message(
    text: String,
    error: Boolean = false,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Progress(text: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Message(text)
    }
}

@Composable
private fun Primary(
    label: Int,
    onClick: () -> Unit,
) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
}

@Composable
private fun Secondary(
    label: Int,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
}

private fun scanProblemText(result: ScanResult): Int =
    when (result) {
        ScanResult.Legacy -> R.string.space_join_code_legacy
        ScanResult.UpdateRequired -> R.string.space_join_code_update
        ScanResult.Broken -> R.string.space_join_code_broken
        ScanResult.Expired -> R.string.space_join_code_expired
        ScanResult.Foreign, is ScanResult.Invitation -> R.string.space_join_code_foreign
    }

internal fun problemText(problem: GuestProblem): Int =
    when (problem) {
        GuestProblem.WIFI_OFF -> R.string.space_join_problem_wifi_off
        GuestProblem.WIFI_REFUSED -> R.string.space_join_problem_refused
        GuestProblem.HOST_UNREACHABLE -> R.string.space_join_problem_unreachable
        GuestProblem.CONNECTION_LOST -> R.string.space_join_problem_lost
        GuestProblem.SCAN_AGAIN -> R.string.space_join_problem_scan_again
    }

internal fun endText(reason: GuestEnd): Int =
    when (reason) {
        GuestEnd.REJECTED -> R.string.space_join_end_rejected
        GuestEnd.REMOVED -> R.string.space_join_end_removed
        GuestEnd.SPACE_ENDED -> R.string.space_join_end_space
        GuestEnd.REQUEST_EXPIRED -> R.string.space_join_end_expired
        GuestEnd.REQUEST_WITHDRAWN -> R.string.space_join_end_withdrawn
        GuestEnd.CODE_INVALID -> R.string.space_join_end_code
        GuestEnd.NAME_INVALID -> R.string.space_join_end_name
        GuestEnd.TOO_MANY -> R.string.space_join_end_busy
        GuestEnd.WRONG_KEY -> R.string.space_join_end_key
        GuestEnd.WPA3_UNSUPPORTED -> R.string.space_join_end_wpa3
        GuestEnd.HOST_ACTIVE -> R.string.space_join_host_active
    }
