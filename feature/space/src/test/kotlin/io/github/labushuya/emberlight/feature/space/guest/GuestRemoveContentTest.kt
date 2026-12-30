package io.github.labushuya.emberlight.feature.space.guest

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Zurückziehen bieten Auswahl und Rückfrage nur für eigene Medien an. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w412dp-h915dp")
class GuestRemoveContentTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val items = listOf(mediaItem("mine", mine = true), mediaItem("theirs"))

    private fun show(
        selection: Set<String>,
        actions: GuestSpaceActions = GuestSpaceActions(),
    ) = composeRule.setContent {
        EmberlightTheme {
            GuestSpaceContent(
                state =
                    GuestSpaceUi(
                        spaceName = "Grillabend",
                        media = GuestMediaList(items, loaded = true),
                        selection = selection,
                    ),
                actions = actions,
                preview = { _, _ -> },
            )
        }
    }

    @Test
    fun aMixedSelectionWithdrawsOnlyTheOwnOnes() {
        var asked: Set<String>? = null
        show(setOf("mine", "theirs"), GuestSpaceActions(onRemove = { asked = it }))

        composeRule.onNodeWithText("1 entfernen").performClick()

        assertEquals(setOf("mine"), asked)
    }

    @Test
    fun othersMediaAreNeverOfferedForRemoval() {
        show(setOf("theirs"))

        composeRule.onNodeWithText("entfernen", substring = true).assertDoesNotExist()
    }

    @Test
    fun theQuestionSaysThatDownloadsStay() {
        var confirmed = 0
        composeRule.setContent {
            EmberlightTheme { RemoveConfirmDialog(count = 1, onConfirm = { confirmed++ }, onDismiss = {}) }
        }

        composeRule.onNodeWithText("Wer sie schon heruntergeladen hat, behält sie.", substring = true).assertExists()
        composeRule.onNodeWithText("Entfernen").performClick()

        assertEquals(1, confirmed)
    }
}
