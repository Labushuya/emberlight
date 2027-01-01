package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.GuestTrace
import io.github.labushuya.emberlight.share.client.GuestTransfers
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.UploadSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Ob der Gast im Space ist. Die Rückkehr nach einer Unterbrechung zählt dazu. */
internal val GuestState.inSpace: Boolean
    get() = this is GuestState.Joined || (this is GuestState.Reconnecting && admitted)

/** Startet den Vordergrunddienst. `false`, wenn Android das gerade nicht erlaubt. */
fun interface GuestServiceStarter {
    fun start(): Boolean
}

internal class AndroidGuestServiceStarter(
    private val context: Context,
) : GuestServiceStarter {
    override fun start(): Boolean =
        try {
            ContextCompat.startForegroundService(context, Intent(context, GuestService::class.java))
            true
        } catch (refused: IllegalStateException) {
            // Aus dem Hintergrund nicht erlaubt: beim nächsten Vordergrund noch einmal.
            false
        } catch (refused: SecurityException) {
            false
        }
}

/**
 * Was zum Aufenthalt als Gast gehört: Übertragungen, Zwischenspeicher und Dienst. Alles folgt dem Zustand der
 * [GuestSession] und endet mit dem Space.
 */
@Singleton
class GuestRuntime internal constructor(
    private val context: Context,
    val session: GuestSession,
    val cache: GuestMediaCache,
    val downloads: GuestDownloads,
    private val service: GuestServiceStarter,
    private val scope: CoroutineScope,
    trace: GuestTrace = GuestTrace(recording = false),
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        session: GuestSession,
        cache: GuestMediaCache,
        downloads: GuestDownloads,
        trace: GuestTrace,
    ) : this(
        context,
        session,
        cache,
        downloads,
        AndroidGuestServiceStarter(context),
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        trace,
    )

    val transfers =
        GuestTransfers(
            scope,
            session.content,
            space = { session.spaceId },
            // Nur mit dem Debug-Einstieg aufgezeichnet, ohne Dateinamen.
            onPrepared = { millis, bytes -> trace.record("vorbereitung dauer=${millis}ms groesse=$bytes") },
        )

    init {
        // Aus einem früheren Prozess gibt es nichts mehr zu zeigen.
        cache.clear()
        UploadPreparation.directoryOf(context).deleteRecursively()
        scope.launch { withContext(Dispatchers.IO) { downloads.removeAbandoned() } }
        scope.launch {
            // Ein neuer Scan kann in einen anderen Space führen: Nichts vom vorigen bleibt liegen.
            var space: String? = null
            session.content.filterNotNull().collect {
                if (space != null && space != session.spaceId) cache.clear()
                space = session.spaceId
            }
        }
        scope.launch {
            session.state.collect { state ->
                if (state is GuestState.Ended || state is GuestState.Idle) {
                    transfers.reset()
                    cache.clear()
                }
            }
        }
        scope.launch {
            combine(session.state.map { it.inSpace }.distinctUntilChanged(), session.inForeground, ::Pair)
                .collect { (inSpace, _) -> if (inSpace && !GuestService.running) service.start() }
        }
    }

    /**
     * Beendet alles, was dem Aufenthalt folgt. Die App braucht das nie. Tests warten auf das Ergebnis, damit nichts in
     * den nächsten Test desselben Prozesses hineinläuft.
     */
    fun shutdown(): Job = scope.coroutineContext.job.also { it.cancel() }

    /** Nur was der Nutzer ausgewählt hat. Liefert die Zahl der Dateien, die sich nicht lesen ließen. */
    suspend fun upload(uris: List<Uri>): Int {
        val selectedFor = session.spaceId
        val sources: List<UploadSource?> = withContext(Dispatchers.IO) { uris.map { uploadSourceOf(context, it) } }
        // Während des Lesens verlassen, beendet oder woanders beigetreten: Die Auswahl verfällt.
        val state = session.state.value
        if (session.spaceId != selectedFor || state is GuestState.Idle || state is GuestState.Ended) return 0
        transfers.upload(sources.filterNotNull())
        return sources.count { it == null }
    }

    /**
     * Zieht die eigenen unter [items] aus dem Space zurück, fremde bleiben unangetastet. Liefert die Kennungen, die
     * danach nicht mehr im Space sind. Deren Uploads verlassen die Liste.
     */
    suspend fun remove(items: List<MediaItem>): Set<String> {
        val content = session.content.value ?: return emptySet()
        return items
            .filter { it.mine }
            .mapNotNullTo(mutableSetOf()) { item ->
                try {
                    content.remove(item.id)
                    item.id
                } catch (failed: IOException) {
                    null
                } catch (invalid: IllegalArgumentException) {
                    null
                }
            }.also { transfers.forgetUploads(it) }
    }

    /** Liefert die Zahl der Medien, die schon in der Galerie liegen und nicht noch einmal geladen werden. */
    fun download(items: List<MediaItem>): Int {
        val state = session.state.value as? GuestState.Joined ?: return 0
        val spaceId = session.spaceId ?: return 0
        val (present, fresh) = items.partition { downloads.isDownloaded(spaceId, it.id) }
        transfers.download(fresh.map { it to downloads.target(spaceId, state.spaceName, it) })
        return present.size
    }
}
