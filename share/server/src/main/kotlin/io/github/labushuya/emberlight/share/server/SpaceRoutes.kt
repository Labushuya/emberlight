package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.DeleteOutcome
import io.github.labushuya.emberlight.share.space.IngestResult
import io.github.labushuya.emberlight.share.space.MediaCursor
import io.github.labushuya.emberlight.share.space.MediaId
import io.github.labushuya.emberlight.share.space.MediaListEntry
import io.github.labushuya.emberlight.share.space.MediaRecord
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.RejectReason
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.StorageWarning
import io.github.labushuya.emberlight.share.space.UploadFileName
import io.github.labushuya.emberlight.share.space.participants.ParticipantInfo
import io.github.labushuya.emberlight.share.space.preview.PreviewLookup
import io.github.labushuya.emberlight.share.space.preview.PreviewState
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
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.time.Instant

/** Uhr, Grenzen und Abfragezyklus des Uploads. Im Test ersetzbar, in der Produktion die Standardwerte. */
data class UploadTuning(
    val clock: MonotonicClock = MonotonicClock.System,
    val policy: TransferPolicy = TransferPolicy(),
    val pollMillis: Long = 1_000,
)

/** Größe des Beitritts-Körpers in Bytes. Mehr ist kein gültiger Beitritt (ADR 0018). */
internal const val JOIN_MAX_BODY_BYTES = 4_096L

/**
 * Höchstdauer für das Lesen eines Beitritts-Körpers. Er ist höchstens [JOIN_MAX_BODY_BYTES] groß und kommt im lokalen Netz
 * sofort an. CIO lässt einen tröpfelnden Körper sonst offen (ADR 0013).
 */
internal const val JOIN_BODY_TIMEOUT_MS = 10_000L

private val json = Json { ignoreUnknownKeys = true }

/**
 * Routen der Schnittstelle v1 (ADR 0014, ADR 0018). Alle liegen unter `/api/v1` und hinter der Zugriffskette des Servers.
 * Der Server bedient genau einen Space. Die Pfade enthalten keine Space-ID.
 *
 * Rechte: GUEST darf lesen, hochladen, eigene Uploads zurückziehen und sich selbst abmelden. Teilnehmer entfernen und die
 * Einladung erneuern kann der Gastgeber nur in seiner App, nicht über das Netz (ADR 0034).
 */
