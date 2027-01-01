package io.github.labushuya.emberlight.feature.space.export

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Auswahldateien der Übernahme (ADR 0022). Ein Auftrag, der nie startet, liest seine Datei nie. Die Datei darf trotzdem
 * nicht liegen bleiben, wenn der Auftrag abgebrochen oder gar nicht erst eingereiht wird.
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

    /** Ein Auftrag, der erst in einer Stunde startet: er wartet, bis der Test ihn abbricht. */
    private val waitingHour = 3_600_000L

    @Test
    fun cancellingAWaitingExportRemovesItsSelectionFile() {
        SpaceExportQueue.enqueue(context, SPACE, listOf("medium-1"), waitingHour)
        assertEquals(1, selectionFiles().size)

        SpaceExportQueue.cancel(context, SPACE)

        assertEquals("Ein abgebrochener, nie gestarteter Auftrag lässt keine Datei zurück", 0, selectionFiles().size)
    }

    @Test
    fun aRequestThatIsDroppedBecauseAnExportWaitsLeavesNoSelectionBehind() {
        SpaceExportQueue.enqueue(context, SPACE, listOf("medium-1"), waitingHour)

        SpaceExportQueue.enqueue(context, SPACE, listOf("medium-2"), waitingHour)

        assertEquals("Der verworfene zweite Auftrag darf keine Datei hinterlassen", 1, selectionFiles().size)
    }

    private fun selectionFiles() =
        SpaceExportQueue.selectionDirectory(context).listFiles()?.filter { it.isFile }.orEmpty()

    private companion object {
        const val SPACE = "BBBBBBBBBBBBBBBBBBBBBB"
    }
}
