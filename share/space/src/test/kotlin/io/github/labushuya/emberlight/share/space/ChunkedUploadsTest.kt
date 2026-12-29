package io.github.labushuya.emberlight.share.space

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.participants.FakeInviteSecretCipher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

/** Senden in Stücken: Fortsetzen, Neustart, Besitzer, Offsets, Grenzen, Reservierung, Verfall (ADR 0026). */
@RunWith(RobolectricTestRunner::class)
class ChunkedUploadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SpacesDatabase
    private lateinit var spacesDir: File
    private var now = System.currentTimeMillis()
    private var freeBytes = Long.MAX_VALUE / 4

    /** Läuft bei jedem Zugriff der Vault auf die Uhr. Tests halten damit eine Stelle mitten im Anlegen an. */
    private var onClock: () -> Unit = {}
    private val guest = Principal(ParticipantId.generate(), Role.GUEST)
    private val other = Principal(ParticipantId.generate(), Role.GUEST)
    private val space = SpaceId.generate()
    private val limits =
        SpaceLimits(
            imageMaxBytes = 1_000,
            videoMaxBytes = 5_000,
            storageLimitBytes = 12_000,
            minDeviceReserveBytes = 0,
        )
    private val image = MediaFixtures.jpeg(900)

    @Before
    fun setUp() {
        spacesDir = folder.newFolder("spaces")
        database = SpacesDatabase.open(ApplicationProvider.getApplicationContext<android.content.Context>(), spacesDir)
        runBlocking {
            vault().registerParticipant(guest.participantId, "Gast", Role.GUEST, "0".repeat(64))
            vault().registerParticipant(other.participantId, "Anderer", Role.GUEST, "1".repeat(64))
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun vault(): SpaceVault =
        SpaceVault(
            database,
            SpaceStorage(spacesDir, space),
            limits,
            StorageProbe { freeBytes },
            FakeInviteSecretCipher(),
        ) {
            onClock()
            now
        }

    private fun files(): Set<String> = File(spacesDir, space.value).list().orEmpty().toSet()

    private fun crc(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

    private suspend fun SpaceVault.begin(
        bytes: ByteArray,
        who: Principal = guest,
        fingerprint: String = "00000000-00000001",
    ): UploadState = (chunked.begin(who, "bild.jpg", bytes.size.toLong(), fingerprint) as UploadBegin.Ready).state

    private suspend fun SpaceVault.send(
        id: String,
        bytes: ByteArray,
        from: Int,
        to: Int,
        who: Principal = guest,
    ): UploadAppend =
        chunked.append(who, id, from.toLong(), (to - from).toLong(), BytesSource(bytes.copyOfRange(from, to), 64))

    private suspend fun SpaceVault.finish(
        id: String,
        bytes: ByteArray,
        who: Principal = guest,
    ): UploadComplete = chunked.complete(who, id, crc(bytes), keepLocation = true)

    @Test
    fun chunksGiveTheSameFileAsOneUploadAndLeaveNoPartialBehind() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id

            assertEquals(UploadAppend.Stored(400), vault.send(id, image, 0, 400))
            assertEquals(UploadAppend.Stored(900), vault.send(id, image, 400, 900))
            val result = (vault.finish(id, image) as UploadComplete.Done).result as IngestResult.Created

            assertEquals(setOf(result.record.sha256), files())
            assertArrayEquals(image, File(spacesDir, "${space.value}/${result.record.sha256}").readBytes())
            // Die verlorene Antwort: derselbe Abschluss noch einmal liefert dasselbe Medium.
            val again = (vault.finish(id, image) as UploadComplete.Done).result as IngestResult.Created
            assertEquals(result.record.id, again.record.id)
            assertEquals(UploadComplete.NotFound, vault.finish(id, image, other))
        }

    @Test
    fun aRestartKeepsValidPartialsAndTheUploadContinues() =
        runBlocking {
            val id = vault().let { first -> first.begin(image).id.also { first.send(it, image, 0, 400) } }

            val second = vault()
            second.recover()
            val resumed = second.begin(image)

            assertEquals(id, resumed.id)
            assertEquals(400L, resumed.offset)
            second.send(id, image, 400, 900)
            assertTrue((second.finish(id, image) as UploadComplete.Done).result is IngestResult.Created)
        }

    @Test
    fun recoverDropsExpiredPartialsAndOrphans() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id
            File(spacesDir, "${space.value}/upload-waise0000000000000000.part").writeText("x")
            now += ChunkedUploads.TTL_MILLIS + 1_000

            vault.recover()

            assertEquals(emptySet<String>(), files())
            assertEquals(UploadAppend.NotFound, vault.send(id, image, 0, 400))
        }

    @Test
    fun aWrongOffsetWritesNothing() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id
            vault.send(id, image, 0, 400)

            assertEquals(UploadAppend.WrongOffset(400), vault.send(id, image, 0, 400))
            assertEquals(UploadAppend.WrongOffset(400), vault.send(id, image, 500, 900))
            assertEquals(400L, vault.begin(image).offset)
        }

    @Test
    fun aChunkBeyondTheEndIsRefused() {
        val vault = vault()
        val id = runBlocking { vault.begin(image).id }

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { vault.chunked.append(guest, id, 0, 901, BytesSource(ByteArray(901))) }
        }
    }

    @Test
    fun aSecondChunkWhileTheFirstStillRunsIsBusy() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val slow =
                object : ChunkSource {
                    override suspend fun read(
                        buffer: ByteArray,
                        offset: Int,
                        length: Int,
                    ): Int {
                        started.complete(Unit)
                        release.await()
                        return -1
                    }
                }
            val first = async { vault.chunked.append(guest, id, 0, 400, slow) }
            started.await()

            assertEquals(UploadAppend.Busy, vault.send(id, image, 0, 400))
            assertEquals(UploadComplete.Busy, vault.finish(id, image))
            release.complete(Unit)
            first.await()
            Unit
        }

    @Test
    fun anotherParticipantSeesNothingAndCannotTouchIt() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id
            vault.send(id, image, 0, 400)

            assertEquals(UploadAppend.NotFound, vault.send(id, image, 400, 900, other))
            assertEquals(UploadComplete.NotFound, vault.finish(id, image, other))
            assertFalse(vault.chunked.cancel(other, id))
            // Gleiche Datei, anderer Gast: eigener Upload ab null.
            val own = vault.begin(image, other)
            assertTrue(own.id != id)
            assertEquals(0L, own.offset)
        }

    @Test
    fun theFinishedFileIsCheckedLikeASingleUpload() =
        runBlocking {
            val vault = vault()
            val text = "kein Bild".toByteArray()
            val bad = vault.begin(text).id
            assertEquals(UploadAppend.Rejected(RejectReason.UnsupportedType), vault.send(bad, text, 0, text.size))

            val big = MediaFixtures.jpeg(1_001)
            val tooBig = vault.begin(big, fingerprint = "00000000-00000002").id
            assertEquals(UploadAppend.Rejected(RejectReason.TooLarge(1_000)), vault.send(tooBig, big, 0, 500))

            assertEquals(emptySet<String>(), files())
            val huge = vault.chunked.begin(guest, "a.mp4", 5_001, "00000000-00000003")
            assertEquals(UploadBegin.Rejected(RejectReason.TooLarge(5_000)), huge)
        }

    @Test
    fun aWrongChecksumDropsThePartialAndIncompleteStays() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id
            vault.send(id, image, 0, 400)
            assertEquals(UploadComplete.Incomplete(400), vault.finish(id, image))
            vault.send(id, image, 400, 900)

            assertEquals(UploadComplete.ChecksumMismatch, vault.chunked.complete(guest, id, crc(image) + 1, true))
            assertEquals(emptySet<String>(), files())
        }

    @Test
    fun recoverAfterTheEndOfTheSpaceDropsPartials() =
        runBlocking {
            vault().begin(image)
            database.spaces().upsert(
                SpaceEntity(
                    id = space.value,
                    name = "Fest",
                    colorIndex = 1,
                    coverSha256 = null,
                    lifetimePreset = null,
                    lifetimeUntil = null,
                    retentionDays = 7,
                    storageLimitBytes = limits.storageLimitBytes,
                    status = "ENDED",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )

            vault().recover()

            assertEquals(emptySet<String>(), files())
        }

    @Test
    fun openUploadsReserveSpaceForBothWaysOfUploading() =
        runBlocking {
            val vault = vault()
            val video = ByteArray(5_000)
            vault.begin(video, guest)
            vault.begin(video, other)

            // 12000 Limit, 10000 reserviert: das dritte Video passt nicht, ein Upload in einem Stück nur bis 2000.
            val third = vault.chunked.begin(guest, "c.mp4", 5_000, "00000000-00000009")
            assertEquals(UploadBegin.Ready::class.java, third.javaClass) // der eigene ältere weicht
            freeBytes = 10_500
            val newcomer = Principal(ParticipantId.generate(), Role.GUEST)
            vault.registerParticipant(newcomer.participantId, "Dritter", Role.GUEST, "2".repeat(64))
            val fourth =
                vault.chunked.begin(
                    newcomer,
                    "d",
                    600,
                    "00000000-0000000a",
                )
            assertEquals(UploadBegin.Rejected(RejectReason.DeviceStorageLow), fourth)
        }

    @Test
    fun theOldestIdlePartialOfTheSameGuestMakesRoomAtTheCap() =
        runBlocking {
            val vault = vault()
            val small = MediaFixtures.jpeg(100)
            val ids =
                (1..ChunkedUploads.MAX_OPEN_PER_PARTICIPANT).map {
                    now += 1_000
                    vault.begin(small, fingerprint = "00000000-%08x".format(it)).id
                }

            now += 1_000
            vault.begin(small, fingerprint = "00000000-000000ff")

            assertEquals(UploadAppend.NotFound, vault.send(ids.first(), small, 0, 100))
            assertEquals(UploadAppend.Stored(100), vault.send(ids.last(), small, 0, 100))
        }

    @Test
    fun leavingAndTheEndOfTheSpaceDiscardPartials() =
        runBlocking {
            val vault = vault()
            vault.begin(image, guest)
            vault.begin(image, other)

            vault.removeParticipant(guest.participantId, deleteUploads = false)
            assertEquals(2, files().size)

            vault.chunked.discardAll()
            assertEquals(emptySet<String>(), files())
        }

    @Test
    fun readingTheReservationLeavesAnUploadThatIsBeingCreated() =
        runBlocking {
            val vault = vault()
            val halfCreated = CountDownLatch(1)
            val carryOn = CountDownLatch(1)
            onClock = {
                // Angehalten wird genau zwischen Teildatei und Angaben, nur beim ersten Mal.
                val names = files()
                if (halfCreated.count > 0 && names.any { it.endsWith(".part") } &&
                    names.none { it.endsWith(".meta") }
                ) {
                    halfCreated.countDown()
                    carryOn.await(10, TimeUnit.SECONDS)
                }
            }
            val begin = async(Dispatchers.Default) { vault.begin(image) }
            assertTrue(halfCreated.await(10, TimeUnit.SECONDS))

            val reading = async(Dispatchers.Default) { vault.currentBudget() }
            withTimeoutOrNull(1_000) { reading.join() }
            carryOn.countDown()
            val id = begin.await().id
            reading.await()

            assertEquals(UploadAppend.Stored(400), vault.send(id, image, 0, 400))
        }

    @Test
    fun aRemovedParticipantCannotCreateAPartial() =
        runBlocking {
            val vault = vault()
            vault.removeParticipant(guest.participantId, deleteUploads = false)

            val begin = vault.chunked.begin(guest, "bild.jpg", 900, "00000000-00000001")

            assertFalse("Angelegt trotz Entfernen: $begin", begin is UploadBegin.Ready)
            assertEquals(emptySet<String>(), files())
        }
}