fun spaceRoutes(
    access: SpaceAccess,
    gates: ServerGates,
    tuning: UploadTuning = UploadTuning(),
): Route.() -> Unit =
    {
        val vault = access.vault
        route("/api/v1") {
            chunkedUploadRoutes(access, gates, tuning)
            admissionRoutes(access)

            get("/space") {
                call.routeTemplate("/api/v1/space")
                val usage = vault.usage()
                call.respondJson(
                    HttpStatusCode.OK,
                    JsonObject(
                        mapOf(
                            "name" to JsonPrimitive(access.spaceName),
                            "storageLimitBytes" to JsonPrimitive(usage.limitBytes),
                            "usedBytes" to JsonPrimitive(usage.usedBytes),
                            "warning" to JsonPrimitive(usage.warning),
                            "remainingSeconds" to (access.remainingSeconds()?.let { JsonPrimitive(it) } ?: JsonNull),
                            "endsAt" to
                                (
                                    access.endsAtMillis?.let { JsonPrimitive(Instant.ofEpochMilli(it).toString()) }
                                        ?: JsonNull
                                ),
                            "revision" to JsonPrimitive(access.revision),
                            "limits" to
                                JsonObject(
                                    mapOf(
                                        "imageMaxBytes" to JsonPrimitive(access.limits.imageMaxBytes),
                                        "videoMaxBytes" to JsonPrimitive(access.limits.videoMaxBytes),
                                    ),
                                ),
                        ),
                    ),
                )
            }

            post("/join") {
                call.routeTemplate(JOIN_PATH)
                call.handleJoinRequest(access)
            }

            get("/me") {
                call.routeTemplate("/api/v1/me")
                val principal = call.principal()
                val info = vault.participant(principal.participantId)
                if (info == null) {
                    call.respondError(HttpStatusCode.Unauthorized, "unauthorized")
                    return@get
                }
                call.respondJson(HttpStatusCode.OK, participantJson(info, access.spaceId.value))
            }

            delete("/me") {
                call.routeTemplate("/api/v1/me")
                val principal = call.principal()
                if (principal.role == Role.HOST) {
                    call.respondError(HttpStatusCode.Forbidden, "forbidden")
                    return@delete
                }
                // Abmelden: der Token ist sofort ungültig, die Uploads bleiben und zeigen „entfernt“ (ADR 0018).
                access.removeGuest(principal.participantId, deleteUploads = false)
                call.respond(HttpStatusCode.NoContent)
            }

            get("/media") {
                call.routeTemplate("/api/v1/media")
                val rawLimit = call.request.queryParameters["limit"]
                val limit =
                    if (rawLimit == null) {
                        SpaceVault.DEFAULT_PAGE
                    } else {
                        rawLimit.toIntOrNull()?.takeIf { it in 1..SpaceVault.MAX_PAGE }
                    }
                if (limit == null) {
                    call.respondError(HttpStatusCode.BadRequest, "bad_request")
                    return@get
                }
                val rawCursor = call.request.queryParameters["cursor"]
                val cursor =
                    if (rawCursor == null) {
                        null
                    } else {
                        MediaCursor.decode(rawCursor) ?: run {
                            call.respondError(HttpStatusCode.BadRequest, "bad_cursor")
                            return@get
                        }
                    }
                val page = vault.list(cursor, limit)
                val host = vault.hostId()
                call.respondJson(
                    HttpStatusCode.OK,
                    JsonObject(
                        mapOf(
                            "items" to JsonArray(page.items.map { mediaItemJson(it, call.principal(), host) }),
                            "nextCursor" to (page.nextCursor?.encode()?.let { JsonPrimitive(it) } ?: JsonNull),
                        ),
                    ),
                )
            }

            post("/media") {
                call.routeTemplate("/api/v1/media")
                val principal = call.principal()
                if (!gates.tryEnterUpload(principal.participantId)) {
                    call.response.header(HttpHeaders.RetryAfter, RETRY_AFTER_SECONDS)
                    call.refuseEarly(HttpStatusCode.TooManyRequests, "too_many_uploads")
                    return@post
                }
                try {
                    call.runTracked(access, principal) {
                        handleUpload(call, access.vault, tuning)
                        access.bumpRevision()
                    }
                } finally {
                    gates.leaveUpload(principal.participantId)
                }
            }

            get("/media/{id}") {
                call.routeTemplate("/api/v1/media/{id}")
                val entry = MediaId.parse(call.parameters["id"].orEmpty())?.let { access.vault.entry(it) }
                if (entry == null) {
                    call.respondError(HttpStatusCode.NotFound, "not_found")
                    return@get
                }
                call.respondJson(HttpStatusCode.OK, mediaItemJson(entry, call.principal(), vault.hostId()))
            }

            get("/media/{id}/content") {
                call.routeTemplate("/api/v1/media/{id}/content")
                call.respondMedia(access, gates, call.parameters["id"])
            }

            // Vorschau mit 320 px, für Bilder und Videos. Zählt nicht gegen das Medien-Gate (ADR 0019).
            get("/media/{id}/preview") {
                call.routeTemplate("/api/v1/media/{id}/preview")
                call.respondPreview(vault, call.parameters["id"])
            }

            delete("/media/{id}") {
                call.routeTemplate("/api/v1/media/{id}")
                val id = MediaId.parse(call.parameters["id"].orEmpty())
                if (id == null) {
                    call.respondError(HttpStatusCode.NotFound, "not_found")
                    return@delete
                }
                when (vault.delete(call.principal(), id)) {
                    DeleteOutcome.Deleted -> {
                        access.bumpRevision()
                        call.respond(HttpStatusCode.NoContent)
                    }

                    DeleteOutcome.NotFound -> {
                        call.respondError(HttpStatusCode.NotFound, "not_found")
                    }

                    DeleteOutcome.Forbidden -> {
                        call.respondError(HttpStatusCode.Forbidden, "forbidden")
                    }
                }
            }
        }
    }

/**
 * Download eines Mediums als Anhang, auch in Teilen (`Range`). Fehlt das Medium oder ist die Datei weg, antwortet die
 * Route mit `404`. Mehrere Bereiche ergeben `416`.
 */
