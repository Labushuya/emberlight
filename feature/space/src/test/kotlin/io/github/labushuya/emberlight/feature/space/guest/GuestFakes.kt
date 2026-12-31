package io.github.labushuya.emberlight.feature.space.guest

import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.GuestLink
import io.github.labushuya.emberlight.share.client.GuestLinks
import io.github.labushuya.emberlight.share.client.GuestMembership
import io.github.labushuya.emberlight.share.client.GuestRole
import io.github.labushuya.emberlight.share.client.GuestTarget
import io.github.labushuya.emberlight.share.client.GuestVault
import io.github.labushuya.emberlight.share.client.GuestWifi
import io.github.labushuya.emberlight.share.client.JoinResult
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.MediaList
import io.github.labushuya.emberlight.share.client.MediaStream
import io.github.labushuya.emberlight.share.client.Member
import io.github.labushuya.emberlight.share.client.SpaceInfo
import io.github.labushuya.emberlight.share.client.UploadLimits
import io.github.labushuya.emberlight.share.client.Uploaded
import io.github.labushuya.emberlight.share.client.WifiEvent
import io.github.labushuya.emberlight.share.client.WifiSecurity
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal val TEST_TARGET =
    GuestTarget("n", "p", WifiSecurity.WPA2, "192.168.43.1", 1, "ab", "g", "Grillabend")

internal fun mediaItem(
    id: String,
    type: String = "image/jpeg",
    preview: String? = "ready",
    uploader: String? = "Ben",
    mine: Boolean = false,
    removed: Boolean = false,
) = MediaItem(
    id = id,
    type = type,
    size = 3,
    createdAt = 0,
    uploader = uploader,
    uploaderRemoved = removed,
    mine = mine,
    previewState = preview,
    name = "$id.jpg",
)

/** Der Inhalt im Test. Zählt jeden Zugriff. */
internal class FakeContent : GuestContent {
    var items = listOf(mediaItem("a"))
    var lists = 0
    var previews = 0
    var transfers = 0
    var bytes = byteArrayOf(1, 2, 3, 4, 5)
    var lost = false
    val removed = mutableListOf<String>()

    /** Läuft, nachdem die Antwort auf eine Listenanfrage feststeht und bevor sie ankommt. */
    var onList: suspend () -> Unit = {}

    private fun check() {
        if (lost) throw IOException("weg")
    }

    override suspend fun media(
        cursor: String?,
        limit: Int?,
    ): MediaList {
        check()
        lists++
        val answer = MediaList(items)
        onList()
        return answer
    }

    override suspend fun preview(
        id: String,
        sink: OutputStream,
    ) {
        check()
        previews++
        sink.write(bytes)
    }

    override suspend fun download(
        id: String,
        sink: OutputStream,
        offset: Long,
        length: Long?,
    ): Long {
        check()
        transfers++
        sink.write(bytes)
        return bytes.size.toLong()
    }

    override fun openMedia(
        id: String,
        offset: Long,
    ): MediaStream {
        check()
        val rest = bytes.copyOfRange(offset.toInt(), bytes.size)
        return MediaStream(ByteArrayInputStream(rest), rest.size.toLong()) {}
    }

    override suspend fun upload(
        name: String,
        size: Long,
        fingerprint: String,
        keepLocation: Boolean,
        onStarted: (String) -> Unit,
        onProgress: (Long) -> Unit,
        open: () -> InputStream,
    ): Uploaded {
        check()
        transfers++
        return Uploaded("u", "image/jpeg", size)
    }

    override suspend fun cancelUpload(uploadId: String) = Unit

    override suspend fun remove(id: String) {
        check()
        removed += id
        items = items.filterNot { it.id == id }
    }
}

internal class FakeGuestWifi : GuestWifi {
    override val wpa3Supported = true
    override val enabled = MutableStateFlow(true)
    var emit: (WifiEvent) -> Unit = {}

    /** Läuft bei jeder Anfrage, bevor sie beantwortet wird. */
    var onRequest: () -> Unit = {}

    override fun request(
        ssid: String,
        passphrase: String,
        wpa3: Boolean,
        timeoutMillis: Int,
        onEvent: (WifiEvent) -> Unit,
    ): AutoCloseable {
        emit = onEvent
        onRequest()
        onEvent(WifiEvent.Available(BoundNetwork { throw IOException("Kein echtes Netz.") }))
        return AutoCloseable {}
    }
}

internal class FakeLinks(
    val content: FakeContent = FakeContent(),
) : GuestLinks {
    var heartbeats = 0
    var left = 0
    var spaceId = "space"

    /** Stand der Medienliste, den der Gastgeber meldet. */
    var revision = 1L

    override fun open(
        network: BoundNetwork,
        target: GuestTarget,
        token: String?,
    ): GuestLink =
        object : GuestLink {
            override suspend fun join(
                inviteSecret: String,
                displayName: String,
                onWaiting: () -> Unit,
                onFull: (Boolean) -> Unit,
            ): JoinResult = JoinResult.Admitted("token", "p", displayName, spaceId)

            override suspend fun me(): Member = Member(spaceId, "p", "Anna", "guest")

            override suspend fun space(): SpaceInfo {
                heartbeats++
                return SpaceInfo("Grillabend", 1, 0, 3_600, null, revision, UploadLimits(1, 1))
            }

            override suspend fun leave() {
                left++
            }

            override val content: GuestContent = this@FakeLinks.content

            override fun close() = Unit
        }
}

internal class MemoryVault : GuestVault {
    private var stored: GuestMembership? = null

    override fun load() = stored

    override fun save(membership: GuestMembership) {
        stored = membership
    }

    override fun extend(endsAtEpochSeconds: Long) = Unit

    override fun clear() {
        stored = null
    }
}

internal object FreeRole : GuestRole {
    override suspend fun claim() = true

    override fun release() = Unit
}
