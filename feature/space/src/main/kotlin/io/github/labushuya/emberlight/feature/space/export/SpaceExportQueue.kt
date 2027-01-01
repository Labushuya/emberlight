package io.github.labushuya.emberlight.feature.space.export

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Einreihen und Beobachten der Übernahme in die Galerie (Paket 3.7, ADR 0022). Ein Auftrag je Space. Die Auswahl liegt
 * in einer Datei im App-Speicher, nicht in den Eingabedaten, weil WorkManager deren Größe begrenzt (10 KB).
 *
 * Jede Auswahldatei trägt eine Markierung mit ihrem Namen. Damit weiß die Warteschlange zu jedem Zeitpunkt, welche Datei
 * ein wartender, laufender oder blockierter Auftrag braucht. Alles, was Einreihen, Abbrechen und Aufräumen angeht, läuft
 * unter einem gemeinsamen Schloss, damit keine Datei zwischen Schreiben und Einreihen verschwindet.
 */
object SpaceExportQueue {
    /** Ausgabe des Auftrags: Ergebnis der Übernahme. Zählwerte, keine Dateinamen. */
    const val OUT_OUTCOME = "outcome"
    const val OUT_EXPORTED = "exported"
    const val OUT_SKIPPED = "skipped"
    const val OUT_FAILED = "failed"
    const val OUT_FAILED_HASH = "failedHash"
    const val OUT_FAILED_WRITE = "failedWrite"
    const val OUT_FAILED_MISSING = "failedMissing"
    const val OUT_FAILED_UNKNOWN = "failedUnknown"
    const val OUT_STOPPED_BY_PURGE = "stoppedByPurge"
    const val OUT_REQUIRED = "required"
    const val OUT_AVAILABLE = "available"
    const val OUTCOME_FINISHED = "finished"
    const val OUTCOME_NO_SPACE = "noSpace"
    const val OUTCOME_NOT_EXPORTABLE = "notExportable"

    /** Fortschritt des laufenden Auftrags. */
    const val PROGRESS_DONE_FILES = "doneFiles"
    const val PROGRESS_TOTAL_FILES = "totalFiles"
    const val PROGRESS_DONE_BYTES = "doneBytes"
    const val PROGRESS_TOTAL_BYTES = "totalBytes"

    /** Eingabe des Auftrags. */
    const val IN_SPACE_ID = "spaceId"
    const val IN_SELECTION_PATH = "selectionPath"

    private const val SELECTION_DIRECTORY = "space-export"
    private const val SELECTION_TAG_PREFIX = "selection:"

    /** Markierung aller Aufträge der Übernahme, etwa für Abfragen. */
    const val TAG = "space-export"