private suspend fun ApplicationCall.respondMedia(
    access: SpaceAccess,
    gates: ServerGates,
    rawId: String?,
) {
    val id = rawId?.let { MediaId.parse(it) }
    val file = id?.let { access.vault.contentOf(it) }
    if (file == null) {
        respondError(HttpStatusCode.NotFound, "not_found")
        return
    }
    if (rejectMultipleRanges(file.record.sizeBytes)) {
        respondError(HttpStatusCode.RequestedRangeNotSatisfiable, "range_not_satisfiable")
        return
    }
    // Eigene Parallelitätsgrenze für Downloads (ADR 0019). Vorschauen zählen nicht dazu.
    val participant = principal().participantId
    if (!gates.tryEnterMedia(participant)) {
        response.headers.append(HttpHeaders.RetryAfter, RETRY_AFTER_SECONDS)
        respondError(HttpStatusCode.ServiceUnavailable, "service_busy")
        return
    }
    try {
        // Eingetragen wie ein Upload: Wird der Teilnehmer entfernt, bricht auch die laufende Übertragung ab.
        runTracked(access, principal()) {
            respondContent(
                file = file.path.toFile(),
                contentType = ContentType.parse(file.record.mime),
                disposition = downloadDisposition(file.record),
            )
        }
    } finally {
        gates.leaveMedia(participant)
    }
}

/** Anhang mit Namen. Auch Namen aus älteren Uploads bekommen beim Ausliefern die Endung des erkannten Typs. */
private fun downloadDisposition(record: MediaRecord): String =
    ContentDispositionHeader.attachment(UploadFileName.forType(record.originalName, record.mime))

/** Vorschau (`/preview`): 320-px-JPEG für Bilder und Videos. Ohne Medien-Gate (ADR 0019). */
private suspend fun ApplicationCall.respondPreview(
    vault: SpaceVault,
    rawId: String?,
) {
    val id = rawId?.let { MediaId.parse(it) }
    if (id == null) {
        respondError(HttpStatusCode.NotFound, "not_found")
        return
    }
    respondRendered(vault.previewOf(id))
}

/** Antwort für eine Vorschau: bereit als JPEG inline, sonst `404` mit dem Grund. */
private suspend fun ApplicationCall.respondRendered(lookup: PreviewLookup) {
    when (lookup) {
        PreviewLookup.NotFound -> {
            respondError(HttpStatusCode.NotFound, "not_found")
        }

        PreviewLookup.Unavailable -> {
            respondError(HttpStatusCode.NotFound, "preview_unavailable")
        }

        is PreviewLookup.Ready -> {
            respondContent(
                file = lookup.path.toFile(),
                contentType = ContentType.Image.JPEG,
                disposition = "inline",
            )
        }
    }
}

/** Antwort 403 für Nicht-Gastgeber. Liefert `false`, wenn die Anfrage abgewiesen wurde. */
private suspend fun ApplicationCall.requireHost(): Boolean {
    if (principal().role == Role.HOST) return true
    respondError(HttpStatusCode.Forbidden, "forbidden")
    return false
}

/**
 * Körper einer Beitritts-Anfrage mit Zeit- und Größengrenze. Liefert `null`, wenn die Anfrage schon abgelehnt ist: `408`
 * nach [JOIN_BODY_TIMEOUT_MS], `413` über [JOIN_MAX_BODY_BYTES]. Beide Ablehnungen schließen die Verbindung.
 */
internal suspend fun ApplicationCall.receiveInviteBody(
    maxBytes: Long = JOIN_MAX_BODY_BYTES,
    timeoutMs: Long = JOIN_BODY_TIMEOUT_MS,
): String? {
    // Eigene Hülle um das Ergebnis, damit sich Zeitablauf und zu großer Körper unterscheiden lassen.
    val read = withTimeoutOrNull(timeoutMs) { Result.success(receiveBoundedText(maxBytes)) }
    if (read == null) {
        refuseEarly(
            HttpStatusCode.RequestTimeout,
            "request_timeout",
            mapOf("reason" to JsonPrimitive(TransferViolation.TOO_SLOW.wireName)),
        )
        return null
    }
    val text = read.getOrThrow()
    if (text == null) {
        refuseEarly(
            HttpStatusCode.PayloadTooLarge,
            "payload_too_large",
            mapOf("limit" to JsonPrimitive(maxBytes)),
        )
    }
    return text
}

