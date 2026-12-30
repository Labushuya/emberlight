package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.participants.Secrets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Eine offene Beitrittsanfrage für den Gastgeber. [key] ist der Hash des Geheimnisses, nie das Geheimnis selbst. */
data class PendingJoin(
    val key: String,
    val name: String,
)

/** Ergebnis einer neuen Anfrage. */
internal sealed interface JoinOpen {
    /** [secret] geht nur an den Gast, hier bleibt der Hash. */
    data class Waiting(
        val secret: String,
    ) : JoinOpen

    /** Schon eine offene Anfrage dieses Absenders oder insgesamt zu viele. */
    data object Busy : JoinOpen

    /** Der Gastgeber hat diesen Absender abgelehnt. */
    data object Rejected : JoinOpen
}

/** Stand einer Anfrage aus Sicht des Gasts. */
internal sealed interface JoinStatus {
    data object Waiting : JoinStatus

    /** Offen, aber das letzte „Zulassen“ ging nicht, weil der Space voll ist. */
    data object Full : JoinStatus

    data class Admitted(
        val participantId: ParticipantId,
        val displayName: String,
        val token: String,
    ) : JoinStatus

    data object Rejected : JoinStatus

    /** Verfallen, vergessen oder unbekannt. */
    data object Expired : JoinStatus

    /** Vom Gastgeber verworfen: Einladung erneuert, Hotspot verloren oder Space beendet. */
    data object Withdrawn : JoinStatus
}

/**
 * Beitrittsanfragen über den TLS-Zugang (ADR 0031). Alles liegt nur im Speicher. Eine Anfrage ist noch kein Teilnehmer:
 * Erst [SpaceAccess.admit] legt ihn an.
 *
 * Grenzen: höchstens eine offene Anfrage je Absender und [maxPending] insgesamt. Eine offene Anfrage verfällt nach
 * [ttlMillis] oder wenn der Gast [staleMillis] lang nicht nachfragt. Nach einer Ablehnung wartet der Absender
 * [cooldownMillis], nach der [maxRejections]. Ablehnung bleibt er für diesen Serverlauf abgewiesen.
 *
 * Häufen sich Ablehnungen, egal von welchem Absender, meldet [repeatedRejections] das. Die Oberfläche bietet dann an der
 * Anfragekarte an, die Einladung zu erneuern.
 */
