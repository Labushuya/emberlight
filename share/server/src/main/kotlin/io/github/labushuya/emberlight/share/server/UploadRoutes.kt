package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ChunkedUploads
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.RejectReason
import io.github.labushuya.emberlight.share.space.UploadAppend
import io.github.labushuya.emberlight.share.space.UploadBegin
import io.github.labushuya.emberlight.share.space.UploadComplete
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val BEGIN_TEMPLATE = "/api/v1/uploads"
private const val ITEM_TEMPLATE = "/api/v1/uploads/{id}"
private const val COMPLETE_TEMPLATE = "/api/v1/uploads/{id}/complete"

/** Längster Dateiname im Körper, in Zeichen. Gespeichert wird er ohnehin gekürzt und bereinigt. */
private const val NAME_MAX_CHARS = 1_024

/** Wartezeit, wenn an einem Upload noch eine alte Anfrage hängt. Der Server beendet sie spätestens nach 30 s. */
private const val BUSY_RETRY_SECONDS = "5"

private val CRC_HEX = Regex("[0-9a-f]{8}")

private val bodyJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class BeginRequest(
    val name: String,
    val size: Long,
    val fingerprint: String,
)

@Serializable
private data class CompleteRequest(
    val crc32: String,
    val keepLocation: Boolean = false,
)

/**
 * Senden in Stücken mit Fortsetzen (ADR 0026), unter `/api/v1` und hinter derselben Zugriffskette wie alles andere. Der
 * Upload in einem Stück (`POST /media`) bleibt.
 */
internal fun Route.chunkedUploadRoutes(
    access: SpaceAccess,
    gates: ServerGates,
    tuning: UploadTuning,
) {
    val uploads = access.vault.chunked

    post("/uploads") {
        call.routeTemplate(BEGIN_TEMPLATE)
        val body = call.receiveSmallJson<BeginRequest>() ?: return@post
        if (body.size <= 0 || body.name.length > NAME_MAX_CHARS ||
            !ChunkedUploads.FINGERPRINT.matches(body.fingerprint)
        ) {
            call.respondError(HttpStatusCode.BadRequest, "bad_request")
            return@post
        }
        when (val begin = uploads.begin(call.principal(), body.name, body.size, body.fingerprint)) {
            is UploadBegin.Ready -> {
                call.respondJson(
                    HttpStatusCode.OK,
                    JsonObject(
                        mapOf(
                            "uploadId" to JsonPrimitive(begin.state.id),
                            "offset" to JsonPrimitive(begin.state.offset),
                            "chunkSize" to JsonPrimitive(ChunkedUploads.CHUNK_BYTES),
                        ),
                    ),
                )
            }

            is UploadBegin.Rejected -> {
                call.respondRejected(begin.reason)
            }

            UploadBegin.Revoked -> {
                call.respondError(HttpStatusCode.Unauthorized, "unauthorized")
            }

            UploadBegin.TooMany -> {
                call.response.header(HttpHeaders.RetryAfter, BUSY_RETRY_SECONDS)
                call.respondError(HttpStatusCode.TooManyRequests, "too_many_open_uploads")
            }
        }
    }

    put("/uploads/{id}") {
        call.routeTemplate(ITEM_TEMPLATE)
        call.withUploadSlot(gates) { principal ->
            call.receiveChunk(access, principal, tuning)
        }
    }

    post("/uploads/{id}/complete") {
        call.routeTemplate(COMPLETE_TEMPLATE)
        val body = call.receiveSmallJson<CompleteRequest>() ?: return@post
        if (!CRC_HEX.matches(body.crc32)) {
            call.respondError(HttpStatusCode.BadRequest, "bad_request")
            return@post
        }
        call.withUploadSlot(gates) { principal ->
            call.runTracked(access, principal) {
                call.completeUpload(access, principal, body)
            }
        }
    }

    delete("/uploads/{id}") {
        call.routeTemplate(ITEM_TEMPLATE)
        if (uploads.cancel(call.principal(), call.parameters["id"].orEmpty())) {
            call.respond(HttpStatusCode.NoContent)
        } else {
            call.respondError(HttpStatusCode.NotFound, "not_found")
        }
    }
}

