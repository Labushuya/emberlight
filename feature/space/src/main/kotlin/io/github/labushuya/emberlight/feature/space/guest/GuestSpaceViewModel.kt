package io.github.labushuya.emberlight.feature.space.guest

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.SpaceInfo
import io.github.labushuya.emberlight.share.client.Transfer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import javax.inject.Inject

/** Die Medienliste, wie der Gastgeber sie nennt. [loaded] ist `false`, solange es noch keine Antwort gibt. */
data class GuestMediaList(
    val items: List<MediaItem> = emptyList(),
    val loaded: Boolean = false,
    val failed: Boolean = false,
)

/** Alles, was die Ansicht des fremden Space zeigt. */
data class GuestSpaceUi(
    val spaceName: String = "",
    val media: GuestMediaList = GuestMediaList(),
    val selection: Set<String> = emptySet(),
    val transfers: List<Transfer> = emptyList(),
    val remainingSeconds: Long? = null,
    /** Der Gast hat bemerkt, dass seine App angehalten war (ADR 0033, Nachtrag Pausenhinweis). */
    val pauseNotice: Boolean = false,
)

/** Einmalige Meldung nach einer Aktion. */
data class GuestNotice(
    val unreadable: Int = 0,
    val alreadySaved: Int = 0,
    val notRemoved: Int = 0,
)

private const val PREVIEW_PENDING = "pending"
private const val PENDING_RELOAD_MILLIS = 3_000L
private const val PENDING_RELOADS = 40
private const val RETRY_MILLIS = 5_000L
private const val MAX_ITEMS = 5_000

/**
 * Lädt die Liste, sobald sich beim Gastgeber etwas ändert (`revision`), und erneut, solange Vorschauen noch entstehen.
 * Gelesen wird nur, solange jemand zusieht: Der Aufrufer sammelt nur, wenn die Ansicht offen ist. [beforeListing] läuft
 * vor jeder Anfrage, sein Ergebnis bekommt die Kennungen, wenn die Antwort vollständig ist.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun guestMedia(
    content: Flow<GuestContent?>,
    info: Flow<SpaceInfo?>,
    beforeListing: () -> (Set<String>) -> Unit = { {} },
): Flow<GuestMediaList> {
    var last = GuestMediaList()
    return combine(content, info.map { it?.revision }.distinctUntilChanged(), ::Pair)
        .transformLatest { (client, revision) ->
            // Vor der ersten Auskunft ist es ein neuer Beitritt: Nichts von früher zeigen.
            if (revision == null) {
                last = GuestMediaList()
                emit(last)
            }
            if (client == null) return@transformLatest
            var reloads = 0
            while (true) {
                val items =
                    try {
                        val listed = beforeListing()
                        val (all, complete) = allMedia(client)
                        if (complete) listed(all.mapTo(HashSet()) { it.id })
                        all
                    } catch (lost: IOException) {
                        null
                    } catch (unreadable: IllegalArgumentException) {
                        null
                    }
                last = items?.let { GuestMediaList(it, loaded = true) } ?: last.copy(failed = true)
                emit(last)
                val again =
                    when {
                        items == null -> RETRY_MILLIS

                        // Vorschauen entstehen beim Gastgeber nacheinander, ohne neuen Stand der Liste.
                        items.any { it.previewState == null || it.previewState == PREVIEW_PENDING } &&
                            ++reloads <= PENDING_RELOADS -> PENDING_RELOAD_MILLIS

                        else -> return@transformLatest
                    }
                delay(again)
            }
        }.onStart { emit(last) }
}

/** Alle Medien und ob die Liste bis zum Ende gelesen wurde. */
private suspend fun allMedia(client: GuestContent): Pair<List<MediaItem>, Boolean> {
    // Jede Kennung nur einmal: Die Liste nutzt sie als Schlüssel, doppelte brächen die Ansicht ab.
    val items = LinkedHashMap<String, MediaItem>()
    var cursor: String? = null
    do {
        val before = items.size
        val page = client.media(cursor)
        page.items.forEach { items.putIfAbsent(it.id, it) }
        cursor = page.nextCursor
        // Eine Seite ohne Neues beendet das Blättern, auch wenn ein weiterer Cursor kommt.
    } while (cursor != null && items.size > before && items.size < MAX_ITEMS)
    return items.values.toList() to (cursor == null)
}

