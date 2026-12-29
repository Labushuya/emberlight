package io.github.labushuya.emberlight.feature.space.join

import io.github.labushuya.emberlight.feature.space.run.InviteQr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SIDE = 720

/** Lesen aus den Helligkeitswerten, so wie die Kamera sie liefert. */
class DecodeQrTest {
    @Test
    fun aCodeAsLargeAsTheLongestInvitationIsRead() {
        val text = "http://192.168.43.1:8787/#e2=" + "abcdefghijklmnopqrstuvwxyz0123456789".repeat(15)
        val matrix = InviteQr.matrix(text)
        val scale = SIDE / matrix.width
        val frame = ByteArray(SIDE * SIDE) { 0xFF.toByte() }
        for (y in 0 until matrix.height * scale) {
            for (x in 0 until matrix.width * scale) {
                if (matrix.get(x / scale, y / scale)) frame[y * SIDE + x] = 0
            }
        }

        assertEquals(text, decodeQr(frame, SIDE, SIDE))
    }

    @Test
    fun anEmptyFrameGivesNothing() {
        assertNull(decodeQr(ByteArray(SIDE * SIDE), SIDE, SIDE))
    }
}
