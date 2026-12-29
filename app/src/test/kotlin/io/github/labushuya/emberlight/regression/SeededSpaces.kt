package io.github.labushuya.emberlight.regression

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import kotlinx.coroutines.runBlocking

/**
 * Spaces in bekanntem Zustand für die Tests der App-Ebene. Die App nutzt eine prozessweite Datenbank. Robolectric
 * gibt jedem Fall neue Ordner, deshalb wird die Instanz vor jedem Fall vergessen ([startFresh]).
 */
internal object SeededSpaces {
    const val DRAFT_ID = "AAAAAAAAAAAAAAAAAAAAAA"
    const val ENDED_ID = "BAAAAAAAAAAAAAAAAAAAAA"
    const val ACTIVE_ID = "CAAAAAAAAAAAAAAAAAAAAA"

    fun startFresh() {
        listOf(SpacesDatabase::class.java, SpaceVaults::class.java).forEach { type ->
            type.getDeclaredField("shared").apply { isAccessible = true }.set(null, null)
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
    }

    fun insert(
        database: SpacesDatabase,
        id: String,
        name: String,
        status: String,
    ) {
        val now = System.currentTimeMillis()
        val ended = status == "ENDED"
        val active = status == "ACTIVE"
        runBlocking {
            database.spaces().upsert(
                SpaceEntity(
                    id = id,
                    name = name,
                    colorIndex = 1,
                    coverSha256 = null,
                    lifetimePreset = "ONE_DAY",
                    lifetimeUntil = null,
                    retentionDays = 7,
                    storageLimitBytes = 1L shl 30,
                    status = status,
                    createdAt = now,
                    updatedAt = now,
                    startedAt = now.takeIf { ended || active },
                    expiresAt = (now + DAY).takeIf { ended || active },
                    endedAt = now.takeIf { ended },
                ),
            )
        }
    }

    private const val DAY = 86_400_000L
}
