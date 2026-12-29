package io.github.labushuya.emberlight.feature.space.join

import android.content.Context
import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.GuestLink
import io.github.labushuya.emberlight.share.client.GuestLinks
import io.github.labushuya.emberlight.share.client.GuestMembership
import io.github.labushuya.emberlight.share.client.GuestRole
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.GuestVault
import io.github.labushuya.emberlight.share.client.GuestWifi
import io.github.labushuya.emberlight.share.client.JoinResult
import io.github.labushuya.emberlight.share.client.Member
import io.github.labushuya.emberlight.share.client.SpaceInfo
import io.github.labushuya.emberlight.share.client.UploadLimits
import io.github.labushuya.emberlight.share.client.WifiEvent
import io.github.labushuya.emberlight.share.client.WifiSecurity
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.guest.GuestAccessStore
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import io.github.labushuya.emberlight.share.space.run.SystemRunClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Duration

/** Verlässt man die Gast-Ansicht, etwa in die Galerie, geht keine Anfrage mehr an den Gastgeber (ADR 0032). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp")
class JoinScreenVisibilityTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var calls = 0

    private val wifi =
        object : GuestWifi {
            override val wpa3Supported = true
            override val enabled = MutableStateFlow(true)

            override fun request(
                ssid: String,
                passphrase: String,
                wpa3: Boolean,
                timeoutMillis: Int,
                onEvent: (WifiEvent) -> Unit,
            ): AutoCloseable {
                onEvent(WifiEvent.Available(BoundNetwork { throw IOException("Kein echtes Netz.") }))
                return AutoCloseable {}
            }
        }

    private val links =
        GuestLinks { _, _, _ ->
            object : GuestLink {
                override suspend fun join(
                    inviteSecret: String,
                    displayName: String,
                    onWaiting: () -> Unit,
                    onFull: (Boolean) -> Unit,
                ): JoinResult = JoinResult.Admitted("token", "p", displayName, "space")

                override suspend fun me(): Member = Member("space", "p", "Anna", "guest")

                override suspend fun space(): SpaceInfo {
                    calls++
                    return SpaceInfo("Grillabend", 1, 0, 3_600, null, 1, UploadLimits(1, 1))
                }

                override suspend fun leave() = Unit

                override fun close() = Unit
            }
        }

    private val vault =
        object : GuestVault {
            override fun load(): GuestMembership? = null

            override fun save(membership: GuestMembership) = Unit

            override fun extend(endsAtEpochSeconds: Long) = Unit

            override fun clear() = Unit
        }

    private val role =
        object : GuestRole {
            override suspend fun claim() = true

            override fun release() = Unit
        }

    private var database: SpacesDatabase? = null

    @After
    fun tearDown() {
        scope.cancel()
        database?.close()
    }

    private fun pass(seconds: Long) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
        composeRule.waitForIdle()
    }

    @Test
    fun onlyTheVisibleGuestScreenAsksTheHost() {
        val opened = SpacesDatabase.open(context, folder.newFolder("spaces")).also { database = it }
        val session = GuestSession(scope, wifi, links, vault, role, sdk = 34)
        val viewModel =
            JoinViewModel(
                session,
                GuestInbox(),
                GuestAccessStore.of(context),
                SpaceRunRepository(opened, SystemRunClock),
            )
        var onGuestScreen by mutableStateOf(true)
        composeRule.setContent {
            EmberlightTheme {
                if (onGuestScreen) JoinScreen(onBack = {}, viewModel = viewModel) else Text("Galerie")
            }
        }
        composeRule.runOnUiThread {
            session.join(GuestTarget("n", "p", WifiSecurity.WPA2, "192.168.43.1", 1, "ab", "g", "Grillabend"), "Anna")
        }
        pass(12)
        assertEquals(GuestState.Joined("Grillabend"), session.state.value)
        assertTrue("sichtbar wird nachgefragt: $calls", calls >= 3)

        composeRule.runOnUiThread { onGuestScreen = false }
        pass(1)
        val after = calls
        pass(3_600)

        assertEquals(after, calls)
    }
}
