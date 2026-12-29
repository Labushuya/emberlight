package io.github.labushuya.emberlight.regression

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Deutsch und Englisch sind in jedem Modul der App vollständig: dieselben Namen, dieselben Platzhalter, kein leerer
 * Text. Verweise auf entfernte Texte fängt der Compiler, ungenutzte Texte fängt Lint.
 */
class ResourceTextParityTest {
    @Test
    fun englishAndGermanHaveTheSameTextsWithTheSamePlaceholders() {
        val folders = englishFolders()
        assertTrue("Zu wenige Textdateien gefunden: $folders", folders.size >= 4)
        folders.forEach { english ->
            val german = File(english.parentFile, "values-de/strings.xml")
            assertEquals(german.path, textsOf(File(english, "strings.xml")), textsOf(german))
        }
    }

    @Test
    fun noTextIsEmpty() {
        englishFolders()
            .flatMap {
                listOf(File(it, "strings.xml"), File(it.parentFile, "values-de/strings.xml"))
            }.forEach { file ->
                val empty = elementsOf(file).filter { it.textContent.isBlank() }.map { it.getAttribute("name") }
                assertEquals(file.path, emptyList<String>(), empty)
            }
    }

    /** Name je Text mit den Platzhaltern. Texte mit `translatable="false"` zählen nicht. */
    private fun textsOf(file: File): Map<String, Set<String>> =
        elementsOf(file)
            .filter { it.getAttribute("translatable") != "false" }
            .associate { element ->
                // Wortlisten dürfen je Sprache verschieden lang sein und haben keine Platzhalter.
                val placeholders = PLACEHOLDER.findAll(element.textContent).map { it.value }.toSet()
                "${element.tagName}:${element.getAttribute("name")}" to placeholders
            }.toSortedMap()

    private fun elementsOf(file: File): List<Element> {
        val nodes =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(file)
                .documentElement
                .childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun englishFolders(): List<File> =
        repoRoot()
            .walkTopDown()
            .onEnter { it.name != "build" && !it.name.startsWith(".") && it.name != "tools" }
            .filter { it.name == "strings.xml" && it.parentFile?.name == "values" }
            // Debug- und Mess-Build benennen nur die App um, ohne Übersetzung.
            .filter { "/src/main/" in it.invariantSeparatorsPath || "/src/demo/" in it.invariantSeparatorsPath }
            .mapNotNull { it.parentFile }
            .toList()

    private fun repoRoot(): File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile }

    private companion object {
        val PLACEHOLDER = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[sdf]")
    }
}
