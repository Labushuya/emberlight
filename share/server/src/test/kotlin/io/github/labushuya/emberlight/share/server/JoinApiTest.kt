package io.github.labushuya.emberlight.share.server

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.SpaceEntity
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.participants.ParticipantRoster
import io.github.labushuya.emberlight.share.space.participants.RemoveOutcome
import io.github.labushuya.emberlight.share.space.participants.Secrets
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/**
 * Beitritt mit Zulassung, `/me` und Entfernen über die Ktor-Testumgebung mit echter Datenbank (ADR 0018, ADR 0031). Die
 * Drosselung läuft mit fester Uhr, keine echten Wartezeiten.
 */
@RunWith(RobolectricTestRunner::class)
class JoinApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var spacesDir: File
    private lateinit var access: SpaceAccess
    private val spaceId = SpaceId.generate()
    private val hostToken = "tok-host-0123456789-abcdef-host"
    private var clock = 0L
    private val limiter = JoinLimiter(nowMillis = { clock })
    private val gates = ServerGates()

    @Before
    fun setUp() {
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext<Context>(), spacesDir)
        val vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                LIMITS,
                StorageProbe {
                    Long.MAX_VALUE / 4
                },
                InviteSecretCipherFake(),
            )
        val invite =
            runBlocking {
                database.spaces().upsert(
                    SpaceEntity(
                        id = spaceId.value,
                        name = "Test",
                        colorIndex = 1,
                        coverSha256 = null,
                        lifetimePreset = null,
                        lifetimeUntil = null,
                        retentionDays = 7,
                        storageLimitBytes = LIMITS.storageLimitBytes,
                        status = "ACTIVE",
                        createdAt = 1L,
                        updatedAt = 1L,
                    ),
                )
                vault.ensureHost(Secrets.hashHex(hostToken))
                vault.ensureInvite().secret
            }
        access =
            SpaceAccess(
                vault = vault,
                spaceId = spaceId,
                spaceName = "Test-Space",
                live = LiveAuthorizer(runBlocking { vault.credentials() }),
                uploads = ActiveUploads(),
                invite = invite,
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun ApplicationTestBuilder.install() {
        application {
            installEmberlightModule(
                ServerEnvironment(
                    authorizer = access.live,
                    expectedHost = { "localhost" },
                    senderAllowed = { true },
                    gates = gates,
                    requestLog = {},
                    debugLogging = false,
                    closure = SpaceClosure.Open,
                    joinLimiter = limiter,
                ),
                routes = spaceRoutes(access, gates, UploadTuning(pollMillis = 1)),
            )
        }
    }

    private suspend fun HttpClient.join(
        secret: String,
        name: String,
    ): HttpResponse =
        post("/api/v1/join") {
            header(HttpHeaders.Host, "localhost")
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("inviteSecret", secret)
                    put("displayName", name)
                }.toString(),
            )
        }

    private suspend fun HttpClient.api(
        method: String,
        path: String,
        token: String,
    ): HttpResponse {
        val builder: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {
            header(HttpHeaders.Host, "localhost")
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        return when (method) {
            "GET" -> get(path, builder)
            "DELETE" -> delete(path, builder)
            "POST" -> post(path, builder)
            else -> error("Methode $method")
        }
    }

    private suspend fun json(response: HttpResponse): JsonObject =
        Json.parseToJsonElement(response.bodyAsText()).jsonObject

    /** Fragt an, lässt als Gastgeber zu und liefert die Antwort, die der Gast abholt. */
    private suspend fun HttpClient.joinOk(name: String): JsonObject {
        val asked = join(currentInvite(), name)
        assertEquals(HttpStatusCode.Accepted, asked.status)
        val ticket = json(asked).getValue("requestId").jsonPrimitive.content
        val request =
            access.joinRequests.pending.value
                .single { it.name == name }
        assertEquals(AdmitResult.ADMITTED, access.admit(request.key))
        val answer =
            post("/api/v1/join/status") {
                header(HttpHeaders.Host, "localhost")
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("requestId", ticket) }.toString())
            }
        assertEquals(HttpStatusCode.Created, answer.status)
        return json(answer)
    }

    private fun currentInvite(): String = access.inviteSecret

    @Test
    fun correctInviteJoinsAndTheReturnedTokenAuthenticates() =
        testApplication {
            install()

            val body = client.joinOk("Anna")

            assertEquals("Anna", body.getValue("displayName").jsonPrimitive.content)
            assertEquals(spaceId.value, body.getValue("spaceId").jsonPrimitive.content)
            val token = body.getValue("token").jsonPrimitive.content
            assertTrue(Secrets.isWellFormed(token))

            val me = client.api("GET", "/api/v1/me", token)
            assertEquals(HttpStatusCode.OK, me.status)
            assertEquals("Anna", json(me).getValue("displayName").jsonPrimitive.content)
            assertEquals("GUEST", json(me).getValue("role").jsonPrimitive.content)
        }

    @Test
    fun joinRequiresJsonContentType() =
        testApplication {
            install()

            val response =
                client.post("/api/v1/join") {
                    header(HttpHeaders.Host, "localhost")
                    contentType(ContentType.Text.Plain)
                    setBody("""{"inviteSecret":"${currentInvite()}","displayName":"Anna"}""")
                }

            assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
            assertEquals("unsupported_media_type", json(response).getValue("error").jsonPrimitive.content)
        }

    @Test
    fun wrongInviteIsForbiddenAndTenFailuresBlockTheAddressUntilTheWindowPasses() =
        testApplication {
            install()

            repeat(JoinLimiter.PER_ADDRESS) {
                val response = client.join(Secrets.generate(), "Anna")
                assertEquals(HttpStatusCode.Forbidden, response.status)
                assertEquals("invite_invalid", json(response).getValue("error").jsonPrimitive.content)
            }
            val blocked = client.join(currentInvite(), "Anna")
            assertEquals(HttpStatusCode.TooManyRequests, blocked.status)
            assertEquals("rate_limited", json(blocked).getValue("error").jsonPrimitive.content)
            assertTrue(blocked.headers[HttpHeaders.RetryAfter]!!.toLong() > 0)

            clock = JoinLimiter.WINDOW_MILLIS
            assertEquals(HttpStatusCode.Accepted, client.join(currentInvite(), "Anna").status)
        }

    @Test
    fun invalidNameIsRefusedWithAReason() =
        testApplication {
            install()

            val empty = client.join(currentInvite(), "   ")
            assertEquals(HttpStatusCode.UnprocessableEntity, empty.status)
            assertEquals("empty", json(empty).getValue("reason").jsonPrimitive.content)

            val bidi = client.join(currentInvite(), "Anna‮")
            assertEquals("forbidden_character", json(bidi).getValue("reason").jsonPrimitive.content)
        }

    @Test
    fun markupInANameIsRefusedAndNothingIsStored() =
        testApplication {
            install()

            val response = client.join(currentInvite(), "<img src=x onerror=alert(1)>")

            assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
            assertEquals(1, runBlocking { access.vault.participants() }.size)
        }

    @Test
    fun aTakenNameGetsANumberAtTheAdmissionAndKeepsTheFirstGuest() =
        testApplication {
            install()
            client.joinOk("Anna")

            client.joinOk("ANNA")

            val names = runBlocking { access.vault.participants() }.map { it.displayName }
            assertTrue(names.toString(), "Anna" in names && "ANNA 2" in names)
        }

    @Test
    fun rotatingTheInviteInvalidatesTheOldCodeAndKeepsJoinedGuests() =
        testApplication {
            install()
            val oldInvite = currentInvite()
            val annaToken =
                client
                    .joinOk("Anna")
                    .getValue("token")
                    .jsonPrimitive.content

            runBlocking { access.rotateInvite() }

            assertEquals(HttpStatusCode.Forbidden, client.join(oldInvite, "Ben").status)
            assertEquals(HttpStatusCode.Accepted, client.join(currentInvite(), "Ben").status)
            assertEquals(HttpStatusCode.OK, client.api("GET", "/api/v1/me", annaToken).status)
        }

    @Test
    fun participantsAndInviteCannotBeManagedOverTheNetwork() =
        testApplication {
            install()
            val guest =
                client
                    .joinOk("Anna")
                    .getValue("token")
                    .jsonPrimitive.content

            for (token in listOf(guest, hostToken)) {
                assertEquals(HttpStatusCode.NotFound, client.api("GET", "/api/v1/participants", token).status)
                assertEquals(HttpStatusCode.NotFound, client.api("POST", "/api/v1/invite/rotate", token).status)
            }
        }

    @Test
    fun theGuestLeavesWithDeleteMe() =
        testApplication {
            install()
            val guest =
                client
                    .joinOk("Anna")
                    .getValue("token")
                    .jsonPrimitive.content
            assertEquals(2, runBlocking { access.vault.participants() }.size)

            assertEquals(HttpStatusCode.NoContent, client.api("DELETE", "/api/v1/me", guest).status)
            assertEquals(HttpStatusCode.Unauthorized, client.api("GET", "/api/v1/me", guest).status)
            assertEquals(1, runBlocking { access.vault.participants() }.size)
        }

    @Test
    fun hostCannotLeaveOrBeRemoved() =
        testApplication {
            install()
            val hostId = runBlocking { access.vault.credentials() }.single { it.role.name == "HOST" }.participantId

            assertEquals(HttpStatusCode.Forbidden, client.api("DELETE", "/api/v1/me", hostToken).status)
            assertEquals(
                RemoveOutcome.HostCannotBeRemoved,
                runBlocking { access.removeGuest(hostId, deleteUploads = false) },
            )
        }

    /** Lädt als [token] ein Bild hoch. */
    private suspend fun HttpClient.upload(token: String): HttpResponse =
        post("/api/v1/media") {
            header(HttpHeaders.Host, "localhost")
            header(HttpHeaders.Authorization, "Bearer $token")
            header("X-Emberlight-Filename", "bild.jpg")
            contentType(ContentType.Application.OctetStream)
            setBody(MediaFixtures.jpeg(300))
        }

    private fun guestId(joined: JsonObject) =
        checkNotNull(ParticipantId.parse(joined.getValue("participantId").jsonPrimitive.content))

    @Test
    fun removingAGuestKeepsItsUploadsMarkedAsRemoved() =
        testApplication {
            install()
            val guest = client.joinOk("Anna")
            val token = guest.getValue("token").jsonPrimitive.content
            assertEquals(HttpStatusCode.Created, client.upload(token).status)

            val removed = runBlocking { access.removeGuest(guestId(guest), deleteUploads = false) }

            assertEquals(RemoveOutcome.Removed, removed)
            val items = json(client.api("GET", "/api/v1/media", hostToken)).getValue("items").jsonArray
            assertEquals(1, items.size)
            assertEquals(
                "true",
                items
                    .single()
                    .jsonObject
                    .getValue("uploaderRemoved")
                    .toString(),
            )
            assertEquals(HttpStatusCode.Unauthorized, client.api("GET", "/api/v1/me", token).status)
        }

    @Test
    fun removingAGuestWithUploadsDeletesThemToo() =
        testApplication {
            install()
            val guest = client.joinOk("Anna")
            client.upload(guest.getValue("token").jsonPrimitive.content)

            runBlocking { access.removeGuest(guestId(guest), deleteUploads = true) }

            assertEquals(0, json(client.api("GET", "/api/v1/media", hostToken)).getValue("items").jsonArray.size)
        }

    @Test
    fun aFileErrorWhileRemovingStillRaisesTheRevision() =
        testApplication {
            install()
            val guest = client.joinOk("Anna")
            val token = guest.getValue("token").jsonPrimitive.content
            assertEquals(HttpStatusCode.Created, client.upload(token).status)
            // Ein nicht leerer Ordner an der Stelle der Mediendatei lässt das Löschen mit einer IOException scheitern.
            val stored = spacesDir.walk().single { it.isFile && it.name.matches(Regex("[0-9a-f]{64}")) }
            assertTrue(stored.renameTo(File(folder.root, "beiseite")))
            assertTrue(File(stored, "rest").apply { parentFile?.mkdirs() }.createNewFile())
            val before = access.revision

            val failure = runCatching { access.removeGuest(guestId(guest), deleteUploads = true) }.exceptionOrNull()

            assertTrue(failure.toString(), failure is IOException)
            assertTrue("Revision ${access.revision} statt über $before", access.revision > before)
            assertEquals(HttpStatusCode.Unauthorized, client.api("GET", "/api/v1/me", token).status)
        }

    @Test
    fun aFullSpaceRefusesTheFiftyFirstParticipant() =
        testApplication {
            install()
            runBlocking { repeat(ParticipantRoster.MAX_PARTICIPANTS - 1) { access.vault.admit("Gast ${it + 1}") } }
            assertEquals(HttpStatusCode.Accepted, client.join(currentInvite(), "Überzählig").status)

            val request =
                access.joinRequests.pending.value
                    .single()

            assertEquals(AdmitResult.FULL, runBlocking { access.admit(request.key) })
            assertEquals(ParticipantRoster.MAX_PARTICIPANTS, runBlocking { access.vault.participants() }.size)
        }

    @Test
    fun malformedBodyIsBadRequest() =
        testApplication {
            install()

            val response =
                client.post("/api/v1/join") {
                    header(HttpHeaders.Host, "localhost")
                    contentType(ContentType.Application.Json)
                    setBody("""{"displayName":"Anna"}""")
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
        }

    @Test
    fun wrongInvitesShareTheLimitWithEveryJoinRoute() =
        testApplication {
            install()
            repeat(JoinLimiter.PER_ADDRESS) { client.join(Secrets.generate(), "Anna") }

            val status =
                client.post("/api/v1/join/status") {
                    header(HttpHeaders.Host, "localhost")
                    contentType(ContentType.Application.Json)
                    setBody("""{"requestId":"x"}""")
                }

            assertEquals(HttpStatusCode.TooManyRequests, status.status)
        }

    private companion object {
        val LIMITS =
            SpaceLimits(
                imageMaxBytes = 2_000,
                videoMaxBytes = 6_000,
                storageLimitBytes = 1_000_000,
                minDeviceReserveBytes = 0,
            )
    }
}
