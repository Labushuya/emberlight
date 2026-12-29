package io.github.labushuya.emberlight.regression

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Berechtigungen, Dienste und exportierte Komponenten als festgehaltene Liste. Jede Änderung fällt auf und wird im PR
 * begründet. Ist eine Änderung gewollt, liegt der neue Stand nach dem Lauf unter `build/manifest-contract/`.
 *
 * - `regression/manifest-sources.txt`: was die Module der App selbst deklarieren, samt `maxSdkVersion`.
 * - `regression/manifest-merged.txt`: was der Debug-Build am Ende enthält, also auch Beiträge von Bibliotheken.
 */
@RunWith(AndroidJUnit4::class)
class ManifestContractTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun theManifestsOfTheModulesAreAsRecorded() = assertRecorded("manifest-sources.txt", sourceEntries())

    @Test
    fun theMergedManifestIsAsRecorded() = assertRecorded("manifest-merged.txt", mergedEntries())

    private fun assertRecorded(
        name: String,
        actual: List<String>,
    ) {
        val text = actual.joinToString("\n", postfix = "\n")
        File("build/manifest-contract").apply { mkdirs() }.resolve(name).writeText(text)
        val recorded =
            requireNotNull(javaClass.getResourceAsStream("/regression/$name")) { "Liste fehlt: $name" }
                .bufferedReader()
                .readText()
                .replace("\r\n", "\n")

        assertEquals(recorded, text)
    }

    private fun sourceEntries(): List<String> {
        val root =
            generateSequence(File("").absoluteFile) { it.parentFile }
                .first { File(it, "settings.gradle.kts").isFile }
        return root
            .walkTopDown()
            .onEnter { it.name != "build" && !it.name.startsWith(".") && it.name != "tools" }
            .filter { it.name == "AndroidManifest.xml" }
            .flatMap { file ->
                val path = file.relativeTo(root).invariantSeparatorsPath
                val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                val elements = document.getElementsByTagName("*")
                (0 until elements.length)
                    .map { elements.item(it) as Element }
                    .filter { it.tagName != "manifest" }
                    .map { element ->
                        val attributes = element.attributes
                        val described =
                            (0 until attributes.length)
                                .map { attributes.item(it) }
                                .map { "${it.nodeName}=${it.nodeValue}" }
                                .sorted()
                        "$path ${element.tagName} ${described.joinToString(" ")}".trim()
                    }
            }.sorted()
            .toList()
    }

    private fun mergedEntries(): List<String> {
        val sections =
            PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS
        val info =
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(sections.toLong()),
            )
        val flags = requireNotNull(info.applicationInfo).flags
        val components =
            entries("activity", info.activities) + entries("service", info.services) +
                entries("receiver", info.receivers) + entries("provider", info.providers)
        val permissions = info.requestedPermissions.orEmpty().map { "uses-permission $it" }
        val backup = "application allowBackup=${flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0}"
        return (permissions + components + backup).filterNot { line -> TEST_ONLY.any { it in line } }.sorted()
    }

    private fun entries(
        kind: String,
        list: Array<out ComponentInfo>?,
    ): List<String> = list.orEmpty().map { "$kind ${it.name} exported=${it.exported}" }

    private companion object {
        /** Beiträge der Testbibliotheken. Sie stehen nur im Manifest der Unit-Tests, nicht in der APK. */
        val TEST_ONLY = listOf("androidx.test.", "com.github.takahirom.roborazzi.", "android.permission.REORDER_TASKS")
    }
}
