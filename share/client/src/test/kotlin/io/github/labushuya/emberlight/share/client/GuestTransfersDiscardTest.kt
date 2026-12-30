package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream

/** Entfernt der Gast einen gescheiterten Upload aus der Liste, verwirft der Gastgeber den Teilstand (ADR 0026). */
class GuestTransfersDiscardTest {
    private class RefusingContent : GuestContent {
        val cancelled = ArrayList<String>()

        override suspend fun upload(
            name: String,
            size: Long,
            fingerprint: String,
            keepLocation: Boolean,
            onStarted: (String) -> Unit,
            onProgress: (Long) -> Unit,
            open: () -> InputStream,
        ): Uploaded {
            onStarted("upload-1")
            throw SpaceApiException(422, "location_not_removable")
        }

        override suspend fun cancelUpload(uploadId: String) {
            cancelled.add(uploadId)
        }

        override suspend fun media(
            cursor: String?,
            limit: Int?,
        ): MediaList = error("unbenutzt")

        override suspend fun preview(
            id: String,
            sink: OutputStream,
        ) = error("unbenutzt")

        override suspend fun download(
            id: String,
            sink: OutputStream,
            offset: Long,
            length: Long?,
        ): Long = error("unbenutzt")

        override suspend fun remove(id: String) = error("unbenutzt")

        override fun openMedia(
            id: String,
            offset: Long,
        ): MediaStream = error("unbenutzt")
    }

    private fun refusedUpload(action: GuestTransfers.(Long) -> Unit): List<String> =
        runBlocking {
            val content = RefusingContent()
            val scope = CoroutineScope(coroutineContext + Job())
            val transfers = GuestTransfers(scope, MutableStateFlow<GuestContent?>(content))
            transfers.upload(listOf(UploadSource("foto.heic", 1, "0-0") { ByteArrayInputStream(ByteArray(1)) }))
            val failed =
                withTimeout(5_000) {
                    transfers.transfers.first { list -> list.singleOrNull()?.status == TransferStatus.FAILED }
                }.single()
            assertEquals(TransferProblem.LOCATION, failed.problem)

            // Erst wenn die Übertragung ganz abgeschlossen ist, wie in der App beim Antippen.
            repeat(20) { yield() }
            transfers.action(failed.id)
            repeat(20) { yield() }
            scope.cancel()
            content.cancelled
        }

    @Test
    fun clearingTheListDiscardsTheRefusedUploadAtTheHost() {
        assertEquals(listOf("upload-1"), refusedUpload { clearFinished() })
    }

    @Test
    fun cancellingTheRefusedUploadDiscardsItAtTheHost() {
        assertEquals(listOf("upload-1"), refusedUpload { cancel(it) })
    }
}
