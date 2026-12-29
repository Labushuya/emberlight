package io.github.labushuya.emberlight.share.server

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.SpaceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Merker des Dienstes, die ein Update überstehen müssen: gesendete Hinweise zum Ende und ein wartender Start. Die
 * Schlüssel stehen ausgeschrieben, so wie veröffentlichte Versionen sie gespeichert haben. Die Dateinamen
 * (`emberlight.end-notices`, `emberlight.queued-start`) gehören dem Dienst.
 */
@RunWith(RobolectricTestRunner::class)
class StoredServerSettingsUpgradeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aQueuedStartOfAnEarlierInstallationIsStillKnown() {
        val prefs = context.getSharedPreferences("emberlight.queued-start", Context.MODE_PRIVATE)
        assertNull(QueuedStartStore(prefs).queued())
        prefs.edit().putString("queued-start", ID).commit()

        assertEquals(SpaceId(ID), QueuedStartStore(prefs).queued())
        QueuedStartStore(prefs).clear()
        assertNull(QueuedStartStore(prefs).queued())
    }

    @Test
    fun sentEndNoticesAreRememberedPerSpace() {
        val prefs = context.getSharedPreferences("emberlight.end-notices", Context.MODE_PRIVATE)
        PrefsEndNoticeStore(prefs).markWarned(ID)

        val reread = PrefsEndNoticeStore(prefs)

        assertTrue(reread.warned(ID))
        assertFalse(reread.ended(ID))
        assertFalse(reread.warned("anderer"))
    }

    private companion object {
        const val ID = "AAAAAAAAAAAAAAAAAAAAAA"
    }
}