    /** Zustände, in denen ein Auftrag seine Auswahldatei noch braucht oder gleich braucht. */
    private val LIVE = setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)

    /** Schloss für Einreihen, Abbrechen und Aufräumen dieses Prozesses. */
    private val lock = Mutex()

    fun uniqueWorkName(spaceId: String): String = "space-export-$spaceId"

    /**
     * Schreibt die Auswahl und reiht den Auftrag ein. Läuft für den Space schon ein Auftrag (wartend, laufend oder
     * blockiert), bleibt er bestehen ([ExistingWorkPolicy.KEEP]). Der neue Auftrag käme dann nie zum Zug, deshalb wird in
     * diesem Fall weder eine Datei geschrieben noch etwas eingereiht, und `null` kommt zurück. Scheitert das Einreihen,
     * wird die geschriebene Datei wieder entfernt.
     *
     * [delayMillis] verzögert den Start. Nur Tests nutzen ihn, damit ein Auftrag wartend bleibt.
     */
    suspend fun enqueue(
        context: Context,
        spaceId: String,
        mediaIds: Collection<String>,
        delayMillis: Long = 0L,
    ): UUID? {
        require(mediaIds.isNotEmpty()) { "Ohne Auswahl wird nichts eingereiht." }
        return lock.withLock {
            withContext(Dispatchers.IO) {
                val manager = WorkManager.getInstance(context)
                val name = uniqueWorkName(spaceId)
                if (manager.getWorkInfosForUniqueWork(name).get().any { it.state in LIVE }) return@withContext null
                val file = writeSelection(context, spaceId, mediaIds)
                val request =
                    OneTimeWorkRequestBuilder<SpaceExportWorker>()
                        .setInputData(
                            workDataOf(
                                IN_SPACE_ID to spaceId,
                                IN_SELECTION_PATH to file.absolutePath,
                            ),
                        ).addTag(TAG)
                        .addTag(selectionTag(file.name))
                        .apply { if (delayMillis > 0) setInitialDelay(delayMillis, TimeUnit.MILLISECONDS) }
                        .build()
                try {
                    manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request).result.get()
                } catch (failure: Throwable) {
                    file.delete()
                    throw failure
                }
                request.id
            }
        }
    }

    /** Beobachtet den Auftrag des Space. Liefert `null`, wenn keiner läuft oder lief. */
    fun observe(
        context: Context,
        spaceId: String,
    ): Flow<WorkInfo?> =
        WorkManager
            .getInstance(context)
            .getWorkInfosForUniqueWorkFlow(uniqueWorkName(spaceId))
            .map { infos -> infos.lastOrNull() }

    /** Ob irgendeine Übernahme wartet, läuft oder blockiert ist. Grundlage der Sperre beim Aufräumen. */
    suspend fun hasLiveWork(context: Context): Boolean =
        withContext(Dispatchers.IO) {
            WorkManager
                .getInstance(context)
                .getWorkInfosByTag(TAG)
                .get()
                .any { it.state in LIVE }
        }

    /**
     * Bricht den Auftrag des Space ab. Ein Auftrag, der noch nie gestartet ist, liest seine Auswahl nie und räumt sie
     * auch nicht auf. Deshalb entfernt diese Funktion seine Datei. Ein bereits laufender Auftrag räumt in seinem eigenen
     * Lauf auf.
     */
    suspend fun cancel(
        context: Context,
        spaceId: String,
    ) {
        lock.withLock {
            withContext(Dispatchers.IO) {
                val manager = WorkManager.getInstance(context)
                val name = uniqueWorkName(spaceId)
                val before = manager.getWorkInfosForUniqueWork(name).get()
                manager.cancelUniqueWork(name).result.get()
                before
                    .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
                    .forEach { info -> selectionNames(info).forEach { ownFile(context, it)?.delete() } }
            }
        }
    }

    /** Auswahldateien, zu denen kein wartender, laufender oder blockierter Auftrag gehört. Das sind Reste. */
    suspend fun leftovers(context: Context): List<File> =
        lock.withLock { withContext(Dispatchers.IO) { leftoversLocked(context) } }

    /** Entfernt die Reste (siehe [leftovers]). Laufende und wartende Auswahldateien bleiben unberührt. */
    suspend fun removeLeftovers(context: Context): Removal =
        lock.withLock {
            withContext(Dispatchers.IO) {
                var removed = 0
                var failed = 0
                leftoversLocked(context).forEach { file ->
                    try {
                        if (Files.deleteIfExists(file.toPath())) removed++
                    } catch (failure: IOException) {
                        failed++
                    }
                }
                Removal(removed = removed, failed = failed)
            }
        }

    /** Ergebnis von [removeLeftovers]: entfernte und nicht entfernbare Dateien. */
    data class Removal(
        val removed: Int,
        val failed: Int,
    )

    /** Die Auswahldatei ist eine Zeile je Kennung. Ein Pfad außerhalb des Verzeichnisses wird nicht verwendet. */
    fun selectionDirectory(context: Context): File = File(context.noBackupFilesDir, SELECTION_DIRECTORY)

    fun readSelection(path: String): Set<String>? {
        val file = File(path)
        if (!file.isFile) return null
        return file
            .readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /** Nur aufrufen, wenn das Schloss gehalten wird. Ein Link oder eine fremde Datei zählt nicht als Rest. */
    private fun leftoversLocked(context: Context): List<File> {
        val live =
            WorkManager
                .getInstance(context)
                .getWorkInfosByTag(TAG)
                .get()
                .filter { it.state in LIVE }
                .flatMap { selectionNames(it) }
                .toSet()
        return selectionDirectory(context)
            .listFiles()
            .orEmpty()
            .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) && it.name !in live }
    }

    private fun selectionTag(name: String): String = SELECTION_TAG_PREFIX + name

    private fun selectionNames(info: WorkInfo): List<String> =
        info.tags.filter { it.startsWith(SELECTION_TAG_PREFIX) }.map { it.removePrefix(SELECTION_TAG_PREFIX) }

    /** Datei aus der Markierung, nur innerhalb des eigenen Verzeichnisses. Ein Pfadbestandteil wird abgelehnt. */
    private fun ownFile(
        context: Context,
        name: String,
    ): File? {
        if (name.isEmpty() || name.contains('/') || name.contains('\\') || name == "." || name == "..") return null
        return File(selectionDirectory(context), name)
    }

    private fun writeSelection(
        context: Context,
        spaceId: String,
        mediaIds: Collection<String>,
    ): File {
        val dir = selectionDirectory(context).apply { mkdirs() }
        val file = File(dir, "$spaceId-${UUID.randomUUID()}.txt")
        file.writeText(mediaIds.joinToString("\n"))
        return file
    }
}
