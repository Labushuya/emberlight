package io.github.labushuya.emberlight.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Build-Sperre für `share:client` (ADR 0029). Zwei Prüfungen hängen in `check`:
 *
 * - `checkClientIsolation`: kein Zugriff, transitiv, auf `:app`, `:feature:*` und `:core:media`.
 * - `checkClientSources`: kein Galerie- oder Speicherzugriff im Quelltext.
 *
 * Welche Verbindungen der Client öffnen darf, prüft `checkClientNetwork` (siehe [NetworkIsolationConventionPlugin]).
 */
class ClientIsolationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.registerGraphIsolationCheck("checkClientIsolation", FORBIDDEN_PROJECT_PATHS)
        target.registerSourceIsolationCheck("checkClientSources", GALLERY_ACCESS_TOKENS)
    }

    companion object {
        val FORBIDDEN_PROJECT_PATHS: List<String> = listOf(":app", ":core:media", ":feature:*")
    }
}
