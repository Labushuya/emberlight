package io.github.labushuya.emberlight.feature.space.join

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.share.space.participants.ParticipantName
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Jede Sprachfassung der Gastgeber-Bezeichnung ist für Gäste gesperrt. Eine neue Sprache muss hier dazu. */
@RunWith(RobolectricTestRunner::class)
class HostNameReservedTest {
    @Test
    fun theHostLabelOfEveryLanguageIsReserved() {
        listOf("en", "de").forEach { language ->
            RuntimeEnvironment.setQualifiers(language)
            val label =
                ApplicationProvider
                    .getApplicationContext<android.content.Context>()
                    .getString(R.string.space_participant_host)
            assertTrue("$language: $label", ParticipantName.normalize(label) is ParticipantName.Result.Invalid)
        }
    }
}
