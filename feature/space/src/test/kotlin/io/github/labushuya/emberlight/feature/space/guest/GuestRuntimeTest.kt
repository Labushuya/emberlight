package io.github.labushuya.emberlight.feature.space.guest

import android.net.Uri
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.TransferStatus
import io.github.labushuya.emberlight.share.client.UploadSource
import io.github.labushuya.emberlight.share.client.WifiEvent
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Dienst und Zwischenspeicher folgen dem Aufenthalt (ADR 0033). */
@RunWith(RobolectricTestRunner::class)
class GuestRuntimeTest {
    private val harness = GuestHarness()

    @After
    fun tearDown() = harness.close()

    private fun cached() = runBlocking { harness.cache.preview(harness.links.content, "a") }

    @Test
    fun theServiceStartsOnlyInTheSpace() {
        harness.runtime
        harness.idle()
        assertEquals(0, harness.serviceStarts)

        harness.join()

        assertEquals(GuestState.Joined("Grillabend"), harness.session.state.value)
        assertEquals(1, harness.serviceStarts)
    }

    @Test
    fun aRefusedServiceStartIsTriedAgainInTheForeground() {
        harness.serviceAllowed = false
        harness.runtime
        harness.join()
        assertEquals(1, harness.serviceStarts)

        harness.session.setForeground(false)
        harness.idle()
        harness.serviceAllowed = true
        harness.session.setForeground(true)
        harness.idle()

        assertTrue(harness.serviceStarts >= 2)
    }

    @Test
    fun leavingDropsTheCacheAndTheTransfers() {
        harness.runtime
        harness.join()
        val file = cached()
        assertNotNull(file)

        harness.session.leave()
        harness.idle()

        assertTrue(!file!!.exists())
        assertTrue(
            harness.runtime.transfers.transfers.value
                .isEmpty(),
        )
    }

    @Test
    fun onlyOwnMediaAreWithdrawnAndAFailureIsNotCountedAsGone() {
        harness.runtime
        harness.join()
        val items = listOf(mediaItem("mine", mine = true), mediaItem("theirs"))
        var gone: Set<String>? = null

        harness.scope.launch { gone = harness.runtime.remove(items) }
        harness.idle()

        assertEquals(setOf("mine"), gone)
        assertEquals(listOf("mine"), harness.links.content.removed)

        harness.links.content.lost = true
        harness.scope.launch { gone = harness.runtime.remove(items) }
        harness.idle()

        assertEquals(emptySet<String>(), gone)
    }

    @Test
    fun aLostConnectionKeepsTheCache() {
        harness.runtime
        harness.join()
        val file = cached()
        harness.wifi.enabled.value = false

        harness.wifi.emit(WifiEvent.Lost)
        harness.idle()

        assertTrue(file!!.exists())
        assertNull(harness.session.content.value)
    }

    @Test
    fun aSelectionNeverReachesAnotherSpace() {
        harness.runtime
        harness.join()
        harness.wifi.enabled.value = false
        harness.wifi.emit(WifiEvent.Lost)
        harness.idle()
        harness.runtime.transfers.upload(listOf(UploadSource("a.jpg", 1, "0000000a-0000000b") { error("nie") }))
        harness.session.cancel()
        harness.idle()

        // Neuer Scan, anderer Space.
        harness.wifi.enabled.value = true
        harness.links.spaceId = "other"
        harness.join()

        assertEquals(GuestState.Joined("Grillabend"), harness.session.state.value)
        assertEquals(
            TransferStatus.CANCELLED,
            harness.runtime.transfers.transfers.value
                .single()
                .status,
        )
        assertEquals(0, harness.links.content.transfers)
    }

    @Test
    fun aSelectionStillBeingReadWhenTheGuestLeavesIsDropped() {
        harness.runtime
        harness.join()
        val picked = File(harness.context.cacheDir, "auswahl.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        var unreadable: Int? = null

        // Das Lesen läuft nebenher; fortgesetzt wird erst, wenn der Haupt-Thread wieder arbeitet.
        harness.scope.launch { unreadable = harness.runtime.upload(listOf(Uri.fromFile(picked))) }
        harness.session.leave()
        val deadline = System.nanoTime() + 5_000_000_000L
        while (unreadable == null && System.nanoTime() < deadline) harness.idle()

        assertEquals(0, unreadable)
        assertTrue(
            harness.runtime.transfers.transfers.value
                .isEmpty(),
        )
    }

    @Test
    fun whatIsAlreadyInTheGalleryIsNotAskedForAgainAndAFailedCopyLeavesNothing() {
        harness.sink.free = 0
        harness.runtime
        harness.join()

        harness.runtime.download(harness.links.content.items)
        harness.idle(30)

        assertTrue(harness.sink.published.isEmpty())
        assertTrue(harness.sink.files.isEmpty())
    }
}
