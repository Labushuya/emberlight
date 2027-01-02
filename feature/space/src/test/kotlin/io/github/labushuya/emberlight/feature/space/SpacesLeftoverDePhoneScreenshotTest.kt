package io.github.labushuya.emberlight.feature.space

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.share.space.SpaceId
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden: Liste mit einem nicht vollständig gelöschten Space, deutsch (ADR 0021, Nachtrag 02.01.2027 Teil 2). Der Chip
 * „Nicht vollständig gelöscht“ und der Knopf „Nochmal löschen“ stehen am Eintrag, der zweite Space ist ein normal beendeter.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp")
class SpacesLeftoverDePhoneScreenshotTest : SpaceRunScreenshotSupport() {
    @Test
    fun leftoverListPhoneGerman() {
        val leftover = RetentionFixtures.ended("Sommerfest", days = 7).copy(purging = true)
        // Eine zweite Kennung, sonst hat die Liste doppelte Schlüssel.
        val normal = RetentionFixtures.ended("Wanderung", days = 7).copy(id = SpaceId(SpaceFixtures.ID_GEBURTSTAG))
        capture({
            SpacesListContent(
                spaces = listOf(leftover, normal),
                selectedId = null,
                coverFile = { null },
                onSelect = {},
                onCreate = {},
                deleting = emptySet(),
                onRetryDelete = {},
                nowMillis = { SpaceFixtures.NOW },
            )
        }, "src/test/screenshots/SpacesLeftover_phone_de.png")
    }
}
