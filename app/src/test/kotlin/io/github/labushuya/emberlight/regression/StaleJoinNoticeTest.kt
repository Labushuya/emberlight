package io.github.labushuya.emberlight.regression

import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.EmberlightApplication
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows

/**
 * Beitrittsanfragen liegen nur im Speicher (ADR 0031). Endet der Prozess, während eine wartet, räumt erst der nächste
 * Start die Meldung dazu weg.
 */
@RunWith(AndroidJUnit4::class)
class StaleJoinNoticeTest {
    @Test
    fun aJoinNoticeLeftByADeadProcessIsGoneAfterTheNextStart() {
        val app = ApplicationProvider.getApplicationContext<EmberlightApplication>()
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.notify(JOIN_NOTIFICATION_ID, Notification.Builder(app, "space_join_requests").build())

        app.onCreate()

        assertNull(Shadows.shadowOf(manager).getNotification(JOIN_NOTIFICATION_ID))
    }

    private companion object {
        const val JOIN_NOTIFICATION_ID = 4_717
    }
}