class JoinRequests internal constructor(
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val ttlMillis: Long = TTL_MILLIS,
    private val staleMillis: Long = STALE_MILLIS,
    private val maxPending: Int = MAX_PENDING,
    private val cooldownMillis: Long = COOLDOWN_MILLIS,
    private val maxRejections: Int = MAX_REJECTIONS,
) {
    private enum class Phase { PENDING, ADMITTING, ADMITTED, REJECTED, WITHDRAWN }

    private class Entry(
        val sender: String,
        val name: String,
        var since: Long,
        var seen: Long,
        var phase: Phase = Phase.PENDING,
        var admitted: JoinStatus.Admitted? = null,
        var collected: Boolean = false,
        var full: Boolean = false,
    ) {
        val open: Boolean get() = phase == Phase.PENDING || phase == Phase.ADMITTING
    }

    private class Refusals(
        var count: Int,
        var lastAt: Long,
    )

    private val entries = LinkedHashMap<String, Entry>()
    private val refusals = HashMap<String, Refusals>()
    private val mutablePending = MutableStateFlow<List<PendingJoin>>(emptyList())

    /** Offene Anfragen in der Reihenfolge des Eingangs. */
    val pending: StateFlow<List<PendingJoin>> = mutablePending.asStateFlow()

    private val recentRejections = ArrayDeque<Long>()
    private val mutableRepeated = MutableStateFlow(false)

    /** [REPEATED_REJECTIONS] oder mehr Ablehnungen innerhalb von [REPEATED_WINDOW_MILLIS]. */
    val repeatedRejections: StateFlow<Boolean> = mutableRepeated.asStateFlow()

    @Synchronized
    internal fun open(
        sender: String,
        name: String,
    ): JoinOpen {
        val now = nowMillis()
        val refused = refusals[sender]
        if (refused != null && (refused.count >= maxRejections || now - refused.lastAt < cooldownMillis)) {
            return JoinOpen.Rejected
        }
        val open = entries.values.filter { it.open }
        if (open.size >= maxPending || open.any { it.sender == sender }) return JoinOpen.Busy
        val secret = Secrets.generate()
        entries[Secrets.hashHex(secret)] = Entry(sender, name, since = now, seen = now)
        publish()
        return JoinOpen.Waiting(secret)
    }

    /** Stand zum Geheimnis. Jede Nachfrage hält eine offene Anfrage am Leben. */
    @Synchronized
    internal fun status(secret: String): JoinStatus {
        val entry = entries[Secrets.hashHex(secret)] ?: return JoinStatus.Expired
        entry.seen = nowMillis()
        return when (entry.phase) {
            Phase.PENDING, Phase.ADMITTING -> {
                if (entry.full) JoinStatus.Full else JoinStatus.Waiting
            }

            Phase.ADMITTED -> {
                entry.collected = true
                checkNotNull(entry.admitted)
            }

            Phase.REJECTED -> {
                JoinStatus.Rejected
            }

            Phase.WITHDRAWN -> {
                JoinStatus.Withdrawn
            }
        }
    }

    /**
     * Der Gast zieht zurück. War er schon zugelassen, liefert die Funktion seine Kennung, damit der Aufrufer ihn wieder
     * entfernt.
     */
    @Synchronized
    internal fun cancel(secret: String): ParticipantId? {
        val entry = entries.remove(Secrets.hashHex(secret)) ?: return null
        publish()
        return entry.admitted?.participantId
    }

    /** Beginnt das Zulassen und liefert den Namen. `null`, wenn die Anfrage nicht mehr offen ist. */
    @Synchronized
    internal fun claim(key: String): String? {
        val entry = entries[key]?.takeIf { it.phase == Phase.PENDING } ?: return null
        entry.phase = Phase.ADMITTING
        return entry.name
    }

    /** Das Zulassen ging nicht (Space voll, Fehler). Die Anfrage bleibt offen. */
    @Synchronized
    internal fun release(
        key: String,
        full: Boolean = false,
    ) {
        val entry = entries[key]?.takeIf { it.phase == Phase.ADMITTING } ?: return
        entry.phase = Phase.PENDING
        entry.full = full
    }

    /** Liefert `false`, wenn die Anfrage inzwischen zurückgezogen oder verworfen ist. */
    @Synchronized
    internal fun admitted(
        key: String,
        result: JoinStatus.Admitted,
    ): Boolean {
        val entry = entries[key]?.takeIf { it.phase == Phase.ADMITTING } ?: return false
        entry.phase = Phase.ADMITTED
        entry.admitted = result
        entry.since = nowMillis()
        refusals.remove(entry.sender)
        publish()
        return true
    }

    @Synchronized
    fun reject(key: String) {
        val entry = entries[key]?.takeIf { it.phase == Phase.PENDING } ?: return
        val now = nowMillis()
        entry.phase = Phase.REJECTED
        entry.since = now
        refusals.getOrPut(entry.sender) { Refusals(0, now) }.apply {
            count++
            lastAt = now
        }
        recentRejections.addLast(now)
        publish()
    }

    /** Verwirft alle offenen Anfragen. Schon Zugelassene behalten ihre Antwort. */
    @Synchronized
    fun discardOpen() {
        val now = nowMillis()
        entries.values.filter { it.open }.forEach {
            it.phase = Phase.WITHDRAWN
            it.since = now
        }
        // Nach dem Erneuern oder einem neuen Start beginnt die Zählung von vorn.
        recentRejections.clear()
        publish()
    }

    /** Ein entfernter Teilnehmer darf seinen Token nicht mehr abholen. */
    @Synchronized
    internal fun forget(participant: ParticipantId) {
        entries.values.removeAll { it.admitted?.participantId == participant }
    }

    /**
     * Räumt Verfallenes weg. Liefert zugelassene Teilnehmer, die ihre Antwort nie abgeholt haben. Der Aufrufer entfernt
     * sie, sonst belegten sie Namen und Plätze.
     */
    @Synchronized
    internal fun prune(): List<ParticipantId> {
        val now = nowMillis()
        val abandoned = mutableListOf<ParticipantId>()
        val iterator = entries.values.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val expired = now - entry.since >= ttlMillis
            val silent = entry.phase == Phase.PENDING && now - entry.seen >= staleMillis
            if (!expired && !silent) continue
            if (entry.phase == Phase.ADMITTING) continue
            if (!entry.collected) entry.admitted?.let { abandoned += it.participantId }
            iterator.remove()
        }
        publish()
        return abandoned
    }

    private fun publish() {
        val oldest = nowMillis() - REPEATED_WINDOW_MILLIS
        while (recentRejections.firstOrNull()?.let { it <= oldest } == true) recentRejections.removeFirst()
        mutableRepeated.value = recentRejections.size >= REPEATED_REJECTIONS
        mutablePending.value = entries.filterValues { it.open }.map { (key, entry) -> PendingJoin(key, entry.name) }
    }

    companion object {
        const val TTL_MILLIS = 120_000L
        const val STALE_MILLIS = 15_000L
        const val MAX_PENDING = 8
        const val COOLDOWN_MILLIS = 30_000L
        const val MAX_REJECTIONS = 2
        const val REPEATED_REJECTIONS = 3
        const val REPEATED_WINDOW_MILLIS = 5 * 60_000L
    }
}