/** Die Plätze gleichzeitiger Uploads gelten für Stücke und Abschluss wie für den Upload in einem Stück. */
private suspend fun ApplicationCall.withUploadSlot(
    gates: ServerGates,
    block: suspend (Principal) -> Unit,
) {
    val principal = principal()
    if (!gates.tryEnterUpload(principal.participantId)) {
        response.header(HttpHeaders.RetryAfter, RETRY_AFTER_SECONDS)
        refuseEarly(HttpStatusCode.TooManyRequests, "too_many_uploads")
        return
    }
    try {
        block(principal)
    } finally {
        gates.leaveUpload(principal.participantId)
    }
}

private suspend inline fun <reified T> ApplicationCall.receiveSmallJson(): T? {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) {
        refuseEarly(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type")
        return null
    }
    val text = receiveInviteBody() ?: return null
    return try {
        bodyJson.decodeFromString<T>(text)
    } catch (malformed: SerializationException) {
        respondError(HttpStatusCode.BadRequest, "bad_request")
        null
    }
}

private suspend fun ApplicationCall.receiveChunk(
    access: SpaceAccess,
    principal: Principal,
    tuning: UploadTuning,
) {
    if (request.contentType().withoutParameters() != ContentType.Application.OctetStream) {
        refuseEarly(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type")
        return
    }
    val offset = request.queryParameters["offset"]?.toLongOrNull()
    val length = request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
    if (offset == null || offset < 0 || length == null || length !in 1..ChunkedUploads.CHUNK_BYTES) {
        refuseEarly(HttpStatusCode.BadRequest, "bad_request")
        return
    }
    val id = parameters["id"].orEmpty()
    runTracked(access, principal) {
        val source = BodyChunkSource(receiveChannel(), tuning.clock, tuning.policy, tuning.pollMillis, length)
        val result =
            try {
                access.vault.chunked.append(principal, id, offset, length, source)
            } catch (abort: TransferAbortedException) {
                refuseEarly(
                    HttpStatusCode.RequestTimeout,
                    "request_timeout",
                    mapOf("reason" to JsonPrimitive(abort.violation.wireName)),
                )
                return@runTracked
            } catch (incomplete: IncompleteBodyException) {
                refuseEarly(HttpStatusCode.BadRequest, "incomplete_body")
                return@runTracked
            } catch (outside: IllegalArgumentException) {
                // Das Stück reicht über das angekündigte Ende.
                refuseEarly(HttpStatusCode.BadRequest, "bad_request")
                return@runTracked
            }
        when (result) {
            is UploadAppend.Stored -> {
                respondJson(HttpStatusCode.OK, JsonObject(mapOf("offset" to JsonPrimitive(result.offset))))
            }

            is UploadAppend.WrongOffset -> {
                refuseEarly(
                    HttpStatusCode.Conflict,
                    "wrong_offset",
                    mapOf("offset" to JsonPrimitive(result.offset)),
                )
            }

            UploadAppend.Busy -> {
                response.header(HttpHeaders.RetryAfter, BUSY_RETRY_SECONDS)
                refuseEarly(HttpStatusCode.Conflict, "upload_busy")
            }

            UploadAppend.NotFound -> {
                refuseEarly(HttpStatusCode.NotFound, "not_found")
            }

            is UploadAppend.Rejected -> {
                respondRejected(result.reason)
            }
        }
    }
}

private suspend fun ApplicationCall.completeUpload(
    access: SpaceAccess,
    principal: Principal,
    body: CompleteRequest,
) {
    val id = parameters["id"].orEmpty()
    when (val result = access.vault.chunked.complete(principal, id, body.crc32.toLong(16), body.keepLocation)) {
        is UploadComplete.Done -> {
            respondIngest(result.result)
            access.bumpRevision()
        }

        is UploadComplete.Incomplete -> {
            respondError(
                HttpStatusCode.Conflict,
                "incomplete_upload",
                mapOf("offset" to JsonPrimitive(result.offset)),
            )
        }

        UploadComplete.ChecksumMismatch -> {
            respondError(HttpStatusCode.UnprocessableEntity, "checksum_mismatch")
        }

        UploadComplete.Busy -> {
            response.header(HttpHeaders.RetryAfter, BUSY_RETRY_SECONDS)
            respondError(HttpStatusCode.Conflict, "upload_busy")
        }

        UploadComplete.NotFound -> {
            respondError(HttpStatusCode.NotFound, "not_found")
        }
    }
}
