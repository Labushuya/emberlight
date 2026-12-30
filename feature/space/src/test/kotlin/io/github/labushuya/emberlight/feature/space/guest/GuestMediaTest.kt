package io.github.labushuya.emberlight.feature.space.guest

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.MediaList
import io.github.labushuya.emberlight.share.client.SpaceInfo
import io.github.labushuya.emberlight.share.client.UploadLimits
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.io.OutputStream

/** Wann die Medienliste geladen wird und wie viel dabei gleichzeitig läuft. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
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

    @Test
    fun theCacheAsksTheHostForAtMostThreePicturesAtOnce() {
        var running = 0
        var most = 0
        val release = CompletableDeferred<Unit>()
        val slow =
            object : GuestContent by content {
                override suspend fun preview(
                    id: String,
                    sink: OutputStream,
                ) {
                    synchronized(release) { most = maxOf(most, ++running) }
                    release.await()
                    synchronized(release) { running-- }
                    sink.write(1)
                }
            }
        val cache = GuestMediaCache(ApplicationProvider.getApplicationContext())

        runBlocking {
            val asked = List(10) { async(Dispatchers.Default) { cache.preview(slow, "bild$it") } }
            delay(500)
            release.complete(Unit)
            assertEquals(10, asked.awaitAll().filterNotNull().size)
        }

        assertEquals(3, most)
        cache.clear()
    }

    @Test
    fun theCacheKeepsNothingThatIsLargerThanAllowedOrAnnounced() {
        val flood =
            object : GuestContent by content {
                override suspend fun preview(
                    id: String,
                    sink: OutputStream,
                ) = repeat(8) { sink.write(ByteArray(1 shl 20)) }

                override suspend fun download(
                    id: String,
                    sink: OutputStream,
                    offset: Long,
                    length: Long?,
                ): Long {
                    sink.write(ByteArray(4))
                    return 4
                }
            }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val cache = GuestMediaCache(context)

        runBlocking {
            assertEquals(null, cache.preview(flood, "bild"))
            // Die Attrappe meldet 3 Bytes.
            assertEquals(null, cache.original(flood, mediaItem("bild")))
        }

        assertEquals(emptyList<String>(), GuestMediaCache.directoryOf(context).list()?.toList())
        cache.clear()
    }

    @Test
    fun aMediumTheHostNamesTwiceIsListedOnce() =
        runTest {
            content.items = listOf(mediaItem("a"), mediaItem("b"), mediaItem("a"))
            var latest = GuestMediaList()
            val watching = launch { guestMedia(connection, info).collect { latest = it } }
            runCurrent()

            assertEquals(listOf("a", "b"), latest.items.map { it.id })
            watching.cancel()
        }

    @Test
    fun emptyPagesWithEverNewCursorsEndTheListing() =
        runTest {
            var pages = 0
            val endless =
                object : GuestContent by content {
                    override suspend fun media(
                        cursor: String?,
                        limit: Int?,
                    ): MediaList {
                        // Notbremse, damit ein Rückfall den Test nicht hängen lässt.
                        if (++pages > 100) throw IOException("endlos")
                        return MediaList(emptyList(), nextCursor = "c$pages")
                    }
                }
            var latest = GuestMediaList()
            val watching =
                launch { guestMedia(MutableStateFlow<GuestContent?>(endless), info).collect { latest = it } }
            runCurrent()

            assertEquals(1, pages)
            assertEquals(true, latest.loaded)
            watching.cancel()
        }
}
