package io.github.labushuya.emberlight.feature.space.setup

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Der Knopf „App-Einstellungen“ bei „Nicht erlaubt“ (ADR 0017): Er ruft die Einstellungen auf, nicht die Anfrage.
 * „Erlauben“ fragt erneut und löst die Einstellungen nicht aus.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h915dp", sdk = [34])
class SetupSettingsButtonTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val notAllowed =
        listOf(SetupItem(CheckKind.NOTIFICATIONS, CheckStatus.NOT_ALLOWED, required = true))

    private fun setContent(
        onAction: (CheckKind) -> Unit,
        onOpenSettings: () -> Unit,
    ) {
        composeRule.setContent { Content(onAction, onOpenSettings) }
    }

    @Composable
    private fun Content(
        onAction: (CheckKind) -> Unit,
        onOpenSettings: () -> Unit,
    ) {
        EmberlightTheme {
            SpaceSetupContent(
                items = notAllowed,
                gate = StartGate(blocked = true, recommendedOpen = emptyList()),
                startMode = true,
                starting = false,
                family = OemFamily.HONOR,
                oemConfirmed = false,
                oemFailed = false,
                onAction = onAction,
                onOemOpen = {},
                onOemConfirm = {},
                onStart = {},
                modifier = Modifier,
                onOpenSettings = onOpenSettings,
            )
        }
    }

    @Test
    fun appSettingsButtonCallsOpenSettingsOnly() {
        val actions = mutableListOf<CheckKind>()
        var settings = 0
        setContent(onAction = { actions += it }, onOpenSettings = { settings++ })

        composeRule
            .onNodeWithText(context.getString(R.string.space_setup_action_app_settings))
            .performScrollTo()
            .performClick()

        assertEquals(1, settings)
        assertEquals(emptyList<CheckKind>(), actions)
    }

    @Test
    fun allowButtonAsksAgainAndDoesNotOpenSettings() {
        val actions = mutableListOf<CheckKind>()
        var settings = 0
        setContent(onAction = { actions += it }, onOpenSettings = { settings++ })

        composeRule
            .onNodeWithText(context.getString(R.string.space_setup_action_allow))
            .performScrollTo()
            .performClick()

        assertEquals(listOf(CheckKind.NOTIFICATIONS), actions)
        assertEquals(0, settings)
    }
}
