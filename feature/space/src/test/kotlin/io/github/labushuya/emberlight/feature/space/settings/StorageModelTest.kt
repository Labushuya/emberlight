package io.github.labushuya.emberlight.feature.space.settings

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Werte der App-Belegung und der Fehlerzweig der Abfragen (ADR 0035). */
class StorageModelTest {
    @Test
    fun theCacheIsTakenOutOfTheDataSoItAppearsOnce() {
        val storage = AppStorage.of(appBytes = 30L, dataBytes = 100L, cacheBytes = 40L)

        assertEquals(30L, storage.app)
        assertEquals(60L, storage.data)
        assertEquals(40L, storage.cache)
        assertEquals("Gesamt ist App plus Daten mit Cache, ohne Doppelzählung", 130L, storage.total)
    }

    @Test
    fun negativeValuesFromTheSystemAreClampedToZero() {
        val storage = AppStorage.of(appBytes = -1L, dataBytes = -10L, cacheBytes = -20L)

        assertEquals(0L, storage.app)
        assertEquals(0L, storage.data)
        assertEquals(0L, storage.cache)
    }

    @Test
    fun aSuccessfulQueryIsReady() =
        runBlocking {
            assertEquals(Load.Ready(7), loadOrFailed { 7 })
        }

    @Test
    fun aFailingQueryBecomesAFailedRowInsteadOfACrash() =
        runBlocking {
            assertEquals(Load.Failed, loadOrFailed<Int> { throw IOException("gelesen fehlgeschlagen") })
        }

    @Test
    fun cancellationIsNotSwallowed() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                loadOrFailed<Int> { throw CancellationException("abgebrochen") }
            }
        }
    }

    @Test
    fun theTotalOfAnEmptyAppIsZero() {
        assertTrue(AppStorage.of(0L, 0L, 0L).total == 0L)
    }
}
