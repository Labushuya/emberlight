package io.github.labushuya.emberlight.feature.space.guest

import io.github.labushuya.emberlight.share.client.SpaceInfo
import io.github.labushuya.emberlight.share.client.UploadLimits
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Wann die Medienliste geladen wird. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestMediaTest {
    private val content = FakeContent()
    private val connection = MutableStateFlow<FakeContent?>(content)
    private val info = MutableStateFlow<SpaceInfo?>(info(1))

    private fun info(revision: Long) = SpaceInfo("Grillabend", 1, 0, 60, null, revision, UploadLimits(1, 1))

    @Test
    fun itLoadsOnlyWhileSomeoneLooksAndAgainWhenTheHostReportsAChange() =
        runTest {
            val media = guestMedia(connection, info)
            runCurrent()
            assertEquals("Ohne Zuschauer keine Anfrage", 0, content.lists)

            val watching = launch { media.collect {} }
            runCurrent()
            assertEquals(1, content.lists)
            advanceTimeBy(60_000)
            assertEquals(1, content.lists)

            content.items = listOf(mediaItem("a"), mediaItem("b"))
            info.value = info(2)
            runCurrent()
            assertEquals(2, content.lists)

            connection.value = null
            info.value = info(3)
            runCurrent()
            assertEquals("Ohne Verbindung keine Anfrage", 2, content.lists)
            watching.cancel()
        }

    @Test
    fun pendingPreviewsAreAskedForAgain() =
        runTest {
            content.items = listOf(mediaItem("a", preview = "pending"))
            val watching = launch { guestMedia(connection, info).collect {} }
            advanceTimeBy(7_000)

            assertEquals(3, content.lists)
            watching.cancel()
        }
}
