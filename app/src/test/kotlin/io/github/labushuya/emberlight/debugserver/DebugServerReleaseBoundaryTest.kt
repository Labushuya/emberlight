package io.github.labushuya.emberlight.debugserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `DEBUG_SERVER_STATUS` gibt Netzname und Passwort des Hotspots an adb zurück. Das darf es nur in Debug- und
 * Benchmark-Builds geben. Die Prüfung des Release-Manifests sichert den Empfänger, dieser Test den Code.
 */
class DebugServerReleaseBoundaryTest {
    @Test
    fun theDebugEntryLivesOnlyInItsOwnSourceSet() {
        val offenders =
            listOf("src/main", "src/release")
                .flatMap { File(it).walkTopDown().filter { file -> file.isFile }.toList() }
                .filter { file -> file.readText().let { "DebugServer" in it || "DEBUG_SERVER" in it } }

        assertEquals(emptyList<File>(), offenders)
        assertTrue(File("src/devtools/kotlin").walkTopDown().any { it.name == "DebugServerReceiver.kt" })
    }

    @Test
    fun onlyDebugAndBenchmarkBuildTheDevtools() {
        val script = File("build.gradle.kts").readText()
        val sourceSets = script.substringAfter("sourceSets {").substringBefore("extensions.getByType")
        val withDevtools =
            Regex("getByName\\(\"(\\w+)\"\\) \\{([^}]*)}")
                .findAll(sourceSets)
                .filter { "src/devtools" in it.groupValues[2] }
                .map { it.groupValues[1] }
                .toList()

        assertEquals(listOf("debug", "benchmark"), withDevtools)
        assertEquals(2, Regex("src/devtools/kotlin\"").findAll(script).count())
    }
}
