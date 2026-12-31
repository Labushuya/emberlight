package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.Preparation
import io.github.labushuya.emberlight.share.client.TransferProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
class UploadPreparationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val directory = File(context.cacheDir, "guest-upload")

    private fun copies() = directory.listFiles().orEmpty().toList()

    private fun preparation(
        bytes: ByteArray,
        freeBytes: (File) -> Long = { Long.MAX_VALUE },
    ): UploadPreparation {
        val file = File(context.cacheDir, "clip.mp4").apply { writeBytes(bytes) }
        return UploadPreparation(context, Uri.fromFile(file), "clip.mp4", bytes.size.toLong(), freeBytes)
    }

    private fun prepare(preparation: UploadPreparation) = runBlocking { preparation.prepare() }

    @Test
    fun aRecreatedCopyHasTheSameBytesAndFingerprint() {
        val preparation = preparation(LocationSamples.videoWithLocation())

        val first = prepare(preparation) as Preparation.Copy
        val bytes = first.source.open().use { it.readBytes() }
        assertTrue(first.changed)
        first.discard()
        first.discard()
        assertFalse(first.isPresent())
        val second = prepare(preparation) as Preparation.Copy

        assertEquals(first.source.fingerprint, second.source.fingerprint)
        assertEquals(first.source.size, second.source.size)
        assertArrayEquals(bytes, second.source.open().use { it.readBytes() })
        second.discard()
        assertTrue(copies().isEmpty())
    }

    /** Ein Anbieter ohne wahlfreien Zugriff: Die Prüfung braucht eine Kopie. */
    @Test
    fun aStreamOnlySourceIsCheckedOnACopy() {
        val bytes = LocationSamples.videoWithoutLocation()
        val uri = Uri.parse("content://emberlight.test/stream")
        Shadows
            .shadowOf(context.contentResolver)
            .registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }

        val copy = prepare(UploadPreparation(context, uri, "clip.mp4", bytes.size.toLong())) as Preparation.Copy

        assertFalse(copy.changed)
        assertArrayEquals(bytes, copy.source.open().use { it.readBytes() })
        copy.discard()
        assertTrue(copies().isEmpty())
    }

    @Test
    fun withoutEnoughSpaceNothingIsCopiedOrSent() {
        val bytes = LocationSamples.videoWithLocation()

        val result = prepare(preparation(bytes) { FREE_RESERVE_BYTES + bytes.size - 1 })

        assertEquals(TransferProblem.LOCAL_WRITE, (result as Preparation.Refused).problem)
        assertTrue(copies().isEmpty())
    }

    @Test
    fun cancellingWhilePreparingLeavesNoCopy() {
        val job = Job()
        // Der Abbruch fällt genau zwischen die Platzprüfung und das Kopieren.
        val preparation =
            preparation(LocationSamples.videoWithLocation()) {
                job.cancel()
                Long.MAX_VALUE
            }

        assertThrows(CancellationException::class.java) { runBlocking { withContext(job) { preparation.prepare() } } }

        assertTrue(copies().isEmpty())
    }

    @Test
    fun anUnknownFormatIsNotSent() {
        val result = prepare(preparation(ByteArray(100) { 7 }))

        assertEquals(TransferProblem.UNSUPPORTED, (result as Preparation.Refused).problem)
        assertNotEquals(true, directory.listFiles()?.isNotEmpty())
    }

    @Test
    fun copiesLeftByAnEndedProcessDisappearWhenTheGuestPartStarts() {
        directory.mkdirs()
        File(directory, "rest.tmp").writeBytes(byteArrayOf(1))
        val harness = GuestHarness()

        harness.runtime

        assertTrue(copies().isEmpty())
        harness.close()
    }
}
