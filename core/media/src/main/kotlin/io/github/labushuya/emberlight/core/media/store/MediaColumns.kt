package io.github.labushuya.emberlight.core.media.store

import android.provider.MediaStore
import io.github.labushuya.emberlight.core.media.model.MediaType

/**
 * Spaltennamen für MediaStore (siehe ADR 0007).
 *
 * `DATE_TAKEN`, `BUCKET_ID`, `BUCKET_DISPLAY_NAME`, `ORIENTATION`, `DURATION`, `IS_PENDING`, `RELATIVE_PATH` und
 * `VOLUME_NAME` stehen als eigene Strings mit den Werten der gleichnamigen `MediaStore`-Spalten hier, der Rest kommt
 * direkt aus MediaStore.
 */
internal object MediaColumnNames {
    val ID: String = MediaStore.MediaColumns._ID
    val DISPLAY_NAME: String = MediaStore.MediaColumns.DISPLAY_NAME
    val MIME_TYPE: String = MediaStore.MediaColumns.MIME_TYPE
    val SIZE: String = MediaStore.MediaColumns.SIZE
    val WIDTH: String = MediaStore.MediaColumns.WIDTH
    val HEIGHT: String = MediaStore.MediaColumns.HEIGHT
    val DATE_ADDED: String = MediaStore.MediaColumns.DATE_ADDED
    val DATE_MODIFIED: String = MediaStore.MediaColumns.DATE_MODIFIED

    const val DATE_TAKEN = "datetaken"
    const val BUCKET_ID = "bucket_id"
    const val BUCKET_DISPLAY_NAME = "bucket_display_name"
    const val ORIENTATION = "orientation"
    const val DURATION = "duration"
    const val RELATIVE_PATH = "relative_path"
    const val VOLUME_NAME = "volume_name"
    const val IS_PENDING = "is_pending"
}

/** Projektion und Selektion je Collection. Reine Funktionen, damit sie ohne Gerät testbar sind. */
internal object MediaStoreQuery {
    /** Spalten für Bilder und Videos. Der Cursor liest optionale Spalten tolerant, siehe Gateway. */
    fun projection(type: MediaType): Array<String> =
        buildList {
            add(MediaColumnNames.ID)
            add(MediaColumnNames.DISPLAY_NAME)
            add(MediaColumnNames.MIME_TYPE)
            add(MediaColumnNames.SIZE)
            add(MediaColumnNames.WIDTH)
            add(MediaColumnNames.HEIGHT)
            add(MediaColumnNames.DATE_TAKEN)
            add(MediaColumnNames.DATE_MODIFIED)
            add(MediaColumnNames.DATE_ADDED)
            add(MediaColumnNames.BUCKET_ID)
            add(MediaColumnNames.BUCKET_DISPLAY_NAME)
            when (type) {
                MediaType.IMAGE -> {
                    add(MediaColumnNames.ORIENTATION)
                }

                MediaType.VIDEO -> {
                    add(MediaColumnNames.DURATION)
                    add(MediaColumnNames.ORIENTATION)
                }
            }
            add(MediaColumnNames.RELATIVE_PATH)
            add(MediaColumnNames.VOLUME_NAME)
        }.toTypedArray()

    /**
     * Selektion: ohne Einträge, die noch geschrieben werden (`IS_PENDING = 1`). Der Papierkorb ist ab API 30
     * standardmäßig ausgeblendet. Ohne `QUERY_ARG_MATCH_TRASHED` liefert MediaStore ihn nicht, deshalb setzt die App
     * dafür keine eigene Bedingung.
     */
    fun selection(): String = "${MediaColumnNames.IS_PENDING} = 0"
}
