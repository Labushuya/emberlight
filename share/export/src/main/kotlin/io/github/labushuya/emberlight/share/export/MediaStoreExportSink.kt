package io.github.labushuya.emberlight.share.export

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import androidx.core.net.toUri
import io.github.labushuya.emberlight.share.space.export.ExportFileMeta
import io.github.labushuya.emberlight.share.space.export.ExportHandle
import io.github.labushuya.emberlight.share.space.export.ExportNames
import io.github.labushuya.emberlight.share.space.export.ExportSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Schreibt die Kopien in `Pictures/Emberlight/<Space>` (Paket 3.7, ADR 0022). Auf Android 10 gehen Videos nach
 * `Movies/Emberlight/<Space>`, weil das System sie unter `Pictures/` ablehnt.
 *
 * Medienspeicher mit `RELATIVE_PATH` und `IS_PENDING`. Die Kopie ist ausstehend, bis die Prüfung bestanden hat. Bilder
 * gehen in die Bilder-Tabelle, Videos in die Video-Tabelle. Ab Android 11 dürfen beide unter `Pictures/` liegen.
 * Eine Speicher-Berechtigung braucht es dafür nicht.
 *
 * Verwirft die Kopie bei [discard] vollständig: Eintrag und Datei werden gelöscht. Das betrifft nur Kopien, die dieses
 * Modul angelegt hat, nie Dateien im Space.
 *
 * Ströme gehen an den Aufrufer, der sie mit use schließt.
 */
