package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.participants.Credential
import io.github.labushuya.emberlight.share.space.participants.Secrets
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Langsam gesendete Körper der Beitritts-Routen über einen echten Socket (ADR 0013, Nachtrag 29.12.2026). Sie dürfen weder
 * die Anfrage-Plätze belegt halten noch die Verbindung offen lassen. Die Standardwerte gelten, deshalb dauert der erste Test
 * echte 10 Sekunden.
 */
@RunWith(RobolectricTestRunner::class)
open class JoinBodySocketTest {
    /** Die Unterklasse unten fährt dieselben Fälle durch die TLS-Front (ADR 0029). */
    protected open val tls: Boolean = false

    @get:Rule
    val folder = TemporaryFolder()

    private val token = "join-body-token-0123456789"
    private val spaceId = SpaceId.generate()
    private val guestId = ParticipantId.generate()
    private lateinit var database: SpacesDatabase
    private lateinit var server: KtorLocalServer
    private var port = 0

    @Before
    fun start() {
        val spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext(), spacesDir)
        val vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                SpaceLimits(minDeviceReserveBytes = 0),
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
            )
        val guest = Credential(Secrets.hashHex(token), guestId, Role.GUEST)
        runBlocking { vault.registerParticipant(guestId, "Gast", Role.GUEST, Secrets.hashHex(token)) }
        val access = testAccess(vault, spaceId, listOf(guest))
        val gates = ServerGates()
        server =
            KtorLocalServer(
                routes = spaceRoutes(access, gates),
                authorizer = access.live,
                gates = gates,
                tlsIdentity = testTls(tls),
            )
        port = server.startForTest()
    }

    @After
    fun stop() {
        runBlocking { server.stop() }
        database.close()
    }

    private fun proof(): RawResponse {
        val body = """{"participantId":"${guestId.value}","nonce":"${"0".repeat(32)}"}"""
        val headers = listOf("Host" to "127.0.0.1:$port", "Content-Type" to "application/json")
        return RawHttp.send(port, RawHttp.request("POST", "/api/v1/host-proof", headers, body.toByteArray()))
    }

    private fun joinHead(path: String) =
        "POST $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Type: application/json\r\nContent-Length: 200\r\n\r\n{"

    private fun open(path: String): Socket =
        TlsWire.connect(port).also {
            it.getOutputStream().write(joinHead(path).toByteArray())
            it.getOutputStream().flush()
        }

    /** Tröpfelt alle 500 ms ein Byte, bis der Server schließt. Liefert die Antwort oder `null`, wenn er offen bleibt. */
    private fun trickleUntilClosed(
        socket: Socket,
        limitMs: Long,
    ): String? {
        val collected = ByteArrayOutputStream()
        val buffer = ByteArray(1_024)
        val deadline = System.nanoTime() + limitMs * 1_000_000
        socket.soTimeout = 500
        while (System.nanoTime() < deadline) {
            try {
                val count = socket.getInputStream().read(buffer)
                if (count < 0) return collected.toString("ISO-8859-1")
                collected.write(buffer, 0, count)
            } catch (_: SocketTimeoutException) {
                try {
                    socket.getOutputStream().write(' '.code)
                } catch (_: IOException) {
                    return collected.toString("ISO-8859-1")
                }
            } catch (_: IOException) {
                return collected.toString("ISO-8859-1")
            }
        }
        return null
    }

    private fun assertTimedOut(path: String) {
        open(path).use { socket ->
            val response = trickleUntilClosed(socket, limitMs = 20_000)

            assertTrue("Verbindung blieb offen", response != null)
            assertTrue("Antwort: $response", response!!.startsWith("HTTP/1.1 408"))
            assertTrue(response.contains("request_timeout"))
        }
    }

    @Test
    fun trickledJoinBodyIsAnswered408AndTheConnectionIsClosed() = assertTimedOut("/api/v1/join")

    @Test
    fun trickledPreviewBodyIsAnswered408AndTheConnectionIsClosed() = assertTimedOut("/api/v1/join/preview")

    @Test
    fun manyOpenJoinRequestsFromOneAddressLeaveRoomForOtherRequests() {
        val sockets = List(ServerGates.REQUEST_LIMIT + 4) { open("/api/v1/join") }
        try {
            // Alle Anfragen erreichen den Server, bevor die Probe läuft.
            Thread.sleep(1_000)

            val response =
                RawHttp.get(port, "/health", "Host" to "127.0.0.1:$port", "Authorization" to "Bearer $token")

            assertEquals(200, response.status)
        } finally {
            sockets.forEach { it.close() }
        }
    }

    @Test
    fun openJoinRequestsDoNotBlockTheProof() {
        val sockets = List(ServerGates.INVITES_PER_ADDRESS) { open("/api/v1/join") }
        try {
            Thread.sleep(1_000)

            assertEquals(200, proof().status)
        } finally {
            sockets.forEach { it.close() }
        }
    }

    @Test
    fun tricklingProofRequestsAreCappedPerAddressAndEndSoon() {
        val sockets = List(PROOFS_PER_ADDRESS) { open("/api/v1/host-proof") }
        try {
            Thread.sleep(500)

            assertEquals(503, proof().status)
            val preview = RawHttp.get(port, "/health", "Host" to "127.0.0.1:$port", "Authorization" to "Bearer $token")
            assertEquals(200, preview.status)
            // Deutlich früher als beim Beitritt mit seinen 10 s.
            val response = trickleUntilClosed(sockets.first(), limitMs = 8_000)
            assertTrue("Antwort: $response", response != null && response.startsWith("HTTP/1.1 408"))
        } finally {
            sockets.forEach { it.close() }
        }
    }

    private companion object {
        const val PROOFS_PER_ADDRESS = 4
    }
}

/** Dieselben Fälle über TLS: frühe Ablehnung, Abbruch und Grenzen müssen durch die Front hindurch gelten. */
@RunWith(RobolectricTestRunner::class)
class JoinBodyTlsSocketTest : JoinBodySocketTest() {
    override val tls: Boolean = true
}
