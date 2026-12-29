package io.github.labushuya.emberlight.share.client

import java.io.Closeable
import java.io.IOException
import java.net.URL
import java.net.URLConnection

/** Ziel eines Beitritts aus dem QR-Code. Passwort und Geheimnis sind geheim, [toString] nennt keine Werte. */
class GuestTarget(
    val ssid: String,
    val passphrase: String,
    val security: WifiSecurity,
    val host: String,
    val port: Int,
    val fingerprint: String,
    val inviteSecret: String,
    val spaceName: String,
) {
    override fun toString(): String = "GuestTarget(***)"
}

/** Gespeicherter Zugang zu einem Space, für die Rückkehr ohne neue Zulassung. [token] ist geheim. */
class GuestMembership(
    val fingerprint: String,
    val spaceId: String,
    val spaceName: String,
    val token: String,
    val endsAtEpochSeconds: Long,
) {
    override fun toString(): String = "GuestMembership(***)"
}

/** Ablage des Zugangs. [load] liefert nichts mehr, wenn der Space nach der Uhr vorbei ist. */
interface GuestVault {
    fun load(): GuestMembership?

    /**
     * Zugang für die Rückkehr mit neuem Scan, auch über das zuletzt bekannte Ende hinaus: Der Gastgeber kann verlängert
     * haben, während der Gast getrennt war. Ob er noch gilt, entscheidet der Gastgeber.
     */
    fun remembered(): GuestMembership? = load()

    fun save(membership: GuestMembership)

    /** Der Space endet nach Angabe des Gastgebers erst zu diesem Zeitpunkt (Verlängern). */
    fun extend(endsAtEpochSeconds: Long)

    fun clear()
}

/** Sperre „entweder Gastgeber oder Gast“. */
interface GuestRole {
    /** `false`, wenn ein eigener Space läuft, pausiert ist, startet oder nachläuft. */
    suspend fun claim(): Boolean

    fun release()
}

/** Gespräch mit dem Gastgeber über ein bestimmtes Netz. */
interface GuestLink : Closeable {
    suspend fun join(
        inviteSecret: String,
        displayName: String,
        onWaiting: () -> Unit,
        onFull: (Boolean) -> Unit,
    ): JoinResult

    suspend fun me(): Member

    suspend fun space(): SpaceInfo

    suspend fun leave()

    /** Der Inhalt des Space über diese Verbindung, `null` ohne Zugang. */
    val content: GuestContent? get() = null
}

fun interface GuestLinks {
    /** Ohne [token] nur für den Beitritt. */
    fun open(
        network: BoundNetwork,
        target: GuestTarget,
        token: String?,
    ): GuestLink
}

/** Die Verbindungen der App: TLS mit dem Schlüssel aus dem QR-Code ([JoinClient], [SpaceClient]). */
class PinnedGuestLinks(
    private val pollMillis: Long = 2_000,
) : GuestLinks {
    override fun open(
        network: BoundNetwork,
        target: GuestTarget,
        token: String?,
    ): GuestLink =
        if (token == null) {
            val client =
                JoinClient(network, target.host, target.port, target.fingerprint, pollMillis = pollMillis)
            object : GuestLink {
                override suspend fun join(
                    inviteSecret: String,
                    displayName: String,
                    onWaiting: () -> Unit,
                    onFull: (Boolean) -> Unit,
                ): JoinResult = client.join(inviteSecret, displayName, onFull, onWaiting)

                override suspend fun me(): Member = error("Ohne Zugang.")

                override suspend fun space(): SpaceInfo = error("Ohne Zugang.")

                override suspend fun leave(): Unit = error("Ohne Zugang.")

                override fun close() = client.close()
            }
        } else {
            val client = SpaceClient(network, target.host, target.port, target.fingerprint, token)
            object : GuestLink {
                override suspend fun join(
                    inviteSecret: String,
                    displayName: String,
                    onWaiting: () -> Unit,
                    onFull: (Boolean) -> Unit,
                ): JoinResult = error("Schon beigetreten.")

                override suspend fun me(): Member = client.me()

                override suspend fun space(): SpaceInfo = client.space()

                override suspend fun leave() = client.leave()

                override val content: GuestContent = client

                override fun close() = client.close()
            }
        }
}

/**
 * Sperrt ein Netz, sobald es verloren ist: Danach geht keine Anfrage mehr hinaus, auch keine, die schon gewartet hat.
 */
internal class RevocableNetwork(
    private val delegate: BoundNetwork,
) : BoundNetwork {
    @Volatile
    var revoked = false
        private set

    fun revoke() {
        revoked = true
    }

    override fun open(url: URL): URLConnection {
        if (revoked) throw IOException("Netz verloren.")
        return delegate.open(url)
    }
}
