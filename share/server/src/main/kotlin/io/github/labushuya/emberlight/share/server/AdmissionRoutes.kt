package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.participants.ParticipantName
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Beitritt über den TLS-Zugang: erst Anfrage, dann Zulassung durch den Gastgeber (ADR 0031). Ohne Zulassung erfährt der
 * Gast nur den Stand seiner Anfrage. Der Beitritt ohne Zulassung für Browser-Gäste (HTTP) steht getrennt in
 * SpaceRoutes.kt und entfällt mit ihnen.
 */

private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class AskRequest(
    val inviteSecret: String,
    val displayName: String,
)

/** Das Geheimnis der Anfrage steht nur im Körper, nie in URL oder Header. */
@Serializable
private data class TicketRequest(
    val requestId: String,
)

/** Stand und Zurückziehen. Über HTTP gibt es beides nicht. */
internal fun Route.admissionRoutes(access: SpaceAccess) {
    post("/join/status") {
        call.routeTemplate(JOIN_STATUS_PATH)
        if (!call.viaTls) {
            call.respondError(HttpStatusCode.NotFound, "not_found")
            return@post
        }
        val body = call.receiveJson<TicketRequest>() ?: return@post
        when (val status = access.joinStatus(body.requestId)) {
            JoinStatus.Waiting -> {
                call.respondJson(HttpStatusCode.OK, JsonObject(mapOf("status" to JsonPrimitive("pending"))))
            }

            JoinStatus.Full -> {
                call.respondJson(
                    HttpStatusCode.OK,
                    JsonObject(mapOf("status" to JsonPrimitive("pending"), "full" to JsonPrimitive(true))),
                )
            }

            is JoinStatus.Admitted -> {
                call.respondJson(
                    HttpStatusCode.Created,
                    JsonObject(
                        mapOf(
                            "participantId" to JsonPrimitive(status.participantId.value),
                            "displayName" to JsonPrimitive(status.displayName),
                            "token" to JsonPrimitive(status.token),
                            "spaceId" to JsonPrimitive(access.spaceId.value),
                        ),
                    ),
                )
            }

            JoinStatus.Rejected -> {
                call.respondError(HttpStatusCode.Forbidden, "rejected")
            }

            JoinStatus.Expired -> {
                call.respondError(HttpStatusCode.Gone, "request_expired")
            }

            JoinStatus.Withdrawn -> {
                call.respondError(HttpStatusCode.Gone, "request_withdrawn")
            }
        }
    }

    post("/join/cancel") {
        call.routeTemplate(JOIN_CANCEL_PATH)
        if (!call.viaTls) {
            call.respondError(HttpStatusCode.NotFound, "not_found")
            return@post
        }
        val body = call.receiveJson<TicketRequest>() ?: return@post
        access.cancelJoin(body.requestId)
        call.respond(HttpStatusCode.NoContent)
    }
}

/**
 * `POST /join` über TLS: prüft Einladung und Namen und legt nur eine Anfrage an. Ob der Name vergeben oder der Space voll
 * ist, zeigt sich erst beim Zulassen, sonst erführe jeder mit der Einladung etwas über den Space.
 */
internal suspend fun ApplicationCall.handleJoinRequest(access: SpaceAccess) {
    val body = receiveJson<AskRequest>() ?: return
    if (!access.invitePreview(body.inviteSecret)) {
        attributes.put(JoinFailedKey, true)
        refuseEarly(HttpStatusCode.Forbidden, "invite_invalid")
        return
    }
    val name =
        when (val result = ParticipantName.normalize(body.displayName)) {
            is ParticipantName.Result.Valid -> {
                result.display
            }

            is ParticipantName.Result.Invalid -> {
                respondError(
                    HttpStatusCode.UnprocessableEntity,
                    "name_invalid",
                    mapOf("reason" to JsonPrimitive(result.reason.name.lowercase())),
                )
                return
            }
        }
    when (val open = access.joinRequests.open(senderAddress(), name)) {
        is JoinOpen.Waiting -> {
            respondJson(HttpStatusCode.Accepted, JsonObject(mapOf("requestId" to JsonPrimitive(open.secret))))
        }

        JoinOpen.Busy -> {
            response.headers.append(HttpHeaders.RetryAfter, RETRY_AFTER_SECONDS)
            respondError(HttpStatusCode.TooManyRequests, "too_many_requests")
        }

        JoinOpen.Rejected -> {
            respondError(HttpStatusCode.Forbidden, "rejected")
        }
    }
}

private suspend inline fun <reified T> ApplicationCall.receiveJson(): T? {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) {
        refuseEarly(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type")
        return null
    }
    val text = receiveInviteBody() ?: return null
    return try {
        json.decodeFromString<T>(text)
    } catch (malformed: SerializationException) {
        respondError(HttpStatusCode.BadRequest, "bad_request")
        null
    }
}
