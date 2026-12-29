package io.github.labushuya.emberlight.feature.space.guest

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/** Der Dienst des Gasts läuft nur, solange der Gast im Space ist (ADR 0033). */
@RunWith(RobolectricTestRunner::class)
class GuestServiceTest {
    private val harness = GuestHarness()
    private val previous = GuestService.runtimeSource

    @Before
    fun setUp() {
        GuestService.runtimeSource = { harness.runtime }
    }

    @After
    fun tearDown() {
        GuestService.runtimeSource = previous
        harness.close()
    }

    private fun service() = Robolectric.buildService(GuestService::class.java).create()

    private fun notifications() =
        Shadows.shadowOf(harness.context.getSystemService(NotificationManager::class.java)).allNotifications

    @Test
    fun afterARestartOfTheProcessThereIsNothingToHoldAndItStopsAtOnce() {
        val controller = service()

        val result = controller.get().onStartCommand(null, 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue(Shadows.shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun inTheSpaceItShowsAQuietNoticeWithLeaveAndEndsWithTheSpace() {
        harness.join()
        val controller = service()

        controller.get().onStartCommand(Intent(), 0, 1)
        harness.idle()

        val notice = Shadows.shadowOf(controller.get()).lastForegroundNotification
        assertEquals(GuestService.CHANNEL_ID, notice.channelId)
        assertEquals(1, notice.actions.size)
        assertTrue(!Shadows.shadowOf(controller.get()).isStoppedBySelf)

        controller.get().onStartCommand(Intent().setAction(GuestService.ACTION_LEAVE), 0, 2)
        harness.idle()

        assertEquals(1, harness.links.left)
        assertTrue(Shadows.shadowOf(controller.get()).isStoppedBySelf)
        assertTrue(notifications().isEmpty())
    }
}
