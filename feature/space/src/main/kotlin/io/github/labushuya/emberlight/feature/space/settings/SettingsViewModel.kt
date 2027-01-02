package io.github.labushuya.emberlight.feature.space.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.labushuya.emberlight.feature.space.export.SpaceExportQueue
import io.github.labushuya.emberlight.feature.space.guest.GuestMediaCache
import io.github.labushuya.emberlight.feature.space.guest.GuestRuntime
import io.github.labushuya.emberlight.feature.space.guest.UploadPreparation
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Ergebnis einer Abfrage: noch offen, fehlgeschlagen oder da. */
internal sealed interface Load<out T> {
    data object Loading : Load<Nothing>

    data object Failed : Load<Nothing>

    data class Ready<T>(
        val value: T,
    ) : Load<T>
}

/** Stand des Aufräumens, getrennt von der Anzeige der Werte. */
internal sealed interface CleanupPhase {
    data object Idle : CleanupPhase

    data object Running : CleanupPhase

    data class Blocked(
        val reason: CleanupBlock,
    ) : CleanupPhase

    data class Done(
        val removed: Int,
        val failed: Int,
    ) : CleanupPhase

    data object Failed : CleanupPhase
}

internal data class SettingsUiState(
    val app: Load<AppStorage> = Load.Loading,
    val spaces: Load<List<SpaceStorageRow>> = Load.Loading,
    val leftovers: Load<LeftoverSummary> = Load.Loading,
    /** Grund der Sperre des Aufräumens. `null` heißt: frei, sofern die Abfrage gelang. */
    val block: Load<CleanupBlock?> = Load.Loading,
    val cleanup: CleanupPhase = CleanupPhase.Idle,
)

/**
 * Speicher-Übersicht der Einstellungen (ADR 0035). Liest die Belegung der App, der Spaces und der Reste. Jede Abfrage steht
 * für sich: scheitert eine, zeigt nur deren Zeile einen Fehler. [refresh] rechnet alles neu, etwa beim Zurückkehren.
 */
@HiltViewModel
internal class SettingsViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: SpacesDatabase,
        private val guest: GuestRuntime,
    ) : ViewModel() {
        private val cleaner =
            LeftoverCleaner(
                guestSpaceDir = GuestMediaCache.directoryOf(context),
                guestUploadDir = UploadPreparation.directoryOf(context),
                selectionLeftovers = { SpaceExportQueue.leftovers(context) },
                removeSelectionLeftovers = { SpaceExportQueue.removeLeftovers(context) },
                blockedBy = { blockedBy() },
            )

        private val mutableState = MutableStateFlow(SettingsUiState())
        val state: StateFlow<SettingsUiState> = mutableState.asStateFlow()

        fun refresh() {
            viewModelScope.launch {
                mutableState.update {
                    it.copy(app = Load.Loading, spaces = Load.Loading, leftovers = Load.Loading, block = Load.Loading)
                }
                val app = loadOrFailed { readAppStorage(context) }
                val spaces = loadOrFailed { spaceStorageRows(database) }
                val leftovers = loadOrFailed { cleaner.summary() }
                val block = loadOrFailed { cleaner.blockReason() }
                mutableState.update {
                    it.copy(app = app, spaces = spaces, leftovers = leftovers, block = block)
                }
            }
        }

        /** Löscht die Reste. Die Sperre gilt erneut direkt vor dem Löschen. Danach wird neu gezählt. */
        fun clean() {
            if (mutableState.value.cleanup is CleanupPhase.Running) return
            viewModelScope.launch {
                mutableState.update { it.copy(cleanup = CleanupPhase.Running) }
                val phase =
                    try {
                        when (val result = cleaner.clean()) {
                            is CleanResult.Blocked -> CleanupPhase.Blocked(result.reason)
                            is CleanResult.Done -> CleanupPhase.Done(result.removed, result.failed)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        CleanupPhase.Failed
                    }
                mutableState.update { it.copy(cleanup = phase) }
                refresh()
            }
        }

        private suspend fun blockedBy(): CleanupBlock? =
            when {
                guest.session.state.value.busy -> CleanupBlock.GUEST_SESSION

                guest.transfers.transfers.value
                    .any { it.active } -> CleanupBlock.TRANSFER

                SpaceExportQueue.hasLiveWork(context) -> CleanupBlock.EXPORT

                else -> null
            }
    }

/**
 * Führt eine Abfrage im Hintergrund aus. Jeder Fehler wird zur Zeile „Fehler“, nie zu einem Absturz. Nur der Abbruch der
 * Coroutine reicht weiter.
 */
internal suspend fun <T> loadOrFailed(query: suspend () -> T): Load<T> =
    try {
        Load.Ready(withContext(Dispatchers.IO) { query() })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Load.Failed
    }
