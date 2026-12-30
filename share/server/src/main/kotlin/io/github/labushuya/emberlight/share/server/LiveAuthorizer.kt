package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.participants.Credential
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Zugriffsprüfung mit den aktiven Teilnehmern des Space (ADR 0018). Die Liste liegt als Snapshot in einem
 * [AtomicReference]. Anfragen lesen ihn ohne Sperre. Jede Änderung baut den Snapshot neu. Ein widerrufener Token
 * ist danach sofort ungültig, ohne Warten auf die Datenbank.
 */
class LiveAuthorizer(
    initial: List<Credential>,
    private val nanos: () -> Long = System::nanoTime,
) : RequestAuthorizer {
    /** Wann jeder Teilnehmer zuletzt eine gültige Anfrage gestellt hat, nur für diesen Serverlauf. */
    private val seen = ConcurrentHashMap<ParticipantId, Long>()

    private val lock = Any()
    private var current: List<Credential> = initial
    private val snapshot = AtomicReference(build(initial))

    override fun authorize(authorizationHeader: String?): Principal? =
        snapshot
            .get()
            .authorize(authorizationHeader)
            ?.also { seen[it.participantId] = nanos() }

    /** Wer von [ids] sich seit [ABSENT_AFTER_MILLIS] nicht gemeldet hat. */
    fun absent(
        ids: List<ParticipantId>,
        now: Long = nanos(),
    ): Set<ParticipantId> =
        ids
            .filter { id -> seen[id].let { it == null || now - it > ABSENT_AFTER_MILLIS * NANOS_PER_MILLI } }
            .toSet()

    /** Ersetzt alle Zugangsschlüssel, etwa nach einer Änderung in der Datenbank. */
    fun replace(credentials: List<Credential>) {
        synchronized(lock) {
            current = credentials
            snapshot.set(build(current))
        }
    }

    /** Entfernt einen Teilnehmer sofort aus der Zugriffsprüfung. */
    fun revoke(id: ParticipantId) {
        synchronized(lock) {
            current = current.filterNot { it.participantId == id }
            snapshot.set(build(current))
        }
    }

    private fun build(credentials: List<Credential>): TokenAuthorizer =
        TokenAuthorizer(
            credentials.associate { credential ->
                hexToBytes(credential.tokenHash) to Principal(credential.participantId, credential.role)
            },
        )

    companion object {
        /** Die Gast-App meldet sich spätestens alle 10 s. */
        const val ABSENT_AFTER_MILLIS = 30_000L
        private const val NANOS_PER_MILLI = 1_000_000L
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }
}
