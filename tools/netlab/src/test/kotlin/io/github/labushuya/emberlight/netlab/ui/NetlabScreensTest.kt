package io.github.labushuya.emberlight.netlab.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.labushuya.emberlight.netlab.NetlabUiState
import io.github.labushuya.emberlight.netlab.R
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.report.ConnectOutcome
import io.github.labushuya.emberlight.netlab.report.ErrorKind
import io.github.labushuya.emberlight.netlab.report.Role
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * Bedienung der Hauptbildschirme per Touch-Injection. Getestet wird bei Telefon- und Faltdisplay-Größe. Goldens gibt es
 * bewusst nicht (Vorgabe Paket 4.0).
 */
@RunWith(RobolectricTestRunner::class)
class NetlabScreensTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context get() = RuntimeEnvironment.getApplication()
    private val payload = JoinPayload("Testnetz", "testpasswort", "192.168.43.1", 8787, "a".repeat(16))

    @Composable
    private fun Screen(
        state: NetlabUiState,
        onRole: (Role) -> Unit,
    ) {
        MaterialTheme {
            NetlabScreens(
                state = state,
                onRefresh = {},
                onRole = onRole,
                onStartHost = {},
                onStopHost = {},
                onAcceptJoin = {},
                onConnectGuest = {},
                onRunGuestTests = {},
                onDisconnectGuest = {},
                onBuildReport = {},
                onCloseReport = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w673dp-h728dp")
    fun homeRoleButtonsRespondToTouchOnFoldable() {
        assertRoleButtonsTouchable()
    }

    @Test
    fun homeRoleButtonsRespondToTouchOnPhone() {
        assertRoleButtonsTouchable()
    }

    @Test
    @Config(qualifiers = "w673dp-h728dp")
    fun hostStartButtonIsEnabledAndTouchableOnFoldable() {
        rule.setContent {
            Screen(state = NetlabUiState(role = Role.HOST), onRole = {})
        }
        rule.onNodeWithText(context.getString(R.string.host_start)).assertIsEnabled()
        rule.onNodeWithText(context.getString(R.string.host_start)).performTouchInput { click() }
    }

    @Test
    fun homeShowsLoadingWhileCapabilitiesAreMissing() {
        rule.setContent {
            Screen(state = NetlabUiState(role = Role.NONE, capabilities = null), onRole = {})
        }
        rule.onNodeWithText(context.getString(R.string.home_loading)).assertIsDisplayed()
    }

    @Test
    fun staleWindowHintIsShownWhileConnectingAndAfterFailure() {
        val failed = ConnectOutcome(ok = false, millis = null, error = ErrorKind.UNAVAILABLE_NETWORK, reason = null)
        val guest = NetlabUiState(role = Role.GUEST, guestPayload = payload)
        var state by mutableStateOf(guest)
        rule.setContent { Screen(state = state, onRole = {}) }
        val hint = context.getString(R.string.guest_stale_window_hint)
        rule.onNodeWithText(hint).assertDoesNotExist()
        state = guest.copy(busy = true)
        rule.onNodeWithText(hint).assertExists()
        state = guest.copy(guestConnect = failed)
        rule.onNodeWithText(hint).assertExists()
        state = guest.copy(guestConnected = true)
        rule.onNodeWithText(hint).assertDoesNotExist()
    }

    @Test
    fun lostConnectionIsShownAndReconnectIsPossible() {
        rule.setContent {
            Screen(state = NetlabUiState(role = Role.GUEST, guestPayload = payload, guestLost = true), onRole = {})
        }
        rule.onNodeWithText(context.getString(R.string.guest_lost)).assertExists()
        rule.onNodeWithText(context.getString(R.string.guest_connect)).assertIsEnabled()
    }

    @Test
    fun cancelIsOfferedOnlyWhileConnecting() {
        val idle = NetlabUiState(role = Role.GUEST, guestPayload = payload)
        var state by mutableStateOf(idle)
        rule.setContent { Screen(state = state, onRole = {}) }
        val cancel = context.getString(R.string.guest_connect_cancel)
        rule.onNodeWithText(cancel).assertDoesNotExist()
        state = idle.copy(busy = true)
        rule.onNodeWithText(cancel).assertExists()
    }

    @Test
    fun wifiOffShowsSettingsButtonInsteadOfTheWindowHint() {
        val off = ConnectOutcome(ok = false, millis = null, error = ErrorKind.WIFI_OFF, reason = null)
        rule.setContent {
            Screen(state = NetlabUiState(role = Role.GUEST, guestPayload = payload, guestConnect = off), onRole = {})
        }
        rule.onNodeWithText(context.getString(R.string.guest_wifi_settings)).assertExists()
        rule.onNodeWithText(context.getString(R.string.guest_stale_window_hint)).assertDoesNotExist()
    }

    @Test
    fun backWhileHotspotRunsAsksFirst() {
        val roles = mutableListOf<Role>()
        rule.setContent {
            Screen(state = NetlabUiState(role = Role.HOST, hostActive = true), onRole = { roles += it })
        }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText(context.getString(R.string.host_leave_title)).assertExists()
        rule.onNodeWithText(context.getString(R.string.host_leave_stay)).performClick()
        rule.onNodeWithText(context.getString(R.string.host_leave_title)).assertDoesNotExist()
        assertEquals(emptyList<Role>(), roles)
    }

    /** Ein Setzen des Inhalts je Test (Compose-Testregel), beide Knöpfe nacheinander per Touch. */
    private fun assertRoleButtonsTouchable() {
        val selected = mutableListOf<Role>()
        rule.setContent { Screen(state = NetlabUiState(), onRole = { selected += it }) }
        rule.onNodeWithText(context.getString(R.string.home_role_host)).performTouchInput { click() }
        rule.onNodeWithText(context.getString(R.string.home_role_guest)).performTouchInput { click() }
        assertEquals(listOf(Role.HOST, Role.GUEST), selected)
    }
}
