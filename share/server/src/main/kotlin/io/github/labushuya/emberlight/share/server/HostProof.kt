package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ParticipantId
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Nachweis des Gastgebers (ADR 0027). Ohne Schlüssel erreichbar, wie der Beitritt. */
internal const val HOST_PROOF_PATH = "/api/v1/host-proof"

/** Die Anfrage der Seite hat rund 100 Bytes und kommt im lokalen Netz sofort an. Mehr Zeit hielte nur Plätze belegt. */
private const val PROOF_MAX_BODY_BYTES = 256L
private const val PROOF_BODY_TIMEOUT_MS = 3_000L

private const val PROOF_DOMAIN = "emberlight-host-proof/1"
private const val HMAC = "HmacSHA256"
private val NONCE = Regex("[0-9a-f]{32}")

private val proofJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class ProofRequest(
    val participantId: String,
    val nonce: String,
)

/**
 * HMAC-SHA-256 über Zweck, Adresse ([host] wie im `Host`-Header), Teilnehmer und Zufallszahl. Schlüssel ist der SHA-256
 * des Teilnehmer-Tokens: Der Gastgeber speichert nur ihn, der Gast berechnet ihn aus seinem Token. Weder Token noch Hash
 * gehen über das Netz.
 */
internal fun hostProof(
    tokenHashHex: String,
    host: String,
    participantId: String,
    nonce: String,
): String {
    val key = ByteArray(tokenHashHex.length / 2) { tokenHashHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    val mac = Mac.getInstance(HMAC).apply { init(SecretKeySpec(key, HMAC)) }
    val message = "$PROOF_DOMAIN\n$host\n$participantId\n$nonce"
    return mac.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/** Beantwortet `POST /api/v1/host-proof`. Unbekannte Teilnehmer ergeben `404`. */
internal suspend fun ApplicationCall.handleHostProof(access: SpaceAccess) {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) {
        refuseEarly(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type")
        return
    }
    val text = receiveInviteBody(PROOF_MAX_BODY_BYTES, PROOF_BODY_TIMEOUT_MS) ?: return
    val body =
        try {
            proofJson.decodeFromString<ProofRequest>(text)
        } catch (malformed: SerializationException) {
            respondError(HttpStatusCode.BadRequest, "bad_request")
            return
        }
    val id = ParticipantId.parse(body.participantId)
    if (id == null || !NONCE.matches(body.nonce)) {
        respondError(HttpStatusCode.BadRequest, "bad_request")
        return
    }
    val key = access.vault.proofKey(id)
    if (key == null) {
        respondError(HttpStatusCode.NotFound, "not_found")
        return
    }
    // Der Host-Header ist von der Zugriffskette schon gegen die eigene Adresse geprüft.
    val proof = hostProof(key, request.headers[HttpHeaders.Host].orEmpty(), id.value, body.nonce)
    respondJson(HttpStatusCode.OK, JsonObject(mapOf("proof" to JsonPrimitive(proof))))
}
