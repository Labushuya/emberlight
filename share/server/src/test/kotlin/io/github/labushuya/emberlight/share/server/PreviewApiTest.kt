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
import io.github.labushuya.emberlight.share.space.preview.PreviewLookup
import io.github.labushuya.emberlight.share.space.preview.PreviewRenderer
import io.github.labushuya.emberlight.share.space.preview.RenderResult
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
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
import java.io.File

/**
 * Vorschau über die Ktor-Testumgebung (Paket 3.5a-2, ADR 0019): Zustände, `404 preview_unavailable`, nur mit Token im
 * Header, kein Medien-Gate, Felder der Medienliste und der Entfernen-Fall. Der Renderer ist ein Ersatz.
 */
@RunWith(RobolectricTestRunner::class)
class PreviewApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private lateinit var access: SpaceAccess
    private lateinit var spacesDir: File
    private val spaceId = SpaceId.generate()
    private val host = Principal(ParticipantId.generate(), Role.HOST)
    private val guest = Principal(ParticipantId.generate(), Role.GUEST)
    private val gates = ServerGates()
    private val renderer = StubRenderer()

    private val limits =
        SpaceLimits(
            imageMaxBytes = 2_000,
            videoMaxBytes = 6_000,
            storageLimitBytes = 1_000_000,
            minDeviceReserveBytes = 0,
        )

    @Before
    fun setUp() {
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext<android.content.Context>(), spacesDir)
        vault =
            SpaceVault.open(
                database,
                spacesDir,
                spaceId,
                limits,
                StorageProbe { Long.MAX_VALUE / 4 },
                InviteSecretCipherFake(),
                renderer,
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
                requestLog = { },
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
        keepLocation: Boolean = false,
    ): String {
        val response =
            post("/api/v1/media") {
                header(HttpHeaders.Host, "localhost")
                header(HttpHeaders.Authorization, "Bearer $GUEST_TOKEN")
                header("X-Emberlight-Filename", name)
                if (keepLocation) header("X-Emberlight-Keep-Location", "1")
                header(HttpHeaders.ContentType, ContentType.Application.OctetStream.toString())
                setBody(bytes)
            }
        assertEquals(HttpStatusCode.Created, response.status)
        return Json
            .parseToJsonElement(response.bodyAsText())
            .jsonObject
            .getValue("id")
            .jsonPrimitive.content
    }

    private suspend fun HttpClient.authGet(
        path: String,
        token: String = GUEST_TOKEN,
    ): HttpResponse =
        get(path) {
            header(HttpHeaders.Host, "localhost")
            header(HttpHeaders.Authorization, "Bearer $token")
        }

    private suspend fun HttpClient.listItems(): Map<String, JsonObject> {
        val response = authGet("/api/v1/media")
        return Json
            .parseToJsonElement(response.bodyAsText())
            .jsonObject
            .getValue("items")
            .jsonArray
            .map { it.jsonObject }
            .associateBy { it.getValue("id").jsonPrimitive.content }
    }

    private fun mediaHeaders(response: HttpResponse) {
        assertEquals(listOf("nosniff"), response.headers.getAll("X-Content-Type-Options"))
        assertEquals(listOf("no-store"), response.headers.getAll(HttpHeaders.CacheControl))
    }

    private suspend fun errorOf(response: HttpResponse): String =
        Json
            .parseToJsonElement(response.bodyAsText())
            .jsonObject
            .getValue("error")
            .jsonPrimitive.content

    @Test
    fun previewIsUnavailableUntilItIsRenderedThenServedAsAJpegWithTheMediaHeaders() =
        testApplication {
            install()
            val id = client.upload(StubRenderer.BYTES_IN, "bild.jpg")
            val path = "/api/v1/media/$id/preview"

            val pending = client.authGet(path)
            assertEquals(HttpStatusCode.NotFound, pending.status)
            assertEquals("preview_unavailable", errorOf(pending))

            runBlocking { vault.renderPreviews(MediaId(id)) }

            val ready = client.authGet(path)
            assertEquals(HttpStatusCode.OK, ready.status)
            assertEquals(ContentType.Image.JPEG.toString(), ready.headers[HttpHeaders.ContentType])
            assertEquals("inline", ready.headers[HttpHeaders.ContentDisposition])
            assertEquals("image-320", ready.bodyAsBytes().decodeToString())
            mediaHeaders(ready)
        }

    @Test
    fun thePreviewNeedsTheTokenInTheHeader() =
        testApplication {
            install()
            val id = client.upload(StubRenderer.BYTES_IN, "bild.jpg")
            runBlocking { vault.renderPreviews(MediaId(id)) }

            val byHeader = client.authGet("/api/v1/media/$id/preview")
            assertEquals(HttpStatusCode.OK, byHeader.status)

            val byQuery =
                client.get("/api/v1/media/$id/preview?pid=${guest.participantId.value}&exp=9999999999&sig=AAAA") {
                    header(HttpHeaders.Host, "localhost")
                }
            assertEquals(HttpStatusCode.Unauthorized, byQuery.status)
        }

    @Test
    fun theListSaysWhenThePreviewIsReadyAndCarriesNoAddresses() =
        testApplication {
            install()
            val id = client.upload(StubRenderer.BYTES_IN, "bild.jpg")
            assertEquals(
                "pending",
                client
                    .listItems()
                    .getValue(id)
                    .getValue("previewState")
                    .jsonPrimitive.content,
            )

            runBlocking { vault.renderPreviews(MediaId(id)) }

            val item = client.listItems().getValue(id)
            assertEquals("ready", item.getValue("previewState").jsonPrimitive.content)
            assertTrue(item.keys.toString(), item.keys.none { it.endsWith("Url") })
            assertTrue("sig=" !in item.toString())
        }

    @Test
    fun aPreviewOfAnUnknownMediumIsNotFound() =
        testApplication {
            install()

            val response = client.authGet("/api/v1/media/${MediaId.generate().value}/preview")

            assertEquals(HttpStatusCode.NotFound, response.status)
            assertEquals("not_found", errorOf(response))
        }

    @Test
    fun previewsDoNotCountAgainstTheMediaGateWhileTheOriginalDoes() =
        testApplication {
            install()
            val id = client.upload(StubRenderer.BYTES_IN, "bild.jpg")
            runBlocking { vault.renderPreviews(MediaId(id)) }
            repeat(ServerGates.MEDIA_LIMIT) { assertTrue(gates.tryEnterMedia(ParticipantId.generate())) }

            val preview = client.authGet("/api/v1/media/$id/preview")
            val original = client.authGet("/api/v1/media/$id/content")

            assertEquals(HttpStatusCode.OK, preview.status)
            assertEquals(HttpStatusCode.ServiceUnavailable, original.status)
        }

    @Test
    fun aRemovedParticipantLosesThePreviewAtOnce() =
        testApplication {
            install()
            val id = client.upload(StubRenderer.BYTES_IN, "bild.jpg")
            runBlocking { vault.renderPreviews(MediaId(id)) }
            val path = "/api/v1/media/$id/preview"
            assertEquals(HttpStatusCode.OK, client.authGet(path).status)

            assertEquals(
                RemoveOutcome.Removed,
                runBlocking { access.removeGuest(guest.participantId, deleteUploads = false) },
            )

            assertEquals(HttpStatusCode.Unauthorized, client.authGet(path).status)
        }

    @Test
    fun aHeicDownloadStaysTheOriginalWhileTheHostGetsItsRenderedView() =
        testApplication {
            install()
            val id = client.upload(HEIC_BYTES, "foto.heic", keepLocation = true)

            runBlocking { vault.renderPreviews(MediaId(id)) }

            // Die 1600-px-Ansicht ist nur für die App des Gastgebers, die Gast-App bekommt das Original.
            assertTrue(runBlocking { vault.viewOf(MediaId(id)) } is PreviewLookup.Ready)
            val download = client.authGet("/api/v1/media/$id/content")
            assertEquals(HttpStatusCode.OK, download.status)
            assertEquals(HEIC_BYTES.toList(), download.bodyAsBytes().toList())
        }

    @Test
    fun aVideoListsItsCodecAndAPreviewAfterRendering() =
        testApplication {
            install()
            val id = client.upload(MediaFixtures.mp4(), "clip.mp4")
            assertEquals(
                "hvc1",
                client
                    .listItems()
                    .getValue(id)
                    .getValue("videoCodec")
                    .jsonPrimitive.content,
            )

            runBlocking { vault.renderPreviews(MediaId(id)) }

            val item = client.listItems().getValue(id)
            assertEquals("ready", item.getValue("previewState").jsonPrimitive.content)
            assertEquals("video-320", client.authGet("/api/v1/media/$id/preview").bodyAsBytes().decodeToString())
        }

    /** Ersatz für die Plattformdekoder: schreibt feste Bytes, Codec `hvc1` für Videos. */
    internal class StubRenderer : PreviewRenderer {
        override fun renderImage(
            source: File,
            mime: String,
            longEdge: Int,
            target: File,
        ): RenderResult = write(target, "image-$longEdge")

        override fun renderVideoFrame(
            source: File,
            longEdge: Int,
            target: File,
        ): RenderResult = write(target, "video-$longEdge")

        override fun videoCodec(source: File): String? = "hvc1"

        private fun write(
            target: File,
            text: String,
        ): RenderResult {
            target.writeBytes(text.toByteArray(Charsets.US_ASCII))
            return RenderResult.Done
        }

        companion object {
            val BYTES_IN: ByteArray = MediaFixtures.jpeg(300)
        }
    }

    private companion object {
        const val HOST_TOKEN = "tok-host-0123456789-preview"
        const val GUEST_TOKEN = "tok-guest-0123456789-preview"

        /** HEIC ohne auswertbare Standortdaten: nur mit Einwilligung annehmbar (ADR 0015). */
        val HEIC_BYTES: ByteArray = MediaFixtures.unremovableHeic()
    }
}
