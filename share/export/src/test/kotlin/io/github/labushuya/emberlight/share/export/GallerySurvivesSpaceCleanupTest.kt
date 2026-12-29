package io.github.labushuya.emberlight.share.export

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.MediaEntity
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceStorage
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.export.ExportOutcome
import io.github.labushuya.emberlight.share.space.export.ExportSink
import io.github.labushuya.emberlight.share.space.export.SpaceExportGate
import io.github.labushuya.emberlight.share.space.export.SpaceExporter
import io.github.labushuya.emberlight.share.space.management.SpaceCoverStore
import io.github.labushuya.emberlight.share.space.management.SpaceRepository
import io.github.labushuya.emberlight.share.space.retention.PurgeResult
import io.github.labushuya.emberlight.share.space.retention.RemoveResult
import io.github.labushuya.emberlight.share.space.retention.SpacePurge
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/**
 * Die Grenze zwischen Space und privater Galerie über den ganzen Lebensweg: übernehmen, verwaiste Kopien aufräumen,
 * Space löschen, Eintrag entfernen. Am Ende sind die privaten Aufnahmen und die übernommene Kopie unverändert da, auch
 * eine private Aufnahme mit demselben Inhalt und Namen wie das Medium im Space.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class GallerySurvivesSpaceCleanupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val spacesDir = File(context.noBackupFilesDir, "spaces").apply { mkdirs() }
    private val database = SpacesDatabase.open(context, spacesDir)

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun cleaningUpASpaceNeverTouchesTheGallery() {
        val provider = FakeMediaStoreProvider(File(context.cacheDir, "store"))
        provider.register(context)
        val bytes = "dasselbe Bild".toByteArray()
        val sha = sha256Of(bytes)

        // Private Aufnahmen: eine fremde im Kameraordner und eine fremde, noch ausstehende im Emberlight-Ordner.
        val privatePhoto = insertForeign(provider, "DCIM/Camera/", "foto.jpg", pending = 0, bytes = bytes)
        val foreignPending = insertForeign(provider, "Pictures/Emberlight/Fest/", "x.jpg", pending = 1, bytes = bytes)
        val onDisk =
            File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "foto.jpg").apply { writeBytes(bytes) }
        val sibling = File(context.noBackupFilesDir, sha).apply { writeBytes(bytes) }

        val orphan = File(spacesDir, ORPHAN).apply { mkdirs() }
        SpaceStorage(spacesDir, SpaceId(ID)).contentPath(sha).toFile().writeBytes(bytes)
        runBlocking {
            database.spaces().upsert(space())
            database.media().insert(medium(sha, bytes.size))
        }
        val sink = MediaStoreExportSink(context)
        val exporter =
            SpaceExporter(
                database = database,
                spacesDir = spacesDir,
                sink =
                    object : ExportSink by sink {
                        override fun availableBytes(): Long = Long.MAX_VALUE
                    },
                gate = SpaceExportGate(),
                reserveBytes = 0L,
                captureTimeOf = { _, _ -> null },
            )
        val exported = runBlocking { exporter.export(SpaceId(ID), setOf(MEDIUM)) } as ExportOutcome.Finished
        assertEquals(1, exported.summary.exported)
        val galleryBefore = provider.rows.mapValues { it.value.toMap() }

        val covers = SpaceCoverStore(spacesDir)
        val purge = SpacePurge(database, covers) {}
        runBlocking {
            sink.removeAbandonedCopies()
            assertEquals(PurgeResult.Purged, purge.purge(SpaceId(ID)))
            assertEquals(RemoveResult.Removed, purge.remove(SpaceId(ID)))
            purge.resumeAll()
            // Der erste Zugriff einer neuen Instanz räumt verwaiste Space-Ordner weg.
            SpaceRepository(database, covers, spacesDir, StorageProbe { Long.MAX_VALUE }).find(SpaceId(ID))
        }

        assertFalse(File(spacesDir, ID).exists())
        assertFalse("Verwaister Ordner blieb liegen", orphan.exists())
        assertEquals(galleryBefore, provider.rows.mapValues { it.value.toMap() })
        assertArrayEquals(bytes, provider.contentOf(privatePhoto))
        assertArrayEquals(bytes, provider.contentOf(foreignPending))
        assertArrayEquals(bytes, onDisk.readBytes())
        assertArrayEquals(bytes, sibling.readBytes())
    }

    private fun insertForeign(
        provider: FakeMediaStoreProvider,
        path: String,
        name: String,
        pending: Int,
        bytes: ByteArray,
    ): Long {
        val values =
            ContentValues().apply {
                put(MediaColumns.RELATIVE_PATH, path)
                put(MediaColumns.DISPLAY_NAME, name)
                put(MediaColumns.IS_PENDING, pending)
                put(MediaColumns.OWNER_PACKAGE_NAME, "com.example.camera")
            }
        val uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        context.contentResolver.insert(uri, values)
        val id = provider.rows.keys.last()
        File(context.cacheDir, "store/$id").writeBytes(bytes)
        return id
    }

    private fun space() =
        SpaceEntity(
            id = ID,
            name = "Fest",
            colorIndex = 1,
            coverSha256 = null,
            lifetimePreset = "ONE_DAY",
            lifetimeUntil = null,
            retentionDays = 1,
            storageLimitBytes = 1L shl 30,
            status = "ENDED",
            createdAt = 1_000L,
            updatedAt = 2_000L,
            endedAt = 2_000L,
        )

    private fun medium(
        sha: String,
        size: Int,
    ) = MediaEntity(
        id = MEDIUM,
        spaceId = ID,
        sha256 = sha,
        mime = "image/jpeg",
        sizeBytes = size.toLong(),
        originalName = "foto.jpg",
        uploaderId = "gast",
        createdAt = 1_500L,
        state = "READY",
    )

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val ID = "AAAAAAAAAAAAAAAAAAAAAA"
        const val MEDIUM = "BAAAAAAAAAAAAAAAAAAAAA"
        const val ORPHAN = "EAAAAAAAAAAAAAAAAAAAAA"
    }
}
