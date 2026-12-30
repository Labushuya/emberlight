package io.github.labushuya.emberlight.share.export

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.export.ExportFileMeta
import io.github.labushuya.emberlight.share.space.export.ExportHandle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Zielordner je Android-Version und Medienart. Android 10 lehnt Videos unter `Pictures/` ab, sie gehen dort nach
 * `Movies/` (ADR 0022). Fotos und alle neueren Versionen bleiben unter `Pictures/`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class MediaStoreDirectoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var provider: FakeMediaStoreProvider
    private lateinit var sink: MediaStoreExportSink
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = FakeMediaStoreProvider(folder.newFolder("store"))
        provider.register(context)
        sink = MediaStoreExportSink(context)
        synchronized(MediaStoreExportSink.LIVE_COPIES) { MediaStoreExportSink.LIVE_COPIES.clear() }
    }

    @Test
    fun onAndroid10AVideoGoesToMoviesAndAPhotoStaysUnderPictures() {
        val video = create("clip.mp4", "video/mp4")
        val mov = create("clip.mov", "video/quicktime")
        val photo = create("bild.jpg", "image/jpeg")

        assertEquals("Movies/Emberlight/Urlaub/", pathOf(video))
        assertEquals("Movies/Emberlight/Urlaub/", pathOf(mov))
        assertEquals("Pictures/Emberlight/Urlaub/", pathOf(photo))
        runBlocking { sink.publish(video) }
        assertEquals(0, provider.row(ContentUris.parseId(Uri.parse(video.uri)))?.get(MediaColumns.IS_PENDING))
    }

    @Test
    fun onAndroid10AFolderWithOnlyVideosIsTakenAndItsNamesAreSeen() {
        create("clip.mp4", "video/mp4")

        assertTrue(runBlocking { sink.folderExists("Urlaub") })
        assertTrue(runBlocking { sink.fileExists("Urlaub", "CLIP.mp4") })
    }

    @Test
    @Config(sdk = [30])
    fun onAndroid11PhotosAndVideosShareTheFolderUnderPictures() {
        assertEquals("Pictures/Emberlight/Urlaub/", pathOf(create("clip.mp4", "video/mp4")))
        assertEquals("Pictures/Emberlight/Urlaub/", pathOf(create("bild.jpg", "image/jpeg")))
    }

    @Test
    @Config(sdk = [34])
    fun onAndroid14PhotosAndVideosShareTheFolderUnderPictures() {
        assertEquals("Pictures/Emberlight/Urlaub/", pathOf(create("clip.mp4", "video/mp4")))
        assertEquals("Pictures/Emberlight/Urlaub/", pathOf(create("bild.jpg", "image/jpeg")))
    }

    @Test
    @Config(sdk = [30])
    fun aVideoLeftPendingUnderMoviesBeforeAnUpgradeIsRemoved() {
        val values =
            ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, "alt.mp4")
                put(MediaColumns.RELATIVE_PATH, "Movies/Emberlight/Urlaub/")
                put(MediaColumns.IS_PENDING, 1)
            }
        val videos = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val leftover = ContentUris.parseId(context.contentResolver.insert(videos, values)!!)

        assertEquals(1, runBlocking { sink.removeAbandonedCopies() })
        assertNull(provider.row(leftover))
    }

    private fun create(
        name: String,
        mime: String,
    ): ExportHandle = runBlocking { sink.create(ExportFileMeta("Urlaub", name, mime, null, 1L)) }

    private fun pathOf(handle: ExportHandle): Any? =
        provider.row(ContentUris.parseId(Uri.parse(handle.uri)))?.get(MediaColumns.RELATIVE_PATH)
}
