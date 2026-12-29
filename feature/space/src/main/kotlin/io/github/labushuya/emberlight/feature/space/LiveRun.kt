package io.github.labushuya.emberlight.feature.space

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.space.management.SpaceRecord
import io.github.labushuya.emberlight.share.space.management.SpaceStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Stand des Betriebs für Liste und Detail. Die Datenbank kennt nur „aktiv“, nicht, ob ein Server läuft. Ohne diesen Stand
 * hieße ein unterbrochener Space dort „Läuft“ (ADR 0017).
 */
internal data class LiveRun(
    val runState: RunState = RunState.Idle,
    val startQueued: Boolean = false,
) {
    /** Aktiv laut Datenbank, aber kein Server, Start oder wartender Start für diesen Space. */
    fun isInterrupted(record: SpaceRecord): Boolean =
        record.status == SpaceStatus.ACTIVE && !startQueued && stateOf(record) == null

    /** Der Zustand des Betriebs, wenn er zu diesem Space gehört. */
    fun stateOf(record: SpaceRecord): RunState? =
        runState.takeIf {
            when (it) {
                RunState.Idle -> false
                is RunState.Starting -> it.spaceId == record.id
                is RunState.Running -> it.spaceId == record.id
                is RunState.Paused -> it.spaceId == record.id
            }
        }

    companion object {
        fun current(): LiveRun = LiveRun(SpaceServerService.runState.value, SpaceServerService.startQueued.value)

        fun updates(): Flow<LiveRun> = combine(SpaceServerService.runState, SpaceServerService.startQueued, ::LiveRun)
    }
}

/** Status eines Space in Liste und Detail, mit dem Stand des Betriebs. */
@Composable
internal fun statusLabel(
    record: SpaceRecord,
    live: LiveRun,
): String {
    if (record.status != SpaceStatus.ACTIVE) return statusLabel(record.status)
    return stringResource(
        when {
            live.stateOf(record) is RunState.Running -> R.string.space_status_active
            live.stateOf(record) is RunState.Paused -> R.string.space_running_status_paused
            live.stateOf(record) is RunState.Starting -> R.string.space_running_status_starting_hotspot
            live.startQueued -> R.string.space_running_status_queued
            else -> R.string.space_status_interrupted
        },
    )
}
