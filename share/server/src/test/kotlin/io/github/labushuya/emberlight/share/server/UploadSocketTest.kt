package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceEntity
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
import java.io.File
import java.net.Socket
import java.security.MessageDigest

/**
 * Pflicht-Tests für den Upload (ADR 0012, „Pflicht-Tests für den Upload“) über einen echten Socket. Jede Anfrage geht
 * roh an den Server, damit Content-Length, Chunked-Kodierung und Abbrüche real sind.
 */
@RunWith(RobolectricTestRunner::class)
open class UploadSocketTest {
    /** Die Unterklasse unten fährt dieselben Fälle durch die TLS-Front (ADR 0029). */
    protected open val tls: Boolean = false

    @get:Rule
    val folder = TemporaryFolder()

    private val token = "upload-token-0123456789"
    private val guest = Principal(ParticipantId.generate(), Role.GUEST)
    private val spaceId = SpaceId.generate()
    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private lateinit var spacesDir: File
    private lateinit var server: KtorLocalServer
    private lateinit var access: SpaceAccess
    private var port = 0

    /** Bild 2000 Byte, Video 6000 Byte. Kleine Grenzen, damit die Tests schnell bleiben. */
    private val limits =
        SpaceLimits(
            imageMaxBytes = 2_000,
            videoMaxBytes = 6_000,
            storageLimitBytes = 1_000_000,
            minDeviceReserveBytes = 0,
        )

