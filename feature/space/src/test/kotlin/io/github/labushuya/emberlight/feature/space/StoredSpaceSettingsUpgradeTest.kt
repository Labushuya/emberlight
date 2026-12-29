package io.github.labushuya.emberlight.feature.space

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.feature.space.retention.RetentionWork
import io.github.labushuya.emberlight.feature.space.setup.SetupStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Was eine Installation über ein Update hinweg behält: die Angaben der Einrichtung und die Namen, unter denen Android
 * und WorkManager Aufträge gespeichert haben. Ein umbenannter Worker würde nach dem Update nicht mehr gefunden.
 */
@RunWith(RobolectricTestRunner::class)
class StoredSpaceSettingsUpgradeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun theSetupAnswersOfAnEarlierInstallationAreKept() {
        context
            .getSharedPreferences("space_setup", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("oem_confirmed", true)
            .putBoolean("asked:android.permission.POST_NOTIFICATIONS", true)
            .commit()

        val store = SetupStore(context)

        assertTrue(store.oemConfirmed())
        assertTrue(store.wasAsked("android.permission.POST_NOTIFICATIONS"))
        assertFalse(store.wasAsked("android.permission.CAMERA"))
    }

    @Test
    fun persistedWorkKeepsItsNamesAcrossUpdates() {
        assertEquals("emberlight.retention-check", RetentionWork.UNIQUE_NAME)
        listOf(
            "io.github.labushuya.emberlight.feature.space.retention.RetentionWorker",
            "io.github.labushuya.emberlight.feature.space.export.SpaceExportWorker",
        ).forEach { name -> Class.forName(name) }
    }
}
