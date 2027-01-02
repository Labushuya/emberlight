package io.github.labushuya.emberlight.feature.space.settings

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.storage.StorageManager
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.retention.RetentionRules
import java.io.IOException

/**
 * Belegung der eigenen App in Bytes. [data] zählt ohne Cache, [cache] steht für sich. [total] ist alles zusammen, ohne
 * Doppelzählung.
 */
internal data class AppStorage(
    val app: Long,
    val data: Long,
    val cache: Long,
) {
    val total: Long get() = app + data + cache

    companion object {
        /** Android zählt den Cache in `dataBytes` mit. Hier wird er abgezogen, damit er nur einmal erscheint. */
        fun of(
            appBytes: Long,
            dataBytes: Long,
            cacheBytes: Long,
        ): AppStorage {
            val cache = cacheBytes.coerceAtLeast(0L)
            return AppStorage(
                app = appBytes.coerceAtLeast(0L),
                data = (dataBytes - cache).coerceAtLeast(0L),
                cache = cache,
            )
        }
    }
}

/**
 * Liest die Belegung der eigenen App über [StorageStatsManager]. Für die eigene App braucht es keine Berechtigung. Nicht
 * im Main-Thread aufrufen.
 */
@Throws(IOException::class, PackageManager.NameNotFoundException::class, SecurityException::class)
internal fun readAppStorage(context: Context): AppStorage {
    val packageName = context.packageName
    val uuid = context.getSystemService(StorageManager::class.java).getUuidForPath(context.filesDir)
    val stats =
        context
            .getSystemService(StorageStatsManager::class.java)
            .queryStatsForPackage(uuid, packageName, Process.myUserHandle())
    return AppStorage.of(stats.appBytes, stats.dataBytes, stats.cacheBytes)
}

/** Wo ein Space steht: läuft er, oder ist er beendet und wartet auf das Löschen. */
internal enum class SpaceStorageState { RUNNING, ENDED }

/**
 * Eine Zeile „Beendete Spaces“ mit der Belegung des Space in Bytes. Fotos und Videos zählen hier mit. [deletionUntil] ist
 * das Ende der Aufbewahrung, also der Tag der automatischen Löschung. `null` beim laufenden Space und bei einer Löschung,
 * die schon läuft.
 */
internal data class SpaceStorageRow(
    val id: String,
    val name: String,
    val bytes: Long,
    val state: SpaceStorageState,
    val deletionUntil: Long? = null,
)

/**
 * Belegung je Space aus dem Index: zuerst der laufende Space, danach die beendeten, größte zuerst. Gelöschte Spaces fehlen.
 * Die Belegung ist die Summe aus Original, Vorschau und Ansicht (ADR 0019).
 */
internal suspend fun spaceStorageRows(database: SpacesDatabase): List<SpaceStorageRow> {
    val spaces = database.spaces()
    val media = database.media()
    val running =
        spaces.findActive()?.let {
            SpaceStorageRow(it.id, it.name, media.usedBytes(it.id), SpaceStorageState.RUNNING)
        }
    val ended =
        spaces
            .allEnded()
            .map {
                SpaceStorageRow(
                    id = it.id,
                    name = it.name,
                    bytes = media.usedBytes(it.id),
                    state = SpaceStorageState.ENDED,
                    // Dieselbe Frist wie das automatische Löschen (RetentionRules, siehe RetentionReminderPlanner.purgeAt).
                    deletionUntil =
                        if (it.purging) {
                            null
                        } else {
                            it.endedAt?.let { ended ->
                                RetentionRules.effectiveUntil(ended, it.retentionDays, it.retentionUntil)
                            }
                        },
                )
            }.sortedByDescending { it.bytes }
    return listOfNotNull(running) + ended
}
