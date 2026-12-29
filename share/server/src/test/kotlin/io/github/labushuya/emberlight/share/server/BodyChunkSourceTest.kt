package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ChunkSource
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.runBlocking
import kotlinx.io.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Lesen des Körpers mit injizierter Uhr (ADR 0013). Jede Lesung ist ein Abfragezyklus. Die Uhr springt pro Zyklus um
 * eine Sekunde, damit Leerlauf in Sekunden simuliert wird, ohne echte Wartezeit.
 */
class BodyChunkSourceTest {
    /** Springt bei jedem Abruf um [stepNanos] weiter. */
    private class SteppingClock(
        private val stepNanos: Long,
    ) : MonotonicClock {
        private var now = 0L

        override fun nanos(): Long {
            now += stepNanos
            return now
        }
    }

    private fun source(channel: ByteChannel): ChunkSource =
        BodyChunkSource(
            channel,
            SteppingClock(NANOS_PER_SECOND),
            TransferPolicy(),
            pollMillis = 1,
            expectedLength = null,
        )

    @Test
    fun stalledBodyIsAbortedAsIdleWithoutRealWaiting() {
        val channel = ByteChannel()
        val source = source(channel)

        val abort =
            assertThrows(TransferAbortedException::class.java) {
                runBlocking { source.read(ByteArray(16), 0, 16) }
            }

        assertEquals(TransferViolation.IDLE, abort.violation)
    }

    @Test
    fun deliveredBytesAreReturnedAndEndOfBodyIsMinusOne() {
        val channel = ByteChannel()
        val source = source(channel)
        val buffer = ByteArray(16)

        val count =
            runBlocking {
                channel.writeFully(byteArrayOf(1, 2, 3, 4, 5))
                channel.flush()
                val read = source.read(buffer, 0, buffer.size)
                channel.close()
                read
            }
        val end = runBlocking { source.read(buffer, 0, buffer.size) }

        assertEquals(5, count)
        assertEquals(listOf<Byte>(1, 2, 3, 4, 5), buffer.copyOf(5).toList())
        assertEquals(-1, end)
    }

    /**
     * Die Frist eines Abfragezyklus läuft ab, während gerade Daten eintreffen. Die Bytes müssen erhalten bleiben: Eine
     * Frist um ein lesendes `readAvailable` verwirft das Ergebnis, obwohl die Bytes schon aus dem Kanal entnommen sind.
     */
    @Test
    fun bytesArrivingAsThePollTimeoutFiresAreNotLost() {
        val source =
            BodyChunkSource(
                LateChannel(byteArrayOf(1, 2, 3)),
                SteppingClock(NANOS_PER_SECOND),
                TransferPolicy(),
                pollMillis = 1,
                expectedLength = 3,
            )
        val buffer = ByteArray(16)

        val count = runBlocking { source.read(buffer, 0, buffer.size) }

        assertEquals(3, count)
        assertEquals(listOf<Byte>(1, 2, 3), buffer.copyOf(3).toList())
    }

    /** Liefert [data] erst, nachdem die Abfragefrist sicher abgelaufen ist, und kehrt dann ohne Fehler zurück. */
    @OptIn(InternalAPI::class)
    private class LateChannel(
        private val data: ByteArray,
    ) : ByteReadChannel {
        private var delivered = false
        override val readBuffer = Buffer()
        override val closedCause: Throwable? = null
        override val isClosedForRead: Boolean get() = delivered && readBuffer.exhausted()

        override suspend fun awaitContent(min: Int): Boolean {
            if (!delivered) {
                // Ohne Abbruchprüfung warten: Die Frist läuft ab, das Lesen kehrt trotzdem normal zurück.
                suspendCoroutine { continuation ->
                    thread {
                        Thread.sleep(SLOW_MILLIS)
                        continuation.resume(Unit)
                    }
                }
                readBuffer.write(data)
                delivered = true
            }
            return !readBuffer.exhausted()
        }

        override fun cancel(cause: Throwable?) = Unit

        private companion object {
            const val SLOW_MILLIS = 100L
        }
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}
