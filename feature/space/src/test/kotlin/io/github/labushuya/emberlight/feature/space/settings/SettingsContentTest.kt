package io.github.labushuya.emberlight.feature.space.settings

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Bedienung des Bildschirms „Einstellungen“ (ADR 0035): beendeter Space führt zu seiner Detailseite, der laufende Space
 * hat keinen Weg zum Löschen, gesperrtes Aufräumen zeigt den Grund und ist nicht bedienbar, freies Aufräumen fragt nach.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp")
class SettingsContentTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val ended = SpaceStorageRow("ENDED-ID", "Sommerfest", 2_000_000L, SpaceStorageState.ENDED)
    private val running = SpaceStorageRow("RUN-ID", "Wanderung", 500_000L, SpaceStorageState.RUNNING)

    private fun state(
        block: CleanupBlock? = null,
        files: Int = 3,
    ) = SettingsUiState(
        app = Load.Ready(AppStorage.of(appBytes = 10L, dataBytes = 30L, cacheBytes = 5L)),
        spaces = Load.Ready(listOf(running, ended)),
        leftovers = Load.Ready(LeftoverSummary(files = files, bytes = 4_096L)),
        block = Load.Ready(block),
    )

    private fun show(
        state: SettingsUiState,
        onOpenSpace: (String) -> Unit = {},
        onClean: () -> Unit = {},
    ) {
        composeRule.setContent {
            EmberlightTheme {
                SettingsContent(
                    state = state,
                    onBack = {},
                    onOpenSpace = onOpenSpace,
                    onRetry = {},
                    onClean = onClean,
                )
            }
        }
    }

    @Test
    fun tappingAnEndedSpaceOpensItsDetailPage() {
        var opened: String? = null
        show(state(), onOpenSpace = { opened = it })

        composeRule.onNodeWithText("Sommerfest").performScrollTo().performClick()

        assertEquals("ENDED-ID", opened)
    }

    @Test
    fun theRunningSpaceOffersNoWayToOpenOrDelete() {
        show(state())

        val node = composeRule.onNodeWithText("Wanderung").performScrollTo().fetchSemanticsNode()
        assertFalse(node.config.contains(SemanticsActions.OnClick))
    }

    @Test
    fun aLockShowsItsReasonAndDisablesCleaning() {
        show(state(block = CleanupBlock.GUEST_SESSION))

        composeRule
            .onNodeWithText(
                context.getString(R.string.settings_cleanup_blocked_guest),
            ).performScrollTo()
            .assertIsDisplayed()
        composeRule
            .onNodeWithText(
                context.getString(R.string.settings_cleanup_button),
            ).performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun cleaningAsksBeforeDeletingAndOnlyConfirmedDeletes() {
        var cleaned = 0
        show(state(), onClean = { cleaned++ })

        composeRule.onNodeWithText(context.getString(R.string.settings_cleanup_button)).performScrollTo().performClick()
        composeRule.onNodeWithText(context.getString(R.string.settings_cleanup_confirm_title)).assertIsDisplayed()
        assertEquals("Vor der Bestätigung passiert nichts", 0, cleaned)

        composeRule.onNodeWithText(context.getString(R.string.settings_cleanup_confirm_yes)).performClick()
        assertEquals(1, cleaned)
    }

    @Test
    fun withoutLeftoversThereIsNoCleanupButtonAtAll() {
        show(state(files = 0))

        composeRule
            .onNodeWithText(context.getString(R.string.settings_cleanup_none))
            .performScrollTo()
            .assertIsDisplayed()
        assertEquals(
            0,
            composeRule
                .onAllNodesWithText(
                    context.getString(R.string.settings_cleanup_button),
                ).fetchSemanticsNodes()
                .size,
        )
    }

    @Test
    fun withoutLeftoversTheLockReasonStaysHidden() {
        show(state(block = CleanupBlock.GUEST_SESSION, files = 0))

        composeRule
            .onNodeWithText(context.getString(R.string.settings_cleanup_none))
            .performScrollTo()
            .assertIsDisplayed()
        assertEquals(
            0,
            composeRule
                .onAllNodesWithText(context.getString(R.string.settings_cleanup_blocked_guest))
                .fetchSemanticsNodes()
                .size,
        )
    }

    @Test
    fun anEndedSpaceShowsItsDeletionDayNextToTheSize() {
        val today = ended.copy(deletionUntil = System.currentTimeMillis())
        show(state().copy(spaces = Load.Ready(listOf(running, today))))

        composeRule
            .onNodeWithText(context.getString(R.string.space_deletion_today), substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun aSpaceWithoutEndedSpacesSaysSoInOneSentence() {
        show(state().copy(spaces = Load.Ready(listOf())))

        composeRule
            .onNodeWithText(
                context.getString(R.string.settings_spaces_none),
            ).performScrollTo()
            .assertIsDisplayed()
    }
}
