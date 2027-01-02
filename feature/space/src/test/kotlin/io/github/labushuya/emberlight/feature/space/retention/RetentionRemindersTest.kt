package io.github.labushuya.emberlight.feature.space.retention

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.management.SpaceCoverStore
import io.github.labushuya.emberlight.share.space.retention.PurgeResult
import io.github.labushuya.emberlight.share.space.retention.RetentionChange
import io.github.labushuya.emberlight.share.space.retention.RetentionRepository
import io.github.labushuya.emberlight.share.space.retention.RetentionRules
import io.github.labushuya.emberlight.share.space.retention.SpacePurge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Erinnerungen zur Aufbewahrung (Paket 3.6b, ADR 0021) mit festen Zeitwerten: fällige Erinnerung, Nachholen nach einem
 * Neustart ohne Doppelte, fehlende Berechtigung, Wecker zum nächsten Zeitpunkt, Aktionen ohne direktes Löschen.
 */
@RunWith(org.robolectric.RobolectricTestRunner::class)
@Config(sdk = [33])
class RetentionRemindersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val day = RetentionRules.DAY_MILLIS
    private val hour = RetentionRules.HOUR_MILLIS
    private lateinit var database: SpacesDatabase
    private lateinit var repository: RetentionRepository
    private lateinit var reminders: RetentionReminders
    private lateinit var spacesDir: File

    /** Ende vor 13 Stunden, eine Frist von einem Tag: die Erinnerung liegt bei Ende plus 12 Stunden und ist fällig. */
    private val endedAt = 1_000_000_000_000L
    private val now = endedAt + 13 * hour

    @Before
    fun setUp() {
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(context, spacesDir)
        repository = RetentionRepository(database, SpacePurge(database, SpaceCoverStore(spacesDir)) {})
        reminders = RetentionReminders(context, repository, RetentionNotifier(context))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun aDueReminderIsShownOnceAndNotRepeatedAfterARestart() {
        grantNotifications()
        insertEnded(ID, retentionDays = 1)

        runBlocking { reminders.checkNow(now) }
        assertEquals(1, shownNotifications())
        assertEquals(endedAt + 12 * hour, runBlocking { database.spaces().find(ID) }?.retentionRemindedFor)

        // Eine erneute Prüfung: die Erinnerung ist schon gesendet, es kommt keine zweite.
        runBlocking { reminders.checkNow(now) }
        assertEquals(1, shownNotifications())
    }

    @Test
    fun withoutPermissionTheReminderStaysOpenForTheNextCheck() {
        insertEnded(ID, retentionDays = 1)

        runBlocking { reminders.checkNow(now) }

        assertNull(runBlocking { database.spaces().find(ID) }?.retentionRemindedFor)
        assertEquals(0, shownNotifications())
    }

    // Robolectric markiert den Shadow des Weckers als veraltet. Er ist die einzige Sicht auf den geplanten Zeitpunkt.
    @Suppress("DEPRECATION")
    @Test
    fun theNextWakeUpIsSetToTheNextPlannedReminder() {
        insertEnded(ID, retentionDays = 7)

        runBlocking { reminders.checkNow(endedAt + day) }

        val alarm = shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm
        assertEquals(endedAt + 6 * day, alarm?.triggerAtTime)
    }

    @Test
    fun extendingByOneDayKeepsTheSpaceAndPlansTheReminderAgain() {
        insertEnded(ID, retentionDays = 1)

        runBlocking { reminders.extendByOneDay(SpaceId.parse(ID)!!, now) }

        val row = runBlocking { database.spaces().find(ID) }
        assertEquals(endedAt + day + day, row?.retentionUntil)
        assertNull(row?.retentionRemindedFor)
    }

    @Test
    fun changingTheDeadlineStoresItFromNow() {
        insertEnded(ID, retentionDays = 1)

        val result = runBlocking { reminders.changeRetention(SpaceId.parse(ID)!!, days = 3, now = now) }

        assertEquals(RetentionChange.Changed(now + 3 * day), result)
        assertEquals(now + 3 * day, runBlocking { database.spaces().find(ID) }?.retentionUntil)
    }

    @Test
    fun purgingRemovesTheSpaceAndItsOpenReminder() {
        insertEnded(ID, retentionDays = 1)

        val result = runBlocking { reminders.purge(SpaceId.parse(ID)!!) }

        assertEquals(PurgeResult.Purged, result)
        assertNull(runBlocking { database.spaces().find(ID) })
    }

    @Test
    fun anExpiredSpaceWithoutAWarningIsExtendedOnceAndWarnedNotDeleted() {
        grantNotifications()
        insertEnded(ID, retentionDays = 1)

        // Die Frist ist um, ohne Vorwarnung (ADR 0021, Nachtrag 02.01.2027 Teil 3): einmal ein Tag ab jetzt, mit Erinnerung.
        runBlocking { reminders.checkNow(endedAt + day) }

        assertEquals(endedAt + 2 * day, runBlocking { database.spaces().find(ID) }?.retentionUntil)
        assertEquals(1, shownNotifications())
    }

    @Test
    fun aSpaceThatWasWarnedBeforeItsKeepingRunsOutIsDeletedAtTheEnd() {
        grantNotifications()
        insertEnded(ID, retentionDays = 1)

        runBlocking { reminders.checkNow(now) }
        runBlocking { reminders.checkNow(endedAt + day) }

        assertNull(runBlocking { database.spaces().find(ID) })
    }

    @Test
    fun anExtensionHappensOnlyOnceEvenAfterALongClockJumpAndWithoutPermission() {
        insertEnded(ID, retentionDays = 1)

        runBlocking { reminders.checkNow(endedAt + day) }
        // Ohne Berechtigung ist der Zeitpunkt trotzdem vermerkt. Ein Sprung der Uhr verlängert kein zweites Mal.
        assertEquals(endedAt + day, runBlocking { database.spaces().find(ID) }?.retentionRemindedFor)
        runBlocking { reminders.checkNow(endedAt + 30 * day) }

        assertNull(runBlocking { database.spaces().find(ID) })
    }

    @Test
    fun aDeletionKeepsRunningWhenTheCallerLeavesTheScreen() {
        insertEnded(ID, retentionDays = 1)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val slow =
            RetentionRepository(
                database,
                SpacePurge(database, SpaceCoverStore(spacesDir)) {
                    entered.complete(Unit)
                    release.await()
                },
            )
        val leaving = RetentionReminders(context, slow, RetentionNotifier(context))

        runBlocking {
            val caller = launch(Dispatchers.Default) { leaving.purge(SpaceId.parse(ID)!!) }
            entered.await()
            // Die Ansicht wird verlassen, während die Löschung noch läuft.
            caller.cancel()
            release.complete(Unit)
            withTimeout(5_000) {
                while (database.spaces().find(ID) != null) delay(20)
            }
        }

        assertNull(runBlocking { database.spaces().find(ID) })
    }

    @Test
    fun theStartupExtendsWhatExpiredWhileTheAppWasNotRunningAndWarnsInsteadOfDeleting() {
        grantNotifications()
        insertEnded(ID, retentionDays = 1)

        runBlocking { reminders.startupCatchUp() }

        val row = runBlocking { database.spaces().find(ID) }
        assertTrue(row?.retentionUntil != null && row.retentionUntil!! > System.currentTimeMillis())
        assertEquals(1, shownNotifications())
    }

    @Suppress("DEPRECATION")
    @Test
    fun theAlarmForAnExtendedSpaceShowsTheNewDeadline() {
        insertEnded(ID, retentionDays = 1)
        runBlocking { reminders.checkNow(endedAt + 20 * day) }

        // Verlängert um einen Tag ab jetzt: der Wecker zeigt auf das neue Ende.
        val alarm = shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm
        assertEquals(endedAt + 21 * day, alarm?.triggerAtTime)
    }

    private fun shownNotifications(): Int =
        shadowOf(context.getSystemService(android.app.NotificationManager::class.java)).allNotifications.size

    private fun grantNotifications() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun insertEnded(
        id: String,
        retentionDays: Int,
    ) {
        runBlocking {
            database.spaces().upsert(
                SpaceEntity(
                    id = id,
                    name = "Sommerfest",
                    colorIndex = 1,
                    coverSha256 = null,
                    lifetimePreset = "ONE_DAY",
                    lifetimeUntil = null,
                    retentionDays = retentionDays,
                    storageLimitBytes = 4L * 1024 * 1024 * 1024,
                    status = "ENDED",
                    createdAt = 1_000L,
                    updatedAt = 2_000L,
                    endedAt = endedAt,
                ),
            )
        }
    }

    private companion object {
        const val ID = "AAAAAAAAAAAAAAAAAAAAAA"
    }

    @Test
    fun theReminderKeepsTheSpaceNameOffTheLockScreen() {
        grantNotifications()
        insertEnded(ID, retentionDays = 1)

        runBlocking { reminders.checkNow(now) }

        val posted =
            shadowOf(context.getSystemService(android.app.NotificationManager::class.java)).allNotifications.single()
        assertEquals(android.app.Notification.VISIBILITY_PRIVATE, posted.visibility)
        val title = posted.publicVersion.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)
        assertEquals(false, "Sommerfest" in "$title")
    }
}
