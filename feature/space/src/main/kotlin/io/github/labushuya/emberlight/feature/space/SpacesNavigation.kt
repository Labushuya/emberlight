package io.github.labushuya.emberlight.feature.space

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import io.github.labushuya.emberlight.feature.space.export.SpaceExportScreen
import io.github.labushuya.emberlight.feature.space.join.JoinScreen
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningScreen
import io.github.labushuya.emberlight.feature.space.setup.SpaceSetupScreen
import kotlinx.serialization.Serializable

/**
 * Typsichere Route der Spaces-Liste. Auf großen Displays steht das Detail daneben, auf dem Handy als eigenes Ziel. [id]
 * wählt auf großen Displays den Space im Detail daneben, [confirmPurge] öffnet dort die Bestätigung „Jetzt löschen“. Die
 * Namen entsprechen [SpaceDetailRoute], damit das Detail dieselben Argumente aus dem Stapel liest (Härtung vor rc.1).
 */
@Serializable
data class SpacesRoute(
    val id: String? = null,
    val confirmPurge: Boolean = false,
)

/** Beitritt als Gast und, danach, der Aufenthalt im Space des anderen (ADR 0032). */
@Serializable
data object SpaceJoinRoute

/**
 * Detail eines Space. [id] ist die Kennung als Text (Base64url, 22 Zeichen). [confirmPurge] öffnet direkt die Bestätigung
 * „Jetzt löschen“, etwa aus einer Benachrichtigung (Paket 3.6b). Löschen geschieht erst nach der Bestätigung.
 */
@Serializable
data class SpaceDetailRoute(
    val id: String,
    val confirmPurge: Boolean = false,
)

/** Formular für Anlegen (ohne [id] und [template]), Bearbeiten eines Entwurfs oder Anlegen aus einer Vorlage (Paket 3.6c). */
@Serializable
data class SpaceEditRoute(
    val id: String? = null,
    /** Kennung eines beendeten oder gelöschten Space, dessen Einstellungen als Vorlage dienen (Paket 3.6c). */
    val template: String? = null,
)

/**
 * Einrichtung eines Entwurfs (Paket 3.3). Mit [startMode] steht der Start-Knopf unten, der Weg kommt aus „Space starten“
 * im Detail. Ohne [startMode] ist es die Einrichtung allein, etwa aus dem Laufenden Space.
 */
@Serializable
data class SpaceSetupRoute(
    val id: String,
    val startMode: Boolean = false,
)

/**
 * Laufender Space (Paket 3.3). Ohne [id] zeigt die Route den aktiven Space, etwa beim Tippen auf die Benachrichtigung.
 * [confirmEnd] öffnet direkt die Bestätigung zum Beenden. Beenden geschieht nie ohne sie.
 */
@Serializable
data class SpaceRunningRoute(
    val id: String? = null,
    val confirmEnd: Boolean = false,
)

/**
 * Ziele der Spaces. [onCreate] öffnet das Formular für einen neuen Space, [onOpen] das Detail, [onEdit] das Formular eines
 * vorhandenen Space. [onStart] und [onSetup] öffnen die Einrichtung, [onOpenRunning] den laufenden Space, [onStarted]
 * wechselt nach dem Start in den laufenden Space. [onBack] schließt Detail, Formular, Einrichtung und laufenden Space.
 * Die Liste liegt als Ziel der Navigationsleiste (ADR 0002).
 */
fun NavGraphBuilder.spacesScreens(
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onEdit: (String) -> Unit,
    onStart: (String) -> Unit,
    onSetup: (String) -> Unit,
    onOpenRunning: (String) -> Unit,
    onRunning: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenList: () -> Unit,
    onTemplate: (String) -> Unit,
    onExport: (String) -> Unit,
    onJoin: () -> Unit,
    onJoinFinished: () -> Unit,
    onBack: () -> Unit,
) {
    composable<SpacesRoute> { entry ->
        SpacesScreen(
            initialSelectedId = entry.toRoute<SpacesRoute>().id,
            onCreate = onCreate,
            onOpen = onOpen,
            onEdit = onEdit,
            onTemplate = onTemplate,
            onExport = onExport,
            onStart = onStart,
            onSetup = onSetup,
            onOpenRunning = onOpenRunning,
            onJoin = onJoin,
        )
    }
    composable<SpaceJoinRoute> {
        JoinScreen(onBack = onBack, onFinish = onJoinFinished)
    }
    composable<SpaceDetailRoute> {
        SpaceDetailScreen(
            onEdit = onEdit,
            onBack = onBack,
            onStart = onStart,
            onSetup = onSetup,
            onOpenRunning = onOpenRunning,
            onTemplate = onTemplate,
            onExport = onExport,
        )
    }
    composable<SpaceExportRoute> {
        SpaceExportScreen(onBack = onBack)
    }
    composable<SpaceEditRoute> {
        SpaceEditScreen(onDone = onBack)
    }
    composable<SpaceSetupRoute> {
        SpaceSetupScreen(onBack = onBack, onRunning = onRunning, onEdit = onEdit)
    }
    composable<SpaceRunningRoute> { entry ->
        val route = entry.toRoute<SpaceRunningRoute>()
        SpaceRunningScreen(
            id = route.id,
            confirmEnd = route.confirmEnd,
            onBack = onBack,
            onSetup = onSetup,
            onOpenDetail = onOpenDetail,
            onOpenList = onOpenList,
        )
    }
}

