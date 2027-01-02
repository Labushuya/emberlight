package io.github.labushuya.emberlight.feature.space.settings

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/**
 * Einstellungen (ADR 0035). Ein Ziel über der Galerie, öffnet sich aus deren Überlaufmenü. Die Leiste bleibt sichtbar.
 */
@Serializable
data object SettingsRoute

/** [onOpenSpace] öffnet die vorhandene Detailseite eines beendeten Space. Löschen geschieht nur dort. */
fun NavGraphBuilder.settingsScreen(
    onBack: () -> Unit,
    onOpenSpace: (String) -> Unit,
) {
    composable<SettingsRoute> {
        SettingsScreen(onBack = onBack, onOpenSpace = onOpenSpace)
    }
}

fun NavController.navigateToSettings(navOptions: NavOptions? = null) {
    navigate(route = SettingsRoute, navOptions = navOptions)
}
