package io.github.labushuya.emberlight.share.server

import android.util.Log
import io.github.labushuya.emberlight.share.space.Principal
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.install
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.request.path
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.util.AttributeKey
import io.ktor.utils.io.discard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

/** Teilnehmer der Anfrage. Die Zugriffsprüfung setzt ihn, Routen lesen ihn. */
internal val PrincipalKey = AttributeKey<Principal>("emberlight.principal")

/** Route-Template für das Protokoll, z. B. `/api/v1/media/{id}/content`. Ohne konkrete IDs. */
internal val RouteTemplateKey = AttributeKey<String>("emberlight.route-template")

/** Gesetzt von der Beitritts-Route, wenn die Einladung falsch war. Zählt als Fehlversuch (ADR 0018). */
internal val JoinFailedKey = AttributeKey<Boolean>("emberlight.join-failed")

/** Grenze für das Verwerfen nach einer frühen Ablehnung, aus [ServerEnvironment.drainMaxBytes]. */
internal val DrainLimitKey = AttributeKey<Long>("emberlight.drain-limit")

/** Echter Absender der Anfrage. Hinter der TLS-Front ist das der Gast, nicht der Loopback (ADR 0029). */
private val SenderKey = AttributeKey<String>("emberlight.sender")

private const val UNMATCHED_ROUTE = "(keine Route)"

/** Pfad des Beitritts. Er braucht keine Zugriffsprüfung, aber eine Drosselung (ADR 0018). */
internal const val JOIN_PATH = "/api/v1/join"

/** Stand und Zurückziehen einer Beitrittsanfrage (ADR 0031). */
internal const val JOIN_STATUS_PATH = "/api/v1/join/status"
internal const val JOIN_CANCEL_PATH = "/api/v1/join/cancel"

/** Header gegen MIME-Sniffing (ADR 0013, Downloads). */
private const val NOSNIFF_HEADER = "X-Content-Type-Options"

/** Sekunden, nach denen ein 503 oder 429 zur Wiederholung auffordert (ADR 0014). */
internal const val RETRY_AFTER_SECONDS = "5"

/**
 * Höchstens so viele Körper-Bytes werden nach einer frühen Ablehnung verworfen (ADR 0014, lingering close). Mit 1 MiB
 * ging die Statuszeile auf dem Loopback des Windows-PCs verloren: Der Server schloss mit ungelesenen Bytes, Windows verwarf den
 * Empfang (RST). Die harte Grenze ist deshalb [DRAIN_TIMEOUT_MS], die Bytegrenze liegt über dem Upload-Limit der Tests.
 */
internal const val DRAIN_MAX_BYTES = 64L shl 20

/** Höchstdauer für das Verwerfen des Körpers nach einer frühen Ablehnung. */
internal const val DRAIN_TIMEOUT_MS = 2_000L

/**
 * Alles, was die Zugriffskette braucht. [expectedHost] liefert den Host erst nach dem Start, deshalb sind es Funktionen.
 * [KtorLocalServer] bestimmt Host und Absender über [arrivalOf]; [expectedHost] genügt in Tests ohne TLS-Front.
 */
internal class ServerEnvironment(
    val authorizer: RequestAuthorizer,
    val expectedHost: () -> String? = { null },
    /** Weg der Anfrage: erwarteter Host und echter Absender. `null` weist sie ab (auch vor dem Ende des Starts). */
    val arrivalOf: (ApplicationCall) -> Arrival? = { call ->
        expectedHost()?.let { Arrival(it, call.request.origin.remoteAddress) }
    },
    /** Prüft die Absenderadresse. Produktion: liegt im Subnetz der WLAN-Schnittstelle (ADR 0013). */
    val senderAllowed: (String) -> Boolean,
    val gates: ServerGates,
    val requestLog: (String) -> Unit,
    val debugLogging: Boolean,
    /** Ablauf des Space (ADR 0017). Wirkt nach der Zugriffsprüfung, vor den Routen. */
    val closure: SpaceClosure,
    val joinLimiter: JoinLimiter = JoinLimiter(),
    /** Höchstzahl verworfener Körper-Bytes nach einer frühen Ablehnung. Nur Tests ändern sie. */
    val drainMaxBytes: Long = DRAIN_MAX_BYTES,
)

