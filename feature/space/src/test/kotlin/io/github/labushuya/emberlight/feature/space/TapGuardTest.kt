package io.github.labushuya.emberlight.feature.space

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.labushuya.emberlight.core.design.theme.EmberlightTheme
import io.github.labushuya.emberlight.feature.space.export.ExportPhase
import io.github.labushuya.emberlight.feature.space.export.SpaceExportContent
import io.github.labushuya.emberlight.feature.space.export.SpaceExportUiState
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceActions
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceContent
import io.github.labushuya.emberlight.feature.space.guest.GuestSpaceUi
import io.github.labushuya.emberlight.feature.space.join.JoinActions
import io.github.labushuya.emberlight.feature.space.join.JoinContent
import io.github.labushuya.emberlight.feature.space.join.JoinPage
import io.github.labushuya.emberlight.feature.space.run.JoinRequestsSection
import io.github.labushuya.emberlight.feature.space.run.LocationQuestionDialog
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningContent
import io.github.labushuya.emberlight.feature.space.run.SpaceRunningUiState
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.Transfer
import io.github.labushuya.emberlight.share.client.TransferKind
import io.github.labushuya.emberlight.share.client.TransferStatus
import io.github.labushuya.emberlight.share.server.PendingJoin
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Doppeltipps: Rückt ein Knopf an die Stelle des eben angetippten, nimmt er erst nach [TAP_GUARD_MILLIS] an. Die Uhr
 * steht, bis der Test sie vorstellt.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "de-w412dp-h915dp")
class TapGuardTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var now = 0L
    private val taps = mutableListOf<String>()

    private fun show(content: @Composable () -> Unit) =
        composeRule.setContent {
            CompositionLocalProvider(LocalTapClock provides { now }) {
                EmberlightTheme { content() }
            }
        }

    private fun later() {
        now += TAP_GUARD_MILLIS
    }

    private fun click(text: String) = composeRule.onNodeWithText(text).performScrollTo().performClick()

    private fun clickDescribed(description: String) =
        composeRule.onNodeWithContentDescription(description).performClick()

    @Test
    fun theSecondTapOnStartNeitherCancelsNorStartsAgain() {
        val record = SpaceFixtures.draft(SpaceFixtures.ID_HOCHZEIT, "Hochzeit", status = SpaceStatus.DRAFT)
        val draft = SpaceRunningUiState(record = record, loaded = true)
        var state by mutableStateOf(draft)
        show {
            Running(
                state = state,
                onStartAgain = {
                    taps += "start"
                    state = draft.copy(runState = RunState.Starting(record.id))
                },
                onCancelStart = {
                    taps += "cancel"
                    state = draft
                },
            )
        }

        later()
        click("Space starten")
        click("Start abbrechen")
        assertEquals(listOf("start"), taps)

        later()
        click("Start abbrechen")
        click("Space starten")
        assertEquals(listOf("start", "cancel"), taps)

        later()
        click("Space starten")
        assertEquals(listOf("start", "cancel", "start"), taps)
    }

    @Test
    fun cancellingAQueuedStartWaitsToo() {
        val record = SpaceFixtures.draft(SpaceFixtures.ID_HOCHZEIT, "Hochzeit", status = SpaceStatus.ACTIVE)
        show {
            Running(
                state = SpaceRunningUiState(record = record, loaded = true, startQueued = true),
                onCancelStart = { taps += "cancel" },
            )
        }

        click("Start abbrechen")
        assertEquals(emptyList<String>(), taps)

        later()
        click("Start abbrechen")
        assertEquals(listOf("cancel"), taps)
    }

    @Test
    fun aDoubleTapNeverAdmitsTheNextGuest() {
        var requests by mutableStateOf(listOf(PendingJoin("a", "Anna"), PendingJoin("b", "Ben")))
        show {
            JoinRequestsSection(
                requests = requests,
                full = false,
                onAdmit = { request ->
                    taps += "admit ${request.key}"
                    requests = requests - request
                },
                onReject = { taps += "reject ${it.key}" },
            )
        }

        later()
        clickDescribed("Anna zulassen")
        clickDescribed("Ben zulassen")
        clickDescribed("Ben ablehnen")
        assertEquals(listOf("admit a"), taps)

        later()
        clickDescribed("Ben zulassen")
        assertEquals(listOf("admit a", "admit b"), taps)
    }

    @Test
    fun aDoubleTapOnRejectNeverAdmitsTheNextGuest() {
        var requests by mutableStateOf(listOf(PendingJoin("a", "Anna"), PendingJoin("b", "Ben")))
        show {
            JoinRequestsSection(
                requests = requests,
                full = false,
                onAdmit = { taps += "admit ${it.key}" },
                onReject = { request ->
                    taps += "reject ${request.key}"
                    requests = requests - request
                },
            )
        }

        later()
        clickDescribed("Anna ablehnen")
        clickDescribed("Ben zulassen")
        clickDescribed("Ben ablehnen")

        assertEquals(listOf("reject a"), taps)
    }

    @Test
    fun cancellingRightAfterJoiningWaits() {
        show {
            JoinContent(
                page = JoinPage.Session(GuestState.Waiting("Grillabend", full = false)),
                actions = JoinActions(onCancel = { taps += "cancel" }),
                sdk = 34,
                initialName = "Anna",
            )
        }

        click("Abbrechen")
        assertEquals(emptyList<String>(), taps)

        later()
        click("Abbrechen")
        assertEquals(listOf("cancel"), taps)
    }

    @Test
    fun aDoubleTapOnRetryDoesNotCancelTheTransfer() {
        val failed = Transfer(1, TransferKind.UPLOAD, "bild.jpg", total = 10, status = TransferStatus.FAILED)
        var transfer by mutableStateOf(failed)
        show {
            GuestSpaceContent(
                state = GuestSpaceUi(spaceName = "Grillabend", transfers = listOf(transfer)),
                actions =
                    GuestSpaceActions(
                        onRetry = { _, _ ->
                            taps += "retry"
                            transfer = failed.copy(status = TransferStatus.RUNNING)
                        },
                        onCancel = { taps += "cancel" },
                    ),
                preview = { _, _ -> },
            )
        }

        composeRule.onNodeWithText("Erneut versuchen").performClick()
        clickDescribed("bild.jpg abbrechen")
        assertEquals(listOf("retry"), taps)

        later()
        clickDescribed("bild.jpg abbrechen")
        assertEquals(listOf("retry", "cancel"), taps)
    }

    @Test
    fun aDoubleTapDoesNotAnswerTheNextLocationQuestion() {
        var file by mutableStateOf("eins.jpg")
        show {
            LocationQuestionDialog(
                fileName = file,
                onKeep = {
                    taps += "keep $file"
                    file = "zwei.jpg"
                },
                onSkip = { taps += "skip $file" },
            )
        }

        later()
        composeRule.onNodeWithText("Mit Standort hochladen").performClick()
        composeRule.onNodeWithText("Mit Standort hochladen").performClick()

        assertEquals(listOf("keep eins.jpg"), taps)
    }

    @Test
    fun aDoubleTapOnExportNeitherCancelsNorRestartsIt() {
        val idle = SpaceExportUiState(loading = false, selectedCount = 1)
        val running = idle.copy(phase = ExportPhase.Running(0, 1, 0L, 10L))
        var state by mutableStateOf(idle)
        show {
            SpaceExportContent(
                state = state,
                onBack = {},
                onAll = {},
                onNone = {},
                onToggle = {},
                onStart = {
                    taps += "start"
                    state = running
                },
                onCancel = {
                    taps += "cancel"
                    state = idle.copy(phase = ExportPhase.Cancelled)
                },
            )
        }

        later()
        composeRule.onNodeWithText("Übernehmen").performClick()
        composeRule.onNodeWithText("Abbrechen").performClick()
        assertEquals(listOf("start"), taps)

        later()
        composeRule.onNodeWithText("Abbrechen").performClick()
        composeRule.onNodeWithText("Übernehmen").performClick()
        assertEquals(listOf("start", "cancel"), taps)
    }

    @Composable
    private fun Running(
        state: SpaceRunningUiState,
        onStartAgain: () -> Unit = {},
        onCancelStart: () -> Unit = {},
    ) {
        SpaceRunningContent(
            state = state,
            onEnd = {},
            onAcknowledgePause = {},
            onSetup = {},
            onResume = {},
            onRemoveRequest = {},
            onRotateRequest = {},
            onAcknowledgeInvite = {},
            onCancelStart = onCancelStart,
            onUploadCancel = {},
            onMediaFilter = {},
            onMediaOpen = {},
            onExtend = {},
            onStartAgain = onStartAgain,
        )
    }
}
