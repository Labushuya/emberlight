package io.github.labushuya.emberlight.feature.space.guest

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** Beantwortet die Frage, ob es die Kopie noch gibt. */
class PresenceProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor =
        MatrixCursor(arrayOf(MediaStore.MediaColumns._ID)).apply {
            if (uri.lastPathSegment !in gone) addRow(arrayOf<Any>(1))
        }

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    companion object {
        val gone = mutableSetOf<String>()
    }
}

/** Downloads: Ordner je Space, sichtbar erst am Ende, nichts doppelt, nichts Halbes. */
@RunWith(RobolectricTestRunner::class)
class GuestDownloadsTest {
    private val harness = GuestHarness()
    private val sink = harness.sink
    private val downloads = harness.downloads

    @Before
    fun setUp() {
        PresenceProvider.gone.clear()
        Robolectric.setupContentProvider(PresenceProvider::class.java, "emberlight.test")
    }

    private fun target(
        id: String = "a",
        space: String = "s1",
    ) = downloads.target(space, "Grill/abend", mediaItem(id))

    @Test
    fun aCopyIsVisibleAndRememberedOnlyAfterCommit() =
        runBlocking {
            val target = target()
            target.open().close()
            assertFalse(downloads.isDownloaded("s1", "a"))
            assertTrue(sink.published.isEmpty())

            target.commit()

            assertTrue(downloads.isDownloaded("s1", "a"))
            assertEquals(1, downloads.recorded().size)
            assertEquals(
                "Grill_abend",
                sink.files.values
                    .single()
                    .folderName,
            )

            // In der Galerie gelöscht: Dann darf es noch einmal kommen.
            PresenceProvider.gone += "1"
            assertFalse(downloads.isDownloaded("s1", "a"))
            assertTrue(downloads.recorded().isEmpty())
        }

    @Test
    fun aDiscardedCopyLeavesNothing() =
        runBlocking {
            val target = target()
            target.open().close()

            target.discard()
            target.discard()

            assertEquals(1, sink.discarded.size)
            assertTrue(sink.files.isEmpty())
            assertFalse(downloads.isDownloaded("s1", "a"))
        }

    @Test
    fun anotherSpaceWithTheSameNameGetsItsOwnFolderAndNamesStayUnique() =
        runBlocking {
            target().open().close()
            target("a").open().close()
            target("a", "s2").open().close()

            val folders = sink.files.values.map { it.folderName }
            assertEquals(listOf("Grill_abend", "Grill_abend", "Grill_abend (2)"), folders)
            assertEquals(
                2,
                sink.files.values
                    .filter { it.folderName == "Grill_abend" }
                    .map { it.fileName }
                    .toSet()
                    .size,
            )
        }

    @Test
    fun withoutSpaceNothingIsCreated() {
        sink.free = 0

        assertThrows(IOException::class.java) { runBlocking { target().open() } }
        assertTrue(sink.files.isEmpty())
    }
}