/** Woher eine Anfrage kommt: der Host-Header, den sie tragen muss, und die Adresse ihres Absenders. */
internal class Arrival(
    val expectedHost: String,
    val sender: String,
)

/** Echter Absender. Vor der Zuordnung (abgewiesene Anfragen) die Adresse der Verbindung. */
internal fun ApplicationCall.senderAddress(): String = attributes.getOrNull(SenderKey) ?: request.origin.remoteAddress

/**
 * Installiert die Zugriffskette und die Routen. Die Kette läuft in der Phase `Setup`, also vor jedem Plugin und vor
 * jeder Route (ADR 0013, Reihenfolge der Prüfungen, ADR 0018):
 *
 * 1. Protokoll (Eingang und Ausgang, Route-Template, ohne Header und Token)
 * 2. Verbindung nur von der TLS-Front (ADR 0029), Host-Header exakt `<ip>:<port>`, sonst `403`
 * 3. Absender muss im Subnetz der WLAN-Schnittstelle liegen, sonst `403`
 * 4. Drosselung nur für den Beitritt, sonst `429`
 * 5. `Authorization` genau einmal, gültig, sonst `401`. Entfällt nur für den Beitritt (ADR 0031).
 * 6. Space-Zustand, nach dem Ablauf `410` (`space_closed`)
 * 7. Parallelität: für den Beitritt zuerst ein eigener Platz je Adresse, dann der Anfrage-Platz, sonst `503`
 *
 * Jede Ablehnung läuft über [refuseEarly] (lingering close). Erst danach laufen die Plugins (Range) und die Routen.
 */
internal fun Application.installEmberlightModule(
    env: ServerEnvironment,
    routes: Route.() -> Unit,
) {
    intercept(ApplicationCallPipeline.Setup) {
        val startedAt = System.nanoTime()
        context.attributes.put(DrainLimitKey, env.drainMaxBytes)
        try {
            proceed()
        } finally {
            val status = context.response.status()?.value ?: 0
            val template = context.attributes.getOrNull(RouteTemplateKey) ?: UNMATCHED_ROUTE
            val ms = (System.nanoTime() - startedAt) / 1_000_000L
            val origin = if (env.debugLogging) " from=${context.senderAddress()}" else ""
            if (context.attributes.getOrNull(JoinFailedKey) == true) {
                env.joinLimiter.recordFailure(context.senderAddress())
            }
            env.requestLog(
                "req method=${context.request.local.method.value} route=$template status=$status ms=$ms$origin",
            )
        }
    }
    intercept(ApplicationCallPipeline.Setup) {
        val arrival = env.arrivalOf(context)
        if (arrival == null) {
            // Fremde Verbindung am inneren Port: nichts nachlesen, nur abweisen.
            context.response.headers.append(HttpHeaders.Connection, "close")
            context.respondError(HttpStatusCode.Forbidden, "forbidden_network")
            context.receiveChannel().cancel(null)
            finish()
        } else if (context.request.headers[HttpHeaders.Host] != arrival.expectedHost) {
            context.refuseEarly(HttpStatusCode.Forbidden, "forbidden_host")
            finish()
        } else {
            context.attributes.put(SenderKey, arrival.sender)
        }
    }
    intercept(ApplicationCallPipeline.Setup) {
        if (!env.senderAllowed(context.senderAddress())) {
            context.refuseEarly(HttpStatusCode.Forbidden, "forbidden_network")
            finish()
        }
    }
    intercept(ApplicationCallPipeline.Setup) {
        if (context.isInviteRequest()) {
            val wait = env.joinLimiter.retryAfterSeconds(context.senderAddress())
            if (wait != null) {
                context.response.headers.append(HttpHeaders.RetryAfter, wait.toString())
                context.refuseEarly(HttpStatusCode.TooManyRequests, "rate_limited")
                finish()
            }
        }
    }
    intercept(ApplicationCallPipeline.Setup) {
        if (!context.isInviteRequest()) {
            val values =
                context.request.headers
                    .getAll(HttpHeaders.Authorization)
                    .orEmpty()
            // Mehrere Authorization-Header sind ein Fehler. Der erste Wert wird nicht genommen (ADR 0013).
            val principal = if (values.size == 1) env.authorizer.authorize(values.single()) else null
            if (principal == null) {
                context.response.headers.append(HttpHeaders.WWWAuthenticate, "Bearer")
                context.refuseEarly(HttpStatusCode.Unauthorized, "unauthorized")
                finish()
            } else {
                context.attributes.put(PrincipalKey, principal)
            }
        }
    }
    intercept(ApplicationCallPipeline.Setup) {
        // Nach dem Ablauf antwortet jede Anfrage mit 410, auch ohne gültigen Schlüssel. Der Betrieb stoppt danach (ADR 0017).
        if (env.closure.isClosed()) {
            env.closure.onClosedRequest()
            val endedAt = env.closure.endedAtMillis()
            // Ohne Zugang erfährt niemand mehr als das Ende selbst (ADR 0031).
            val anonymous = context.attributes.getOrNull(PrincipalKey) == null
            val extra =
                endedAt
                    ?.takeUnless { anonymous }
                    ?.let { mapOf("endedAt" to JsonPrimitive(Instant.ofEpochMilli(it).toString())) }
                    .orEmpty()
            context.refuseEarly(HttpStatusCode.Gone, "space_closed", extra)
            finish()
        }
    }
    intercept(ApplicationCallPipeline.Setup) {
        if (context.isInviteRequest()) {
            val address = context.senderAddress()
            if (!env.gates.tryEnterInvite(address)) {
                context.refuseBusy()
                finish()
            } else {
                try {
                    proceed()
                } finally {
                    env.gates.leaveInvite(address)
                }
            }
        }
    }
    intercept(ApplicationCallPipeline.Setup) {
        if (!env.gates.tryEnterRequest()) {
            context.refuseBusy()
            finish()
        } else {
            try {
                proceed()
            } finally {
                env.gates.leaveRequest()
            }
        }
    }

    install(PartialContent)
    routing {
        get("/health") {
            call.attributes.put(RouteTemplateKey, "/health")
            call.respondJson(
                HttpStatusCode.OK,
                JsonObject(
                    mapOf(
                        "status" to JsonPrimitive("ok"),
                        "apiVersion" to JsonPrimitive(SERVER_API_VERSION),
                    ),
                ),
            )
        }
        routes()
    }
}

