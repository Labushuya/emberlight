package io.github.labushuya.emberlight.share.server

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.MediaId
import io.github.labushuya.emberlight.share.space.ParticipantId
import io.github.labushuya.emberlight.share.space.Principal
import io.github.labushuya.emberlight.share.space.Role
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceLimits
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpacesDatabase
import io.github.labushuya.emberlight.share.space.StorageProbe
import io.github.labushuya.emberlight.share.space.participants.Credential
import io.github.labushuya.emberlight.share.space.participants.RemoveOutcome
import io.github.labushuya.emberlight.share.space.participants.Secrets
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Medienrouten und Space-Auskunft über die Ktor-Testumgebung (ADR 0019): Download mit Bereichen, Entfernen, Felder der
 * Liste, Revision und Protokoll. Zugang gibt es nur mit dem Token im Header.
 */
@RunWith(RobolectricTestRunner::class)
class MediaApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private lateinit var access: SpaceAccess
    private val spaceId = SpaceId.generate()
    private val host = Principal(ParticipantId.generate(), Role.HOST)
    private val guest = Principal(ParticipantId.generate(), Role.GUEST)
    private val gates = ServerGates()
    private val logLines = mutableListOf<String>()

    private val limits =
        SpaceLimits(
            imageMaxBytes = 2_000,
            videoMaxBytes = 6_000,
            storageLimitBytes = 1_000_000,
            minDeviceReserveBytes = 0,
        )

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
            vault.registerParticipant(host.participantId, "Gastgeberin", Role.HOST, "0".repeat(64))
            vault.registerParticipant(guest.participantId, "Gast", Role.GUEST, "0".repeat(64))
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun ApplicationTestBuilder.install() {
        val credentials =
            listOf(
                Credential(Secrets.hashHex(HOST_TOKEN), host.participantId, host.role),
                Credential(Secrets.hashHex(GUEST_TOKEN), guest.participantId, guest.role),
            )
        access = testAccess(vault, spaceId, credentials, "Test-Space", limits = limits)
        val env =
            ServerEnvironment(
                authorizer = access.live,
                expectedHost = { "localhost" },
                senderAllowed = { true },
                gates = gates,
                requestLog = { logLines += it },
                closure = SpaceClosure.Open,
                debugLogging = false,
            )
        application {
            installEmberlightModule(env, routes = spaceRoutes(access, gates, UploadTuning(pollMillis = 1)))
        }
    }

    private suspend fun HttpClient.upload(
        bytes: ByteArray,
        name: String,
        token: String = GUEST_TOKEN,
    ): String {
        val response =
            post("/api/v1/media") {
                header(HttpHeaders.Host, "localhost")
                header(HttpHeaders.Authorization, "Bearer $token")
                header("X-Emberlight-Filename", name)
                header(HttpHeaders.ContentType, ContentType.Application.OctetStream.toString())
                setBody(bytes)
            }
        assertEquals(HttpStatusCode.Created, response.status)
        return json(response).getValue("id").jsonPrimitive.content
    }

    private suspend fun HttpClient.authGet(
        path: String,
        token: String = GUEST_TOKEN,
        range: String? = null,
    ): HttpResponse =
        get(path) {
            header(HttpHeaders.Host, "localhost")
            header(HttpHeaders.Authorization, "Bearer $token")
            range?.let { header(HttpHeaders.Range, it) }
        }

    private suspend fun json(response: HttpResponse): JsonObject =
        Json.parseToJsonElement(response.bodyAsText()).jsonObject

    private suspend fun HttpClient.items(token: String = GUEST_TOKEN): List<JsonObject> =
        json(authGet("/api/v1/media", token)).getValue("items").jsonArray.map { it.jsonObject }

    @Test
    fun downloadIsAnAttachmentAndNeverCachedOrSniffed() =
        testApplication {
            install()
            val id = client.upload(MediaFixtures.jpeg(300), "urlaub.jpg")

            val response = client.authGet("/api/v1/media/$id/content")

            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(response.headers[HttpHeaders.ContentDisposition].orEmpty().startsWith("attachment"))
            assertEquals(listOf("nosniff"), response.headers.getAll("X-Content-Type-Options"))
            assertEquals(listOf("no-store"), response.headers.getAll(HttpHeaders.CacheControl))
            assertEquals(300, response.bodyAsBytes().size)
        }

    @Test
    fun videoRangesArriveAndSeveralPartsAreRefused() =
        testApplication {
            install()
            val id = client.upload(MediaFixtures.mp4(), "clip.mp4")

            val partial = client.authGet("/api/v1/media/$id/content", range = "bytes=0-3")
            assertEquals(HttpStatusCode.PartialContent, partial.status)
            assertEquals(4, partial.bodyAsBytes().size)

            val several = client.authGet("/api/v1/media/$id/content", range = "bytes=0-1,3-4")
            assertEquals(HttpStatusCode.RequestedRangeNotSatisfiable, several.status)
            assertTrue(several.headers[HttpHeaders.ContentRange].orEmpty().startsWith("bytes */"))
            assertFalse(several.bodyAsText().contains("multipart"))
        }

    @Test
    fun aRemovedParticipantLosesAccessAtOnce() =
        testApplication {
            install()
            val id = client.upload(MediaFixtures.jpeg(300), "bild.jpg")
            assertEquals(HttpStatusCode.OK, client.authGet("/api/v1/media/$id/content").status)

            assertEquals(
                RemoveOutcome.Removed,
                runBlocking { access.removeGuest(guest.participantId, deleteUploads = false) },
            )

            assertEquals(HttpStatusCode.Unauthorized, client.authGet("/api/v1/media/$id/content").status)
        }

    @Test
    fun logLinesNeverContainTheQueryOrTheToken() =
        testApplication {
            install()
            val id = client.upload(MediaFixtures.jpeg(300), "bild.jpg")

            client.authGet("/api/v1/media/$id/content?geheim=1234")

            val joined = logLines.joinToString("\n")
            assertTrue(joined.contains("route=/api/v1/media/{id}/content"))
            assertFalse(joined.contains("geheim"))
            assertFalse(joined.contains(GUEST_TOKEN))
            assertFalse(joined.contains(id))
        }

    @Test
    fun mineIsTrueOnlyForTheUploader() =
        testApplication {
            install()
            client.upload(MediaFixtures.jpeg(300), "bild.jpg")

            assertTrue(
                client
                    .items()
                    .single()
                    .getValue("mine")
                    .jsonPrimitive.boolean,
            )
            assertFalse(
                client
                    .items(HOST_TOKEN)
                    .single()
                    .getValue("mine")
                    .jsonPrimitive.boolean,
            )
        }

    @Test
    fun itemsCarryThePreviewFieldsAndStayPendingUntilAWorkerRendersThem() =
        testApplication {
            install()
            val imageId = client.upload(MediaFixtures.jpeg(300), "bild.jpg")
            client.upload(MediaFixtures.mp4(), "clip.mp4")

            val items = client.items()
            assertEquals(2, items.size)
            items.forEach {
                assertEquals("pending", it.getValue("previewState").jsonPrimitive.content)
                assertTrue("videoCodec fehlt", it.containsKey("videoCodec"))
                assertTrue(it.keys.toString(), it.keys.none { key -> key.endsWith("Url") })
            }

            val single = client.authGet("/api/v1/media/$imageId")
            assertEquals(HttpStatusCode.OK, single.status)
            assertEquals("pending", json(single).getValue("previewState").jsonPrimitive.content)
        }

    @Test
    fun singleItemRouteNeedsTheHeaderAndAnswersNotFoundForUnknownIds() =
        testApplication {
            install()
            val id = client.upload(MediaFixtures.jpeg(300), "bild.jpg")

            val without = client.get("/api/v1/media/$id") { header(HttpHeaders.Host, "localhost") }
            assertEquals(HttpStatusCode.Unauthorized, without.status)

            val with = client.authGet("/api/v1/media/$id")
            assertEquals(HttpStatusCode.OK, with.status)
            assertEquals(id, json(with).getValue("id").jsonPrimitive.content)

            val unknown = client.authGet("/api/v1/media/mediaZZZZZZZZZZZZZZZZZZZZ")
            assertEquals(HttpStatusCode.NotFound, unknown.status)
        }

    @Test
    fun spaceInfoCarriesRevisionLimitsAndNoEndWithoutOne() =
        testApplication {
            install()
            val before = json(client.authGet("/api/v1/space"))
            client.upload(MediaFixtures.jpeg(300), "bild.jpg")

            val after = json(client.authGet("/api/v1/space"))
            val revisionBefore = before.getValue("revision").jsonPrimitive.long
            assertTrue(after.getValue("revision").jsonPrimitive.long > revisionBefore)
            assertEquals(JsonNull, after.getValue("remainingSeconds"))
            assertEquals(JsonNull, after.getValue("endsAt"))
            val answered = after.getValue("limits").jsonObject
            assertEquals(2_000L, answered.getValue("imageMaxBytes").jsonPrimitive.long)
            assertEquals(6_000L, answered.getValue("videoMaxBytes").jsonPrimitive.long)
        }

    @Test
    fun aPreviewThatSettlesRaisesTheRevisionOnceWithoutANewUpload() =
        testApplication {
            install()

            suspend fun revision(): Long = json(client.authGet("/api/v1/space")).getValue("revision").jsonPrimitive.long
            val id = client.upload(MediaFixtures.jpeg(300), "bild.jpg")
            val afterUpload = revision()

            // Der Worker beendet die Vorschau: READY oder FAILED. Die Gast-App soll die Liste neu laden.
            vault.renderPreviews(MediaId(id))
            val settled = vault.entry(MediaId(id))?.previewState
            assertTrue("Vorschau sollte beendet sein, war $settled", settled == "READY" || settled == "FAILED")
            val afterSettled = revision()
            assertTrue(afterSettled > afterUpload)

            // Kein Wechsel mehr, also keine weitere Erhöhung.
            vault.renderPreviews(MediaId(id))
            assertEquals(afterSettled, revision())
        }

    private companion object {
        const val HOST_TOKEN = "tok-host-0123456789-media"
        const val GUEST_TOKEN = "tok-guest-0123456789-media"
    }

    @Test
    fun itemsSayWhetherTheHostUploadedThem() =
        testApplication {
            install()
            client.upload(MediaFixtures.jpeg(301), "host.jpg", HOST_TOKEN)
            client.upload(MediaFixtures.jpeg(300), "gast.jpg")

            val flags =
                client.items().associate {
                    it.getValue("name").jsonPrimitive.content to it.getValue("fromHost").jsonPrimitive.boolean
                }

            assertEquals(mapOf("host.jpg" to true, "gast.jpg" to false), flags)
        }
}
