package io.github.labushuya.emberlight.feature.space.run

import android.util.Log
import io.github.labushuya.emberlight.share.server.ActiveSpaces
import io.github.labushuya.emberlight.share.server.AdmitResult
import io.github.labushuya.emberlight.share.server.PendingJoin
import io.github.labushuya.emberlight.share.server.RunState
import io.github.labushuya.emberlight.share.space.DeleteOutcome
import io.github.labushuya.emberlight.share.space.MediaId
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.participants.InviteSecretCipher
import io.github.labushuya.emberlight.share.space.participants.ParticipantInfo
import io.github.labushuya.emberlight.share.space.participants.RemoveOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gastgeber-Aktionen auf die Teilnehmer und die Einladung (ADR 0018). Läuft ein Server für diesen Space, geht jede Aktion
 * über dessen Sitzung, damit Zugriff und Uploads sofort folgen. Ohne laufenden Server (Pause) nimmt die Aktion die Vault
 * aus [SpaceVaults]. Das ist dieselbe Instanz wie die des Servers (Paket 3.5c), daher gibt es keinen zweiten Commit-Lock.
 */
@Singleton
class SpaceHostActions
    @Inject
    constructor(
        private val vaults: SpaceVaults,
        private val inviteCipher: InviteSecretCipher,
        keys: HostKeySource,
    ) {
        /**
         * Die Aufrufer sind Ansichten: Eine Ausnahme liefe bis zum Haupt-Thread und beendete den Gastgeber samt Space.
         * Ein Dateifehler beim Entfernen wird nur mit seiner Art protokolliert, die Anzeige lädt neu.
         */
        private fun reportFileFailure(failure: IOException) {
            Log.w(TAG, "Entfernen unvollständig: ${failure.javaClass.simpleName}")
            changes.value += 1
        }

        private val changes = MutableStateFlow(0)
        private val hostInvite = HostInvite(keys)

        /** Zählt jede Änderung an Teilnehmern oder Einladung. Die Anzeige lädt dann neu. */
        fun changes(): StateFlow<Int> = changes.asStateFlow()

        /** Offene Beitrittsanfragen des Space (ADR 0031). Ohne laufenden Server gibt es keine. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun joinRequests(spaceId: SpaceId): Flow<List<PendingJoin>> =
            ActiveSpaces.sessions.flatMapLatest { session ->
                session?.takeIf { it.spaceId == spaceId }?.joinRequests?.pending ?: flowOf(emptyList())
            }

        /** Ob sich Ablehnungen gerade häufen. Ohne laufenden Server nie. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun repeatedRejections(spaceId: SpaceId): Flow<Boolean> =
            ActiveSpaces.sessions.flatMapLatest { session ->
                session?.takeIf { it.spaceId == spaceId }?.joinRequests?.repeatedRejections ?: flowOf(false)
            }

        suspend fun admit(
            spaceId: SpaceId,
            key: String,
        ): AdmitResult {
            val result = runningFor(spaceId)?.admit(key) ?: AdmitResult.GONE
            if (result == AdmitResult.ADMITTED) changes.value += 1
            return result
        }

        fun reject(
            spaceId: SpaceId,
            key: String,
        ) {
            runningFor(spaceId)?.joinRequests?.reject(key)
        }

        /** Einladungsgeheimnis des laufenden Space, `null` wenn für diesen Space kein Server läuft. */
        fun currentInvite(spaceId: SpaceId): String? = runningFor(spaceId)?.inviteSecret

        /**
         * Inhalt des QR-Codes für den laufenden Space, `null` ohne Server oder ohne sicheren Zugang. Geheim.
         */
        fun inviteLink(
            running: RunState.Running,
            participants: List<ParticipantInfo>,
        ): String? {
            val secret = currentInvite(running.spaceId) ?: return null
            val hostName = participants.firstOrNull { it.role == Role.HOST }?.displayName
            return hostInvite.link(running, secret, hostName)
        }

        /** Gäste, die sich seit einer Weile nicht gemeldet haben. Ohne laufenden Server keine Angabe. */
        fun absentGuests(
            spaceId: SpaceId,
            participants: List<ParticipantInfo>,
        ): Set<ParticipantId> =
            runningFor(spaceId)
                ?.absent(participants.filter { it.role == Role.GUEST }.map { it.id })
                .orEmpty()

        suspend fun participants(spaceId: SpaceId): List<ParticipantInfo> = vaultFor(spaceId)?.participants().orEmpty()

        suspend fun removeGuest(
            spaceId: SpaceId,
            participant: ParticipantId,
            deleteUploads: Boolean,
        ): RemoveOutcome {
            val running = runningFor(spaceId)
            val outcome =
                try {
                    running?.removeGuest(participant, deleteUploads)
                        ?: vaultFor(spaceId)?.removeParticipant(participant, deleteUploads)
                        ?: RemoveOutcome.NotFound
                } catch (failure: IOException) {
                    reportFileFailure(failure)
                    RemoveOutcome.NotFound
                }
            // Nur eine tatsächliche Entfernung ändert den Bestand. Abgelehnte Versuche laden die Anzeige nicht neu.
            if (outcome == RemoveOutcome.Removed) changes.value += 1
            return outcome
        }

        /** Erneuert die Einladung. Alte QR-Codes sind danach ungültig, Beigetretene bleiben. */
        suspend fun rotateInvite(spaceId: SpaceId): String {
            val fresh =
                runningFor(spaceId)?.rotateInvite()
                    ?: checkNotNull(vaultFor(spaceId)) { "Der Space $spaceId ist nicht gespeichert." }.rotateInvite()
            changes.value += 1
            return fresh
        }

        /**
         * Entfernt ein Medium als Gastgeber. Der Gastgeber darf alles (ADR 0014, Löschen). Läuft ein Server, geht der Weg über
         * die Sitzung, damit Gäste die Änderung sofort sehen (Paket 3.5c).
         */
        suspend fun deleteMedia(
            spaceId: SpaceId,
            media: MediaId,
        ): DeleteOutcome {
            val vault = vaultFor(spaceId) ?: return DeleteOutcome.NotFound
            val host = vault.participants().firstOrNull { it.role == Role.HOST } ?: return DeleteOutcome.NotFound
            val principal = Principal(host.id, Role.HOST)
            return try {
                runningFor(spaceId)?.deleteMedia(principal, media) ?: vault.delete(principal, media)
            } catch (failure: IOException) {
                reportFileFailure(failure)
                DeleteOutcome.NotFound
            }
        }

        private fun runningFor(spaceId: SpaceId) = ActiveSpaces.current()?.takeIf { it.spaceId == spaceId }

        /** Vault des Space, auch ohne laufenden Server. `null`, wenn der Space nicht gespeichert ist. */
        private suspend fun vaultFor(spaceId: SpaceId): SpaceVault? =
            runningFor(spaceId)?.vault ?: vaults.vaultOf(spaceId, inviteCipher)

        private companion object {
            const val TAG = "EmberlightSpaceHost"
        }
    }
