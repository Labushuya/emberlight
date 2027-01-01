package io.github.labushuya.emberlight.share.server

import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.applicationEnvironment
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.routing.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicReference

/**
 * Version der Server-Schnittstelle. Bleibt 1 bis zu einer inkompatiblen Änderung nach dem ersten Release mit Routen
 * (`v0.3.0`). Ändern sich Routen oder Antworten nur innerhalb der Version, bleibt die Zahl gleich (ADR 0014, Version).
 */
const val SERVER_API_VERSION = 1

/**
 * Ktor-Implementierung von [LocalServer] mit der CIO-Engine (ADR 0012, ADR 0013).
 *
 * Der Server ist an der Adresse der WLAN-Schnittstelle aus [ServerConfig.subnet] erreichbar, nie an `0.0.0.0`. Die Zugriffskette
 * (Protokoll, Host, Netz, Authorization, Parallelität) läuft vor jedem Plugin und jeder Route, auch vor `/health` und
 * unbekannten Pfaden. Die übergebenen [routes] liegen hinter dieser Kette.
 *
 * CIO begrenzt Kopfgröße und Verbindungsanzahl nicht. Das ist das Restrisiko aus ADR 0013, Entscheidung 1. Der Server
 * setzt deshalb einen Leerlauf-Timeout für Verbindungen und begrenzt Anfragen und Uploads selbst ([gates]). Der Körper
 * eines Uploads wird mit eigenen Grenzen gelesen ([TransferPolicy]).
 *
 * [requestLog] erhält Eingang und Abschluss jeder Anfrage. Der Eintrag nennt das Route-Template, nie den rohen Pfad, und
 * nie Header oder Tokens (ADR 0013, Logging).
 *
 * An der Hotspot-Adresse lauscht ausschließlich die TLS-Front (ADR 0029), mit dem Schlüssel aus [tlsIdentity]. CIO
 * selbst hört nur auf dem Loopback und bedient dort nur die Verbindungen der Front. Scheitert die Front (kein Schlüssel,
 * kein TLS 1.3, Port belegt), startet der Server nicht.
 */
class KtorLocalServer(
    private val routes: Route.() -> Unit,
    private val authorizer: RequestAuthorizer = RequestAuthorizer.DenyAll,
    private val requestLog: (String) -> Unit = {},
    private val gates: ServerGates = ServerGates(),
    private val closure: SpaceClosure = SpaceClosure.Open,
    private val joinLimiter: JoinLimiter = JoinLimiter(),
    private val drainMaxBytes: Long = DRAIN_MAX_BYTES,
    private val tlsIdentity: () -> TlsIdentity,
    private val tlsFailed: (Exception) -> Unit = {},
    /** Läuft bei jedem Stopp, auch bei einer Pause. Offene Beitrittsanfragen verfallen damit (ADR 0031). */
    private val onStop: () -> Unit = {},
) : LocalServer {
    private val lock = Mutex()
    private val mutableState = MutableStateFlow<ServerState>(ServerState.Stopped)
    private var running: EmbeddedServer<*, *>? = null

    /** Für Tests: die laufende Front, der innere Port hinter ihr und was CIO selbst bindet. */
    internal var front: TlsFront? = null
        private set
    internal var innerPort: Int? = null
        private set
    internal var innerHosts: List<String> = emptyList()
        private set

    /** Front und innerer Port des laufenden Servers. Erst nach dem Start gesetzt. */
    private class Endpoints(
        val innerPort: Int,
        val host: String,
        val front: TlsFront,
    )

    override val state: StateFlow<ServerState> = mutableState.asStateFlow()

    override suspend fun start(config: ServerConfig): Int =
        lock.withLock {
            check(running == null) { "Server läuft bereits." }
            val endpoints = AtomicReference<Endpoints?>(null)
            val identity = loadIdentity()
            val env =
                ServerEnvironment(
                    authorizer = authorizer,
                    arrivalOf = { call -> arrivalOf(call, endpoints.get()) },
                    senderAllowed = { remote -> config.subnet.contains(remote) },
                    gates = gates,
                    requestLog = requestLog,
                    debugLogging = config.debugLogging,
                    closure = closure,
                    joinLimiter = joinLimiter,
                    drainMaxBytes = drainMaxBytes,
                )
            val server =
                embeddedServer(
                    CIO,
                    environment = applicationEnvironment { },
                    configure = {
                        connectionIdleTimeoutSeconds = IDLE_TIMEOUT_SECONDS
                        connector {
                            host = TlsFront.LOOPBACK
                            port = 0
                        }
                    },
                ) {
                    installEmberlightModule(env, routes)
                }
            val inner: Int
            val tls: TlsFront
            try {
                server.startSuspend(wait = false)
                val bound = server.engine.resolvedConnectors()
                innerHosts = bound.map { it.host }
                inner = bound.single().port
                tls = openFront(identity, config, inner)
            } catch (failure: Throwable) {
                // Auch nach einem Abbruch muss der Port frei werden. Der Abbruch wird danach weitergereicht.
                withContext(NonCancellable) {
                    server.stopSuspend(gracePeriodMillis = 0, timeoutMillis = STOP_TIMEOUT_MS)
                }
                throw failure
            }
            // Erst jetzt stehen die Ports fest. Davor ist jede Anfrage mit 403 abgewiesen.
            endpoints.set(Endpoints(inner, "${config.subnet.address}:${tls.port}", tls))
            running = server
            front = tls
            innerPort = inner
            mutableState.value = ServerState.Running(tls.port)
            tls.port
        }

    override suspend fun stop() {
        lock.withLock {
            val server = running ?: return
            onStop()
            front?.let { withContext(Dispatchers.IO) { it.close() } }
            front = null
            innerPort = null
            server.stopSuspend(gracePeriodMillis = 0, timeoutMillis = STOP_TIMEOUT_MS)
            running = null
            mutableState.value = ServerState.Stopped
        }
    }

    /** Lädt Schlüssel und Zertifikat. Ohne sie gibt es keinen Server. */
    private suspend fun loadIdentity(): TlsIdentity =
        try {
            withContext(Dispatchers.IO) { tlsIdentity() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            tlsFailed(failure)
            throw failure
        }

    private fun openFront(
        identity: TlsIdentity,
        config: ServerConfig,
        innerPort: Int,
    ): TlsFront =
        try {
            TlsFront(
                identity = identity,
                bindAddress = InetAddress.getByName(config.subnet.address),
                port = config.port,
                innerPort = innerPort,
                senderAllowed = { remote -> config.subnet.contains(remote) },
            )
        } catch (failure: Exception) {
            tlsFailed(failure)
            throw failure
        }

    /**
     * Durch kommt nur, wessen Verbindung die Front selbst aufgebaut hat: Quelle ist genau `127.0.0.1` (andere
     * Loopback-Adressen könnten denselben Quellport nutzen) und der Quellport ist eingetragen.
     */
    private fun arrivalOf(
        call: ApplicationCall,
        endpoints: Endpoints?,
    ): Arrival? {
        if (endpoints == null) return null
        val origin = call.request.origin
        if (origin.localPort != endpoints.innerPort || origin.remoteAddress != TlsFront.LOOPBACK) return null
        val sender = endpoints.front.senderOf(origin.remotePort) ?: return null
        return Arrival(endpoints.host, sender)
    }

    companion object {
        /** Leerlauf einer Verbindung, bis CIO sie schließt. Schließt stumme Verbindungen (ADR 0013, Messung). */
        const val IDLE_TIMEOUT_SECONDS = 15
        private const val STOP_TIMEOUT_MS = 2_000L
    }
}
