package io.github.labushuya.emberlight.feature.space

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Ein neu angelegter Space ist sichtbar, sonst bleibt die Scrollposition der Liste. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-w412dp-h915dp")
class SpacesListNewEntryTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val template = SpaceFixtures.sampleSpaces().first()

    private fun space(number: Int): SpaceRecord =
        template.copy(
            id = SpaceId.generate(),
            settings = template.settings.copy(name = "Space $number"),
        )

    private val old = (1..20).map(::space)
    private var spaces by mutableStateOf(old)

    private fun show(restoration: StateRestorationTester? = null) {
        val content: @Composable () -> Unit = {
            EmberlightTheme { SpacesListContent(spaces, null, { null }, {}, {}) }
        }
        if (restoration == null) composeRule.setContent(content) else restoration.setContent(content)
    }

    private fun scrollTo(index: Int) {
        composeRule.onNodeWithTag(SPACES_LIST_TAG).performScrollToIndex(index)
    }

    @Test
    fun aNewSpaceIsVisibleWhenTheListComesBack() {
        val restoration = StateRestorationTester(composeRule)
        show(restoration)
        composeRule.onNodeWithText("Space 1").assertIsDisplayed()

        // Wie nach „Speichern“: Die Liste kommt mit gemerktem Zustand und einem Eintrag mehr zurück.
        spaces = listOf(space(99)) + old
        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Space 99").assertIsDisplayed()
    }

    @Test
    fun aNewSpaceIsVisibleWhileTheListIsShownScrolledDown() {
        show()
        scrollTo(10)

        spaces = listOf(space(99)) + old

        composeRule.onNodeWithText("Space 99").assertIsDisplayed()
    }

    @Test
    fun theScrollPositionStaysWithoutANewSpace() {
        val restoration = StateRestorationTester(composeRule)
        show(restoration)
        scrollTo(10)

        spaces = old.drop(1)
        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Space 11").assertIsDisplayed()
        composeRule.onNodeWithText("Space 2").assertDoesNotExist()
    }
}