@HiltViewModel
class GuestSpaceViewModel
    @Inject
    constructor(
        private val runtime: GuestRuntime,
    ) : ViewModel() {
        private val selection = MutableStateFlow<Set<String>>(emptySet())
        private val mutableNotice = MutableStateFlow<GuestNotice?>(null)

        /** Selbst zurückgezogen: sofort ausgeblendet, nicht erst mit dem nächsten Stand der Liste. */
        private val removed = MutableStateFlow<Set<String>>(emptySet())
        val notice: StateFlow<GuestNotice?> = mutableNotice.asStateFlow()

        val state: StateFlow<GuestSpaceUi> =
            combine(
                combine(runtime.session.state, runtime.session.info, runtime.session.pauseNotice, ::Triple),
                guestMedia(runtime.session.content, runtime.session.info, runtime.transfers::reconcileUploads)
                    .combine(removed) { list, gone -> list.copy(items = list.items.filterNot { it.id in gone }) },
                selection,
                runtime.transfers.transfers,
            ) { (session, info, paused), media, selected, transfers ->
                GuestSpaceUi(
                    spaceName = (session as? GuestState.Joined)?.spaceName.orEmpty(),
                    media = media,
                    selection = selected.intersect(media.items.map { it.id }.toSet()),
                    transfers = transfers,
                    remainingSeconds = info?.remainingSeconds,
                    pauseNotice = paused,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), GuestSpaceUi())

        fun toggle(id: String) = selection.update { if (id in it) it - id else it + id }

        fun clearSelection() {
            selection.value = emptySet()
        }

        fun upload(uris: List<Uri>) {
            if (uris.isEmpty()) return
            viewModelScope.launch {
                val unreadable = runtime.upload(uris)
                if (unreadable > 0) mutableNotice.value = GuestNotice(unreadable = unreadable)
            }
        }

        fun download(ids: Set<String>) {
            val saved =
                runtime.download(
                    state.value.media.items
                        .filter { it.id in ids },
                )
            if (saved > 0) mutableNotice.value = GuestNotice(alreadySaved = saved)
            clearSelection()
        }

        /** Zieht die eigenen unter [ids] zurück. Die Ansicht hat vorher nachgefragt. */
        fun remove(ids: Set<String>) {
            val items =
                state.value.media.items
                    .filter { it.id in ids && it.mine }
            clearSelection()
            if (items.isEmpty()) return
            viewModelScope.launch {
                val gone = runtime.remove(items)
                removed.update { it + gone }
                if (gone.size < items.size) mutableNotice.value = GuestNotice(notRemoved = items.size - gone.size)
            }
        }

        fun noticeShown() {
            mutableNotice.value = null
        }

        /** Der Hinweis zur Pause ist geschlossen. */
        fun closePauseNotice() = runtime.session.closePauseNotice()

        fun cancel(id: Long) = runtime.transfers.cancel(id)

        fun retry(
            id: Long,
            keepLocation: Boolean,
        ) = runtime.transfers.retry(id, keepLocation)

        fun clearFinished() = runtime.transfers.clearFinished()

        suspend fun preview(id: String): File? =
            runtime.session.content.value
                ?.let { load { runtime.cache.preview(it, id) } }

        suspend fun original(item: MediaItem): File? =
            runtime.session.content.value
                ?.let { load { runtime.cache.original(it, item) } }

        fun content(): GuestContent? = runtime.session.content.value

        private suspend fun load(block: suspend () -> File?): File? =
            try {
                block()
            } catch (unreadable: IllegalArgumentException) {
                null
            }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
