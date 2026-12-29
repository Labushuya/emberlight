package io.github.labushuya.emberlight.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.register

/**
 * Wächter für „nur lokal“, angewendet auf `:app`. Alle Prüfungen hängen in `check`:
 *
 * - `checkNoOutboundSources`: kein App-Code (alle `src/main` von app, core, feature, share) öffnet Verbindungen.
 *   Ausgenommen sind nur die beiden folgenden, die eigene, engere Regeln haben (ADR 0029).
 * - `checkClientNetwork`: `share:client` verbindet nur per HTTPS über das vorgegebene Netz.
 * - `checkTlsFrontNetwork`: die TLS-Front verbindet nur zum Loopback.
 * - `checkGuestAssetsLocal`: die Gäste-Seite nennt keine absoluten Ziele.
 * - `checkNoNetworkClient`: kein Netzwerk-Client im Release-Classpath.
 */
class NetworkIsolationConventionPlugin : Plugin<Project> {
    private companion object {
        const val CLIENT_SOURCES = "share/client/src/main/**"
        const val TLS_FRONT_SOURCE =
            "share/server/src/main/kotlin/io/github/labushuya/emberlight/share/server/TlsFront.kt"
    }

    override fun apply(target: Project) {
        val root = target.rootProject.layout.projectDirectory

        fun sources(
            taskName: String,
            tokens: List<String>,
            vararg patterns: String,
            allowed: List<String> = emptyList(),
            excluded: List<String> = emptyList(),
        ) = target.tasks.register<CheckSourceIsolationTask>(taskName) {
            group = "verification"
            description = "Bricht ab, wenn App-Code oder Gäste-Seite ein Ziel im Netz ansprechen."
            forbiddenTokens.set(tokens)
            allowedForms.set(allowed)
            rule.set("Nur lokal: CLAUDE.md (Harte Grenzen), docs/adr/0029.")
            sourceFiles.from(
                target.fileTree(root) {
                    it.include(*patterns)
                    it.exclude(excluded)
                },
            )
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
                excluded = listOf(CLIENT_SOURCES, TLS_FRONT_SOURCE),
            )
        val client =
            sources(
                "checkClientNetwork",
                NetworkIsolationGuard.FORBIDDEN_CLIENT_TOKENS,
                "$CLIENT_SOURCES/*.kt",
                "$CLIENT_SOURCES/*.java",
                allowed = NetworkIsolationGuard.CLIENT_ALLOWED_FORMS,
            )
        val front =
            sources(
                "checkTlsFrontNetwork",
                NetworkIsolationGuard.FORBIDDEN_FRONT_TOKENS,
                TLS_FRONT_SOURCE,
                allowed = NetworkIsolationGuard.FRONT_ALLOWED_FORMS,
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
        target.tasks.named("check") { it.dependsOn(code, client, front, assets, clients) }
    }
}
