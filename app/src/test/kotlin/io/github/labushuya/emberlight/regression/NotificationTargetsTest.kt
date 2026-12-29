package io.github.labushuya.emberlight.regression

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.labushuya.emberlight.MainActivity
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.testing.TestImageLoader
import io.github.labushuya.emberlight.testing.awaitUi
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import javax.inject.Inject
import io.github.labushuya.emberlight.feature.space.R as SpaceR

/**
 * Antippen einer Benachrichtigung öffnet den richtigen Bildschirm. Ziele und Aktionen stehen ausgeschrieben, weil eine
 * Benachrichtigung aus der alten Version nach einem Update noch angetippt werden kann.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h2000dp")
class NotificationTargetsTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject
    lateinit var database: SpacesDatabase

    private var scenario: ActivityScenario<MainActivity>? = null

    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        SeededSpaces.startFresh()
        hiltRule.inject()
        TestImageLoader.install()
        SeededSpaces.insert(database, SeededSpaces.ENDED_ID, "Beendetes Sommerfest", "ENDED")
    }

    @After
    fun tearDown() {
        scenario?.close()
        TestImageLoader.reset()
    }

    @Test
    fun theRunningNoticeOpensTheRunningSpace() {
        SeededSpaces.insert(database, SeededSpaces.ACTIVE_ID, "Laufende Runde", "ACTIVE")

        launch("open_space")

        await(SpaceR.string.space_running_storage_label)
    }

    @Test
    fun theEndActionAsksBeforeEnding() {
        SeededSpaces.insert(database, SeededSpaces.ACTIVE_ID, "Laufende Runde", "ACTIVE")

        launch("confirm_end")

        await(SpaceR.string.space_running_end_title)
    }

    @Test
    fun theReminderOpensTheSpace() {
        launch("retention_open/${SeededSpaces.ENDED_ID}")

        await(SpaceR.string.space_detail_summary)
    }

    @Test
    fun theReminderExportActionOpensTheSelection() {
        launch("retention_export/${SeededSpaces.ENDED_ID}")

        await(SpaceR.string.space_export_title)
    }

    @Test
    fun theReminderPurgeActionOnlyAsks() {
        launch("retention_purge/${SeededSpaces.ENDED_ID}")

        await(SpaceR.string.space_retention_purge)
        assertTrue(runBlocking { database.spaces().find(SeededSpaces.ENDED_ID) }?.status == "ENDED")
    }

    @Test
    fun theKeepOneDayLongerActionExtendsTheRetention() {
        context.sendBroadcast(
            Intent("io.github.labushuya.emberlight.retention.EXTEND")
                .setComponent(
                    ComponentName(
                        context,
                        "io.github.labushuya.emberlight.feature.space.retention.RetentionReceiver",
                    ),
                ).putExtra("io.github.labushuya.emberlight.retention.SPACE_ID", SeededSpaces.ENDED_ID),
        )

        composeRule.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking { database.spaces().find(SeededSpaces.ENDED_ID) }?.retentionUntil != null
        }
    }

    private fun launch(route: String) {
        val intent =
            Intent(context, MainActivity::class.java)
                .putExtra("io.github.labushuya.emberlight.share.server.ROUTE", route)
        scenario = ActivityScenario.launch(intent)
    }

    private fun await(text: Int) {
        val matcher = hasText(context.getString(text), substring = true)
        composeRule.awaitUi { onAllNodes(matcher).onFirst().assertIsDisplayed() }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
