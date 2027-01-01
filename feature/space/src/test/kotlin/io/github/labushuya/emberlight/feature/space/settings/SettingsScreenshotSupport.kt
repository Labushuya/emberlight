package io.github.labushuya.emberlight.feature.space.settings

import io.github.labushuya.emberlight.feature.space.SpaceRunScreenshotSupport

/**
 * Feste Eingaben für die Goldens der Einstellungen (ADR 0006, ADR 0035). Ein beendeter und ein laufender Space, Reste
 * vorhanden, nichts gesperrt. Die Zahlen sind fest, damit die Aufnahmen nicht vom Gerät abhängen.
 */
abstract class SettingsScreenshotSupport : SpaceRunScreenshotSupport() {
    protected fun capturePage(path: String) {
        capture(
            { SettingsContent(state = fixedState(), onBack = {}, onOpenSpace = {}, onRetry = {}, onClean = {}) },
            path,
        )
    }

    private fun fixedState() =
        SettingsUiState(
            app = Load.Ready(AppStorage.of(appBytes = 38_000_000L, dataBytes = 64_000_000L, cacheBytes = 12_000_000L)),
            spaces =
                Load.Ready(
                    listOf(
                        SpaceStorageRow("RUN-ID", "Wanderung", 120_000_000L, SpaceStorageState.RUNNING),
                        SpaceStorageRow("ENDED-ID", "Sommerfest", 860_000_000L, SpaceStorageState.ENDED),
                    ),
                ),
            leftovers = Load.Ready(LeftoverSummary(files = 14, bytes = 52_000_000L)),
            block = Load.Ready(null),
        )
}