private suspend fun ApplicationCall.refuseBusy() {
    response.headers.append(HttpHeaders.RetryAfter, RETRY_AFTER_SECONDS)
    refuseEarly(HttpStatusCode.ServiceUnavailable, "service_busy")
}

/**
 * Beitritts-Anfrage? `POST /api/v1/join` sowie Stand und Zurückziehen der eigenen Anfrage (ADR 0031). Nur sie brauchen
 * keinen Zugangsschlüssel.
 */
internal fun ApplicationCall.isInviteRequest(): Boolean =
    request.local.method == HttpMethod.Post && request.path() in INVITE_PATHS

private val INVITE_PATHS = setOf(JOIN_PATH, JOIN_STATUS_PATH, JOIN_CANCEL_PATH)

/** Teilnehmer der Anfrage. Nur nach erfolgreicher Zugriffsprüfung aufrufbar. */
internal fun ApplicationCall.principal(): Principal =
    checkNotNull(attributes.getOrNull(PrincipalKey)) {
        "Kein Teilnehmer gesetzt."
    }

/** Antwort mit JSON und den Schutzheadern. Für alle API-Antworten außer dem Medieninhalt. */
internal suspend fun ApplicationCall.respondJson(
    status: HttpStatusCode,
    body: JsonObject,
) {
    applyApiHeaders()
    respondText(body.toString(), ContentType.Application.Json, status)
}

/**
 * Einheitliches Fehlerformat `{"error":"<code>"}` plus optionale Felder (ADR 0014). Jede Fehlerantwort wird mit Status und
 * Code protokolliert (Hotfix 2, Tag `EmberlightServer`), auch im Release. Protokolliert werden nie Namen, Pfade oder
 * Dateiinhalte, nur die festen Codes. Lesen: `adb logcat -s EmberlightServer`, siehe `DEBUG-SERVER.md`.
 */
