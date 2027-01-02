package io.github.labushuya.emberlight.share.space.retention

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.MediaEntity
import io.github.labushuya.emberlight.share.space.ParticipantEntity
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.management.SpaceCoverStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Lösch-Funktion für beendete Spaces (ADR 0021, Nachtrag 02.01.2027: gelöscht heißt ganz weg). Geprüft werden die
 * vollständige Entfernung in einem Vorgang, der Abbruch an jedem Schritt mit echten Dateien im Testordner, der Altbestand mit
 * `DELETED` und dass beendete Spaces mit Medien beim Start unberührt bleiben.
 */
@RunWith(RobolectricTestRunner::class)
class SpacePurgeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var spacesDir: File
    private lateinit var database: SpacesDatabase
    private lateinit var covers: SpaceCoverStore
    private val forgotten = mutableListOf<SpaceId>()
    private var failForget = false

    @Before
    fun setUp() {
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext<Context>(), spacesDir)
        covers = SpaceCoverStore(spacesDir)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun purger(): SpacePurge =
        SpacePurge(database, covers) { id ->
            if (failForget) throw IllegalStateException("Abbruch im Test")
            forgotten += id
        }

    @Test
    fun aDeletedLeftoverStaysInTheListUntilItIsGoneAndIsNoLongerRunning() {
        // Zwischenzustand mit übrig gebliebenem Verzeichnis (Abbruch nach dem Übergang, vor dem Entfernen der Zeile).
        insertSpace(ID, "DELETED", purging = false)
        dir().apply { mkdirs() }.resolve("cover-$SHA256").writeText("bild")

        val listed = runBlocking { database.spaces().observeAll().first() }.map { it.id }
        assertEquals(listOf(ID), listed)
        assertEquals("DELETED", runBlocking { database.spaces().observe(ID).first() }?.status)

        assertEquals(PurgeResult.Purged, runBlocking { purger().purge(SpaceId(ID)) })

        assertNull(runBlocking { database.spaces().find(ID) })
        assertFalse(dir().exists())
        assertTrue(runBlocking { database.spaces().observeAll().first() }.isEmpty())
        assertTrue(purger().runningIds.value.isEmpty())
    }

    @Test
    fun aRunningPurgeIsMarkedWhileItRunsAndUnmarkedAfterwards() {
        insertSpace(ID, "ENDED", purging = false)
        insertMedium(ID)
        val seen = mutableListOf<Set<String>>()
        // Der Vergessen-Schritt läuft mitten in der Löschung: dort muss der Space als laufend gemerkt sein.
        lateinit var recording: SpacePurge
        recording =
            SpacePurge(database, covers, forgetVault = { id ->
                seen += recording.runningIds.value
                forgotten += id
            })

        runBlocking { recording.purge(SpaceId(ID)) }

        assertEquals(listOf(setOf(ID)), seen)
        assertTrue(recording.runningIds.value.isEmpty())
    }

    @Test
    fun aFailedRetryKeepsTheEntryInTheListWithItsMarkerAndTheNextTryRemovesIt() {
        // Der erste Versuch scheitert mitten in der Löschung. Der Eintrag bleibt sichtbar, der nächste Versuch schafft ihn weg.
        insertSpace(ID, "ENDED", purging = false)
        insertMedium(ID)
        failForget = true
        try {
            runBlocking { purger().purge(SpaceId(ID)) }
            fail("Der Abbruch muss den Vorgang unterbrechen")
        } catch (expected: IllegalStateException) {
            // Erwartet: erster Versuch gescheitert.
        }

        val listed = runBlocking { database.spaces().observeAll().first() }
        assertEquals(listOf(ID), listed.map { it.id })
        assertEquals(true, listed.single().purging)
        assertTrue(purger().runningIds.value.isEmpty())

        failForget = false
        assertEquals(PurgeResult.Purged, runBlocking { purger().purge(SpaceId(ID)) })
        assertNull(runBlocking { database.spaces().find(ID) })
        assertTrue(runBlocking { database.spaces().observeAll().first() }.isEmpty())
    }

    @Test
    fun sofortWithMediaRemovesFilesAndEntryRightAway() {
        // Bestätigtes „Sofort löschen“ beim Beenden: Medien, Teilnehmer, Verzeichnis und Zeile gehen direkt, ohne Prüfzyklus.
        insertSpace(ID, "ENDED", purging = false, retentionDays = 0)
        insertMedium(ID)
        insertParticipant(ID)
        dir().apply { mkdirs() }.resolve("abc").writeText("datei")
        dir().resolve("cover-$SHA256").writeText("bild")

        val result = runBlocking { purger().purgeSofortAfterEnd(SpaceId(ID)) }

        assertEquals(PurgeResult.Purged, result)
        assertNull(runBlocking { database.spaces().find(ID) })
        assertTrue(runBlocking { database.media().allOf(ID) }.isEmpty())
        assertTrue(runBlocking { database.participants().activeOf(ID) }.isEmpty())
        assertFalse(dir().exists())
        assertEquals(listOf(SpaceId(ID)), forgotten)
    }

    @Test
    fun aRetentionGreaterThanZeroIsNotPurgedByTheSofortPath() {
        insertSpace(ID, "ENDED", purging = false, retentionDays = 1)
        insertMedium(ID)
        dir().apply { mkdirs() }.resolve("abc").writeText("datei")

        assertEquals(PurgeResult.NotEnded, runBlocking { purger().purgeSofortAfterEnd(SpaceId(ID)) })
        assertEquals("ENDED", runBlocking { database.spaces().find(ID) }?.status)
        assertEquals(false, runBlocking { database.spaces().find(ID) }?.purging)
        assertTrue(runBlocking { database.media().allOf(ID) }.isNotEmpty())
        assertTrue(dir().resolve("abc").exists())
        assertTrue(forgotten.isEmpty())
    }

    @Test
    fun aChangedRetentionIsNotPurgedByTheSofortPath() {
        // Die Frist wurde nach dem Ende geändert: Dann ist „Sofort“ nicht mehr die gültige Frist.
        insertSpace(ID, "ENDED", purging = false, retentionDays = 0, retentionUntil = 9_000L)
        insertMedium(ID)

        assertEquals(PurgeResult.NotEnded, runBlocking { purger().purgeSofortAfterEnd(SpaceId(ID)) })
        assertTrue(runBlocking { database.media().allOf(ID) }.isNotEmpty())
    }

    @Test
    fun aRunningSpaceIsNotPurgedByTheSofortPath() {
        insertSpace(ID, "ACTIVE", purging = false, retentionDays = 0)
        insertMedium(ID)
        dir().apply { mkdirs() }.resolve("abc").writeText("datei")

        assertEquals(PurgeResult.NotEnded, runBlocking { purger().purgeSofortAfterEnd(SpaceId(ID)) })
        assertEquals("ACTIVE", runBlocking { database.spaces().find(ID) }?.status)
        assertTrue(dir().resolve("abc").exists())
    }

    @Test
    fun anAbortInTheSofortPurgeIsContinuedByTheNextStart() {
        insertSpace(ID, "ENDED", purging = false, retentionDays = 0)
        insertMedium(ID)
        dir().apply { mkdirs() }.resolve("cover-$SHA256").writeText("bild")

        failForget = true
        try {
            runBlocking { purger().purgeSofortAfterEnd(SpaceId(ID)) }
            fail("Der Abbruch muss den Vorgang unterbrechen")
        } catch (expected: IllegalStateException) {
            // Erwartet: die Löschung ist mitten im Vorgang abgebrochen.
        }
        assertEquals(true, runBlocking { database.spaces().find(ID) }?.purging)

        failForget = false
        assertEquals(1, runBlocking { purger().resumeAll() })
        assertNull(runBlocking { database.spaces().find(ID) })
        assertFalse(dir().exists())
    }

    private fun dir(id: String = ID): File = File(spacesDir, id)

    @Test
    fun purgingAnEndedSpaceRemovesTheEntryMediaParticipantsAndTheWholeFolder() {
        insertSpace(ID, "ENDED", purging = false)
        insertMedium(ID)
        insertParticipant(ID)
        dir().apply { mkdirs() }.resolve("abc").writeText("datei")
        dir().resolve("cover-$SHA256").writeText("bild")

        val result = runBlocking { purger().purge(SpaceId(ID)) }

        assertEquals(PurgeResult.Purged, result)
        assertNull(runBlocking { database.spaces().find(ID) })
        assertTrue(runBlocking { database.media().allOf(ID) }.isEmpty())
        assertTrue(runBlocking { database.participants().activeOf(ID) }.isEmpty())
        assertFalse(dir().exists())
        assertEquals(listOf(SpaceId(ID)), forgotten)
    }

    @Test
    fun anActiveSpaceIsNeverPurged() {
        insertSpace(ID, "ACTIVE", purging = false)
        dir().apply { mkdirs() }.resolve("abc").writeText("datei")

        assertEquals(PurgeResult.NotEnded, runBlocking { purger().purge(SpaceId(ID)) })
        assertEquals("ACTIVE", runBlocking { database.spaces().find(ID) }?.status)
        assertTrue(dir().resolve("abc").exists())
        assertTrue(forgotten.isEmpty())
    }

    @Test
    fun aMissingSpaceCountsAsPurged() {
        assertEquals(PurgeResult.Purged, runBlocking { purger().purge(SpaceId(ID)) })
    }

    @Test
    fun anAbortBeforeAnyFileIsGoneLeavesTheSpaceWithTheMarkerAndNothingRemoved() {
        insertSpace(ID, "ENDED", purging = false)
        insertMedium(ID)
        dir().apply { mkdirs() }.resolve("abc").writeText("datei")

        failForget = true
        try {
            runBlocking { purger().purge(SpaceId(ID)) }
            fail("Der Abbruch muss den Vorgang unterbrechen")
        } catch (expected: IllegalStateException) {
            // Erwartet: Die Löschung ist vor den Dateien abgebrochen.
        }

        assertEquals(true, runBlocking { database.spaces().find(ID) }?.purging)
        assertEquals("ENDED", runBlocking { database.spaces().find(ID) }?.status)
        assertTrue(runBlocking { database.media().allOf(ID) }.isNotEmpty())
        assertTrue(dir().resolve("abc").exists())
    }

    @Test
    fun anAbortAfterTheMediaAreGoneResumesAndRemovesTheEntry() {
        // Zustand nach dem Entfernen der Medien, vor der Transaktion: Merkmal gesetzt, Medien-Dateien weg, Zeilen noch da.
        insertSpace(ID, "ENDED", purging = true)
        insertMedium(ID)
        dir().apply { mkdirs() }.resolve("cover-$SHA256").writeText("bild")

        val resumed = runBlocking { purger().resumeAll() }

        assertEquals(1, resumed)
        assertNull(runBlocking { database.spaces().find(ID) })
        assertFalse(dir().exists())
    }

    @Test
    fun anAbortAfterTheTransactionLeavesDeletedWithTheCoverAndTheStartRemovesIt() {
        // Zustand nach dem Übergang nach `DELETED`, vor dem Entfernen des Verzeichnisses.
        insertSpace(ID, "DELETED", purging = false)
        dir().apply { mkdirs() }.resolve("cover-$SHA256").writeText("bild")

        runBlocking { purger().resumeAll() }

        assertNull(runBlocking { database.spaces().find(ID) })
        assertFalse(dir().exists())
    }

    @Test
    fun anAbortAfterTheFolderIsGoneLeavesDeletedAndTheStartRemovesTheEntry() {
        // Zustand nach dem Entfernen des Verzeichnisses, vor dem Löschen der Zeile.
        insertSpace(ID, "DELETED", purging = false)

        runBlocking { purger().resumeAll() }

        assertNull(runBlocking { database.spaces().find(ID) })
    }

    @Test
    fun aPurgeThatRunsTwiceDoesNotFail() {
        insertSpace(ID, "ENDED", purging = false)

        runBlocking {
            purger().purge(SpaceId(ID))
            assertEquals(PurgeResult.Purged, purger().purge(SpaceId(ID)))
        }
    }

    @Test
    fun resumeAllOnlyTouchesSpacesWithTheMarkerOrDeletedState() {
        insertSpace(ID, "ENDED", purging = true)
        insertSpace(OTHER_ID, "ENDED", purging = false)

        val resumed = runBlocking { purger().resumeAll() }

        assertEquals(1, resumed)
        assertNull(runBlocking { database.spaces().find(ID) })
        assertEquals("ENDED", runBlocking { database.spaces().find(OTHER_ID) }?.status)
    }

    @Test
    fun anEndedSpaceWithMediaIsUntouchedOnStart() {
        // Beendete, nicht gelöschte Spaces mit Medien bleiben beim Start unberührt (ADR 0021, Aufbewahrung).
        insertSpace(ID, "ENDED", purging = false)
        insertMedium(ID)
        dir().apply { mkdirs() }.resolve("abc").writeText("datei")

        val resumed = runBlocking { purger().resumeAll() }

        assertEquals(0, resumed)
        assertEquals("ENDED", runBlocking { database.spaces().find(ID) }?.status)
        assertTrue(runBlocking { database.media().allOf(ID) }.isNotEmpty())
        assertTrue(dir().resolve("abc").exists())
    }

    @Test
    fun anInterruptedSpaceWithMediaIsNotRemovedOnStartWithoutItsMarker() {
        // Ein Space mit Medien, dessen Löschung nie begann, wird nicht wie ein `DELETED`-Rest behandelt.
        insertSpace(ID, "ENDED", purging = false)
        insertMedium(ID)

        runBlocking { purger().resumeAll() }

        assertTrue(runBlocking { database.media().allOf(ID) }.isNotEmpty())
    }

    @Test
    fun aDeletedLeftoverWithATempFileIsRemovedEntirelyOnStart() {
        // Altbestand aus v0.3.0-rc.2 oder Absturz nach der Löschung mit Teildatei im Ordner (ADR 0021, 3.6d-2).
        insertSpace(ID, "DELETED", purging = false)
        val dir = dir().apply { mkdirs() }
        dir.resolve("cover-$SHA256").writeText("titelbild")
        dir.resolve("tmp-abc123.part").writeText("teil")

        runBlocking { purger().resumeAll() }

        assertFalse(dir.exists())
        assertNull(runBlocking { database.spaces().find(ID) })
    }

    @Test
    fun aDeletedSpaceWithoutFolderGetsNoFolderOnStart() {
        insertSpace(ID, "DELETED", purging = false)

        runBlocking { purger().resumeAll() }

        assertFalse(dir().exists())
        assertNull(runBlocking { database.spaces().find(ID) })
    }

    private fun insertSpace(
        id: String,
        status: String,
        purging: Boolean,
        retentionDays: Int = 1,
        retentionUntil: Long? = null,
    ) {
        runBlocking {
            database.spaces().upsert(
                SpaceEntity(
                    id = id,
                    name = "Test",
                    colorIndex = 1,
                    coverSha256 = null,
                    lifetimePreset = "ONE_DAY",
                    lifetimeUntil = null,
                    retentionDays = retentionDays,
                    storageLimitBytes = 4L * 1024 * 1024 * 1024,
                    status = status,
                    createdAt = 1_000L,
                    updatedAt = 2_000L,
                    endedAt = if (status == "ENDED") 2_000L else null,
                    retentionUntil = retentionUntil,
                    purging = purging,
                ),
            )
        }
    }

    private fun insertMedium(spaceId: String) {
        runBlocking {
            database.media().insert(
                MediaEntity(
                    id = MEDIUM_ID,
                    spaceId = spaceId,
                    sha256 = SHA256,
                    mime = "image/jpeg",
                    sizeBytes = 12L,
                    originalName = "bild.jpg",
                    uploaderId = UPLOADER_ID,
                    createdAt = 1_500L,
                    state = "READY",
                ),
            )
        }
    }

    private fun insertParticipant(spaceId: String) {
        runBlocking {
            database.participants().insert(
                ParticipantEntity(
                    id = UPLOADER_ID,
                    spaceId = spaceId,
                    displayName = "Gast",
                    nameKey = "gast",
                    role = "GUEST",
                    tokenHash = TOKEN_HASH,
                    createdAt = 1_000L,
                ),
            )
        }
    }

    private companion object {
        const val ID = "AAAAAAAAAAAAAAAAAAAAAA"
        const val OTHER_ID = "BBBBBBBBBBBBBBBBBBBBBB"
        const val MEDIUM_ID = "CCCCCCCCCCCCCCCCCCCCCC"
        const val UPLOADER_ID = "DDDDDDDDDDDDDDDDDDDDDD"
        const val SHA256 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val TOKEN_HASH = "0000000000000000000000000000000000000000000000000000000000000000"
    }
}
