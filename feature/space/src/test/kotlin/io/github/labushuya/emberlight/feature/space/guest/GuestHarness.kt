package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.space.export.ExportFileMeta
import io.github.labushuya.emberlight.share.space.export.ExportHandle
import io.github.labushuya.emberlight.share.space.export.ExportSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.robolectric.Shadows
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration

/** Galerie im Test: merkt sich, was angelegt, sichtbar gemacht und verworfen wurde. */
internal class FakeSink : ExportSink {
    var free = Long.MAX_VALUE / 2
    val folders = mutableSetOf<String>()
    val files = mutableMapOf<String, ExportFileMeta>()
    val published = mutableListOf<String>()
    val discarded = mutableListOf<String>()
    private var next = 0

    override fun availableBytes() = free

    override suspend fun folderExists(folderName: String) = folderName in folders

    override suspend fun fileExists(
        folderName: String,
        fileName: String,
    ) = files.values.any { it.folderName == folderName && it.fileName == fileName }

    override suspend fun create(meta: ExportFileMeta): ExportHandle {
        val handle = ExportHandle("content://emberlight.test/${++next}", meta.fileName)
        files[handle.uri] = meta
        folders += meta.folderName
        return handle
    }

    override suspend fun openOutput(handle: ExportHandle): OutputStream = ByteArrayOutputStream()

    override suspend fun openInput(handle: ExportHandle): InputStream = ByteArrayInputStream(ByteArray(0))

    override suspend fun publish(handle: ExportHandle) {
        published += handle.uri
    }

    override suspend fun discard(handle: ExportHandle) {
        discarded += handle.uri
        files.remove(handle.uri)
    }
}

/** Ein Gast-Aufenthalt ohne Netz: Sitzung, Übertragungen und Zwischenspeicher wie in der App. */
internal class GuestHarness {
    val context: Context = ApplicationProvider.getApplicationContext()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val wifi = FakeGuestWifi()
    val links = FakeLinks()
    val vault = MemoryVault()
    val session = GuestSession(scope, wifi, links, vault, FreeRole, sdk = 34, elapsedMillis = { 0L })
    val cache = GuestMediaCache(context)
    val sink = FakeSink()
    val downloads = GuestDownloads(context, sink)

    /** Ob Android den Vordergrunddienst gerade erlaubt, und wie oft gefragt wurde. */
    var serviceAllowed = true
    var serviceStarts = 0

    val runtime by lazy {
        GuestRuntime(
            context,
            session,
            cache,
            downloads,
            {
                serviceStarts++
                serviceAllowed
            },
            scope,
        )
    }

    fun idle(seconds: Long = 1) = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    fun join() {
        session.join(TEST_TARGET, "Anna")
        idle()
    }

    fun close() = scope.cancel()
}