internal suspend fun ApplicationCall.respondError(
    status: HttpStatusCode,
    code: String,
    extra: Map<String, JsonElement> = emptyMap(),
) {
    logResponse(status, code)
    respondJson(status, JsonObject(mapOf("error" to JsonPrimitive(code)) + extra))
}

/**
 * Protokollzeile zu einer Fehlerantwort. Ein Fehler im Protokoll darf die Antwort nie verhindern. Auf dem JVM ohne
 * Android-Stub wirft `Log` eine Ausnahme, deshalb wird sie hier abgefangen.
 */
private fun logResponse(
    status: HttpStatusCode,
    code: String,
) {
    try {
        val message = "Antwort ${status.value}: $code"
        if (status.value >= SERVER_ERROR_MIN) Log.e(SERVER_LOG_TAG, message) else Log.w(SERVER_LOG_TAG, message)
    } catch (unavailable: RuntimeException) {
        // Ohne Android-Laufzeit (Unit-Tests auf dem JVM) gibt es kein Protokoll. Die Antwort geht trotzdem raus.
    }
}

private const val SERVER_LOG_TAG = "EmberlightServer"
private const val SERVER_ERROR_MIN = 500

/**
 * Frühe Ablehnung mit lingering close (ADR 0014, ADR 0018). Die Antwort trägt `Connection: close`. Danach wird der
 * Körper, falls er noch läuft, bis [DRAIN_MAX_BYTES] oder [DRAIN_TIMEOUT_MS] gelesen und verworfen. Erst dann endet der
 * Handler. So schließt der Server nicht mit ungelesenen Bytes im Puffer, und der Client erhält die Statuszeile.
 */
internal suspend fun ApplicationCall.refuseEarly(
    status: HttpStatusCode,
    code: String,
    extra: Map<String, JsonElement> = emptyMap(),
) {
    response.headers.append(HttpHeaders.Connection, "close")
    respondError(status, code, extra)
    drainRequestBody()
}

/** Liest den Restkörper bis zur Grenze und verwirft ihn. Ein Fehler oder Zeitablauf beendet nur den Rest. */
internal suspend fun ApplicationCall.drainRequestBody() {
    val body = request.receiveChannel()
    val limit = attributes.getOrNull(DrainLimitKey) ?: DRAIN_MAX_BYTES
    try {
        withTimeoutOrNull(DRAIN_TIMEOUT_MS) {
            body.discard(limit)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (ignored: Exception) {
        // Der Client hat die Verbindung bereits geschlossen. Die Antwort ist raus.
    } finally {
        // Danach nichts mehr lesen. Sonst liest CIO den Körper ganz vom Socket, auch nach dem Ende des Handlers.
        body.cancel(null)
    }
}

/** Datei-Antwort für den Medieninhalt, mit dem Typ aus der Erkennung und `nosniff`. Range übernimmt [PartialContent]. */
internal suspend fun ApplicationCall.respondContent(
    file: java.io.File,
    contentType: ContentType,
    disposition: String,
) {
    response.headers.append(HttpHeaders.ContentDisposition, disposition)
    response.headers.append(NOSNIFF_HEADER, "nosniff")
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    // Accept-Ranges setzt PartialContent selbst. Ein eigener Header führte zu zwei Werten (ADR 0014, Umsetzung 3.1a).
    respond(
        io.ktor.server.http.content
            .LocalFileContent(file, contentType),
    )
}

/**
 * Mehrere Bereiche in einem `Range`-Header (ADR 0019): Der Server antwortet nicht mit `multipart/byteranges`, sondern mit
 * `416`. Ein einzelner Bereich bleibt beim Plugin [PartialContent].
 */
internal fun ApplicationCall.rejectMultipleRanges(size: Long): Boolean {
    val range = request.headers[HttpHeaders.Range] ?: return false
    if (!range.contains(',')) return false
    response.headers.append("Content-Range", "bytes */$size")
    return true
}

internal fun ApplicationCall.applyApiHeaders() {
    response.headers.append(NOSNIFF_HEADER, "nosniff")
    response.headers.append(HttpHeaders.CacheControl, "no-store")
}

/** Setzt das Route-Template fürs Protokoll. */
internal fun ApplicationCall.routeTemplate(template: String) {
    attributes.put(RouteTemplateKey, template)
}
