package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.DeleteOutcome
import io.github.labushuya.emberlight.share.space.MediaId
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.management.SpaceAccentPalette
import io.github.labushuya.emberlight.share.space.participants.JoinOutcome
import io.github.labushuya.emberlight.share.space.participants.RemoveOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Sitzung eines laufenden Space: Vault, Zugriffsprüfung, laufende Uploads und die Einladung im Speicher (ADR 0018).
 * Routen und die Oberfläche des Gastgebers arbeiten über diese Klasse, damit Änderungen an Teilnehmern sofort wirken.
 */
class SpaceAccess internal constructor(
    val vault: SpaceVault,
    val spaceId: SpaceId,
    val spaceName: String,
    val live: LiveAuthorizer,
    val uploads: ActiveUploads,
    invite: String,
    /** `true`, wenn die Einladung nach einem Neustart neu entstand, weil das Geheimnis nicht lesbar war (ADR 0018). */
    val inviteRenewed: Boolean = false,
    /** Akzentfarbe des Space als Hex-Wert aus der festen Palette (Paket 3.4, ADR 0018). */
    val accentColor: String = SpaceAccentPalette.hexAt(0),
    /** Token des Gastgebers, nur im Speicher. Die Datenbank hat den Hash (ADR 0018). */
    val hostToken: String?,
    /** Schlüssel für signierte Medien-URLs, nur im Speicher je Serverlauf (ADR 0019). */
    val mediaSigner: MediaUrlSigner = MediaUrlSigner.random(),
    endsAtMillis: Long? = null,
    /** Grenzen für Dateigrößen und Speicher. Die Gäste-Seite prüft vorab (ADR 0019). */
    val limits: SpaceLimits = SpaceLimits(),
    /** Uhr in Millisekunden seit der Epoche. Tests ersetzen sie. */
    private val clock: () -> Long = System::currentTimeMillis,
    /** Offene Beitrittsanfragen über TLS, nur im Speicher (ADR 0031). */
    val joinRequests: JoinRequests = JoinRequests(),
) {
    /** Prüfung signierter Medien-URLs. Entfernte Teilnehmer sind sofort ungültig (ADR 0019). */
    val mediaAccess: SignedMediaAuthorizer = SignedMediaAuthorizer(mediaSigner, live::principalOf)

    private val revisionCounter = AtomicLong(0)

    /**
     * Zähler für Änderungen an Medien, Teilnehmern und Space (ADR 0019). Die Gäste-Seite lädt die Liste nur neu, wenn er
     * sich ändert. Er steigt bei Uploads, Löschungen, Teilnehmer- und Einladungsänderungen.
     */
    val revision: Long
        get() = revisionCounter.get()

    /** Erhöht den Zähler der Revision. */
    fun bumpRevision() {
        revisionCounter.incrementAndGet()
    }

    init {
        // Eine fertige Vorschau oder HEIC-Ansicht erhöht die Revision, damit die Gäste-Seite sie ohne neuen Upload sieht (ADR 0019).
        vault.onPreviewSettled = { bumpRevision() }
    }

    /**
     * Geplantes Ende in UTC-Millisekunden, `null` ohne Ende (ADR 0017). Für `/space` (ADR 0019). Ändert sich nur über
     * [extendEnd] (Paket 3.6a).
     */
    @Volatile
    var endsAtMillis: Long? = endsAtMillis
        private set

    /** Neue Endzeit nach dem Verlängern (Paket 3.6a). Die Revision steigt, die Gäste-Seite lädt `/space` neu. */
    fun extendEnd(newEndsAtMillis: Long) {
        endsAtMillis = newEndsAtMillis
        bumpRevision()
    }

    /** Restzeit in Sekunden bis zum Ende, ab 0. `null` ohne festes Ende. */
    /** Gäste, die sich seit einer Weile nicht gemeldet haben, etwa nach „Verlassen“ ohne Verbindung. */
    fun absent(ids: List<ParticipantId>): Set<ParticipantId> = live.absent(ids)

    fun remainingSeconds(): Long? = endsAtMillis?.let { ((it - clock()) / 1_000).coerceAtLeast(0) }

    /** Einladungsgeheimnis für den QR-Code. Nur im Speicher, in der Datenbank steht der Hash. */
    @Volatile
    var inviteSecret: String = invite
        private set

    /**
     * Entfernt einen Gast. Der Token ist sofort ungültig, laufende Uploads brechen ab. Danach spiegelt die Prüfung die
     * Datenbank. Der Gastgeber ist nicht entfernbar.
     */
    suspend fun removeGuest(
        id: ParticipantId,
        deleteUploads: Boolean,
    ): RemoveOutcome {
        val target = vault.participant(id) ?: return RemoveOutcome.NotFound
        if (target.role == Role.HOST) return RemoveOutcome.HostCannotBeRemoved
        live.revoke(id)
        uploads.cancelOf(id)
        joinRequests.forget(id)
        val outcome = vault.removeParticipant(id, deleteUploads)
        live.replace(vault.credentials())
        bumpRevision()
        return outcome
    }

    /**
     * Beitritt über die Einladung. Nach einem Erfolg kennt die Zugriffsprüfung den neuen Token sofort (ADR 0018).
     */
    suspend fun join(
        inviteSecret: String,
        rawName: String,
    ): JoinOutcome {
        val outcome = vault.join(inviteSecret, rawName)
        if (outcome is JoinOutcome.Joined) {
            live.replace(vault.credentials())
            bumpRevision()
        }
        return outcome
    }

    /**
     * Der Gastgeber lässt eine Anfrage zu (ADR 0031). Erst hier entsteht der Teilnehmer, die Höchstzahl gilt also hier.
     * Ist der Space voll, bleibt die Anfrage offen.
     */
    suspend fun admit(key: String): AdmitResult {
        val name = joinRequests.claim(key) ?: return AdmitResult.GONE
        val outcome =
            try {
                vault.admit(name)
            } catch (failure: Throwable) {
                joinRequests.release(key)
                throw failure
            }
        if (outcome !is JoinOutcome.Joined) {
            joinRequests.release(key, full = true)
            return AdmitResult.FULL
        }
        live.replace(vault.credentials())
        bumpRevision()
        val answer = JoinStatus.Admitted(outcome.participantId, outcome.displayName, outcome.token)
        if (!joinRequests.admitted(key, answer)) {
            // Inzwischen zurückgezogen oder verworfen: Niemand holt diesen Zugang ab.
            removeGuest(outcome.participantId, deleteUploads = false)
            return AdmitResult.GONE
        }
        return AdmitResult.ADMITTED
    }

    internal fun joinStatus(secret: String): JoinStatus = joinRequests.status(secret)

    /** Der Gast zieht seine Anfrage zurück, auch wenn er gerade zugelassen wurde. */
    internal suspend fun cancelJoin(secret: String) {
        joinRequests.cancel(secret)?.let { removeGuest(it, deleteUploads = false) }
    }

    /** Verfallene Anfragen und nie abgeholte Zulassungen wegräumen. Der Dienst ruft das im Sekundentakt. */
    suspend fun tidyJoinRequests() {
        joinRequests.prune().forEach { removeGuest(it, deleteUploads = false) }
    }

    /**
     * Löscht ein Medium für den Gastgeber aus der App. Läuft über die Sitzung, damit die Revision steigt und die Gäste-Seite
     * die Liste neu lädt (ADR 0019, Paket 3.5c).
     */
    suspend fun deleteMedia(
        principal: Principal,
        id: MediaId,
    ): DeleteOutcome {
        val outcome = vault.delete(principal, id)
        if (outcome == DeleteOutcome.Deleted) bumpRevision()
        return outcome
    }

    /** Prüft ein Einladungsgeheimnis für die Vorschau. Ändert nichts. */
    suspend fun invitePreview(inviteSecret: String): Boolean = vault.inviteMatches(inviteSecret)

    /** Erneuert die Einladung. Der alte QR-Code ist sofort ungültig, offene Anfragen verfallen, Beigetretene bleiben. */
    suspend fun rotateInvite(): String {
        val fresh = vault.rotateInvite()
        inviteSecret = fresh
        joinRequests.discardOpen()
        bumpRevision()
        return fresh
    }

    /** Gleicht die Zugriffsprüfung mit der Datenbank ab, etwa nach einem Neustart der Sitzung. */
    suspend fun refreshAccess() {
        live.replace(vault.credentials())
    }
}

/** Ausgang von „Zulassen“. */
enum class AdmitResult {
    ADMITTED,

    /** Höchstzahl erreicht, die Anfrage bleibt offen. */
    FULL,

    /** Die Anfrage gibt es nicht mehr. */
    GONE,
}

/**
 * Der laufende Space dieses Prozesses. Die Oberfläche des Gastgebers spricht über ihn mit dem Server (ADR 0018). Der
 * Server setzt ihn beim Öffnen und löscht ihn beim Schließen.
 */
object ActiveSpaces {
    private val current = MutableStateFlow<SpaceAccess?>(null)

    /** Wechsel der Sitzung, damit die Oberfläche den Anfragen folgt. */
    val sessions: StateFlow<SpaceAccess?> = current.asStateFlow()

    fun current(): SpaceAccess? = current.value

    internal fun publish(access: SpaceAccess) {
        current.value = access
    }

    internal fun clear(spaceId: SpaceId) {
        current.update { if (it?.spaceId == spaceId) null else it }
    }
}
