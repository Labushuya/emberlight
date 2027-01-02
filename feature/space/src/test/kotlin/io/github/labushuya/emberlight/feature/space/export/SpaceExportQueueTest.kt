package io.github.labushuya.emberlight.feature.space.export

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Auswahldateien der Übernahme (ADR 0022). Ein Auftrag, der nie startet, liest seine Datei nie. Die Datei darf trotzdem
 * nicht liegen bleiben, wenn der Auftrag abgebrochen oder gar nicht erst eingereiht wird. Reste sind nur Dateien ohne
 * wartenden, laufenden oder blockierten Auftrag.
 */
@RunWith(RobolectricTestRunner::class)
class SpaceExportQueueTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        SpaceExportQueue.selectionDirectory(context).deleteRecursively()
    }

    @Test
    fun cancellingAWaitingExportRemovesItsSelectionFile() =
        runBlocking {
            SpaceExportQueue.enqueue(context, SPACE, listOf("medium-1"), WAITING_MILLIS)
            assertEquals(1, selectionFiles().size)

            SpaceExportQueue.cancel(context, SPACE)

            assertEquals(
                "Ein abgebrochener, nie gestarteter Auftrag lässt keine Datei zurück",
                0,
                selectionFiles().size,
            )
        }

    @Test
    fun aRequestThatIsDroppedBecauseAnExportWaitsLeavesNoSelectionBehind() =
        runBlocking {
            SpaceExportQueue.enqueue(context, SPACE, listOf("medium-1"), WAITING_MILLIS)

            val dropped = SpaceExportQueue.enqueue(context, SPACE, listOf("medium-2"), WAITING_MILLIS)

            assertNull("Ein verworfener Auftrag wird nicht eingereiht", dropped)
            assertEquals("Der verworfene zweite Auftrag darf keine Datei hinterlassen", 1, selectionFiles().size)
        }

    @Test
    fun aWaitingSelectionIsNeverCountedAsLeftover() =
        runBlocking {
            SpaceExportQueue.enqueue(context, SPACE, listOf("medium-1"), WAITING_MILLIS)

            assertEquals(emptyList<File>(), SpaceExportQueue.leftovers(context))
            assertEquals(SpaceExportQueue.Removal(0, 0), SpaceExportQueue.removeLeftovers(context))
            assertEquals("Die Datei eines wartenden Auftrags bleibt", 1, selectionFiles().size)
        }

    @Test
    fun anOrphanedSelectionIsRemovedAndCounted() =
        runBlocking {
            val orphan = File(SpaceExportQueue.selectionDirectory(context).apply { mkdirs() }, "$SPACE-x.txt")
            orphan.writeText("medium-1")

            assertEquals(listOf(orphan.name), SpaceExportQueue.leftovers(context).map { it.name })
            assertEquals(SpaceExportQueue.Removal(removed = 1, failed = 0), SpaceExportQueue.removeLeftovers(context))
            assertTrue("Der Rest ist weg", !orphan.exists())
        }

    private fun selectionFiles() =
        SpaceExportQueue
            .selectionDirectory(context)
            .listFiles()
            ?.filter { it.isFile }
            .orEmpty()

    private companion object {
        const val SPACE = "BBBBBBBBBBBBBBBBBBBBBB"

        /** Ein Auftrag, der erst in einer Stunde startet: er wartet, bis der Test ihn abbricht. */
        const val WAITING_MILLIS = 3_600_000L
    }
}
