package io.github.labushuya.emberlight.feature.space.guest

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.GuestTransfers
import io.github.labushuya.emberlight.share.client.Preparation
import io.github.labushuya.emberlight.share.client.SpaceClient
import io.github.labushuya.emberlight.share.client.Transfer
import io.github.labushuya.emberlight.share.client.TransferStatus
import io.github.labushuya.emberlight.share.space.ContentInspector
import io.github.labushuya.emberlight.share.space.location.LocationScrubResult
import io.github.labushuya.emberlight.share.space.location.LocationScrubber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * Quellen, wie sie nach der Auswahl vorliegen: `content://` mit und ohne wahlfreien Zugriff, Dateien. Echter Client, Antwort
 * des Gastgebers als Fake (wie [GuestUploadLocationWireTest]).
 */
@RunWith(RobolectricTestRunner::class)
class GuestUploadSourceWireTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val host = FakeHostNetwork()

    /** Die Warteschlange der laufenden Prüfung, damit Anbieter und Strom sie abbrechen können. */
    private var active: GuestTransfers? = null

    private fun client() = SpaceClient(host, "10.0.0.1", 4_000, "0".repeat(64), "token")

    private fun file(
        name: String,
        bytes: ByteArray,
    ): File = File(context.cacheDir, name).apply { writeBytes(bytes) }

    private fun copies() =
        File(context.cacheDir, "guest-upload")
            .listFiles()
            .orEmpty()
            .toList()

    /** Ein Anbieter braucht einen Kontext, sonst scheitert schon der Zugriff auf die Adresse. */
    private fun register(
        authority: String,
        provider: ContentProvider,
    ) {
        provider.attachInfo(context, ProviderInfo().apply { this.authority = authority })
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    /** Anbieter mit wahlfreiem Zugriff auf [file]. [onOpen] läuft bei jedem Öffnen. */
    private fun seekable(
        authority: String,
        file: File,
        onOpen: () -> Unit,
    ): Uri {
        register(authority, SeekableProvider(file, onOpen))
        return Uri.parse("content://$authority/clip")
    }

    /** Nur ein Strom, ohne wahlfreien Zugriff. [onEnd] läuft, wenn der Strom am Ende ankommt. */
    private fun streamOnly(
        authority: String,
        bytes: ByteArray,
        onEnd: () -> Unit,
    ): Uri {
        val uri = Uri.parse("content://$authority/clip")
        register(authority, NameOnlyProvider("clip.mp4", bytes.size.toLong()))
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { EndingStream(bytes, onEnd) }
        return uri
    }

    /** Was der Gastgeber aus dem Original machte, um es mit dem Gast zu vergleichen. */
    private fun scrubbedByHost(bytes: ByteArray): ByteArray {
        val file = file("host-copy.mp4", bytes)
        val format = checkNotNull(ContentInspector.identify(bytes.copyOf(ContentInspector.HEAD_BYTES)))
        assertTrue(LocationScrubber.scrub(file, format, "") is LocationScrubResult.Clean)
        return file.readBytes()
    }

    /** Stellt die Quellen in eine Warteschlange und führt [steps] auf demselben Thread aus. */
    private fun send(
        uris: List<Uri>,
        steps: suspend GuestTransfers.() -> Unit,
    ) = runBlocking {
        val content = MutableStateFlow<GuestContent?>(client())
        val scope = CoroutineScope(coroutineContext + Job())
        val transfers = GuestTransfers(scope, content, retryPauseMillis = 10)
        active = transfers
        transfers.upload(uris.map { checkNotNull(uploadSourceOf(context, it)) })
        transfers.steps()
        scope.cancel()
        active = null
    }

    /** Wartet, bis die Liste [predicate] erfüllt. */
    private suspend fun GuestTransfers.until(predicate: (List<Transfer>) -> Boolean): List<Transfer> =
        withTimeout(30_000) { transfers.first(predicate) }

    /** Bricht den ersten Eintrag ab, so wie der Gast es tut. */
    private fun cancelFirst() {
        val transfers = active ?: return
        transfers.cancel(
            transfers.transfers.value
                .first()
                .id,
        )
    }

    @Test
    fun aSeekableContentSourceWithoutLocationIsCheckedInPlaceAndSentWithoutACopy() {
        val original = LocationSamples.videoWithoutLocation()
        var opened = 0
        val uri = seekable("seekable.test", file("seekable.mp4", original)) { opened++ }
        var copiesWhileSending = -1
        host.afterChunk = { copiesWhileSending = copies().size }

        send(listOf(uri)) {
            until { it.single().status == TransferStatus.DONE }
        }

        // Der Anbieter wurde gefragt, also lief die Prüfung über ihn und nicht über eine Kopie.
        assertTrue(opened > 0)
        assertEquals(0, copiesWhileSending)
        assertArrayEquals(original, host.completed.single())
        assertTrue(copies().isEmpty())
    }

    /** Der Abbruch fällt in die Prüfung: Die dritte Öffnung ist die Prüfung (Kopf, Dateiname, Prüfung). */
    @Test
    fun aCancelWhileInspectingEndsTheEntryWithoutACopyAndTheNextOneGoes() {
        val location = LocationSamples.videoWithLocation()
        val other = LocationSamples.videoWithoutLocation()
        var opened = 0
        val first =
            seekable("inspect.test", file("inspect.mp4", location)) {
                opened++
                if (opened == INSPECTING_OPEN) cancelFirst()
            }
        val second = Uri.fromFile(file("clip.mp4", other))

        send(listOf(first, second)) {
            val cancelled = until { it.first().status == TransferStatus.CANCELLED }.first()
            assertEquals(TransferStatus.CANCELLED, cancelled.status)
            until { it.last().status == TransferStatus.DONE }
        }

        // Der abgebrochene Eintrag hat nichts angekündigt: Nur der zweite Eintrag kommt beim Gastgeber an.
        assertEquals(other.size.toLong(), host.offers.single().first)
        assertArrayEquals(other, host.completed.single())
        assertTrue(copies().isEmpty())
    }

    /** Der Abbruch fällt ans Ende des Kopierens, also in das Entfernen: Die Kopie muss verschwinden. */
    @Test
    fun aCancelWhileRemovingTheLocationEndsTheEntryWithoutACopyAndTheNextOneGoes() {
        val location = LocationSamples.videoWithLocation()
        val other = LocationSamples.videoWithoutLocation()
        val first = streamOnly("removing.test", location) { cancelFirst() }
        val second = Uri.fromFile(file("clip.mp4", other))

        send(listOf(first, second)) {
            val cancelled = until { it.first().status == TransferStatus.CANCELLED }.first()
            assertEquals(TransferStatus.CANCELLED, cancelled.status)
            until { it.last().status == TransferStatus.DONE }
        }

        assertArrayEquals(other, host.completed.single())
        assertTrue(host.completed.none { it.contentEquals(location) })
        assertTrue(copies().isEmpty())
    }

    /** Die Bereinigung macht die Datei kürzer: Gesendet werden Größe und Fingerprint der bereinigten Fassung. */
    @Test
    fun aRemovalThatShortensTheFileSendsTheSizeAndChecksumOfTheCleanedCopy() {
        // Anhang hinter dem letzten Box: Die Bereinigung schneidet ihn ab, die Datei wird kürzer.
        val original = LocationSamples.videoWithLocation() + ByteArray(ATTACHMENT_BYTES) { (it * 7).toByte() }
        // content:// mit festem Namen. Bei file:// wäre der Name das letzte Pfadsegment des Uri: Unter Robolectric auf Windows
        // ist das der volle lokale Temp-Pfad (Backslashes), auf Android und Linux nur der Dateiname.
        val uri = streamOnly("shorten.test", original) {}

        send(listOf(uri)) {
            until { it.single().status == TransferStatus.DONE }
        }

        val cleaned = scrubbedByHost(original)
        assertTrue(cleaned.size < original.size)
        assertEquals(CLEANED_BYTES, cleaned.size)
        // Angekündigt wurde, was die Vorbereitung für die bereinigte Kopie festgelegt hat.
        val prepared =
            runBlocking { checkNotNull(uploadSourceOf(context, uri)).prepare!!.invoke() } as Preparation.Copy
        assertEquals("clip.mp4", prepared.source.name)
        assertEquals(cleaned.size.toLong(), prepared.source.size)
        assertEquals(prepared.source.size to prepared.source.fingerprint, host.offers.single())
        // Fester Wert: CRC32("clip.mp4/3145798") und CRC32 des Kopfes (64 KiB) der bereinigten Fassung, extern nachgerechnet.
        assertEquals(CLEANED_BYTES.toLong() to CLEANED_FINGERPRINT, host.offers.single())
        prepared.discard()
        // Der Gastgeber prüft die Prüfsumme der empfangenen Bytes. Angekommen ist genau die bereinigte Fassung.
        assertArrayEquals(cleaned, host.completed.single())
    }

    private class SeekableProvider(
        private val file: File,
        private val onOpen: () -> Unit,
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor =
            MatrixCursor(arrayOf<String>(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any>("clip.mp4", file.length()))
            }

        override fun openAssetFile(
            uri: Uri,
            mode: String,
        ): AssetFileDescriptor {
            onOpen()
            return AssetFileDescriptor(
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
                0,
                file.length(),
            )
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0
    }

    /** Nennt Name und Größe, bietet aber keinen wahlfreien Zugriff. */
    private class NameOnlyProvider(
        private val name: String,
        private val size: Long,
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor =
            MatrixCursor(arrayOf<String>(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any>(name, size))
            }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0
    }

    /** Ein Strom, der [onEnd] beim ersten Ende auslöst. */
    private class EndingStream(
        bytes: ByteArray,
        private val onEnd: () -> Unit,
    ) : InputStream() {
        private val delegate = ByteArrayInputStream(bytes)

        override fun read(): Int = delegate.read().also { if (it < 0) onEnd() }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int = delegate.read(buffer, offset, length).also { if (it < 0) onEnd() }
    }

    private companion object {
        /** Öffnungen: 1 Kopf beim Anlegen, 2 Kopf der Vorbereitung, 3 Prüfung am Original. */
        const val INSPECTING_OPEN = 3
        const val ATTACHMENT_BYTES = 201

        /** Größe der bereinigten Fassung bei [ATTACHMENT_BYTES]. */
        const val CLEANED_BYTES = 3_145_798

        /** CRC32("clip.mp4/3145798") und CRC32 des Kopfes der bereinigten Fassung (extern nachgerechnet). */
        const val CLEANED_FINGERPRINT = "6e5f9e8c-a20ce4f1"
    }
}
