package io.github.labushuya.emberlight.core.media.store

import io.github.labushuya.emberlight.core.media.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStoreQueryTest {
    @Test
    fun imageProjectionContainsAllFields() {
        val columns = MediaStoreQuery.projection(MediaType.IMAGE).toList()
        listOf(
            MediaColumnNames.ID,
            MediaColumnNames.DISPLAY_NAME,
            MediaColumnNames.MIME_TYPE,
            MediaColumnNames.SIZE,
            MediaColumnNames.WIDTH,
            MediaColumnNames.HEIGHT,
            MediaColumnNames.DATE_TAKEN,
            MediaColumnNames.DATE_MODIFIED,
            MediaColumnNames.DATE_ADDED,
            MediaColumnNames.BUCKET_ID,
            MediaColumnNames.BUCKET_DISPLAY_NAME,
            MediaColumnNames.ORIENTATION,
        ).forEach { assertTrue(it, columns.contains(it)) }
        assertFalse(columns.contains(MediaColumnNames.DURATION))
    }

    @Test
    fun videoProjectionHasDurationOrientationAndVolume() {
        val columns = MediaStoreQuery.projection(MediaType.VIDEO).toList()
        assertTrue(columns.contains(MediaColumnNames.DURATION))
        assertTrue(columns.contains(MediaColumnNames.ORIENTATION))
        assertTrue(columns.contains(MediaColumnNames.RELATIVE_PATH))
        assertTrue(columns.contains(MediaColumnNames.VOLUME_NAME))
    }

    @Test
    fun pendingItemsAreExcluded() {
        assertEquals("is_pending = 0", MediaStoreQuery.selection())
    }

    @Test
    fun projectionHasNoDuplicateColumns() {
        for (type in MediaType.entries) {
            val columns = MediaStoreQuery.projection(type).toList()
            assertEquals("$type", columns.distinct(), columns)
        }
    }
}
