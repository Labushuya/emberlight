package io.github.labushuya.emberlight.share.space

import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.location.LocationFixtures
import io.github.labushuya.emberlight.share.space.participants.FakeInviteSecretCipher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

    private fun vault(storageLimit: Long = limits.storageLimitBytes): SpaceVault =
        SpaceVault(
            database,
            SpaceStorage(spacesDir, space),
            limits.copy(storageLimitBytes = storageLimit),
            StorageProbe { freeBytes },
            FakeInviteSecretCipher(),
        ) {
            onClock()
            now
        }

    private suspend fun newGuest(
        name: String,
        digit: String,
    ): Principal =
        Principal(ParticipantId.generate(), Role.GUEST).also {
            vault().registerParticipant(it.participantId, name, Role.GUEST, digit.repeat(64))
        }

    /** Ein Stück, das ohne Bytes hängt, bis [release] kommt, und dann abbricht. */
    private fun held(
        started: CompletableDeferred<Unit>,
        release: CompletableDeferred<Unit>,
    ): ChunkSource =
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

    /** PNG mit Koordinaten in einem Textfeld: Die Prüfkette lehnt es wegen des Standorts ab. */
    private val located =
        LocationFixtures.png(
            LocationFixtures.pngChunk("tEXt", LocationFixtures.ascii("Comment\u0000+48.8566+002.3522/")),
        )

    private suspend fun SpaceVault.refuse(): String {
        val id = begin(located).id
        send(id, located, 0, located.size)
        val result = (chunked.complete(guest, id, crc(located), keepLocation = false) as UploadComplete.Done).result
        assertTrue("$result", (result as IngestResult.Rejected).reason is RejectReason.LocationNotRemovable)
        return id
    }

    private fun partialFiles(): List<String> = files().filter { it.startsWith("upload-") }

    @Test
    fun aPartialRefusedForItsLocationIsHeldOnlyShortly() =
        runBlocking {
            val vault = vault()
            vault.refuse()

            now += ChunkedUploads.LOCATION_HOLD_MILLIS - 60_000
            vault.chunked.sweep()
            assertEquals(2, partialFiles().size)

            now += 120_000
            vault.chunked.sweep()
            assertEquals(emptyList<String>(), partialFiles())
        }

    @Test
    fun consentWithinTheHoldTimeNeedsNoSecondTransfer() =
        runBlocking {
            val vault = vault()
            val id = vault.refuse()
            now += ChunkedUploads.LOCATION_HOLD_MILLIS - 60_000

            assertEquals(located.size.toLong(), vault.begin(located).offset)
            assertTrue((vault.finish(id, located) as UploadComplete.Done).result is IngestResult.Created)
        }

    @Test
    fun removingTheGuestDropsTheRefusedPartialAtOnce() =
        runBlocking {
            val vault = vault()
            vault.refuse()

            vault.removeParticipant(guest.participantId, deleteUploads = false)

            assertEquals(emptyList<String>(), partialFiles())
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
    fun announcedBytesAloneTakeNoSpace() =
        runBlocking {
            val vault = vault()
            val video = ByteArray(5_000)
            vault.begin(video, guest)
            vault.begin(video, other)
            val third = newGuest("Dritter", "2")

            val begin = vault.chunked.begin(third, "c.mp4", 5_000, "00000000-00000009")

            assertTrue("Abgelehnt, obwohl nichts gespeichert ist: $begin", begin is UploadBegin.Ready)
            assertEquals(12_000L, vault.currentBudget().bytes)
        }

    @Test
    fun beginStillRefusesWhatDoesNotFitRightNow() =
        runBlocking {
            val vault = vault()
            freeBytes = 500

            val begin = vault.chunked.begin(guest, "bild.jpg", 600, "00000000-00000001")

            assertEquals(UploadBegin.Rejected(RejectReason.DeviceStorageLow), begin)
        }

    @Test
    fun aChunkWithoutRoomIsRefusedAndThePartialStays() =
        runBlocking {
            val vault = vault(storageLimit = 1_200)
            val first = vault.begin(image, guest).id
            val second = vault.begin(image, other, "00000000-00000002").id
            vault.send(first, image, 0, 800)
            vault.send(second, image, 0, 300, other)

            val refused = vault.send(second, image, 300, 900, other)

            assertEquals(UploadAppend.Rejected(RejectReason.StorageFull), refused)
            assertEquals(300L, vault.begin(image, other, "00000000-00000002").offset)
            assertTrue(vault.chunked.cancel(guest, first))
            assertEquals(UploadAppend.Stored(900), vault.send(second, image, 300, 900, other))
        }

    @Test
    fun aRunningChunkHoldsItsRoomAgainstOtherChunks() =
        runBlocking {
            val vault = vault(storageLimit = 1_200)
            val first = vault.begin(image, guest).id
            val second = vault.begin(image, other, "00000000-00000002").id
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val running = async { vault.chunked.append(guest, first, 0, 900, held(started, release)) }
            started.await()

            assertEquals(UploadAppend.Rejected(RejectReason.StorageFull), vault.send(second, image, 0, 400, other))

            release.complete(Unit)
            running.await()
            // Der abgebrochene Rest wird wieder frei.
            assertEquals(UploadAppend.Stored(400), vault.send(second, image, 0, 400, other))
        }

    @Test
    fun aSingleUploadCannotPushTheSpaceOverItsLimit() =
        runBlocking {
            val vault = vault(storageLimit = 1_200)
            val whole = MediaFixtures.jpeg(800)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val source =
                object : ChunkSource {
                    private var at = 0

                    override suspend fun read(
                        buffer: ByteArray,
                        offset: Int,
                        length: Int,
                    ): Int {
                        if (at >= 100) {
                            started.complete(Unit)
                            release.await()
                        }
                        if (at >= whole.size) return -1
                        val count = minOf(length, whole.size - at, 100)
                        whole.copyInto(buffer, offset, at, at + count)
                        at += count
                        return count
                    }
                }
            val single = async { vault.ingest(other, "a.jpg", null, source, keepLocation = true) }
            started.await()
            // Während der Upload in einem Stück läuft, kommen 500 Bytes eines Teilstands an.
            val id = vault.begin(image, guest).id
            assertEquals(UploadAppend.Stored(500), vault.send(id, image, 0, 500))
            release.complete(Unit)

            assertEquals(IngestResult.Rejected(RejectReason.StorageFull), single.await())
            vault.send(id, image, 500, 900)
            assertTrue((vault.finish(id, image) as UploadComplete.Done).result is IngestResult.Created)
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
    fun openUploadsOfOthersNeverBlockAGuest() =
        runBlocking {
            val vault = vault()
            val small = MediaFixtures.jpeg(100)
            val crowd = listOf(guest, other, newGuest("Dritter", "2"), newGuest("Vierter", "3"))
            // Jeder füllt seine Grenze, teils ohne ein Byte, teils mit wenigen Bytes.
            val begun =
                crowd.flatMapIndexed { who, participant ->
                    (1..ChunkedUploads.MAX_OPEN_PER_PARTICIPANT).map {
                        val id = vault.begin(small, participant, "%08x-%08x".format(who, it)).id
                        if (it % 2 == 0) vault.send(id, small, 0, 3, participant)
                        participant to id
                    }
                }
            val late = newGuest("Fünfter", "4")

            val begin = vault.chunked.begin(late, "bild.jpg", 100, "00000000-000000ff")

            assertTrue("Ausgesperrt von fremden Teilständen: $begin", begin is UploadBegin.Ready)
            // Fremde Teilstände bleiben dabei unberührt, die leeren wie die angefangenen.
            begun.forEachIndexed { index, (owner, id) ->
                val at = if (index % 2 == 1) 3 else 0
                assertEquals(UploadAppend.Stored(100), vault.send(id, small, at, 100, owner))
            }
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

    @Test
    fun aRunningChunkDoesNotExpireUnderSweepOrForeignBegin() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id
            vault.send(id, image, 0, 400)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val running = async { vault.chunked.append(guest, id, 400, 500, held(started, release)) }
            started.await()
            now += ChunkedUploads.TTL_MILLIS + 1_000

            vault.chunked.sweep()
            assertTrue("Vom Aufräumen verworfen", "upload-$id.part" in files())
            vault.begin(image, other)
            assertTrue("Von fremdem begin verworfen", "upload-$id.part" in files())

            release.complete(Unit)
            assertEquals(UploadAppend.Stored(400), running.await())
            assertEquals(UploadAppend.Stored(900), vault.send(id, image, 400, 900))
            now += ChunkedUploads.TTL_MILLIS + 1_000
            vault.chunked.sweep()
            assertEquals(emptyList<String>(), partialFiles())
        }

    /**
     * Hält den laufenden Abschluss beim Buchen an (außerhalb der Sperre der Teilstände), stellt die Uhr um [wait] vor und
     * lässt das Aufräumen und das `begin` eines anderen Teilnehmers laufen.
     */
    private suspend fun SpaceVault.completeWhileTimePasses(
        id: String,
        bytes: ByteArray,
        wait: Long,
    ) = coroutineScope {
        val reached = CountDownLatch(1)
        val carryOn = CountDownLatch(1)
        onClock = {
            if (reached.count > 0 && Thread.currentThread().stackTrace.any { it.methodName == "commit" }) {
                reached.countDown()
                carryOn.await(10, TimeUnit.SECONDS)
            }
        }
        val completing = async(Dispatchers.Default) { finish(id, bytes) }
        assertTrue(reached.await(10, TimeUnit.SECONDS))
        now += wait

        chunked.sweep()
        assertTrue("Vom Aufräumen verworfen", "upload-$id.part" in files())
        begin(image, other, "00000000-00000002")
        assertTrue("Von fremdem begin verworfen", "upload-$id.part" in files())

        carryOn.countDown()
        val done = completing.await() as UploadComplete.Done
        assertTrue("${done.result}", done.result is IngestResult.Created)
        assertFalse("upload-$id.part" in files())
        assertFalse("upload-$id.meta" in files())
    }

    @Test
    fun aRunningCompleteDoesNotExpire() =
        runBlocking {
            val vault = vault()
            val id = vault.begin(image).id
            vault.send(id, image, 0, 900)

            vault.completeWhileTimePasses(id, image, ChunkedUploads.TTL_MILLIS + 1_000)
        }

    @Test
    fun aRunningConsentForAHeldPartialDoesNotExpireAfterTheHoldTime() =
        runBlocking {
            val vault = vault()
            val id = vault.refuse()
            now += ChunkedUploads.LOCATION_HOLD_MILLIS - 60_000

            vault.completeWhileTimePasses(id, located, ChunkedUploads.LOCATION_HOLD_MILLIS + 1_000)
        }

    @Test
    fun aRunningConsentForAHeldPartialDoesNotExpireAfterADay() =
        runBlocking {
            val vault = vault()
            val id = vault.refuse()

            vault.completeWhileTimePasses(id, located, ChunkedUploads.TTL_MILLIS + 1_000)
        }
}
