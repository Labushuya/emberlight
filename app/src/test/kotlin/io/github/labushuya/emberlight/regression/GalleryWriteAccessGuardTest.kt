package io.github.labushuya.emberlight.regression

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Die private Galerie wird nie verändert: Im Produktionscode gibt es genau eine Stelle, die im Medienspeicher anlegt,
 * ändert oder löscht, den Schreiber der Übernahme (`share:export`, nur eigene Kopien). Eine zweite Stelle braucht eine
 * bewusste Entscheidung und eine Änderung dieses Tests.
 */
class GalleryWriteAccessGuardTest {
    @Test
    fun onlyTheExportSinkWritesToTheMediaStore() {
        val root =
            generateSequence(File("").absoluteFile) { it.parentFile }
                .first { File(it, "settings.gradle.kts").isFile }

        val writers =
            root
                .walkTopDown()
                .onEnter { it.name != "build" && !it.name.startsWith(".") && it.name != "tools" }
                .filter { it.isFile && it.extension == "kt" }
                .filter { "src/main/" in it.invariantSeparatorsPath }
                .filter { file -> WRITE_CALL.containsMatchIn(file.readText()) }
                .map { it.name }
                .toList()

        assertEquals(listOf("MediaStoreExportSink.kt"), writers)
    }

    private companion object {
        val WRITE_CALL =
            Regex(
                "(?i)resolver\\s*\\.\\s*(delete|update|insert|bulkInsert|applyBatch|openOutputStream)\\b|" +
                    "create(Delete|Trash|Write|Favorite)Request",
            )
    }
}
