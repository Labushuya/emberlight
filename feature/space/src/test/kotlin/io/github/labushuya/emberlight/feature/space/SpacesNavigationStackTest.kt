package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Back-Stapel nach dem Beenden im laufenden Space. Echtes NavHost mit den Zielen der Spaces, jedes Ziel ist leer. Geprüft wird
 * nur der Stapel: Nach dem Beenden liegt das Detail über der Liste, „Zurück“ führt in die Liste, auch beim Einstieg über die
 * Benachrichtigung (ohne Kennung).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp", sdk = [34])
class SpacesNavigationStackTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var navController: NavHostController

    @Serializable
    data object GalleryStub

    private fun setUpNavigation() {
        composeRule.setContent {
            navController = rememberNavController()
            NavHost(navController = navController, startDestination = GalleryStub) {
                composable<GalleryStub> {}
                composable<SpacesRoute> {}
                composable<SpaceRunningRoute> {}
                composable<SpaceDetailRoute> {}
            }
        }
        composeRule.waitForIdle()
    }

    /** Die Ziele im Stapel, ohne den Graphen selbst. */
    private fun stack(): List<String> =
        navController.currentBackStack.value.mapNotNull { entry ->
            val destination = entry.destination
            when {
                destination.hasRoute(GalleryStub::class) -> "gallery"
                destination.hasRoute(SpacesRoute::class) -> "spaces"
                destination.hasRoute(SpaceRunningRoute::class) -> "running"
                destination.hasRoute(SpaceDetailRoute::class) -> "detail"
                else -> null
            }
        }

    @Test
    fun endingFromTheListLeavesTheDetailAboveTheListAndBackReturnsToIt() {
        setUpNavigation()
        composeRule.runOnIdle {
            navController.navigateToSpacesList()
            navController.navigateToSpaceRunning(id = SPACE_ID)
        }
        assertEquals(listOf("gallery", "spaces", "running"), stack())

        composeRule.runOnIdle { navController.navigateToSpaceDetailAfterEnd(SPACE_ID) }

        assertEquals(listOf("gallery", "spaces", "detail"), stack())
        composeRule.runOnIdle { navController.popBackStack() }
        assertEquals(listOf("gallery", "spaces"), stack())
    }

    @Test
    fun endingFromTheNotificationRouteLeavesTheDetailAboveTheListAndBackReturnsToIt() {
        setUpNavigation()
        composeRule.runOnIdle { navController.navigateToSpaceRunning() }
        assertEquals(listOf("gallery", "running"), stack())

        composeRule.runOnIdle { navController.navigateToSpaceDetailAfterEnd(SPACE_ID) }

        assertEquals(listOf("gallery", "spaces", "detail"), stack())
        composeRule.runOnIdle { navController.popBackStack() }
        assertEquals(listOf("gallery", "spaces"), stack())
    }

    @Test
    fun immediateRetentionEndingLandsInTheListFromTheListRoute() {
        setUpNavigation()
        composeRule.runOnIdle {
            navController.navigateToSpacesList()
            navController.navigateToSpaceRunning(id = SPACE_ID)
        }

        composeRule.runOnIdle { navController.navigateToSpacesAfterEnd() }

        assertEquals(listOf("gallery", "spaces"), stack())
    }

    @Test
    fun immediateRetentionEndingLandsInTheListFromTheNotificationRoute() {
        setUpNavigation()
        composeRule.runOnIdle { navController.navigateToSpaceRunning() }

        composeRule.runOnIdle { navController.navigateToSpacesAfterEnd() }

        assertEquals(listOf("gallery", "spaces"), stack())
    }

    private companion object {
        const val SPACE_ID = "AAAAAAAAAAAAAAAAAAAAAA"
    }
}
