package io.github.labushuya.emberlight.feature.space

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.labushuya.emberlight.feature.space.retention.RetentionReminders
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Liste aller Spaces, neueste zuerst. Der Zugriff auf die Liste prüft zuerst, ob Aufbewahrungen abgelaufen sind (Paket
 * 3.6c, ADR 0021). Sie werden dann gelöscht, bevor die Liste erscheint.
 */
@HiltViewModel
class SpacesListViewModel
    @Inject
    constructor(
        private val repository: SpaceRepository,
        private val retention: RetentionReminders,
    ) : ViewModel() {
        val spaces: StateFlow<List<SpaceRecord>> =
            repository
                .observeAll()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

        /** Kennungen der Löschungen, die in diesem Prozess gerade laufen. Ein Eintrag mit `purging` oder `DELETED`, der hier fehlt, ist nicht vollständig gelöscht. */
        val deleting: StateFlow<Set<String>> = retention.runningPurges

        /**
         * Löscht einen Eintrag erneut, der nicht vollständig gelöscht ist. Ohne Rückfrage, das Löschen ist schon bestätigt.
         * Scheitert es wieder, bleibt der Eintrag mit dem Hinweis stehen.
         */
        fun retryDelete(id: SpaceId) {
            if (id.value in deleting.value) return
            viewModelScope.launch {
                try {
                    retention.purge(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: Exception) {
                    // Der Eintrag bleibt mit „Nicht vollständig gelöscht“ stehen. Der nächste Start setzt ihn fort.
                }
            }
        }

        /** Stand des Betriebs, damit die Liste keinen Server behauptet, den es nicht gibt. */
        internal val live: StateFlow<LiveRun> =
            LiveRun.updates().stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                LiveRun.current(),
            )

        init {
            viewModelScope.launch { retention.checkNow(System.currentTimeMillis()) }
        }

        /** Titelbild eines Space für die Anzeige, oder `null`. Die Datei liegt im Space-Speicher. */
        fun coverFile(record: SpaceRecord): File? = record.coverSha256?.let { repository.coverFile(record.id, it) }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
