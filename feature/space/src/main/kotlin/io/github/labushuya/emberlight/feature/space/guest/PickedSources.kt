package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.labushuya.emberlight.share.client.UploadSource
import java.io.FileNotFoundException
import java.io.IOException
import java.util.zip.CRC32

private const val HEAD_BYTES = 64 * 1024
private const val FALLBACK_NAME = "medium"

/**
 * Macht aus einer ausgewählten Datei eine Quelle für den Upload. Gelesen wird nur, was der Nutzer ausgewählt hat. Die
 * Wiedererkennung besteht aus Name, Größe und dem Anfang der Datei. `null`, wenn die Datei nicht lesbar ist.
 */
internal fun uploadSourceOf(
    context: Context,
    uri: Uri,
): UploadSource? {
    val resolver = context.contentResolver
    return try {
        var name = FALLBACK_NAME
        var size = -1L
        resolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: FALLBACK_NAME
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
        val head = ByteArray(HEAD_BYTES)
        var filled = 0
        var counted = 0L
        (resolver.openInputStream(uri) ?: return null).use { input ->
            while (filled < head.size) {
                val read = input.read(head, filled, head.size - filled)
                if (read < 0) break
                filled += read
            }
            // Ohne Angabe des Systems einmal zählen, ohne die Datei im Speicher zu halten.
            if (size < 0) {
                counted = filled.toLong()
                val buffer = ByteArray(HEAD_BYTES)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    counted += read
                }
                size = counted
            }
        }
        if (size <= 0) return null
        UploadSource(name, size, fingerprintOf("$name/$size".toByteArray(), head.copyOf(filled))) {
            resolver.openInputStream(uri) ?: throw FileNotFoundException()
        }
    } catch (unreadable: IOException) {
        null
    } catch (denied: SecurityException) {
        null
    }
}

/** Acht Hex-Zeichen, Bindestrich, acht Hex-Zeichen, wie es der Gastgeber zum Fortsetzen erwartet (ADR 0026). */
internal fun fingerprintOf(
    description: ByteArray,
    head: ByteArray,
): String = crcHex(description) + "-" + crcHex(head)

private fun crcHex(bytes: ByteArray): String =
    CRC32()
        .apply { update(bytes) }
        .value
        .toString(16)
        .padStart(8, '0')
