package io.github.labushuya.emberlight.share.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.Closeable
import java.io.IOException
import javax.net.ssl.SSLException

/** Ausgang eines Beitritts (ADR 0031). */
sealed interface JoinResult {
    /** Mit [token] spricht [SpaceClient] den Space an, auch nach einer Unterbrechung. */
    class Admitted(
        val token: String,
        val participantId: String,
        val displayName: String,
        val spaceId: String,
    ) : JoinResult

    data object Rejected : JoinResult

    /** Niemand hat rechtzeitig geantwortet. */
    data object Expired : JoinResult

    /** Vom Gast zurückgezogen oder vom Gastgeber verworfen (neuer Code, Hotspot neu). */
    data object Withdrawn : JoinResult

    data object SpaceEnded : JoinResult

    data object ConnectionLost : JoinResult
}

@Serializable
private data class AskBody(
    val inviteSecret: String,
    val displayName: String,
)

@Serializable
private data class TicketBody(
    val requestId: String,
)

@Serializable
private data class AskAnswer(
    val requestId: String,
)

@Serializable
private data class StatusAnswer(
    val status: String? = null,
    val token: String? = null,
    val participantId: String? = null,
    val displayName: String? = null,
    val spaceId: String? = null,
    val full: Boolean = false,
)

/** Fehlschläge in Folge, nach denen die Verbindung als weg gilt. */
private const val JOIN_ATTEMPTS = 5

private val BUSY = setOf("service_busy", "rate_limited")

/**
 * Bittet den Gastgeber um Aufnahme und wartet auf seine Antwort. Ziel, Pin und Netz wie bei [SpaceClient]. Eine Instanz
 * gilt für einen Beitritt.
 */
class JoinClient(
    network: BoundNetwork,
    host: String,
    port: Int,
    hostFingerprint: String,
    connectTimeoutMillis: Int = 10_000,
    readTimeoutMillis: Int = 15_000,
    private val pollMillis: Long = 2_000,
) : Closeable {
    private val transport =
        Transport(network, host, port, hostFingerprint, null, connectTimeoutMillis, readTimeoutMillis)

    @Volatile
    private var withdrawn = false

    override fun close() = transport.close()

    /** Zieht die Anfrage zurück. [join] meldet dann [JoinResult.Withdrawn]. */
    fun withdraw() {
        withdrawn = true
    }

    /**
     * Stellt die Anfrage und wartet. [onWaiting] läuft, sobald sie beim Gastgeber liegt, [onFull], wenn sich ändert, ob
     * der Gastgeber wegen eines vollen Space nicht zulassen kann. Ein Abbruch der Coroutine zieht sie zurück.
     *
     * Wirft [SpaceApiException], wenn der Gastgeber die Anfrage gar nicht annimmt (`invite_invalid`, `name_invalid`,
     * `too_many_requests`), und [SSLException], wenn sein Schlüssel nicht zum Code passt.
     */
    suspend fun join(
        inviteSecret: String,
        displayName: String,
        onFull: (Boolean) -> Unit = {},
        onWaiting: () -> Unit = {},
    ): JoinResult {
        val ticket =
            try {
                transport.post<AskBody, AskAnswer>("/api/v1/join", AskBody(inviteSecret, displayName), 202).requestId
            } catch (refused: SpaceApiException) {
                return outcomeOf(refused) ?: throw refused
            } catch (foreign: SSLException) {
                throw foreign
            } catch (unreachable: IOException) {
                return JoinResult.ConnectionLost
            }
        onWaiting()
        return try {
            await(TicketBody(ticket), onFull)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { sendCancel(TicketBody(ticket)) }
            throw cancelled
        }
    }

    private suspend fun await(
        ticket: TicketBody,
        onFull: (Boolean) -> Unit,
    ): JoinResult {
        var failures = 0
        var full = false
        while (true) {
            if (withdrawn) {
                sendCancel(ticket)
                return JoinResult.Withdrawn
            }
            try {
                val answer = transport.post<TicketBody, StatusAnswer>("/api/v1/join/status", ticket, 200, 201)
                failures = 0
                if (answer.token != null) {
                    return JoinResult.Admitted(
                        answer.token,
                        checkNotNull(answer.participantId),
                        checkNotNull(answer.displayName),
                        checkNotNull(answer.spaceId),
                    )
                }
                if (answer.full != full) {
                    full = answer.full
                    onFull(full)
                }
            } catch (refused: SpaceApiException) {
                outcomeOf(refused)?.let { return it }
                if (refused.code !in BUSY || ++failures >= JOIN_ATTEMPTS) return JoinResult.ConnectionLost
            } catch (lost: IOException) {
                if (++failures >= JOIN_ATTEMPTS) return JoinResult.ConnectionLost
            }
            delay(pollMillis)
        }
    }

    private suspend fun sendCancel(ticket: TicketBody) {
        try {
            transport.send("/api/v1/join/cancel", ticket, 204)
        } catch (lost: IOException) {
            // Ohne Verbindung verfällt die Anfrage beim Gastgeber von selbst.
        }
    }

    private fun outcomeOf(refused: SpaceApiException): JoinResult? =
        when (refused.code) {
            "rejected" -> JoinResult.Rejected
            "request_expired" -> JoinResult.Expired
            "request_withdrawn" -> JoinResult.Withdrawn
            "space_closed" -> JoinResult.SpaceEnded
            else -> null
        }
}
