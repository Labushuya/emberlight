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
import io.github.labushuya.emberlight.feature.space.guest.GuestMediaList
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceActions
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceContent
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceUi
import io.github.labushuya.emberlight.feature.space.join.JoinActions
import io.github.labushuya.emberlight.feature.space.join.JoinContent
import io.github.labushuya.emberlight.feature.space.join.JoinPage
import io.github.labushuya.emberlight.feature.space.join.ScanResult
import io.github.labushuya.emberlight.feature.space.run.MediaPreview
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.Transfer
import io.github.labushuya.emberlight.share.client.TransferKind
import io.github.labushuya.emberlight.share.client.TransferProblem
import io.github.labushuya.emberlight.share.client.TransferStatus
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

    /** Die Ansicht des fremden Space, mit Platzhaltern statt geladener Vorschauen. */
    internal fun captureSpace(
        state: GuestSpaceUi,
        path: String,
    ) {
        composeRule.setContent {
            EmberlightTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    GuestSpaceContent(
                        state = state,
                        actions = GuestSpaceActions(),
                        preview = { _, modifier -> MediaPreview(null, "FAILED", modifier) },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(path)
    }

    internal fun emptySpace() =
        GuestSpaceUi(
            spaceName = "Wanderung am Sonntag",
            media = GuestMediaList(loaded = true),
            remainingSeconds = 7_500,
        )

    internal fun filledSpace() =
        emptySpace().copy(
            media =
                GuestMediaList(
                    listOf(
                        item("a", uploader = "Ben"),
                        item("b", type = "video/mp4", mine = true),
                        item("c", uploader = "Maximilian-Friedemann", removed = true),
                        item("d", uploader = null),
                    ),
                    loaded = true,
                ),
            selection = setOf("a"),
        )

    internal fun transferringSpace() =
        filledSpace().copy(
            selection = emptySet(),
            transfers =
                listOf(
                    Transfer(1, TransferKind.UPLOAD, "IMG_0001.jpg", 4_000_000, 1_000_000, TransferStatus.RUNNING),
                    Transfer(
                        2,
                        TransferKind.UPLOAD,
                        "VID_0002.mp4",
                        9_000_000,
                        status = TransferStatus.FAILED,
                        problem = TransferProblem.STORAGE_FULL,
                    ),
                    Transfer(3, TransferKind.DOWNLOAD, "IMG_0003.jpg", 2_000_000, status = TransferStatus.DONE),
                ),
        )

    private fun item(
        id: String,
        type: String = "image/jpeg",
        uploader: String? = "Ben",
        mine: Boolean = false,
        removed: Boolean = false,
    ) = MediaItem(
        id = id,
        type = type,
        size = 1,
        createdAt = SpaceFixtures.NOW,
        uploader = uploader,
        uploaderRemoved = removed,
        mine = mine,
    )
}