/** Liest den Körper bis [limit] Bytes. Liefert `null`, wenn er größer ist (ohne ihn ganz zu lesen). */
private suspend fun ApplicationCall.receiveBoundedText(limit: Long): String? {
    val declared = request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
    if (declared != null && declared > limit) return null
    val bytes = request.receiveChannel().readBuffer(limit + 1).readByteArray()
    if (bytes.size > limit) return null
    return bytes.toString(Charsets.UTF_8)
}

/**
 * Übertragung mit Abbruchmöglichkeit (ADR 0018), in beide Richtungen. Die Arbeit läuft als Kind-Auftrag und ist im Verzeichnis [ActiveUploads]
 * eingetragen. Wird der Teilnehmer entfernt, bricht der Auftrag ab, die Vault räumt die Teildatei weg, und der Client
 * bekommt `401`.
 */
internal suspend fun ApplicationCall.runTracked(
    access: SpaceAccess,
    principal: Principal,
    block: suspend () -> Unit,
) {
    coroutineScope {
        val work = async { block() }
        access.uploads.add(principal.participantId, work)
        try {
            // Schließt das Fenster zwischen Prüfung und Eintrag: Ein schon entfernter Teilnehmer bricht hier ab.
            if (access.vault.participant(principal.participantId) ==
                null
            ) {
                work.cancel(CancellationException("Entfernt."))
            }
            work.await()
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancelled
            // Läuft die Antwort schon, lässt sich kein Status mehr senden: Der Fehler trennt die Verbindung.
            if (response.isCommitted) throw IOException("Teilnehmer entfernt.")
            refuseEarly(HttpStatusCode.Unauthorized, "unauthorized")
        } finally {
            access.uploads.remove(principal.participantId, work)
        }
    }
}

private suspend fun handleUpload(
    call: ApplicationCall,
    vault: SpaceVault,
    tuning: UploadTuning,
) {
    if (call.request.contentType().withoutParameters() != ContentType.Application.OctetStream) {
        call.refuseEarly(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type")
        return
    }
    val name = UploadFilenameHeader.decode(call.request.headers[UploadFilenameHeader.NAME])
    if (name == null) {
        call.refuseEarly(HttpStatusCode.BadRequest, "bad_filename")
        return
    }
    // Einwilligung (ADR 0015): nur der exakte Wert "1" gilt. Alles andere ist ein Fehler, keine stille Annahme.
    val keepLocation =
        when (call.request.headers[KeepLocationHeader.NAME]) {
            null -> {
                false
            }

            KeepLocationHeader.YES -> {
                true
            }

            else -> {
                call.refuseEarly(HttpStatusCode.BadRequest, "bad_request")
                return
            }
        }
    val rawLength = call.request.headers[HttpHeaders.ContentLength]
    val declared =
        if (rawLength == null) {
            null
        } else {
            rawLength.toLongOrNull()?.takeIf { it >= 0 } ?: run {
                call.refuseEarly(HttpStatusCode.BadRequest, "bad_request")
                return
            }
        }
    val source = BodyChunkSource(call.receiveChannel(), tuning.clock, tuning.policy, tuning.pollMillis, declared)
    val result =
        try {
            vault.ingest(call.principal(), name, declared, source, keepLocation)
        } catch (abort: TransferAbortedException) {
            call.refuseEarly(
                HttpStatusCode.RequestTimeout,
                "request_timeout",
                mapOf("reason" to JsonPrimitive(abort.violation.wireName)),
            )
            return
        } catch (incomplete: IncompleteBodyException) {
            call.refuseEarly(HttpStatusCode.BadRequest, "incomplete_body")
            return
        }
    call.respondIngest(result)
}

/** Antwort auf eine vollständige Datei, gleich für beide Upload-Wege. */
internal suspend fun ApplicationCall.respondIngest(result: IngestResult) {
    when (result) {
        is IngestResult.Created -> respondUploaded(result.record, result.warning, duplicate = false)
        is IngestResult.Duplicate -> respondUploaded(result.record, result.warning, duplicate = true)
        is IngestResult.Rejected -> respondRejected(result.reason)
    }
}

private suspend fun ApplicationCall.respondUploaded(
    record: MediaRecord,
    warning: StorageWarning?,
    duplicate: Boolean,
) {
    val status = if (duplicate) HttpStatusCode.OK else HttpStatusCode.Created
    respondJson(
        status,
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(record.id.value),
                "type" to JsonPrimitive(record.mime),
                "size" to JsonPrimitive(record.sizeBytes),
                "duplicate" to JsonPrimitive(duplicate),
                "locationKept" to JsonPrimitive(record.locationKept),
                "warning" to (warning?.let { JsonPrimitive("storage_80") } ?: JsonNull),
            ),
        ),
    )
}

