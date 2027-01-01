package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Ein Download schreibt nie mehr als die gemeldete Größe, und die nur im erlaubten Rahmen (ADR 0033). */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestDownloadBoundsTest {
    private class Target : DownloadTarget {
        val bytes = ByteArrayOutputStream()
        var opened = false
        var committed = false
        var discarded = false

        override suspend fun open(): OutputStream {
            opened = true
            return bytes
        }

        override suspend fun commit() {
            committed = true
        }

        override suspend fun discard() {
            discarded = true
        }
    }

    /** Schickt [sends] Bytes, egal was gemeldet war. */
    private class Endless(
        private val sends: Int,
    ) : GuestContent {
        override suspend fun download(
            id: String,
            sink: OutputStream,
            offset: Long,
            length: Long?,
        ): Long {
            repeat(sends) { sink.write(ByteArray(1)) }
            return sends.toLong()
        }

        override suspend fun media(
            cursor: String?,
            limit: Int?,
        ): MediaList = error("unbenutzt")

        override suspend fun preview(
            id: String,
            sink: OutputStream,
        ) = error("unbenutzt")

        override suspend fun remove(id: String) = error("unbenutzt")

        override fun openMedia(
            id: String,
            offset: Long,
        ): MediaStream = error("unbenutzt")

        override suspend fun upload(
            name: String,
            size: Long,
            fingerprint: String,
            keepLocation: Boolean,
            onStarted: (String) -> Unit,
            onProgress: (Long) -> Unit,
            open: () -> InputStream,
        ): Uploaded = error("unbenutzt")

        override suspend fun cancelUpload(uploadId: String) = error("unbenutzt")
    }

    private fun run(
        size: Long,
        sends: Int,
        type: String = "image/jpeg",
    ): Pair<Target, Transfer> {
        val target = Target()
        var result: Transfer? = null
        runTest(UnconfinedTestDispatcher()) {
            val transfers = GuestTransfers(backgroundScope, MutableStateFlow<GuestContent?>(Endless(sends)))
            transfers.download(listOf(MediaItem("a", type, size, 0) to target))
            runCurrent()
            result = transfers.transfers.value.single()
        }
        return target to checkNotNull(result)
    }

    @Test
    fun moreThanAnnouncedStopsAtOnceAndDiscardsTheCopy() {
        val (target, transfer) = run(size = 10, sends = 1_000)

        assertEquals(TransferStatus.FAILED, transfer.status)
        assertTrue("geschrieben: ${target.bytes.size()}", target.bytes.size() <= 10)
        assertTrue(target.discarded)
        assertFalse(target.committed)
    }

    @Test
    fun anAnnouncedSizeBeyondTheKnownLimitsCreatesNoCopy() {
        listOf("image/jpeg" to (50L shl 20) + 1, "video/mp4" to (2L shl 30) + 1, "image/jpeg" to -1L)
            .forEach { (type, size) ->
                val (target, transfer) = run(size, sends = 1, type = type)

                assertEquals("$type $size", TransferStatus.FAILED, transfer.status)
                assertFalse("$type $size", target.opened)
            }
    }

    @Test
    fun exactlyTheAnnouncedSizeIsSaved() {
        val (target, transfer) = run(size = 10, sends = 10)

        assertEquals(TransferStatus.DONE, transfer.status)
        assertTrue(target.committed)
    }
}
