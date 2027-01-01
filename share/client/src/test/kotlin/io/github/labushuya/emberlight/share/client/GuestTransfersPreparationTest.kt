package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream

/** Vorbereitung vor dem Senden: wann sie läuft, was hinausgeht und wann die Kopie verschwindet. */
class GuestTransfersPreparationTest {
    private val events = ArrayList<String>()

    /** Was der nächste Upload tut, nachdem er begonnen hat. */
    private var during: suspend () -> Unit = {}

    private inner class Host : GuestContent {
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
            events += "senden $fingerprint ${open().readBytes().decodeToString()} keep=$keepLocation"
            during()
            return Uploaded("m", "video/mp4", size)
        }

        override suspend fun cancelUpload(uploadId: String) {
            events += "verwerfen $uploadId"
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

    private var present = true
    private var open = 0
    private var prepared = 0

    private fun copy(): Preparation {
        prepared++
        open++
        present = true
        var discarded = false
        return Preparation.Copy(
            source = UploadSource("a.mp4", 4, "kopie") { ByteArrayInputStream("rein".toByteArray()) },
            changed = true,
            isPresent = { present },
            discard = {
                if (!discarded) open--
                discarded = true
            },
        )
    }

    private fun source(prepare: suspend () -> Preparation = { copy() }) =
        UploadSource("a.mp4", 8, "original", prepare) { ByteArrayInputStream("Original".toByteArray()) }

    private class Run(
        val transfers: GuestTransfers,
        val content: MutableStateFlow<GuestContent?>,
    ) {
        suspend fun await(expected: (List<Transfer>) -> Boolean) =
            withTimeout(5_000) { transfers.transfers.first(expected) }

        suspend fun status(status: TransferStatus) = await { it.singleOrNull()?.status == status }.single()

        suspend fun settle() = repeat(50) { yield() }
    }

    private fun run(block: suspend Run.() -> Unit) =
        runBlocking {
            val content = MutableStateFlow<GuestContent?>(Host())
            val scope = CoroutineScope(coroutineContext + Job())
            Run(GuestTransfers(scope, content), content).block()
            scope.cancel()
        }

    @Test
    fun theCopyIsSentAndGoneAfterSuccess() =
        run {
            transfers.upload(listOf(source()))

            assertEquals(4L, status(TransferStatus.DONE).total)
            assertEquals(listOf("senden kopie rein keep=false"), events)
            assertEquals(0, open)
        }

    @Test
    fun aRefusedFileSendsNothingUntilTheGuestAgrees() =
        run {
            transfers.upload(listOf(source { Preparation.Refused(TransferProblem.LOCATION_UNSENT) }))
            val failed = status(TransferStatus.FAILED)
            assertEquals(TransferProblem.LOCATION_UNSENT, failed.problem)
            assertEquals(emptyList<String>(), events)

            transfers.retry(failed.id, keepLocation = true)

            status(TransferStatus.DONE)
            assertEquals(listOf("senden original Original keep=true"), events)
        }

    @Test
    fun aRefusalByTheHostDiscardsTheCleanedPartialBeforeTheOriginalGoes() =
        run {
            during = { throw SpaceApiException(422, "location_not_removable") }
            transfers.upload(listOf(source()))
            val failed = status(TransferStatus.FAILED)
            settle()
            assertEquals(0, open)
            during = {}

            transfers.retry(failed.id, keepLocation = true)

            status(TransferStatus.DONE)
            assertEquals(
                listOf("senden kopie rein keep=false", "verwerfen upload-1", "senden original Original keep=true"),
                events,
            )
        }

    @Test
    fun aFailureDropsTheCopyAndRetryingMakesANewOne() =
        run {
            during = { throw SpaceApiException(500, "kaputt") }
            transfers.upload(listOf(source()))
            val failed = status(TransferStatus.FAILED)
            settle()
            assertEquals(0, open)
            during = {}

            transfers.retry(failed.id)

            status(TransferStatus.DONE)
            assertEquals(2, prepared)
            assertEquals(0, open)
        }

    @Test
    fun aLostConnectionKeepsTheCopyAndAMissingOneIsMadeAgain() =
        run {
            for (vanished in listOf(false, true)) {
                events.clear()
                prepared = 0
                val started = CompletableDeferred<Unit>()
                during = {
                    started.complete(Unit)
                    awaitCancellation()
                }
                transfers.clearFinished()
                transfers.upload(listOf(source()))
                started.await()
                content.value = null
                await { list -> list.single().status == TransferStatus.WAITING }
                assertEquals(1, open)
                present = !vanished
                // Die verschwundene Kopie zählt nicht mehr.
                if (vanished) open--
                during = {}

                content.value = Host()

                status(TransferStatus.DONE)
                assertEquals(if (vanished) 2 else 1, prepared)
                assertEquals(0, open)
            }
        }

    @Test
    fun cancellingWhileSendingAndLeavingDropTheCopy() {
        listOf<GuestTransfers.(Long) -> Unit>({ cancel(it) }, { reset() }).forEach { action ->
            run {
                val started = CompletableDeferred<Unit>()
                during = {
                    started.complete(Unit)
                    awaitCancellation()
                }
                transfers.upload(listOf(source()))
                started.await()

                transfers.action(
                    transfers.transfers.value
                        .single()
                        .id,
                )
                settle()

                assertEquals(0, open)
            }
        }
    }

    @Test
    fun onlyOneFileIsPreparedAtATimeAndCancellingItSendsNothing() =
        run {
            var preparing = 0
            val slow: suspend () -> Preparation = {
                preparing++
                awaitCancellation()
            }
            transfers.upload(listOf(source(slow), source(slow)))
            val first = await { it.first().preparing }.first()
            settle()
            assertEquals(1, preparing)

            transfers.cancel(first.id)

            await { it.last().preparing }
            assertEquals(2, preparing)
            assertEquals(emptyList<String>(), events)
            assertTrue(
                transfers.transfers.value
                    .first()
                    .status == TransferStatus.CANCELLED,
            )
        }

    /**
     * Die Einwilligung gilt für genau den Eintrag: Ein Fehlschlag und „Erneut versuchen“ ohne neue Angabe nehmen sie nicht
     * zurück. Ein anderer Eintrag und eine neue Auswahl derselben Datei haben keine.
     */
    @Test
    fun theConsentSurvivesAFailureButNotOtherEntries() =
        run {
            val refused: suspend () -> Preparation = { Preparation.Refused(TransferProblem.LOCATION_UNSENT) }
            val other =
                UploadSource("b.mp4", 5, "zweite", refused) { ByteArrayInputStream("Zweite".toByteArray()) }
            transfers.upload(listOf(source(refused), other))
            await { list -> list.all { it.status == TransferStatus.FAILED } }
            val first =
                transfers.transfers.value
                    .first()
                    .id
            assertEquals(emptyList<String>(), events)

            during = { throw SpaceApiException(500, "kaputt") }
            transfers.retry(first, keepLocation = true)
            await { list ->
                list.first().status == TransferStatus.FAILED &&
                    list.first().problem == TransferProblem.FAILED
            }
            settle()
            during = {}

            transfers.retry(first)

            await { list -> list.first().status == TransferStatus.DONE }
            assertTrue(events.isNotEmpty() && events.all { it.endsWith("keep=true") })
            assertTrue(events.none { it.contains("zweite") })
            assertEquals(TransferProblem.LOCATION_UNSENT, transfers.transfers.value[1].problem)

            val sentSoFar = events.size
            transfers.upload(listOf(source(refused)))
            await { list -> list.last().status == TransferStatus.FAILED }
            assertEquals(
                TransferProblem.LOCATION_UNSENT,
                transfers.transfers.value
                    .last()
                    .problem,
            )
            assertEquals(sentSoFar, events.size)
        }
}