@SuppressLint("Recycle")
class MediaStoreExportSink(
    context: Context,
) : ExportSink {
    private val app = context.applicationContext
    private val resolver = app.contentResolver

    override fun availableBytes(): Long {
        // Derselbe Datenträger wie Pictures/. Fehlt der externe Speicher, gibt es keinen Platz.
        val dir = app.getExternalFilesDir(null) ?: return 0L
        return StatFs(dir.path).availableBytes
    }

    override suspend fun folderExists(folderName: String): Boolean =
        withContext(Dispatchers.IO) {
            folderPaths(folderName).any { path -> relativePathRows(path).use { it.moveToFirst() } }
        }

    override suspend fun fileExists(
        folderName: String,
        fileName: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            folderPaths(folderName)
                .flatMap(::displayNamesIn)
                .any { it.equals(fileName, ignoreCase = true) }
        }

    override suspend fun create(meta: ExportFileMeta): ExportHandle =
        withContext(Dispatchers.IO) {
            val values =
                ContentValues().apply {
                    put(MediaColumns.DISPLAY_NAME, meta.fileName)
                    put(MediaColumns.MIME_TYPE, meta.mime)
                    put(MediaColumns.RELATIVE_PATH, targetPath(meta))
                    put(MediaColumns.IS_PENDING, 1)
                    meta.captureTimeMillis?.let { put(MediaColumns.DATE_TAKEN, it) }
                }
            // Anlegen und Merken geschehen unter derselben Sperre, damit die Bereinigung den frischen Eintrag nie sieht.
            val uri =
                synchronized(LIVE_COPIES) {
                    resolver
                        .insert(collectionFor(meta.mime), values)
                        ?.also { LIVE_COPIES += it.toString() }
                        ?: throw IOException("Der Eintrag konnte nicht angelegt werden.")
                }
            ExportHandle(uri.toString(), displayNameOf(uri) ?: meta.fileName)
        }

    override suspend fun openOutput(handle: ExportHandle): OutputStream =
        withContext(Dispatchers.IO) {
            resolver.openOutputStream(handle.uri.toUri(), "w") ?: throw IOException("Die Kopie ist nicht beschreibbar.")
        }

    override suspend fun openInput(handle: ExportHandle): InputStream =
        withContext(Dispatchers.IO) {
            resolver.openInputStream(handle.uri.toUri()) ?: throw IOException("Die Kopie ist nicht lesbar.")
        }

    override suspend fun publish(handle: ExportHandle) {
        val uri = handle.uri.toUri()
        val values = ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }
        val rows = withContext(Dispatchers.IO) { resolver.update(uri, values, null, null) }
        if (rows != 1) throw IOException("Die Kopie konnte nicht freigegeben werden.")
        synchronized(LIVE_COPIES) { LIVE_COPIES -= handle.uri }
    }

    override suspend fun discard(handle: ExportHandle) {
        val uri = handle.uri.toUri()
        withContext(Dispatchers.IO) {
            synchronized(LIVE_COPIES) {
                resolver.delete(uri, null, null)
                LIVE_COPIES -= handle.uri
            }
        }
    }

    /**
     * Entfernt ausstehende Kopien, die ein früherer Lauf hinterlassen hat, etwa nach einem Absturz zwischen Anlegen und
     * Freigabe (ADR 0022). Erfasst werden nur Einträge dieser App unter `Pictures/Emberlight/` oder `Movies/Emberlight/`
     * (Rest aus Android 10) mit `IS_PENDING = 1`.
     * Eine Kopie, die ein Lauf in diesem Prozess noch braucht, bleibt. Der Besitzer ist erst ab Android 11 lesbar, davor
     * unterbleibt die Bereinigung. Android räumt ausstehende Einträge später selbst auf. Liefert die Zahl der entfernten
     * Einträge.
     */
    suspend fun removeAbandonedCopies(): Int =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext 0
            synchronized(LIVE_COPIES) {
                // Verglichen wird die Kennung. Dieselbe Zeile hat je nach Tabelle eine andere Adresse.
                val live = LIVE_COPIES.map { ContentUris.parseId(it.toUri()) }.toSet()
                ownAbandonedCopies()
                    .filter { ContentUris.parseId(it) !in live }
                    .count { resolver.delete(it, null, null) == 1 }
            }
        }

    /** Eigene ausstehende Einträge unter den Ordnern dieses Moduls. Ohne Lesen-Berechtigung sieht die App nur die eigenen. */
    private fun ownAbandonedCopies(): List<Uri> {
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection =
            arrayOf(
                MediaColumns._ID,
                MediaColumns.RELATIVE_PATH,
                MediaColumns.IS_PENDING,
                MediaColumns.OWNER_PACKAGE_NAME,
            )
        // Keine SQL-Auswahl: Die Filter laufen unten, damit sie auch gegen Speicher ohne SQL-Auswahl gelten.
        val cursor = resolver.query(files, projection, null, null, null) ?: return emptyList()
        return cursor.use {
            val idIndex = it.getColumnIndexOrThrow(MediaColumns._ID)
            val pathIndex = it.getColumnIndexOrThrow(MediaColumns.RELATIVE_PATH)
            val pendingIndex = it.getColumnIndexOrThrow(MediaColumns.IS_PENDING)
            val ownerIndex = it.getColumnIndexOrThrow(MediaColumns.OWNER_PACKAGE_NAME)
            val found = mutableListOf<Uri>()
            while (it.moveToNext()) {
                val pending = it.getInt(pendingIndex) == 1
                val own = it.getString(ownerIndex) == app.packageName
                val path = it.getString(pathIndex).orEmpty()
                val inFolder = OWN_FOLDER_PREFIXES.any(path::startsWith)
                if (pending && own && inFolder) found += ContentUris.withAppendedId(files, it.getLong(idIndex))
            }
            found
        }
    }

    /** Kopien, die ein Lauf in diesem Prozess braucht: von [create] bis [publish] oder [discard]. */
    internal companion object {
        /** Nur über [synchronized] benutzen. Der Test leert sie zwischen den Fällen. */
        internal val LIVE_COPIES = mutableSetOf<String>()
        private val OWN_FOLDER_PREFIXES = listOf("Pictures/Emberlight/", "Movies/Emberlight/")
    }

    /** Zielordner der Kopie. Auf Android 10 haben Videos eine eigene Wurzel, siehe [ExportNames.android10VideoPath]. */
    private fun targetPath(meta: ExportFileMeta): String =
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && meta.mime.startsWith("video/")) {
            ExportNames.android10VideoPath(meta.folderName)
        } else {
            ExportNames.relativePath(meta.folderName)
        }

    /** Alle Ordner, in denen Kopien eines Space liegen können. Namen werden über alle hinweg geprüft. */
    private fun folderPaths(folderName: String): List<String> =
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            listOf(ExportNames.relativePath(folderName), ExportNames.android10VideoPath(folderName))
        } else {
            listOf(ExportNames.relativePath(folderName))
        }

    /** Medienspeicher-Sammlung nach Typ. Videos und Bilder haben je eine eigene Tabelle. */
    private fun collectionFor(mime: String): Uri {
        val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
        return when {
            mime.startsWith("image/") -> MediaStore.Images.Media.getContentUri(volume)
            mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(volume)
            else -> throw IllegalArgumentException("Medientyp nicht übernehmbar: $mime")
        }
    }

    private fun relativePathRows(relativePath: String): Cursor =
        resolver.query(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaColumns._ID),
            "${MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(relativePath),
            null,
        ) ?: emptyCursor()

    private fun displayNamesIn(relativePath: String): List<String> =
        resolver
            .query(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                arrayOf(MediaColumns.DISPLAY_NAME),
                "${MediaColumns.RELATIVE_PATH} = ?",
                arrayOf(relativePath),
                null,
            )?.use { cursor ->
                val index = cursor.getColumnIndexOrThrow(MediaColumns.DISPLAY_NAME)
                generateSequence { if (cursor.moveToNext()) cursor.getString(index) else null }.toList()
            }.orEmpty()

    private fun displayNameOf(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun emptyCursor(): Cursor = android.database.MatrixCursor(arrayOf(MediaColumns._ID))
}
