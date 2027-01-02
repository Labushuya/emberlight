package io.github.labushuya.emberlight.feature.space.settings

import io.github.labushuya.emberlight.feature.space.export.SpaceExportQueue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Aufräumen der Reste (ADR 0035). Gezählt und gelöscht wird nur, was die App in den drei Ordnern bekanntermaßen anlegt.
 * Medien liegen nie dort. Die Sperre gilt vor dem Zählen und erneut direkt vor dem Löschen.
 */
class LeftoverCleanerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var guestSpace: File
    private lateinit var guestUpload: File

    @Before
    fun setUp() {
        guestSpace = folder.newFolder("cache", "guest-space")
        guestUpload = folder.newFolder("cache", "guest-upload")
    }

    @Test
    fun summaryCountsOnlyKnownFilesInTheTwoCacheFolders() =
        runBlocking {
            file(guestSpace, "ABC123.preview", 10)
            file(guestSpace, "ABC123.original", 20)
            file(guestSpace, "part12345.tmp", 5)
            file(guestSpace, "notizen.txt", 100)
            file(guestUpload, "upload999.tmp", 7)
            file(folder.root, "ABC123.preview", 1000)

            assertEquals(LeftoverSummary(files = 4, bytes = 42L), cleaner().summary())
        }

    @Test
    fun aMissingFolderCountsAsEmpty() =
        runBlocking {
            val cleaner =
                LeftoverCleaner(
                    File(folder.root, "fehlt"),
                    File(folder.root, "fehlt2"),
                    { emptyList() },
                    ::none,
                    { null },
                )

            assertEquals(LeftoverSummary.NONE, cleaner.summary())
        }

    @Test
    fun cleanDeletesOnlyKnownFilesAndKeepsEverythingElse() =
        runBlocking {
            val known = file(guestSpace, "ABC123.preview", 10)
            val unknown = file(guestSpace, "notizen.txt", 1)
            val upload = file(guestUpload, "upload1.tmp", 1)

            assertEquals(CleanResult.Done(removed = 2, failed = 0), cleaner().clean())

            assertFalse(known.exists())
            assertFalse(upload.exists())
            assertTrue("Fremde Dateien bleiben", unknown.exists())
        }

    @Test
    fun mediaOfAnotherSpaceIsNeverReachable() =
        runBlocking {
            val spaceDir = folder.newFolder("files", "spaces", "SPACE")
            val media = file(spaceDir, "ABC123.preview", 99)
            val original = file(spaceDir, "ABC123.original", 99)

            cleaner(selections = emptyList()).clean()

            assertTrue("Medien eines beendeten Space bleiben unberührt", media.exists())
            assertTrue(original.exists())
        }

    @Test
    fun aRunningLockStopsCleaningBeforeAnyFileIsDeleted() =
        runBlocking {
            val known = file(guestSpace, "ABC123.preview", 10)

            val result = cleaner(block = { CleanupBlock.GUEST_SESSION }).clean()

            assertEquals(CleanResult.Blocked(CleanupBlock.GUEST_SESSION), result)
            assertTrue(known.exists())
        }

    @Test
    fun theLockIsCheckedAgainJustBeforeDeleting() =
        runBlocking {
            val known = file(guestSpace, "ABC123.preview", 10)
            val answers = ArrayDeque(listOf<CleanupBlock?>(null, CleanupBlock.EXPORT))
            val cleaner = cleaner(block = { answers.removeFirst() })

            assertEquals("Beim Anzeigen frei", null, cleaner.blockReason())
            assertEquals("Vor dem Löschen gesperrt", CleanResult.Blocked(CleanupBlock.EXPORT), cleaner.clean())
            assertTrue(known.exists())
        }

    @Test
    fun aLockThatStartsMidwayStopsTheRunBeforeTheNextFile() =
        runBlocking {
            val first = file(guestSpace, "ABC123.preview", 10)
            val second = file(guestSpace, "DEF456.original", 10)
            val third = file(guestUpload, "upload1.tmp", 10)
            // Die Sperre kommt erst nach der ersten Datei: Vor jeder weiteren Datei wird erneut geprüft.
            val answers = ArrayDeque(listOf<CleanupBlock?>(null, null, CleanupBlock.TRANSFER))
            val cleaner = cleaner(block = { answers.removeFirstOrNull() })

            val result = cleaner.clean()

            assertEquals(CleanResult.Blocked(CleanupBlock.TRANSFER), result)
            assertEquals("Nur die erste Datei darf fallen", 2, listOf(first, second, third).count { it.exists() })
        }

    @Test
    fun aPartialFailureIsCountedNotHidden() =
        runBlocking {
            val cleaner =
                LeftoverCleaner(
                    guestSpace,
                    guestUpload,
                    { emptyList() },
                    { SpaceExportQueue.Removal(removed = 1, failed = 2) },
                    { null },
                )

            assertEquals(CleanResult.Done(removed = 1, failed = 2), cleaner.clean())
        }

    @Test
    fun aSymbolicLinkIsNeitherCountedNorFollowedNorDeleted() =
        runBlocking {
            val target = folder.newFile("ziel.preview").apply { writeBytes(ByteArray(50)) }
            val link = Paths.get(guestSpace.path, "LINK.preview")
            try {
                Files.createSymbolicLink(link, target.toPath())
            } catch (unsupported: Exception) {
                Assume.assumeNoException("Symbolische Links sind hier nicht erlaubt", unsupported)
            }

            assertEquals(LeftoverSummary.NONE, cleaner().summary())
            assertEquals(CleanResult.Done(removed = 0, failed = 0), cleaner().clean())
            assertTrue("Das Ziel bleibt liegen", target.exists())
        }

    private fun cleaner(
        block: suspend () -> CleanupBlock? = { null },
        selections: List<File> = emptyList(),
    ) = LeftoverCleaner(guestSpace, guestUpload, { selections }, ::none, block)

    private suspend fun none(): SpaceExportQueue.Removal = SpaceExportQueue.Removal(removed = 0, failed = 0)

    private fun file(
        dir: File,
        name: String,
        size: Int,
    ): File = File(dir, name).apply { writeBytes(ByteArray(size)) }
}
