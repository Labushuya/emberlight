package io.github.labushuya.emberlight.feature.space.guest

import io.github.labushuya.emberlight.share.client.TransferStatus
import io.github.labushuya.emberlight.share.client.UploadSource
import io.github.labushuya.emberlight.share.client.WifiEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Ein fertiger Upload steht nur so lange in der Liste des Gasts, wie sein Medium im Space ist. */
@RunWith(RobolectricTestRunner::class)
class GuestUploadListTest {
    private val harness = GuestHarness()
    private val content = harness.links.content

    /** Das Medium, das die Attrappe nach dem Upload nennt. */
    private val uploaded = mediaItem("u", mine = true)

    @After
    fun tearDown() = harness.close()

    private fun open(): GuestSpaceViewModel {
        harness.runtime
        harness.join()
        val viewModel = GuestSpaceViewModel(harness.runtime)
        harness.scope.launch { viewModel.state.collect {} }
        harness.idle()
        return viewModel
    }

    private fun upload() {
        harness.runtime.transfers.upload(listOf(UploadSource("u.jpg", 3, "0000000a-0000000b") { error("nie") }))
        harness.idle()
    }

    /** Der Gastgeber meldet einen neuen Stand; der Gast erfährt ihn mit dem nächsten Lebenszeichen. */
    private fun hostChanges() {
        harness.links.revision++
        harness.idle(30)
    }

    private fun uploads() =
        harness.runtime.transfers.transfers.value
            .map { it.status }

    private fun uploadedAndListed(): GuestSpaceViewModel {
        val viewModel = open()
        upload()
        content.items = listOf(mediaItem("a"), uploaded)
        hostChanges()
        assertEquals(listOf(TransferStatus.DONE), uploads())
        return viewModel
    }

    @Test
    fun aWithdrawnUploadLeavesTheList() {
        val viewModel = uploadedAndListed()

        viewModel.remove(setOf("u"))
        harness.idle()

        assertEquals(listOf("u"), content.removed)
        assertEquals(emptyList<TransferStatus>(), uploads())
    }

    @Test
    fun anUploadTheHostRemovedLeavesTheList() {
        uploadedAndListed()

        content.items = listOf(mediaItem("a"))
        hostChanges()

        assertEquals(emptyList<TransferStatus>(), uploads())
    }

    @Test
    fun aLostConnectionKeepsTheUpload() {
        uploadedAndListed()

        // Erst scheitert nur die Anfrage, dann ist das Netz ganz weg.
        content.lost = true
        hostChanges()
        assertEquals(listOf(TransferStatus.DONE), uploads())

        harness.wifi.enabled.value = false
        harness.wifi.emit(WifiEvent.Lost)
        harness.idle(30)

        assertEquals(listOf(TransferStatus.DONE), uploads())
    }

    @Test
    fun aListAskedForBeforeTheUploadFinishedKeepsIt() {
        open()
        val answer = CompletableDeferred<Unit>()
        content.onList = { answer.await() }
        val asked = content.lists
        // Die Anfrage ist unterwegs und kennt das Medium noch nicht.
        hostChanges()
        assertEquals(asked + 1, content.lists)

        upload()
        answer.complete(Unit)
        harness.idle()

        assertEquals(listOf(TransferStatus.DONE), uploads())
    }
}
