package io.github.labushuya.emberlight.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

/** Bricht ab, sobald der Release-Classpath einen Netzwerk-Client enthält, siehe [NetworkIsolationGuard]. */
abstract class CheckNoNetworkClientTask : DefaultTask() {
    /** Aufgelöste Koordinaten im Format `group:name:version`. */
    @get:Input
    abstract val coordinates: ListProperty<String>

    @TaskAction
    fun check() {
        val violations = NetworkIsolationGuard.findViolations(coordinates.get())
        if (violations.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine("Netzwerk-Clients im Release-Classpath:")
                    violations.forEach { appendLine("  - $it") }
                    append("emberlight spricht keine Ziele an, siehe CLAUDE.md (Harte Grenzen, nur lokal).")
                },
            )
        }
    }
}