internal suspend fun ApplicationCall.respondRejected(reason: RejectReason) {
    when (reason) {
        RejectReason.UnsupportedType -> {
            refuseEarly(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type")
        }

        is RejectReason.TooLarge -> {
            refuseEarly(
                HttpStatusCode.PayloadTooLarge,
                "payload_too_large",
                mapOf("limit" to JsonPrimitive(reason.limitBytes)),
            )
        }

        RejectReason.UploaderRemoved -> {
            refuseEarly(HttpStatusCode.Unauthorized, "unauthorized")
        }

        RejectReason.StorageFull -> {
            refuseEarly(HttpStatusCode.InsufficientStorage, "storage_full")
        }

        // Der Space wird gelöscht (Paket 3.6c, ADR 0021). Für Gäste ist er beendet, daher derselbe Code wie nach dem Ende.
        RejectReason.SpaceDeleting -> {
            refuseEarly(HttpStatusCode.Gone, "space_closed")
        }

        RejectReason.DeviceStorageLow -> {
            refuseEarly(HttpStatusCode.InsufficientStorage, "device_storage_low")
        }

        is RejectReason.LocationNotRemovable -> {
            refuseEarly(
                HttpStatusCode.UnprocessableEntity,
                "location_not_removable",
                mapOf("reason" to JsonPrimitive(reason.reason.code)),
            )
        }
    }
}

private suspend fun SpaceVault.hostId(): ParticipantId? = participants().firstOrNull { it.role == Role.HOST }?.id

/**
 * Eintrag der Medienliste für einen Teilnehmer (ADR 0019). `mine` ist `true` für die eigenen Uploads, `fromHost` für die
 * des Gastgebers.
 */
private fun mediaItemJson(
    entry: MediaListEntry,
    who: Principal,
    host: ParticipantId?,
): JsonObject =
    JsonObject(
        mapOf(
            "id" to JsonPrimitive(entry.id.value),
            "uploader" to (entry.uploaderName?.let { JsonPrimitive(it) } ?: JsonNull),
            "uploaderRemoved" to JsonPrimitive(entry.uploaderRemoved),
            "mine" to JsonPrimitive(entry.uploaderId == who.participantId),
            // Aus der Rolle, nicht aus dem Namen: So kennzeichnet die Gast-App Medien des Gastgebers.
            "fromHost" to JsonPrimitive(entry.uploaderId == host),
            "type" to JsonPrimitive(entry.mime),
            "size" to JsonPrimitive(entry.sizeBytes),
            // Für die Übernahme in die Galerie der Gast-App. Denselben Namen nennt schon der Download.
            "name" to JsonPrimitive(UploadFileName.forType(entry.originalName, entry.mime)),
            "createdAt" to JsonPrimitive(entry.createdAt),
            "locationKept" to JsonPrimitive(entry.locationKept),
            "previewState" to (PreviewState.wire(entry.previewState)?.let { JsonPrimitive(it) } ?: JsonNull),
            // Leer heißt: geprüft, nicht erkannt. Die Schnittstelle zeigt das als null.
            "videoCodec" to (entry.videoCodec?.takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) } ?: JsonNull),
        ),
    )

private fun participantJson(
    info: ParticipantInfo,
    spaceId: String,
): JsonObject =
    JsonObject(
        mapOf(
            "spaceId" to JsonPrimitive(spaceId),
            "participantId" to JsonPrimitive(info.id.value),
            "displayName" to JsonPrimitive(info.displayName),
            "role" to JsonPrimitive(info.role.name),
        ),
    )
