package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.client.BoundNetwork
import io.github.labushuya.emberlight.share.client.JoinClient
import io.github.labushuya.emberlight.share.client.JoinResult
import io.github.labushuya.emberlight.share.client.SpaceApiException
import io.github.labushuya.emberlight.share.client.SpaceClient
import io.github.labushuya.emberlight.share.server.TlsTestIdentity.fingerprint
import io.github.labushuya.emberlight.share.space.ChunkSource
import io.github.labushuya.emberlight.share.space.IngestResult
import io.github.labushuya.emberlight.share.space.ParticipantEntity
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.participants.ParticipantInfo
import io.github.labushuya.emberlight.share.space.participants.Secrets
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.routing.RoutingNode
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Proxy

/**
 * Beitritt mit Zulassung durch den Gastgeber (ADR 0031), Ende zu Ende mit dem Client der Gast-App. Die wichtigsten Fälle
 * gehen alle Routen des Servers durch: Ohne Zulassung gibt es keinen Weg an Inhalte, und an der Hotspot-Adresse spricht
 * der Server nur TLS (ADR 0034).
 */
@RunWith(RobolectricTestRunner::class)
class AdmissionApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private lateinit var access: SpaceAccess
    private lateinit var server: KtorLocalServer
    private lateinit var mediaId: String
    private val identity = TlsTestIdentity.default
    private val spaceId = SpaceId.generate()

    // Groß genug, dass die Übertragung beim Entfernen sicher noch läuft. Ein Video, weil Bilder begrenzt sind.
    private val content =
        MediaFixtures.ftyp("isom") + MediaFixtures.box("moov", MediaFixtures.box("free", ByteArray(8))) +
            MediaFixtures.box("mdat", ByteArray(32 shl 20))
    private var tlsPort = 0
    private val network = BoundNetwork { url -> url.openConnection(Proxy.NO_PROXY) }

    @Before
    fun start() {
        val spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext(), spacesDir)
        vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                SpaceLimits(minDeviceReserveBytes = 0),
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
            )
        runBlocking {
            // Ohne Zeile des Space gäbe es keine gespeicherte Einladung.
            database.spaces().upsert(
                SpaceEntity(
                    id = spaceId.value,
                    name = SPACE_NAME,
                    colorIndex = 1,
                    coverSha256 = null,
                    lifetimePreset = null,
                    lifetimeUntil = null,
                    retentionDays = 7,
                    storageLimitBytes = 4L shl 30,
                    status = "ACTIVE",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            vault.ensureHost("0".repeat(64))
            val host = vault.participants().single()
            var position = 0
            val source =
                object : ChunkSource {
                    override suspend fun read(
                        buffer: ByteArray,
                        offset: Int,
                        length: Int,
                    ): Int {
                        if (position >= content.size) return -1
                        val count = minOf(length, content.size - position)
                        content.copyInto(buffer, offset, position, position + count)
                        position += count
                        return count
                    }
                }
            val stored = vault.ingest(Principal(host.id, Role.HOST), "Strandbild.mp4", content.size.toLong(), source)
            mediaId = (stored as IngestResult.Created).record.id.value
            val invite = vault.ensureInvite().secret
            access =
                SpaceAccess(
                    vault = vault,
                    spaceId = spaceId,
                    spaceName = SPACE_NAME,
                    live = LiveAuthorizer(vault.credentials()),
                    uploads = ActiveUploads(),
                    invite = invite,
                )
        }
        server = newServer()
        startServer()
    }

    private fun newServer(): KtorLocalServer {
        val gates = ServerGates()
        return KtorLocalServer(
            routes = spaceRoutes(access, gates),
            authorizer = access.live,
            gates = gates,
            tlsIdentity = { identity },
            onStop = { access.joinRequests.discardOpen() },
        )
    }

    private fun startServer() {
        tlsPort = runBlocking { server.startTls(ServerConfig(subnet = Ipv4Subnet("127.0.0.1", 8))) }
    }

    @After
    fun stop() {
        runBlocking { server.stop() }
        database.close()
    }

    private fun joinClient() = JoinClient(network, "127.0.0.1", tlsPort, identity.fingerprint, pollMillis = 20)

    private fun client(token: String) = SpaceClient(network, "127.0.0.1", tlsPort, identity.fingerprint, token)

    private fun test(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) {
        runBlocking { withTimeout(TIMEOUT_MS) { block() } }
    }

    /** Startet einen Beitritt und wartet, bis die Anfrage beim Gastgeber liegt. */
    private suspend fun kotlinx.coroutines.CoroutineScope.asking(
        name: String,
        client: JoinClient = joinClient(),
    ): Deferred<JoinResult> {
        val waiting = CompletableDeferred<Unit>()
        val result = async(Dispatchers.IO) { client.join(access.inviteSecret, name) { waiting.complete(Unit) } }
        waiting.await()
        return result
    }

    private fun requestOf(name: String): PendingJoin =
        access.joinRequests.pending.value
            .single { it.name == name }

    private suspend fun kotlinx.coroutines.CoroutineScope.admitted(name: String): JoinResult.Admitted {
        val result = asking(name)
        assertEquals(AdmitResult.ADMITTED, access.admit(requestOf(name).key))
        return result.await() as JoinResult.Admitted
    }

    private suspend fun guests(): List<ParticipantInfo> = vault.participants().filter { it.role == Role.GUEST }

    @Test
    fun aGuestIsNobodyUntilTheHostAdmits() =
        test {
            val result = asking("Anna")

            assertTrue(guests().isEmpty())
            assertEquals(AdmitResult.ADMITTED, access.admit(requestOf("Anna").key))
            val admitted = result.await() as JoinResult.Admitted

            assertEquals("Anna", admitted.displayName)
            assertEquals(SPACE_NAME, client(admitted.token).space().name)
            assertEquals(listOf("Anna"), guests().map { it.displayName })
        }

    @Test
    fun noRouteGivesContentWithoutAdmission() {
        // Außerhalb von runBlocking: testApplication bringt seinen eigenen Lauf mit.
        // „/health“ meldet die Zugriffskette selbst an, nicht die Space-Routen.
        val routes = registeredRoutes() + "GET /health"
        // Jede Route des Servers steht hier. Eine neue fällt auf und muss bewusst eingeordnet werden.
        assertEquals(
            setOf(
                "POST /api/v1/join",
                "POST /api/v1/join/status",
                "POST /api/v1/join/cancel",
                "GET /api/v1/space",
                "GET /api/v1/me",
                "DELETE /api/v1/me",
                "GET /api/v1/media",
                "POST /api/v1/media",
                "GET /api/v1/media/{id}",
                "DELETE /api/v1/media/{id}",
                "GET /api/v1/media/{id}/content",
                "GET /api/v1/media/{id}/preview",
                "POST /api/v1/uploads",
                "PUT /api/v1/uploads/{id}",
                "DELETE /api/v1/uploads/{id}",
                "POST /api/v1/uploads/{id}/complete",
                "GET /health",
            ),
            routes,
        )
        test {
            // Ein Gast ist zugelassen, ein zweiter wartet.
            val anna = admitted("Anna")
            val waiting = raw("POST", "/api/v1/join", json = joinBody("Ben"), from = "127.0.0.2")
            assertEquals(202, waiting.status)
            val ticket = Regex("\"requestId\":\"([^\"]+)\"").find(waiting.body)!!.groupValues[1]
            assertEquals("""{"requestId":"$ticket"}""", waiting.body)

            val secrets = listOf(SPACE_NAME, "Anna", "Strandbild", mediaId, anna.token, access.inviteSecret)
            for (route in routes - "POST /api/v1/join" - "POST /api/v1/join/cancel") {
                val (method, template) = route.split(" ")
                val path = template.replace("{id}", mediaId)
                val body = """{"requestId":"$ticket"}""".takeIf { route == "POST /api/v1/join/status" }
                // Ohne Token, mit dem Geheimnis der Anfrage, mit der Einladung: nichts davon ist ein Zugang.
                for (bearer in listOf(null, ticket, access.inviteSecret)) {
                    val response = raw(method, path, bearer, body, from = "127.0.0.3")
                    secrets.forEach { assertTrue("$route: ${response.body}", it !in response.body) }
                    if (route == "POST /api/v1/join/status") {
                        assertEquals("""{"status":"pending"}""", response.body)
                    } else {
                        assertEquals("$route -> ${response.body}", 401, response.status)
                    }
                }
            }
        }
    }

    @Test
    fun theGuestPageAndTheWaysOfTheBrowserGuestAreGone() =
        test {
            val anna = admitted("Anna")
            for (path in GONE_PATHS) {
                val method = if (path in GONE_POSTS) "POST" else "GET"
                val concrete = path.replace("{id}", mediaId)
                // Ohne Zugang verrät der Server nicht einmal, was es gibt. Mit Zugang gibt es den Weg nicht.
                assertEquals(concrete, 401, raw(method, concrete, from = "127.0.0.3").status)
                assertEquals(concrete, 404, raw(method, concrete, anna.token).status)
            }
            // Die frühere signierte Adresse ist kein Zugang.
            val signed = "/api/v1/media/$mediaId/content?pid=x&exp=9999999999&sig=AAAA"
            assertEquals(401, raw("GET", signed, from = "127.0.0.3").status)
        }

    @Test
    fun anAskingGuestLearnsNothingAboutNamesOrTheRoom() =
        test {
            admitted("Anna")

            val sameName = raw("POST", "/api/v1/join", json = joinBody("Anna"), from = "127.0.0.2")

            assertEquals(202, sameName.status)
            assertEquals(AdmitResult.ADMITTED, access.admit(requestOf("Anna").key))
            assertEquals(listOf("Anna", "Anna 2"), guests().map { it.displayName }.sorted())
        }

    @Test
    fun aWrongInviteIsRefusedAndLeavesNoRequest() =
        test {
            val failure =
                runCatching { joinClient().join("A".repeat(43), "Anna") }.exceptionOrNull() as SpaceApiException

            assertEquals("invite_invalid", failure.code)
            assertTrue(
                access.joinRequests.pending.value
                    .isEmpty(),
            )
        }

    @Test
    fun aRejectionReachesTheGuestAndBlocksOnlyThatSender() =
        test {
            val result = asking("Anna")
            access.joinRequests.reject(requestOf("Anna").key)

            assertEquals(JoinResult.Rejected, result.await())
            assertEquals(JoinResult.Rejected, joinClient().join(access.inviteSecret, "Anna"))
            assertEquals(202, raw("POST", "/api/v1/join", json = joinBody("Ben"), from = "127.0.0.2").status)
            assertTrue(guests().isEmpty())
        }

    @Test
    fun aRemovedGuestLosesARunningDownloadAndNeedsANewAdmission() =
        test {
            val anna = admitted("Anna")
            val client = client(anna.token)
            val id = guests().single().id
            val received = ByteArrayOutputStream()
            var removed = false
            // Der erste Block ist da, dann entfernt der Gastgeber. Der Rest darf nicht mehr ankommen.
            val sink =
                object : OutputStream() {
                    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

                    override fun write(
                        buffer: ByteArray,
                        offset: Int,
                        length: Int,
                    ) {
                        received.write(buffer, offset, length)
                        if (!removed) {
                            removed = true
                            runBlocking { access.removeGuest(id, deleteUploads = false) }
                            Thread.sleep(300)
                        }
                    }
                }

            val failure = runCatching { client.download(mediaId, sink) }.exceptionOrNull()

            assertTrue("$failure nach ${received.size()} Bytes", failure is IOException)
            assertTrue(received.size() < content.size)
            val after = runCatching { client.space() }.exceptionOrNull() as SpaceApiException
            assertEquals(401, after.status)
            // Dieselbe Einladung führt nur wieder zu einer Anfrage.
            val again = asking("Anna")
            assertTrue(guests().isEmpty())
            assertNotNull(requestOf("Anna"))
            again.cancelAndJoin()
        }

    @Test
    fun anAdmittedGuestReturnsAfterAPauseWithoutAskingAndOpenRequestsAreDropped() =
        test {
            val anna = admitted("Anna")
            val ben = asking("Ben")

            server.stop()

            assertTrue(
                access.joinRequests.pending.value
                    .isEmpty(),
            )
            val outcome = ben.await()
            assertTrue("$outcome", outcome == JoinResult.ConnectionLost || outcome == JoinResult.Withdrawn)
            server = newServer()
            startServer()
            assertEquals("Anna", client(anna.token).me().displayName)
            assertTrue(
                access.joinRequests.pending.value
                    .isEmpty(),
            )
        }

    @Test
    fun aNewInviteDropsOpenRequestsAndKeepsAdmittedGuests() =
        test {
            val anna = admitted("Anna")
            val ben = asking("Ben")

            val old = access.inviteSecret
            access.rotateInvite()

            assertEquals(JoinResult.Withdrawn, ben.await())
            val refused = runCatching { joinClient().join(old, "Cleo") }.exceptionOrNull() as SpaceApiException
            assertEquals(403, refused.status)
            assertEquals("invite_invalid", refused.code)
            assertEquals("Anna", client(anna.token).me().displayName)
        }

    @Test
    fun aWithdrawnOrCancelledRequestDisappearsAtTheHost() =
        test {
            val client = joinClient()
            val anna = asking("Anna", client)
            client.withdraw()
            assertEquals(JoinResult.Withdrawn, anna.await())
            assertTrue(
                access.joinRequests.pending.value
                    .isEmpty(),
            )

            val again = asking("Anna")
            again.cancelAndJoin()
            access.joinRequests.pending.first { it.isEmpty() }
        }

    @Test
    fun aFullSpaceRefusesOnlyAtTheAdmission() =
        test {
            repeat(49) { vault.admit("Gast $it") }
            val result = asking("Anna")

            assertEquals(AdmitResult.FULL, access.admit(requestOf("Anna").key))
            assertEquals(1, access.joinRequests.pending.value.size)
            access.removeGuest(guests().first().id, deleteUploads = false)
            assertEquals(AdmitResult.ADMITTED, access.admit(requestOf("Anna").key))
            assertTrue(result.await() is JoinResult.Admitted)
        }

    @Test
    fun aGuestWhoseSpaceEndedLearnsThat() =
        test {
            server.stop()
            val gates = ServerGates()
            val ended =
                object : SpaceClosure {
                    override fun isClosed() = true

                    override fun onClosedRequest() = Unit

                    override fun endedAtMillis() = 1_000L
                }
            server =
                KtorLocalServer(
                    routes = spaceRoutes(access, gates),
                    authorizer = access.live,
                    gates = gates,
                    closure = ended,
                    tlsIdentity = { identity },
                )
            startServer()

            assertEquals(JoinResult.SpaceEnded, joinClient().join(access.inviteSecret, "Anna"))
            val answer = raw("POST", "/api/v1/join", json = joinBody("Anna"))
            assertTrue(answer.body, "endedAt" !in answer.body)
        }

    @Test
    fun aStoredAccessOfAnEarlierBrowserGuestNoLongerWorks() =
        test {
            val oldToken = Secrets.generate()
            database.participants().insert(
                ParticipantEntity(
                    id = ParticipantId.generate().value,
                    spaceId = spaceId.value,
                    displayName = "Alt",
                    nameKey = "alt",
                    role = Role.GUEST.name,
                    tokenHash = Secrets.hashHex(oldToken),
                    createdAt = 1L,
                ),
            )

            // Wie beim Start des Space aus dem gespeicherten Stand.
            access.refreshAccess()

            for (path in listOf("/api/v1/space", "/api/v1/me", "/api/v1/media/$mediaId/content")) {
                assertEquals(path, 401, raw("GET", path, oldToken).status)
            }
            assertEquals(listOf("Alt"), guests().map { it.displayName })
        }

    @Test
    fun theHotspotAddressSpeaksTlsOnly() =
        test {
            // 127.0.0.2 steht für die Adresse des Hotspots, 127.0.0.1 ist der Loopback des Handys.
            server.stop()
            server = newServer()
            val port = server.startTls(ServerConfig(subnet = Ipv4Subnet("127.0.0.2", 8)))

            // CIO bindet nur den Loopback, an der Hotspot-Adresse lauscht allein die Front.
            assertEquals(listOf("127.0.0.1"), server.innerHosts)
            val front = checkNotNull(server.front)
            assertEquals("127.0.0.2", front.boundAddress.hostAddress)
            assertEquals(port, front.port)
            val inner = checkNotNull(server.innerPort)
            assertTrue(runCatching { java.net.Socket("127.0.0.2", inner).close() }.isFailure)

            // Klartext-HTTP bekommt keine Antwort, mit und ohne Zugang.
            java.net.Socket("127.0.0.2", port).use { socket ->
                socket.soTimeout = TIMEOUT_MS.toInt()
                val request = RawHttp.request("GET", "/health", listOf("Host" to "127.0.0.2:$port"))
                socket.getOutputStream().write(request)
                socket.getOutputStream().flush()
                val answer = runCatching { socket.getInputStream().readBytes() }.getOrDefault(ByteArray(0))
                assertTrue(String(answer, Charsets.ISO_8859_1), "HTTP/" !in String(answer, Charsets.ISO_8859_1))
            }
        }

    private fun joinBody(name: String) = """{"inviteSecret":"${access.inviteSecret}","displayName":"$name"}"""

    /** Rohe Anfrage über TLS. */
    private fun raw(
        method: String,
        path: String,
        bearer: String? = null,
        json: String? = null,
        from: String = "127.0.0.1",
    ): RawReply =
        TlsWire.tls(tlsPort, identity, from).use {
            val body = json?.toByteArray() ?: ByteArray(0)
            val headers =
                buildList {
                    add("Host" to "127.0.0.1:$tlsPort")
                    if (json != null) add("Content-Type" to "application/json")
                    // Wie der Client der App: `POST` und `PUT` haben immer eine Länge, sonst lehnt die Front ab (ADR 0013).
                    if (json == null && (method == "POST" || method == "PUT")) add("Content-Length" to "0")
                    bearer?.let { token -> add("Authorization" to "Bearer $token") }
                }
            it.soTimeout = TIMEOUT_MS.toInt()
            it.getOutputStream().write(RawHttp.request(method, path, headers, body))
            it.getOutputStream().flush()
            val reader = it.getInputStream().bufferedReader()
            val status = reader.readLine().split(" ")[1].toInt()
            var length = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length", ignoreCase = true)) {
                    length =
                        line.substringAfter(':').trim().toInt()
                }
            }
            val text = CharArray(length)
            var read = 0
            while (read < length) {
                val count = reader.read(text, read, length - read)
                if (count < 0) break
                read += count
            }
            RawReply(status, String(text, 0, read))
        }

    private class RawReply(
        val status: Int,
        val body: String,
    )

    /** Alle Routen, die der Server wirklich anmeldet, als „METHODE /pfad“. Eine neue Route fällt hier von selbst hinein. */
    private fun registeredRoutes(): Set<String> {
        val found = mutableSetOf<String>()
        testApplication {
            application {
                val root = routing { spaceRoutes(access, ServerGates())() }
                collect(root, found)
            }
            startApplication()
        }
        return found
    }

    private fun collect(
        node: RoutingNode,
        found: MutableSet<String>,
    ) {
        if (node.children.isEmpty()) {
            val text = node.toString()
            val method = Regex("\\(method:([A-Z]+)\\)").find(text)?.groupValues?.get(1) ?: return
            val path = text.replace(Regex("\\([^)]*\\)"), "").replace(Regex("/+"), "/").removeSuffix("/")
            found += "$method $path"
        }
        node.children.forEach { collect(it, found) }
    }

    private companion object {
        const val SPACE_NAME = "Geheimraum-4711"

        /** Gäste-Seite, ihre Dateien und die Wege, die nur sie brauchte. */
        val GONE_POSTS =
            setOf("/api/v1/join/preview", "/api/v1/host-proof", "/api/v1/invite/rotate")
        val GONE_PATHS =
            GONE_POSTS +
                listOf(
                    "/",
                    "/guest.css",
                    "/guest.js",
                    "/guest-check.js",
                    "/guest-core.js",
                    "/guest-space.js",
                    "/guest-upload.js",
                    "/sha256.js",
                    "/formats.json",
                    "/i18n/de.json",
                    "/i18n/en.json",
                    "/api/v1/participants",
                    "/api/v1/media/{id}/view",
                    "/api/v1/media/{id}/stream",
                )
        const val TIMEOUT_MS = 30_000L
    }
}
