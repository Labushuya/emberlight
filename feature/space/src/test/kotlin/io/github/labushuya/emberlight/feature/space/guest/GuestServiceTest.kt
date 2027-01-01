package io.github.labushuya.emberlight.feature.space.guest

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.WifiEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowPowerManager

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
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        val public = notice.publicVersion.extras
        assertTrue("$public", "Grillabend" !in "${public.getCharSequence(Notification.EXTRA_TITLE)}")
        assertEquals(null, public.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(1, notice.actions.size)
        assertTrue(!Shadows.shadowOf(controller.get()).isStoppedBySelf)

        controller.get().onStartCommand(Intent().setAction(GuestService.ACTION_LEAVE), 0, 2)
        harness.idle()

        assertEquals(1, harness.links.left)
        assertTrue(Shadows.shadowOf(controller.get()).isStoppedBySelf)
        assertTrue(notifications().isEmpty())
    }

    @Test
    fun theLocksAreHeldOnlyWhileConnected() {
        harness.join()
        val controller = service()
        controller.get().onStartCommand(Intent(), 0, 1)
        harness.idle()
        val wake = ShadowPowerManager.getLatestWakeLock()
        assertTrue(wake.isHeld)

        // Der Gastgeber verschwindet, das Handy des Gasts liegt mit dunklem Display da.
        harness.session.setForeground(false)
        harness.wifi.emit(WifiEvent.Lost)
        harness.idle(60)

        assertTrue(!wake.isHeld)
        assertTrue(!Shadows.shadowOf(controller.get()).isStoppedBySelf)

        harness.session.setForeground(true)
        harness.idle(60)

        assertEquals(GuestState.Joined("Grillabend"), harness.session.state.value)
        assertTrue(wake.isHeld)
        controller.destroy()
        assertTrue(!wake.isHeld)
    }

    @Test
    fun theLocksAreReleasedBeforeTheFirstNewRequest() {
        harness.join()
        val controller = service()
        controller.get().onStartCommand(Intent(), 0, 1)
        harness.idle()
        val wake = ShadowPowerManager.getLatestWakeLock()
        val wifiLocks = Shadows.shadowOf(harness.context.getSystemService(WifiManager::class.java))
        assertEquals(1, wifiLocks.activeLockCount)
        val heldAtRequest = mutableListOf<Boolean>()
        harness.wifi.onRequest = { heldAtRequest += wake.isHeld || wifiLocks.activeLockCount > 0 }

        // WLAN aus und wieder an: Der erste Versuch folgt ohne Pause.
        harness.wifi.enabled.value = false
        harness.wifi.emit(WifiEvent.Lost)
        harness.idle()
        harness.wifi.enabled.value = true
        harness.idle()
        // Verlust bei eingeschaltetem WLAN: Der erste Versuch folgt nach der Pause.
        harness.wifi.emit(WifiEvent.Lost)
        harness.idle(5)

        assertEquals(listOf(false, false), heldAtRequest)
        controller.destroy()
    }
}