fun NavController.navigateToSpaces(navOptions: NavOptions? = null) {
    navigate(route = SpacesRoute(), navOptions = navOptions)
}

/**
 * Öffnet die Liste mit dem Space [id] im Detail daneben (breite Displays, Härtung vor rc.1). Die Liste steht danach als Ziel
 * im Stapel. Ein vorhandener Listeneintrag wird ersetzt, damit er nicht doppelt liegt.
 */
fun NavController.navigateToSpacesSelecting(
    id: String,
    confirmPurge: Boolean = false,
) {
    navigate(route = SpacesRoute(id = id, confirmPurge = confirmPurge)) {
        popUpTo<SpacesRoute> { inclusive = true }
    }
}

/**
 * Öffnet die Liste als Ziel im Stapel, ohne Auswahl (Handy). Danach führt „Zurück“ aus dem Detail zur Liste und von dort zur
 * Galerie oder zum Ziel, das davor lag (Härtung vor rc.1).
 */
fun NavController.navigateToSpacesList() {
    navigate(route = SpacesRoute()) {
        popUpTo<SpacesRoute> { inclusive = true }
    }
}

fun NavController.navigateToSpaceJoin() {
    navigate(route = SpaceJoinRoute) { launchSingleTop = true }
}

fun NavController.navigateToSpaceDetail(
    id: String,
    confirmPurge: Boolean = false,
) {
    navigate(route = SpaceDetailRoute(id = id, confirmPurge = confirmPurge))
}

/**
 * Nach dem Beenden mit Frist: statt des laufenden Space das Detail des beendeten (Löschdatum, Übernahme, Löschen). Der laufende
 * Space fliegt aus dem Stapel, die Liste liegt darunter. „Zurück“ führt in die Liste, auch beim Einstieg über die
 * Benachrichtigung, der keine Liste im Stapel hat.
 */
fun NavController.navigateToSpaceDetailAfterEnd(id: String) {
    navigateToSpacesAfterEnd()
    navigate(route = SpaceDetailRoute(id = id)) { launchSingleTop = true }
}

/**
 * Nach dem Beenden ohne Frist („Sofort“): direkt in die Liste, ohne Tipp. Der laufende Space fliegt aus dem Stapel. Die Liste
 * steht danach als einziges Ziel darüber (Galerie darunter), wie beim Öffnen aus der Leiste.
 */
fun NavController.navigateToSpacesAfterEnd() {
    popBackStack<SpaceRunningRoute>(inclusive = true)
    navigateToSpacesList()
}

fun NavController.navigateToSpaceEdit(id: String? = null) {
    navigate(route = SpaceEditRoute(id = id))
}

/** Öffnet das Formular mit den Einstellungen des Space [templateId] als Vorlage (Paket 3.6c). */
fun NavController.navigateToSpaceTemplate(templateId: String) {
    navigate(route = SpaceEditRoute(template = templateId))
}

fun NavController.navigateToSpaceSetup(
    id: String,
    startMode: Boolean = false,
) {
    navigate(route = SpaceSetupRoute(id = id, startMode = startMode))
}

/**
 * Öffnet den laufenden Space. Nach einem Start ([afterStart]) fliegt die Einrichtung aus dem Stapel, damit „Zurück“ im
 * laufenden Space nicht zur Einrichtung führt.
 */
fun NavController.navigateToSpaceRunning(
    id: String? = null,
    confirmEnd: Boolean = false,
    afterStart: Boolean = false,
) {
    navigate(route = SpaceRunningRoute(id = id, confirmEnd = confirmEnd)) {
        launchSingleTop = true
        if (afterStart) popUpTo<SpaceSetupRoute> { inclusive = true }
    }
}

/**
 * Auswahl der Medien zur Übernahme in die Galerie (Paket 3.7, ADR 0022). [id] ist die Kennung des Space. Gelöschte Spaces
 * und Spaces im Löschvorgang lassen die Auswahl nicht zu.
 */
@Serializable
data class SpaceExportRoute(
    val id: String,
)

/** Öffnet die Auswahl zur Übernahme in die Galerie für den Space [id] (Paket 3.7). */
fun NavController.navigateToSpaceExport(id: String) {
    navigate(route = SpaceExportRoute(id = id))
}
