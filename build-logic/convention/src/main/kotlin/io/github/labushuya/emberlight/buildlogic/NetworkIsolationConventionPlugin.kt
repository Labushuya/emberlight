package io.github.labushuya.emberlight.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.register

/**
 * Wächter für „nur lokal“, angewendet auf `:app`. Alle Prüfungen hängen in `check`:
 *
 * - `checkNoOutboundSources`: kein App-Code (alle `src/main` von app, core, feature, share) öffnet Verbindungen.
 * - `checkGuestAssetsLocal`: die Gäste-Seite nennt keine absoluten Ziele.
 * - `checkNoNetworkClient`: kein Netzwerk-Client im Release-Classpath.
 */
class NetworkIsolationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val root = target.rootProject.layout.projectDirectory

        fun sources(
            taskName: String,
            tokens: List<String>,
            vararg patterns: String,
        ) = target.tasks.register<CheckSourceIsolationTask>(taskName) {
            group = "verification"
            description = "Bricht ab, wenn App-Code oder Gäste-Seite ein Ziel im Netz ansprechen."
            forbiddenTokens.set(tokens)
            sourceFiles.from(target.fileTree(root) { it.include(*patterns) })
            baseDirectory.set(root)
        }
        val code =
            sources(
                "checkNoOutboundSources",
                NetworkIsolationGuard.FORBIDDEN_SOURCE_TOKENS,
                "app/src/main/**/*.kt",
                "app/src/main/**/*.java",
                "core/*/src/main/**/*.kt",
                "core/*/src/main/**/*.java",
                "feature/*/src/main/**/*.kt",
                "feature/*/src/main/**/*.java",
                "share/*/src/main/**/*.kt",
                "share/*/src/main/**/*.java",
            )
        val assets =
            sources(
                "checkGuestAssetsLocal",
                NetworkIsolationGuard.FORBIDDEN_ASSET_TOKENS,
                "share/server/src/main/assets/**",
            )
        val clients =
            target.tasks.register<CheckNoNetworkClientTask>("checkNoNetworkClient") {
                group = "verification"
                description = "Bricht ab, wenn der Release-Classpath einen Netzwerk-Client enthält."
                coordinates.set(
                    target.configurations.named("releaseRuntimeClasspath").map { configuration ->
                        configuration.incoming.resolutionResult.allComponents
                            .mapNotNull { it.moduleVersion }
                            .map { "${it.group}:${it.name}:${it.version}" }
                            .distinct()
                            .sorted()
                    },
                )
                outputs.upToDateWhen { false }
            }
        target.tasks.named("check") { it.dependsOn(code, assets, clients) }
    }
}