    @Before
    fun start() {
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext(), spacesDir)
        vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                limits,
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
            )
        runBlocking { vault.registerParticipant(guest.participantId, "Gast", Role.GUEST, "0".repeat(64)) }
        access = testAccess(vault, spaceId, listOf(Credential(Secrets.hashHex(token), guest.participantId, guest.role)))
        server = newServer(access.live)
        port = server.startForTest()
    }

    @After
    fun stop() {
        runBlocking { server.stop() }
        database.close()
    }

    private fun newServer(authorizer: RequestAuthorizer): KtorLocalServer {
        val gates = ServerGates()
        return KtorLocalServer(
            routes = spaceRoutes(access, gates, UploadTuning(pollMillis = 1)),
            authorizer = authorizer,
            gates = gates,
            tlsIdentity = testTls(tls),
        )
    }

    private fun sha(text: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

    private fun headers(vararg extra: Pair<String, String>): List<Pair<String, String>> =
        listOf(
            "Host" to "127.0.0.1:$port",
            "Authorization" to "Bearer $token",
            "Content-Type" to "application/octet-stream",
            "X-Emberlight-Filename" to "bild.jpg",
        ) + extra

    private fun storedFiles(): Int = File(spacesDir, spaceId.value).listFiles()?.size ?: 0

    private fun chunked(
        data: ByteArray,
        chunk: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        var index = 0
        while (index < data.size) {
            val count = minOf(chunk, data.size - index)
            out.write("${count.toString(16)}\r\n".toByteArray())
            out.write(data, index, count)
            out.write("\r\n".toByteArray())
            index += count
        }
        out.write("0\r\n\r\n".toByteArray())
        return out.toByteArray()
    }

    @Test
    fun denyAllRejectsUploadWithUnauthorizedAndNoFile() {
        runBlocking { server.stop() }
        server = newServer(RequestAuthorizer.DenyAll)
        port = server.startForTest()

        val response =
            answered(
                RawHttp.sendAnsweringEarly(
                    port,
                    RawHttp.request("POST", "/api/v1/media", headers(), MediaFixtures.jpeg(300)),
                ),
            )

        assertEquals(401, response.status)
        assertEquals(0, storedFiles())
    }

    @Test
    fun chunkedUploadWithoutContentLengthIsCutAtTheLimit() {
        val body = chunked(MediaFixtures.jpeg(3_000), chunk = 500)

        val response =
            answered(
                RawHttp.sendAnsweringEarly(
                    port,
                    RawHttp.request(
                        "POST",
                        "/api/v1/media",
                        headers("Transfer-Encoding" to "chunked"),
                        body,
                    ),
                ),
            )

        // Die Meldung nennt Status und Antwortanfang, damit ein Fehlschlag im CI erklärbar bleibt.
        assertEquals("Status ${response.status}, Antwort: ${response.body.take(300)}", 413, response.status)
        assertTrue(response.body.contains("payload_too_large"))
        assertEquals(0, storedFiles())
    }

    /**
     * Großer Körper ohne erlaubte Signatur: `415` kommt nach dem Kopf, nicht nach dem Körper. Die Antwort trägt
     * `Connection: close`, danach ist die Verbindung zu, und eine neue Anfrage funktioniert.
     */
    @Test
    fun unsignedLargeBodyIsRefusedEarlyWithConnectionCloseAndServerStaysUsable() {
        val bodySize = 256L * 1024 * 1024
        val head =
            RawHttp.request(
                "POST",
                "/api/v1/media",
                headers("Content-Length" to bodySize.toString()),
            )

        val started = System.nanoTime()
        val (response, sent) = RawHttp.sendBodyAnsweringEarly(port, head, bodySize)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        assertEquals("Antwort ausgeblieben nach $elapsedMs ms", 415, response?.status)
        assertEquals("close", response?.headers?.get("connection"))
        assertTrue("Körper vollständig gesendet: $sent von $bodySize", sent < bodySize)
        assertTrue("Dauer $elapsedMs ms", elapsedMs < 5_000)
        assertEquals(0, storedFiles())

        val health =
            RawHttp.get(port, "/health", "Host" to "127.0.0.1:$port", "Authorization" to "Bearer $token")
        assertEquals(200, health.status)
    }

    /**
     * Content-Length kleiner als der gesendete Körper: Der Server liest genau Content-Length Bytes (HTTP-Rahmung, CIO).
     * Die Datei hat deshalb die angekündigte Länge und nie mehr. Die Grenze in Bytes greift zusätzlich beim Zählen.
     */
    @Test
    fun contentLengthSmallerThanTheBodyStoresAtMostTheDeclaredBytes() {
        val response =
            answered(
                RawHttp.sendAnsweringEarly(
                    port,
                    RawHttp.request(
                        "POST",
                        "/api/v1/media",
                        headers("Content-Length" to "100"),
                        // Nebenläufig gelesen (#27). Die ersten 100 Bytes sind ein vollständiges JPEG (3.1b). Ein
                        // abgeschnittenes wäre zu Recht 422 (Struktur).
                        MediaFixtures.jpeg(100) + ByteArray(2_900),
                    ),
                ),
            )

        assertEquals(201, response.status)
        assertTrue("Antwort: ${response.body}", response.body.contains("\"size\":100"))
    }

    @Test
    fun uploadWhileTheSpaceIsBeingDeletedIsAnsweredGoneAndStoresNothing() {
        runBlocking {
            database.spaces().upsert(
                SpaceEntity(
                    id = spaceId.value,
                    name = "Gelöscht",
                    colorIndex = 1,
                    coverSha256 = null,
                    lifetimePreset = "ONE_DAY",
                    lifetimeUntil = null,
                    retentionDays = 1,
                    storageLimitBytes = 1_000_000L,
                    status = "ENDED",
                    createdAt = 1L,
                    updatedAt = 1L,
                    purging = true,
                ),
            )
        }
        val body = MediaFixtures.jpeg(100)

        val response =
            answered(
                RawHttp.sendAnsweringEarly(
                    port,
                    RawHttp.request("POST", "/api/v1/media", headers("Content-Length" to body.size.toString()), body),
                ),
            )

        // Wie nach dem Ende (ADR 0014): 410 mit space_closed. Die Datei entsteht nicht.
        assertEquals(410, response.status)
        assertTrue(response.body.contains("space_closed"))
        assertEquals(0, storedFiles())
    }

    /**
     * Angekündigte Länge über der Videogrenze: `413` vor dem Speichern. Der Körper ist vollständig vorhanden, die Antwort
     * kommt trotzdem nebenläufig zum Schreiben an (siehe [RawHttp.sendAnsweringEarly]). Ohne das ginge die Antwort verloren,
     * sobald der Server schließt, bevor der Client sie liest.
     */
    @Test
    fun declaredLengthAboveTheVideoLimitIsRefusedBeforeReading() {
        val body = MediaFixtures.mp4() + ByteArray(9_000 - MediaFixtures.mp4().size)
        val response =
            answered(
                RawHttp.sendAnsweringEarly(
                    port,
                    RawHttp.request("POST", "/api/v1/media", headers("Content-Length" to "9000"), body),
                ),
            )

        assertEquals(413, response.status)
        assertTrue(response.body.contains("payload_too_large"))
        assertEquals(0, storedFiles())
    }

    @Test
    fun connectionAbortMidUploadRemovesThePartialFile() {
        val partial =
            RawHttp.request(
                "POST",
                "/api/v1/media",
                headers("Content-Length" to "5000"),
                MediaFixtures.jpeg(1_000),
            )
        RawHttp.sendAndAbort(port, partial)

        val deadline = System.currentTimeMillis() + 5_000
        while (storedFiles() != 0 && System.currentTimeMillis() < deadline) Thread.sleep(20)

        assertEquals("Teildatei nach Abbruch geblieben", 0, storedFiles())
    }

    @Test
    fun duplicateAuthorizationOnUploadIsUnauthorized() {
        val response =
            answered(
                RawHttp.sendAnsweringEarly(
                    port,
                    RawHttp.request(
                        "POST",
                        "/api/v1/media",
                        headers("Authorization" to "Bearer $token"),
                        MediaFixtures.jpeg(300),
                    ),
                ),
            )

        assertEquals(401, response.status)
        assertEquals(0, storedFiles())
    }

    /** Ein langsamer Upload, der die Mindestregeln einhält, läuft durch, auch wenn er viele Pausen macht. */
    @Test
    fun slowButSteadyUploadIsStored() {
        val body = MediaFixtures.jpeg(1_000)
        val head = RawHttp.request("POST", "/api/v1/media", headers("Content-Length" to body.size.toString()))

        TlsWire.connect(port).use { socket ->
            socket.soTimeout = 10_000
            val out = socket.getOutputStream()
            out.write(head)
            body.asList().chunked(100).forEach { part ->
                out.write(part.toByteArray())
                out.flush()
                Thread.sleep(100)
            }
            val answer = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)

            assertTrue("Antwort: $answer", answer.startsWith("HTTP/1.1 201"))
        }
    }

    /** Ein stillstehender Upload wird mit 408 beendet, die Verbindung geschlossen und die Teildatei gelöscht. */
    @Test
    fun stalledUploadIsAbortedAsIdleAndLeavesNoFile() {
        runBlocking { server.stop() }
        val gates = ServerGates()
        val tuning = UploadTuning(policy = TransferPolicy(idleNanos = TransferPolicy.seconds(1)), pollMillis = 50)
        server = KtorLocalServer(routes = spaceRoutes(access, gates, tuning), authorizer = access.live, gates = gates)
        port = server.startForTest()
        val partial =
            RawHttp.request("POST", "/api/v1/media", headers("Content-Length" to "1000"), MediaFixtures.jpeg(300))

        TlsWire.connect(port).use { socket ->
            // Die Antwort kommt nach etwa 1 s. Die Verbindung zu einem stummen Client schließt CIO erst rund 15 s danach.
            socket.soTimeout = 30_000
            socket.getOutputStream().write(partial)
            val answer = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)

            assertTrue("Antwort: $answer", answer.startsWith("HTTP/1.1 408"))
            assertTrue(answer.contains("\"reason\":\"idle\""))
        }
        assertEquals(0, storedFiles())
    }

    /** Eine Antwort ist Pflicht. Fehlt sie, schlägt der Test mit klarer Meldung fehl statt mit einem Nullzeiger. */
    private fun answered(response: RawResponse?): RawResponse =
        checkNotNull(response) { "Keine Antwort vom Server erhalten." }
}

/** Dieselben Fälle über TLS: frühe Ablehnung, Abbruch und Grenzen müssen durch die Front hindurch gelten. */
@RunWith(RobolectricTestRunner::class)
class UploadTlsSocketTest : UploadSocketTest() {
    override val tls: Boolean = true
}
