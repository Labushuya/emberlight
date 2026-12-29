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
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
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
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Nachweis des Gastgebers (ADR 0027): HMAC über Adresse, Teilnehmer und Zufallszahl, ohne Schlüssel erreichbar. */
@RunWith(RobolectricTestRunner::class)
class HostProofApiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var vault: SpaceVault
    private val spaceId = SpaceId.generate()
    private val guest = Principal(ParticipantId.generate(), Role.GUEST)
    private val otherGuest = Principal(ParticipantId.generate(), Role.GUEST)
    private val tokens = mapOf("tok-guest-0123456789" to guest, "tok-other-0123456789" to otherGuest)
    private val gates = ServerGates()
    private val closure = FlagClosure()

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
                    closure = closure,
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

    private val nonce = "0123456789abcdef".repeat(2)

    private suspend fun HttpClient.proof(
        participant: String = guest.participantId.value,
        challenge: String = nonce,
    ): HttpResponse =
        post("/api/v1/host-proof") {
            header(HttpHeaders.Host, "localhost")
            header(HttpHeaders.ContentType, "application/json")
            setBody("""{"participantId":"$participant","nonce":"$challenge"}""")
        }

    /** Unabhängig nachgerechnet: Schlüssel ist der SHA-256 des Tokens, hier der in der Datenbank gespeicherte Hash. */
    private fun expected(storedHash: String): String {
        val key = storedHash.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        val message = "emberlight-host-proof/1\nlocalhost\n${guest.participantId.value}\n$nonce"
        return mac.doFinal(message.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    @Test
    fun theProofNeedsNoTokenAndCarriesNeitherTokenNorHash() =
        testApplication {
            install()

            val response = client.proof()

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("""{"proof":"${expected("0".repeat(64))}"}""", response.bodyAsText())
        }

    @Test
    fun unknownParticipantsAndBadInputGetNoProof() =
        testApplication {
            install()

            assertEquals(HttpStatusCode.NotFound, client.proof(ParticipantId.generate().value).status)
            assertEquals(HttpStatusCode.BadRequest, client.proof(challenge = "kurz").status)
            assertEquals(HttpStatusCode.BadRequest, client.proof(participant = "x").status)
        }

    @Test
    fun aRemovedGuestStillRecognisesTheHostAndSoDoesEveryoneAfterTheEnd() =
        testApplication {
            install()
            runBlocking { vault.removeParticipant(guest.participantId, deleteUploads = false) }
            closure.markClosed()

            assertEquals(HttpStatusCode.OK, client.proof().status)
        }

    @Test
    fun aThrottledJoinDoesNotCutOffTheProof() =
        testApplication {
            install()
            val wrong = """{"inviteSecret":"falsch","displayName":"Anna"}"""
            repeat(JoinLimiter.PER_ADDRESS) { client.postJson("/api/v1/join", wrong) }
            assertEquals(HttpStatusCode.TooManyRequests, client.postJson("/api/v1/join", wrong).status)

            assertEquals(HttpStatusCode.OK, client.proof().status)
        }

    @Test
    fun theProofDoesNotNeedOneOfTheRequestSlots() =
        testApplication {
            install()
            repeat(ServerGates.REQUEST_LIMIT) { assertTrue(gates.tryEnterRequest()) }

            assertEquals(HttpStatusCode.OK, client.proof().status)
        }

    @Test
    fun theProofTakesOnlyASmallBody() =
        testApplication {
            install()

            val response = client.proof(challenge = "0".repeat(300))

            assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        }
}
