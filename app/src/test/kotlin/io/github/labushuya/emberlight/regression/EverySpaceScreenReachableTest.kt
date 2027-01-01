package io.github.labushuya.emberlight.regression

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.labushuya.emberlight.MainActivity
import io.github.labushuya.emberlight.R
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.testing.TestImageLoader
import io.github.labushuya.emberlight.testing.awaitDisplayed
import io.github.labushuya.emberlight.testing.awaitUi
import io.github.labushuya.emberlight.testing.clickWhenDisplayed
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import javax.inject.Inject
import io.github.labushuya.emberlight.feature.space.R as SpaceR

/**
 * Jeder Bildschirm der Gastgeber-Seite ist über Antippen erreichbar, und „Zurück“ führt wieder dorthin, woher man kam.
 * Die Bildschirme der Galerie (Zeitleiste, Alben, Vollbild, „Über & Lizenzen“) decken die vorhandenen
 * Navigations-Tests ab.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h2000dp")
class EverySpaceScreenReachableTest {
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
        SeededSpaces.insert(database, SeededSpaces.DRAFT_ID, DRAFT, "DRAFT")
        SeededSpaces.insert(database, SeededSpaces.ENDED_ID, ENDED, "ENDED")
    }

    @After
    fun tearDown() {
        scenario?.close()
        TestImageLoader.reset()
    }

    @Test
    fun aNewSpaceCanBeStartedFromTheList() {
        openSpaces()

        click(SpaceR.string.space_create)
        await(SpaceR.string.space_form_title_new)
        back()

        composeRule.awaitDisplayed(card(DRAFT))
    }

    @Test
    fun joiningASpaceIsReachableFromTheListAndAsksForTheCameraOnlyThere() {
        openSpaces()

        click(SpaceR.string.space_join)
        await(SpaceR.string.space_join_camera_text)
        back()

        composeRule.awaitDisplayed(card(DRAFT))
    }

    @Test
    fun aDraftLeadsToEditSetupAndStart() {
        openSpaces()
        composeRule.clickWhenDisplayed(card(DRAFT))
        await(SpaceR.string.space_detail_summary)

        click(SpaceR.string.space_detail_edit)
        await(SpaceR.string.space_form_title_edit)
        back()
        await(SpaceR.string.space_detail_summary)

        click(SpaceR.string.space_detail_setup)
        await(SpaceR.string.space_setup_title)
        back()
        await(SpaceR.string.space_detail_summary)

        click(SpaceR.string.space_detail_start)
        await(SpaceR.string.space_setup_title)
        back()
        await(SpaceR.string.space_detail_summary)

        back()
        composeRule.awaitDisplayed(card(DRAFT))
    }

    @Test
    fun anEndedSpaceLeadsToExportAndTemplate() {
        openSpaces()
        composeRule.clickWhenDisplayed(card(ENDED))
        await(SpaceR.string.space_detail_summary)

        click(SpaceR.string.space_export_entry)
        await(SpaceR.string.space_export_title)
        back()
        await(SpaceR.string.space_detail_summary)

        click(SpaceR.string.space_template_action)
        await(SpaceR.string.space_form_title_new)
        back()
        await(SpaceR.string.space_detail_summary)
    }

    @Test
    fun aRunningSpaceCanBeOpenedAndLeft() {
        SeededSpaces.insert(database, SeededSpaces.ACTIVE_ID, ACTIVE, "ACTIVE")
        openSpaces()
        composeRule.clickWhenDisplayed(card(ACTIVE))

        // Ohne laufenden Server gilt ein aktiver Space als unterbrochen, das Detail benennt den Weg so (Stand aus #90).
        click(SpaceR.string.space_detail_open_interrupted)
        await(SpaceR.string.space_running_storage_label)
        composeRule.onNode(hasContentDescription(context.getString(SpaceR.string.space_back))).performClick()

        await(SpaceR.string.space_detail_summary)
    }

    private fun openSpaces() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        val spaces = isSelectable() and hasText(context.getString(R.string.app_nav_spaces))
        composeRule.awaitDisplayed(spaces)
        composeRule.onNode(spaces).performClick()
        // Vor dem ersten Tippen muss die Liste geladen sein. Bis dahin steht kurz der leere Zustand da.
        composeRule.awaitDisplayed(card(DRAFT))
    }

    private fun card(name: String): SemanticsMatcher = hasText(name) and hasClickAction()

    private fun await(text: Int) {
        composeRule.awaitUi { onAllNodes(hasText(context.getString(text))).onFirst().assertIsDisplayed() }
    }

    private fun click(text: Int) {
        val label = context.getString(text)
        // Der runde Knopf zum Anlegen trägt seine Beschriftung am Symbol, die übrigen Knöpfe als Text.
        val matcher = (hasText(label) or hasContentDescription(label)) and hasClickAction()
        composeRule.awaitUi { onNode(matcher).assertExists() }
        // Nur scrollbare Seiten kennen „hinscrollen“. Feste Knöpfe, etwa der zum Anlegen, sind schon sichtbar.
        runCatching { composeRule.onNode(matcher).performScrollTo() }
        composeRule.onNode(matcher).performClick()
    }

    private fun back() {
        composeRule.waitForIdle()
        scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private companion object {
        const val DRAFT = "Entwurf Grillabend"
        const val ENDED = "Beendetes Sommerfest"
        const val ACTIVE = "Laufende Runde"
    }
}
