package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Übersicht bei einem nicht vollständig gelöschten Space (ADR 0021, Nachtrag 02.01.2027). Der Hinweis steht am Eintrag, der
 * Knopf löscht ohne Rückfrage. Läuft die Löschung gerade in diesem Prozess, gibt es keinen Hinweis.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "de-w412dp-h915dp")
class SpaceLeftoverListTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val chip get() = context.getString(R.string.space_retention_interrupted)
    private val retry get() = context.getString(R.string.space_retention_retry)
    private val running get() = context.getString(R.string.space_leftover_running)

    private fun leftover(
        status: SpaceStatus = SpaceStatus.ENDED,
        purging: Boolean = true,
    ): SpaceRecord = RetentionFixtures.ended("Sommerfest", days = 1).copy(status = status, purging = purging)

    private fun show(
        record: SpaceRecord,
        deleting: Set<String>,
        onRetry: () -> Unit = {},
    ) {
        composeRule.setContent {
            EmberlightTheme {
                SpacesListContent(
                    spaces = listOf(record),
                    selectedId = null,
                    coverFile = { null },
                    onSelect = {},
                    onCreate = {},
                    deleting = deleting,
                    onRetryDelete = { onRetry() },
                )
            }
        }
    }

    @Test
    fun anUnfinishedEntryShowsTheChipAndDeletesAgainWithoutAsking() {
        var retried = 0
        show(leftover(), deleting = emptySet(), onRetry = { retried++ })

        composeRule.onNodeWithText(chip).assertIsDisplayed()
        composeRule.onNodeWithText(retry).performClick()

        assertEquals(1, retried)
    }

    @Test
    fun aLeftoverThatOnlyKeepsItsDeletedMarkerAlsoShowsTheChip() {
        show(leftover(status = SpaceStatus.DELETED, purging = false), deleting = emptySet())

        composeRule.onNodeWithText(chip).assertIsDisplayed()
        composeRule.onNodeWithText(retry).assertIsDisplayed()
    }

    @Test
    fun aDeletionThatRunsNowHasNoChipAndADisabledButton() {
        val record = leftover()
        show(record, deleting = setOf(record.id.value))

        assertEquals(0, composeRule.onAllNodesWithText(chip).fetchSemanticsNodes().size)
        composeRule.onNodeWithText(running).assertIsNotEnabled()
    }

    @Test
    fun aNormalEndedSpaceHasNoLeftoverHint() {
        show(leftover(purging = false), deleting = emptySet())

        assertEquals(0, composeRule.onAllNodesWithText(chip).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText(retry).fetchSemanticsNodes().size)
    }
}
