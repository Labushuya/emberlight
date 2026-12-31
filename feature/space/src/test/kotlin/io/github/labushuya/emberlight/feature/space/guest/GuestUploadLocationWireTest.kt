package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.GuestTransfers
import io.github.labushuya.emberlight.share.client.SpaceClient
import io.github.labushuya.emberlight.share.client.Transfer
import io.github.labushuya.emberlight.share.client.TransferProblem
import io.github.labushuya.emberlight.share.client.TransferStatus
import io.github.labushuya.emberlight.share.space.ContentInspector
import io.github.labushuya.emberlight.share.space.location.LocationScrubResult
import io.github.labushuya.emberlight.share.space.location.LocationScrubber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Was beim Senden als Gast wirklich beim Gastgeber ankommt: echter Client, Quelle wie nach der Auswahl. */
@RunWith(RobolectricTestRunner::class)
class GuestUploadLocationWireTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val host = FakeHostNetwork()

    private fun client() = SpaceClient(host, "10.0.0.1", 4_000, "0".repeat(64), "token")

    private fun picked(bytes: ByteArray): File = File(context.cacheDir, "clip.mp4").apply { writeBytes(bytes) }

    private fun copies() =
        File(context.cacheDir, "guest-upload")
            .listFiles()
            .orEmpty()
            .toList()

    /** [steps] laufen auf demselben Thread wie die Warteschlange. */
    private fun send(
        file: File,
        steps: suspend (GuestTransfers, MutableStateFlow<GuestContent?>, suspend (TransferStatus) -> Transfer) -> Unit,
    ) = runBlocking {
        val content = MutableStateFlow<GuestContent?>(client())
        val scope = CoroutineScope(coroutineContext + Job())
        val transfers = GuestTransfers(scope, content, retryPauseMillis = 10)
        transfers.upload(listOf(checkNotNull(uploadSourceOf(context, Uri.fromFile(file)))))
        steps(transfers, content) { status ->
            withTimeout(30_000) { transfers.transfers.first { it.single().status == status } }.single()
        }
        scope.cancel()
    }

    /** Was der Gastgeber selbst aus dem Original machte. */
    private fun scrubbedByHost(bytes: ByteArray): ByteArray {
        val file = File(context.cacheDir, "host.mp4").apply { writeBytes(bytes) }
        val format = checkNotNull(ContentInspector.identify(bytes.copyOf(ContentInspector.HEAD_BYTES)))
        assertTrue(LocationScrubber.scrub(file, format, "") is LocationScrubResult.Clean)
        return file.readBytes()
    }

    private fun assertNoLocationSent() {
        val coordinate = LocationSamples.COORDINATE.dropLast(1)
        assertTrue(host.chunks.isNotEmpty())
        host.chunks.forEachIndexed { index, chunk ->
            assertFalse("Stück $index", coordinate in chunk.toString(Charsets.ISO_8859_1))
        }
        // Auch nicht über die Grenze zweier Stücke.
        val all = host.chunks.fold(ByteArray(0), ByteArray::plus).toString(Charsets.ISO_8859_1)
        assertFalse(coordinate in all)
    }

    @Test
    fun noPieceThatReachesTheHostContainsTheLocation() {
        val original = LocationSamples.videoWithLocation()

        send(picked(original)) { _, _, await -> await(TransferStatus.DONE) }

        assertNoLocationSent()
        assertArrayEquals(scrubbedByHost(original), host.completed.single())
        assertEquals(listOf(false), host.keptLocation)
        assertTrue(copies().isEmpty())
        // Danach findet der Gastgeber nichts mehr zu entfernen.
        assertArrayEquals(host.completed.single(), scrubbedByHost(host.completed.single()))
    }

    @Test
    fun aFileWithoutLocationIsSentByteForByteAndWithoutACopy() {
        val original = LocationSamples.videoWithoutLocation()
        var copiesWhileSending = -1
        host.afterChunk = { copiesWhileSending = copies().size }

        send(picked(original)) { _, _, await -> await(TransferStatus.DONE) }

        assertArrayEquals(original, host.completed.single())
        assertEquals(0, copiesWhileSending)
    }

    @Test
    fun nothingReachesTheHostBeforeTheGuestDecidesThenTheOriginalGoes() {
        val original = LocationSamples.unremovable()

        send(picked(original)) { transfers, _, await ->
            val failed = await(TransferStatus.FAILED)
            assertEquals(TransferProblem.LOCATION_UNSENT, failed.problem)
            assertTrue(host.requests.isEmpty())
            assertTrue(copies().isEmpty())

            transfers.retry(failed.id, keepLocation = true)
            await(TransferStatus.DONE)
        }

        assertArrayEquals(original, host.completed.single())
        assertEquals(listOf(true), host.keptLocation)
    }

    @Test
    fun afterALostConnectionARecreatedCopyContinuesTheSameUpload() {
        val original = LocationSamples.videoWithLocation()
        var lost = false
        var content: MutableStateFlow<GuestContent?>? = null
        host.afterChunk = { count ->
            if (count == 2 && !lost) {
                lost = true
                // Verbindung weg, und Android räumt nebenbei den Cache.
                content!!.value = null
                copies().forEach { it.delete() }
            }
        }

        send(picked(original)) { _, flow, await ->
            content = flow
            withTimeout(30_000) { while (!lost) delay(10) }
            await(TransferStatus.WAITING)
            flow.value = client()
            await(TransferStatus.DONE)
        }

        assertEquals(1, host.partials.size)
        assertArrayEquals(scrubbedByHost(original), host.completed.single())
        assertNoLocationSent()
        assertTrue(copies().isEmpty())
    }
}
