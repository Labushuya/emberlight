package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.participants.Credential
import io.github.labushuya.emberlight.share.space.participants.Secrets
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.zip.CRC32

/**
 * Routen für das Senden in Stücken (ADR 0026): Zugriff, falsche und doppelte Stücke, Grenzen, fremde Teilnehmer und
 * dieselben Prüfungen wie beim Upload in einem Stück.
 */
@RunWith(RobolectricTestRunner::class)
class ChunkedUploadApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private val spaceId = SpaceId.generate()
    private val guest = Principal(ParticipantId.generate(), Role.GUEST)
    private val otherGuest = Principal(ParticipantId.generate(), Role.GUEST)
    private val tokens = mapOf("tok-guest-0123456789" to guest, "tok-other-0123456789" to otherGuest)
    private val gates = ServerGates()

    private val limits =
        SpaceLimits(
            imageMaxBytes = 2_000,
            videoMaxBytes = 6_000,
            storageLimitBytes = 1_000_000,
            minDeviceReserveBytes = 0,
        )
    private val image = MediaFixtures.jpeg(1_500)
    private val token = "tok-guest-0123456789"

    @Before
    fun setUp() {
        val spacesDir = folder.newFolder("spaces")
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = SpacesDatabase.open(context, spacesDir)
        vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                limits,
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
            )
        runBlocking {
            vault.registerParticipant(guest.participantId, "Gast", Role.GUEST, "0".repeat(64))
            vault.registerParticipant(otherGuest.participantId, "Anderer Gast", Role.GUEST, "1".repeat(64))
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun ApplicationTestBuilder.install() {
        val credentials =
            tokens.map { (token, principal) ->
                Credential(Secrets.hashHex(token), principal.participantId, principal.role)
            }
        val access = testAccess(vault, spaceId, credentials, "Test-Space")
        application {
            installEmberlightModule(
                ServerEnvironment(
                    authorizer = access.live,
                    expectedHost = { "localhost" },
                    senderAllowed = { true },
                    gates = gates,
                    requestLog = {},
                    closure = SpaceClosure.Open,
                    debugLogging = false,
                ),
                routes = spaceRoutes(access, gates, UploadTuning(pollMillis = 1)),
            )
        }
    }

    private fun io.ktor.client.request.HttpRequestBuilder.auth(token: String) {
        header(HttpHeaders.Host, "localhost")
        header(HttpHeaders.Authorization, "Bearer $token")
    }

    private suspend fun HttpClient.postJson(
        path: String,
        body: String,
        who: String = token,
    ): HttpResponse =
        post(path) {
            auth(who)
            header(HttpHeaders.ContentType, "application/json")
            setBody(body)
        }

    private suspend fun HttpClient.begin(
        size: Int = image.size,
        who: String = token,
    ): HttpResponse =
        postJson("/api/v1/uploads", """{"name":"bild.jpg","size":$size,"fingerprint":"00000000-00000001"}""", who)

    private suspend fun HttpClient.chunk(
        id: String,
        offset: Int,
        bytes: ByteArray,
        who: String = token,
    ): HttpResponse =
        put("/api/v1/uploads/$id?offset=$offset") {
            auth(who)
            header(HttpHeaders.ContentType, "application/octet-stream")
            setBody(bytes)
        }

    private suspend fun HttpClient.complete(
        id: String,
        bytes: ByteArray = image,
        who: String = token,
    ): HttpResponse {
        val crc = CRC32().apply { update(bytes) }.value
        return postJson("/api/v1/uploads/$id/complete", """{"crc32":"%08x","keepLocation":true}""".format(crc), who)
    }

    private suspend fun json(response: HttpResponse) = Json.parseToJsonElement(response.bodyAsText()).jsonObject

    private suspend fun value(
        response: HttpResponse,
        key: String,
    ): String = json(response).getValue(key).jsonPrimitive.content

    @Test
    fun beginChunksCompleteStoresTheFile() =
        testApplication {
            install()

            val id = value(client.begin(), "uploadId")
            assertEquals("700", value(client.chunk(id, 0, image.copyOfRange(0, 700)), "offset"))
            assertEquals("700", value(client.begin(), "offset"))
            client.chunk(id, 700, image.copyOfRange(700, image.size))
            val done = client.complete(id)

            assertEquals(HttpStatusCode.Created, done.status)
            assertEquals(image.size.toString(), value(done, "size"))
        }

    @Test
    fun everyRouteNeedsAToken() =
        testApplication {
            install()
            val id = value(client.begin(), "uploadId")

            assertEquals(HttpStatusCode.Unauthorized, client.begin(who = "falsch").status)
            assertEquals(HttpStatusCode.Unauthorized, client.chunk(id, 0, image, "falsch").status)
            assertEquals(HttpStatusCode.Unauthorized, client.complete(id, who = "falsch").status)
            val gone =
                client.delete("/api/v1/uploads/$id") {
                    auth("falsch")
                }
            assertEquals(HttpStatusCode.Unauthorized, gone.status)
        }

    @Test
    fun aForeignUploadDoesNotExist() =
        testApplication {
            install()
            val id = value(client.begin(), "uploadId")
            val other = "tok-other-0123456789"

            assertEquals(HttpStatusCode.NotFound, client.chunk(id, 0, image, other).status)
            assertEquals(HttpStatusCode.NotFound, client.complete(id, who = other).status)
            assertEquals(HttpStatusCode.NotFound, client.delete("/api/v1/uploads/$id") { auth(other) }.status)
            assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/uploads/$id") { auth(token) }.status)
        }

    @Test
    fun aRepeatedOrMisplacedChunkGetsTheRightOffset() =
        testApplication {
            install()
            val id = value(client.begin(), "uploadId")
            client.chunk(id, 0, image.copyOfRange(0, 700))

            val repeated = client.chunk(id, 0, image.copyOfRange(0, 700))

            assertEquals(HttpStatusCode.Conflict, repeated.status)
            assertEquals("wrong_offset", value(repeated, "error"))
            assertEquals("700", value(repeated, "offset"))
        }

    @Test
    fun badRequestsAreRefused() =
        testApplication {
            install()
            val id = value(client.begin(), "uploadId")

            assertEquals(HttpStatusCode.BadRequest, client.begin(size = 0).status)
            assertEquals(HttpStatusCode.PayloadTooLarge, client.begin(size = 6_001).status)
            assertEquals(HttpStatusCode.BadRequest, client.chunk(id, -1, image).status)
            // Über das angekündigte Ende hinaus.
            assertEquals(HttpStatusCode.BadRequest, client.chunk(id, 0, ByteArray(image.size + 1)).status)
            val typed =
                client.put("/api/v1/uploads/$id?offset=0") {
                    auth(token)
                    header(HttpHeaders.ContentType, "text/plain")
                    setBody("x")
                }
            assertEquals(HttpStatusCode.UnsupportedMediaType, typed.status)
            assertEquals(HttpStatusCode.Conflict, client.complete(id).status)
        }

    @Test
    fun aWrongChecksumIsReportedAndThePartialIsGone() =
        testApplication {
            install()
            val id = value(client.begin(), "uploadId")
            client.chunk(id, 0, image)

            val wrong = client.complete(id, bytes = ByteArray(3))

            assertEquals(HttpStatusCode.UnprocessableEntity, wrong.status)
            assertEquals("checksum_mismatch", value(wrong, "error"))
            assertEquals(HttpStatusCode.NotFound, client.complete(id).status)
        }

    @Test
    fun aLocationThatCannotBeRemovedNeedsConsentButNoSecondTransfer() =
        testApplication {
            install()
            val heic = MediaFixtures.unremovableHeic()
            val id = value(client.begin(size = heic.size), "uploadId")
            client.chunk(id, 0, heic)
            val crc = "%08x".format(CRC32().apply { update(heic) }.value)

            val asked = client.postJson("/api/v1/uploads/$id/complete", """{"crc32":"$crc"}""")
            val agreed = client.postJson("/api/v1/uploads/$id/complete", """{"crc32":"$crc","keepLocation":true}""")

            assertEquals(HttpStatusCode.UnprocessableEntity, asked.status)
            assertEquals("location_not_removable", value(asked, "error"))
            assertEquals(HttpStatusCode.Created, agreed.status)
            assertEquals("true", value(agreed, "locationKept"))
        }

    @Test
    fun chunksShareTheUploadSlotsOfTheParticipant() =
        testApplication {
            install()
            val id = value(client.begin(), "uploadId")
            repeat(ServerGates.UPLOADS_PER_PARTICIPANT) { assertTrue(gates.tryEnterUpload(guest.participantId)) }

            assertEquals(HttpStatusCode.TooManyRequests, client.chunk(id, 0, image).status)
        }
}
