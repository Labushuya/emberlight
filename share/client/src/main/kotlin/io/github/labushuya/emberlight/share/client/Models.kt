package io.github.labushuya.emberlight.share.client

import kotlinx.serialization.Serializable
import java.io.IOException

/** Antwort des Gastgebers, die keinen Erfolg meldet. [code] ist der Fehlercode aus ADR 0014, z. B. `unauthorized`. */
class SpaceApiException(
    val status: Int,
    val code: String,
) : IOException("HTTP $status: $code")

@Serializable
data class SpaceInfo(
    val name: String,
    val storageLimitBytes: Long,
    val usedBytes: Long,
    val remainingSeconds: Long? = null,
    val endsAt: String? = null,
    val revision: Long,
    val limits: UploadLimits,
)

@Serializable
data class UploadLimits(
    val imageMaxBytes: Long,
    val videoMaxBytes: Long,
)

@Serializable
data class Member(
    val spaceId: String,
    val participantId: String,
    val displayName: String,
    val role: String,
)

@Serializable
data class MediaItem(
    val id: String,
    val type: String,
    val size: Long,
    val createdAt: Long,
    val uploader: String? = null,
    val uploaderRemoved: Boolean = false,
    val mine: Boolean = false,
    /** Vom Gastgeber hochgeladen. Ältere Gastgeber nennen das nicht. */
    val fromHost: Boolean = false,
    val locationKept: Boolean = false,
    val previewState: String? = null,
    val videoCodec: String? = null,
    val name: String? = null,
)

@Serializable
data class MediaList(
    val items: List<MediaItem>,
    val nextCursor: String? = null,
)

/** Ergebnis eines Uploads. [duplicate] heißt: Die Datei lag schon im Space. */
@Serializable
data class Uploaded(
    val id: String,
    val type: String,
    val size: Long,
    val duplicate: Boolean = false,
    val locationKept: Boolean = false,
    val warning: String? = null,
)
