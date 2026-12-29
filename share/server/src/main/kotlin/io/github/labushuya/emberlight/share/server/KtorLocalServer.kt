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
 * Bindet an die Adresse der WLAN-Schnittstelle aus [ServerConfig.subnet], nie an `0.0.0.0`. Die Zugriffskette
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
 * Mit [tlsIdentity] läuft zusätzlich die TLS-Front (ADR 0029) an derselben Adresse, mit eigenem Port. Sie braucht einen
 * zweiten Connector auf dem Loopback, der nur ihre eigenen Verbindungen bedient. Scheitert die Front (kein Schlüssel,
 * kein TLS 1.3), läuft der Server wie bisher ohne sie.
 */
class KtorLocalServer(
    private val routes: Route.() -> Unit,
    private val authorizer: RequestAuthorizer = RequestAuthorizer.DenyAll,
    private val requestLog: (String) -> Unit = {},
    private val gates: ServerGates = ServerGates(),
    private val closure: SpaceClosure = SpaceClosure.Open,
    private val joinLimiter: JoinLimiter = JoinLimiter(),
    private val drainMaxBytes: Long = DRAIN_MAX_BYTES,
    private val signedMedia: SignedMediaAuthorizer? = null,
    private val tlsIdentity: (() -> TlsIdentity)? = null,
    private val tlsFailed: (Exception) -> Unit = {},
    /** Läuft bei jedem Stopp, auch bei einer Pause. Offene Beitrittsanfragen verfallen damit (ADR 0031). */
    private val onStop: () -> Unit = {},
) : LocalServer {
    private val lock = Mutex()
    private val mutableState = MutableStateFlow<ServerState>(ServerState.Stopped)
    private var running: EmbeddedServer<*, *>? = null

    /** Für Tests: die laufende Front und der innere Port hinter ihr. */
    internal var front: TlsFront? = null
        private set
    internal var innerPort: Int? = null
        private set

    /** Ports und Front des laufenden Servers. Erst nach dem Start gesetzt. */
    private class Endpoints(
        val httpHost: String,
        val innerPort: Int?,
        val tlsHost: String?,
        val front: TlsFront?,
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
                    signedMedia = signedMedia,
                )
            val server =
                embeddedServer(
                    CIO,
                    environment = applicationEnvironment { },
                    configure = {
                        connectionIdleTimeoutSeconds = IDLE_TIMEOUT_SECONDS
                        connector {
                            host = config.subnet.address
                            port = config.port
                        }
                        if (identity != null) {
                            connector {
                                host = TlsFront.LOOPBACK
                                port = 0
                            }
                        }
                    },
                ) {
                    installEmberlightModule(env, routes)
                }
            val ports =
                try {
                    server.startSuspend(wait = false)
                    server.engine.resolvedConnectors().map { it.port }
                } catch (failure: Throwable) {
                    // Auch nach einem Abbruch muss der Port frei werden. Der Abbruch wird danach weitergereicht.
                    withContext(NonCancellable) {
                        server.stopSuspend(gracePeriodMillis = 0, timeoutMillis = STOP_TIMEOUT_MS)
                    }
                    throw failure
                }
            // Die Reihenfolge ist die der Connectoren: erst die Adresse des Netzes, dann der Loopback.
            val port = ports[0]
            val innerPort = ports.getOrNull(1)
            val tls = if (identity != null && innerPort != null) openFront(identity, config, innerPort) else null
            // Erst jetzt stehen die Ports fest. Davor ist jede Anfrage mit 403 abgewiesen.
            endpoints.set(
                Endpoints(
                    httpHost = "${config.subnet.address}:$port",
                    innerPort = innerPort,
                    tlsHost = tls?.let { "${config.subnet.address}:${it.port}" },
                    front = tls,
                ),
            )
            running = server
            front = tls
            this.innerPort = innerPort
            mutableState.value = ServerState.Running(port, tls?.port)
            port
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

    /** Lädt Schlüssel und Zertifikat. Ein Fehler kostet nur die TLS-Front, nie den Space. */
    private suspend fun loadIdentity(): TlsIdentity? {
        val provider = tlsIdentity ?: return null
        return try {
            withContext(Dispatchers.IO) { provider() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            tlsFailed(failure)
            null
        }
    }

    private fun openFront(
        identity: TlsIdentity,
        config: ServerConfig,
        innerPort: Int,
    ): TlsFront? =
        try {
            TlsFront(
                identity = identity,
                bindAddress = InetAddress.getByName(config.subnet.address),
                port = 0,
                innerPort = innerPort,
                senderAllowed = { remote -> config.subnet.contains(remote) },
            )
        } catch (failure: Exception) {
            tlsFailed(failure)
            null
        }

    /**
     * Über den inneren Port kommt nur durch, wessen Verbindung die Front selbst aufgebaut hat: Quelle ist genau
     * `127.0.0.1` (andere Loopback-Adressen könnten denselben Quellport nutzen) und der Quellport ist eingetragen.
     */
    private fun arrivalOf(
        call: ApplicationCall,
        endpoints: Endpoints?,
    ): Arrival? {
        if (endpoints == null) return null
        val origin = call.request.origin
        if (endpoints.innerPort == null || origin.localPort != endpoints.innerPort) {
            return Arrival(endpoints.httpHost, origin.remoteAddress)
        }
        if (origin.remoteAddress != TlsFront.LOOPBACK) return null
        val sender = endpoints.front?.senderOf(origin.remotePort) ?: return null
        return Arrival(checkNotNull(endpoints.tlsHost), sender, viaTls = true)
    }

    companion object {
        /** Leerlauf einer Verbindung, bis CIO sie schließt. Schließt stumme Verbindungen (ADR 0013, Messung). */
        const val IDLE_TIMEOUT_SECONDS = 15
        private const val STOP_TIMEOUT_MS = 2_000L
    }
}
