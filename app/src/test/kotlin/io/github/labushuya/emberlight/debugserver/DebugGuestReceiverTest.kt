package io.github.labushuya.emberlight.debugserver

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Die Ergebnisse gehen an `adb` zurück, auch wenn der Empfänger dafür nebenläufig arbeitet (goAsync). */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class DebugGuestReceiverTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    private val context: Context = ApplicationProvider.getApplicationContext()

    /**
     * Der Empfänger legt den Aufenthalt als Gast an, samt Aufräumen auf einem Hintergrund-Thread. Liefe das nach dem Ende
     * der Testumgebung weiter, meldete erst ein späterer Test desselben Prozesses den Fehler
     * (`UncaughtExceptionsBeforeTest`).
     */
    @After
    fun tearDown() {
        val ended = EntryPointAccessors.fromApplication(context, DebugGuestEntry::class.java).runtime().shutdown()
        var rounds = 0
        while (!ended.isCompleted && rounds++ < 500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (!ended.isCompleted) Thread.sleep(10)
        }
        assertTrue("Aufenthalt als Gast läuft noch", ended.isCompleted)
    }

    private fun ordered(action: String): String? {
        shadowOf(context as Application).grantPermissions("android.permission.DUMP")
        var done = false
        var data: String? = null
        val result =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    data = resultData
                    done = true
                }
            }
        context.sendOrderedBroadcast(
            Intent(action).setClassName(context, DebugGuestReceiver::class.java.name),
            null,
            result,
            null,
            0,
            null,
            null,
        )
        var rounds = 0
        while (!done && rounds++ < 500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (!done) Thread.sleep(10)
        }
        assertTrue("Keine Antwort auf $action", done)
        return data
    }

    @Test
    fun theDebugBuildRecordsTheWifiRequests() {
        val trace = EntryPointAccessors.fromApplication(context, DebugGuestEntry::class.java).trace()

        trace.record("probe")

        assertTrue(trace.entries().any { it.text.startsWith("probe") })
    }

    @Test
    fun transfersAnswersWithAnEmptyListAndNotWithNothing() {
        assertEquals("", ordered(DebugGuestReceiver.ACTION_TRANSFERS))
    }

    @Test
    fun checksumsReportTheGeneratedSources() {
        val directory = File(context.cacheDir, "debug-media").apply { mkdirs() }
        File(directory, "emberlight-test-1.jpg").writeText("abc")

        assertEquals(
            "quelle emberlight-test-1.jpg ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ordered(DebugGuestReceiver.ACTION_CHECKSUMS),
        )
    }

    @Test
    fun downloadOutsideASpaceSaysSo() {
        assertEquals("nicht-im-space", ordered(DebugGuestReceiver.ACTION_DOWNLOAD))
    }

    @Test
    fun removingOutsideASpaceSaysSo() {
        assertEquals("nicht-im-space", ordered(DebugGuestReceiver.ACTION_REMOVE_OWN))
    }

    @Test
    fun aHostUploadWithoutARunningSpaceSaysSo() {
        assertEquals("aus", ordered(DebugGuestReceiver.ACTION_HOST_UPLOAD))
    }

    @Test
    fun withoutDownloadsTheListIsEmpty() {
        assertEquals("", ordered(DebugGuestReceiver.ACTION_DOWNLOADS))
    }

    @Test
    fun anUploadOfAnUnknownKindSaysSo() {
        assertEquals("unbekannte-art", ordered(DebugGuestReceiver.ACTION_UPLOAD))
    }
}
