package io.github.labushuya.emberlight.feature.space

import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.join.JoinActions
import io.github.labushuya.emberlight.feature.space.join.JoinContent
import io.github.labushuya.emberlight.feature.space.join.JoinPage
import io.github.labushuya.emberlight.feature.space.join.ScanResult
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.WifiSecurity
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.robolectric.Shadows
import java.util.Locale
import java.util.TimeZone

/** Gemeinsame Grundlage der Goldens des Beitritts. Ein Golden je Klasse (ADR 0006). */
abstract class JoinScreenshotSupport {
    @get:Rule
    val composeRule = createComposeRule()

    private var previousZone: TimeZone? = null
    private var previousLocale: Locale? = null

    @Before
    fun fixZoneAndLocale() {
        previousZone = TimeZone.getDefault()
        previousLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(SpaceFixtures.ZONE))
    }

    @After
    fun restoreZoneAndLocale() {
        previousZone?.let { TimeZone.setDefault(it) }
        previousLocale?.let { Locale.setDefault(it) }
    }

    internal fun preview(): JoinPage =
        JoinPage.Preview(
            ScanResult.Invitation(
                GuestTarget("n", "p", WifiSecurity.WPA2, "192.168.43.1", 1, "ab", "g", "Wanderung am Sonntag"),
                SpaceFixtures.NOW / 1_000 + 7_200,
            ),
        )

    internal fun capture(
        page: JoinPage,
        sdk: Int,
        path: String,
    ) {
        composeRule.setContent {
            EmberlightTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    JoinContent(page = page, actions = JoinActions(), sdk = sdk, initialName = "Anna")
                }
            }
        }
        composeRule.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(path)
    }
}
