package io.github.labushuya.emberlight.feature.space.settings

import io.github.labushuya.emberlight.feature.space.export.SpaceExportQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/** Was die Sperre des Aufräumens auslöst. Ein Grund genügt, er steht in der Oberfläche. */
internal enum class CleanupBlock { GUEST_SESSION, TRANSFER, EXPORT }

/** Zahl und Größe der Reste. */
internal data class LeftoverSummary(
    val files: Int,
    val bytes: Long,
) {
    companion object {
        val NONE = LeftoverSummary(files = 0, bytes = 0L)
    }
}

internal sealed interface CleanResult {
    /** Nichts wurde gelöscht, weil eine Sperre gilt. */
    data class Blocked(
        val reason: CleanupBlock,
    ) : CleanResult

    /** [removed] Dateien entfernt, [failed] ließen sich nicht löschen. */
    data class Done(
        val removed: Int,
        val failed: Int,
    ) : CleanResult
}

/**
 * Reste aus den drei Ordnern der App: Vorschauen und Originale des Gast-Zugangs, Zwischenkopien der Übertragung und
 * Auswahldateien der Übernahme. Gelöscht wird nur, was diese App dort bekanntermaßen anlegt. Medien eines Space liegen
 * in einem anderen Ordner und sind hier nie erreichbar. Symbolische Links werden nie verfolgt und nie gelöscht.
 *
 * Gesperrt ist das Aufräumen, solange [blockedBy] einen Grund nennt. Die Sperre wird direkt vor dem Löschen erneut geprüft.
 */
internal class LeftoverCleaner(
    private val guestSpaceDir: File,
    private val guestUploadDir: File,
    private val selectionLeftovers: suspend () -> List<File>,
    private val removeSelectionLeftovers: suspend () -> SpaceExportQueue.Removal,
    private val blockedBy: suspend () -> CleanupBlock?,
) {
    /** Der Grund, warum gerade nicht aufgeräumt werden kann, oder `null`. */
    suspend fun blockReason(): CleanupBlock? = withContext(Dispatchers.IO) { blockedBy() }

    /** Zahl und Größe aller Reste. */
    suspend fun summary(): LeftoverSummary =
        withContext(Dispatchers.IO) {
            val files =
                knownFiles(guestSpaceDir, GUEST_SPACE) + knownFiles(guestUploadDir, GUEST_UPLOAD) + selectionLeftovers()
            LeftoverSummary(files = files.size, bytes = files.sumOf { it.length() })
        }

    /**
     * Löscht die Reste, sofern keine Sperre gilt. Vor jeder Datei wird die Sperre erneut geprüft: Entsteht sie mitten im Lauf,
     * hört das Aufräumen dort auf (ADR 0035). Bereits gelöschte Dateien bleiben gelöscht. Teilfehler werden gezählt, nicht
     * verschwiegen.
     */
    suspend fun clean(): CleanResult =
        withContext(Dispatchers.IO) {
            blockedBy()?.let { return@withContext CleanResult.Blocked(it) }
            var removed = 0
            var failed = 0
            for (file in knownFiles(guestSpaceDir, GUEST_SPACE) + knownFiles(guestUploadDir, GUEST_UPLOAD)) {
                blockedBy()?.let { return@withContext CleanResult.Blocked(it) }
                if (deleteFile(file)) removed++ else failed++
            }
            blockedBy()?.let { return@withContext CleanResult.Blocked(it) }
            val selections = removeSelectionLeftovers()
            CleanResult.Done(removed = removed + selections.removed, failed = failed + selections.failed)
        }

    /** Reguläre Dateien im Ordner, deren Name zu einem bekannten Muster passt. Ein Ordner als Link wird nicht gelesen. */
    private fun knownFiles(
        dir: File,
        pattern: Regex,
    ): List<File> {
        if (!Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) return emptyList()
        return dir
            .listFiles()
            .orEmpty()
            .filter { pattern.matches(it.name) && Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS) }
    }

    private fun deleteFile(file: File): Boolean =
        try {
            Files.deleteIfExists(file.toPath())
            true
        } catch (failure: IOException) {
            false
        }

    private companion object {
        /** Vorschau und Original je Medium (`<id>.preview`, `<id>.original`) sowie Teildateien (`part<zahl>.tmp`). */
        val GUEST_SPACE = Regex("[A-Za-z0-9_-]{1,64}\\.(preview|original)|part\\d+\\.tmp")

        /** Zwischenkopie einer Übertragung (`upload<zahl>.tmp`). */
        val GUEST_UPLOAD = Regex("upload\\d+\\.tmp")
    }
}
