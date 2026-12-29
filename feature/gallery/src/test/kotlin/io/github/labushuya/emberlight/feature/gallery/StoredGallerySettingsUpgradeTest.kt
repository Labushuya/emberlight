package io.github.labushuya.emberlight.feature.gallery

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.feature.gallery.permission.DataStorePermissionPromptStore
import io.github.labushuya.emberlight.feature.gallery.timeline.DataStoreZoomLevelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Gespeicherte Einstellungen der Galerie aus veröffentlichten Versionen (seit `v0.2.0`): Zoomstufe des Rasters und
 * „schon nach Medien gefragt“. Die Dateien werden unabhängig von der App geschrieben, mit den Namen und Schlüsseln von
 * damals, und dann mit den heutigen Speichern gelesen.
 *
 * DataStore hält je Prozess eine Instanz pro Datei. Ein eigener Klassenlader (`instrumentedPackages`) stellt sicher,
 * dass kein anderer Test den Speicher vorher geöffnet hat.
 */
@RunWith(RobolectricTestRunner::class)
@Config(instrumentedPackages = ["io.github.labushuya.emberlight.isolated.gallerysettings"])
class StoredGallerySettingsUpgradeTest {
    @Test
    fun theSettingsOfAnEarlierInstallationAreStillRead() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        write(context, "timeline_zoom") { it[intPreferencesKey("zoom_level")] = 4 }
        write(context, "permission_prompt") { it[booleanPreferencesKey("media_permission_asked")] = true }

        runBlocking {
            assertEquals(4, DataStoreZoomLevelStore(context).level.first())
            assertTrue(DataStorePermissionPromptStore(context).askedBefore.first())
        }
    }

    private fun write(
        context: Context,
        name: String,
        change: (MutablePreferences) -> Unit,
    ) {
        val job = Job()
        val file = File(context.filesDir, "datastore/$name.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        runBlocking {
            store.edit { change(it) }
            job.cancelAndJoin()
        }
        assertTrue(file.isFile)
    }
}
