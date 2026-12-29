package io.github.labushuya.emberlight.share.space.upgrade

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.run.PrefsRunBeatStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Der gespeicherte Herzschlag eines laufenden Space übersteht ein Update: Dateiname und Schlüssel bleiben. */
@RunWith(RobolectricTestRunner::class)
class StoredRunBeatUpgradeTest {
    @Test
    fun aBeatWrittenByAPublishedVersionIsStillRead() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context
            .getSharedPreferences("emberlight.space-run", Context.MODE_PRIVATE)
            .edit()
            .putString("space", ID)
            .putLong("started_wall", 1_000L)
            .putLong("started_elapsed", 2_000L)
            .putLong("last_wall", 3_000L)
            .putLong("last_elapsed", 4_000L)
            .putInt("port", 41_234)
            .commit()

        val beat = PrefsRunBeatStore(context).load()

        assertNotNull(beat)
        assertEquals(SpaceId(ID), beat?.spaceId)
        assertEquals(1_000L, beat?.startedAtMillis)
        assertEquals(3_000L, beat?.lastWallMillis)
        assertEquals(41_234, beat?.port)
    }

    private companion object {
        const val ID = "AAAAAAAAAAAAAAAAAAAAAA"
    }
}
