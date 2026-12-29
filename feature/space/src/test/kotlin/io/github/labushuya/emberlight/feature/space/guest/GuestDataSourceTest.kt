package io.github.labushuya.emberlight.feature.space.guest

import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** Der Videoplayer liest nur über die Verbindung zum Gastgeber. */
@RunWith(RobolectricTestRunner::class)
class GuestDataSourceTest {
    private val content = FakeContent()
    private var connected = true
    private val source = GuestDataSource { content.takeIf { connected } }

    @Test
    fun itReadsFromTheRequestedPosition() {
        val length =
            source.open(
                DataSpec
                    .Builder()
                    .setUri(guestMediaUri("a"))
                    .setPosition(2)
                    .build(),
            )
        val buffer = ByteArray(16)
        val read = source.read(buffer, 0, buffer.size)

        assertEquals(3L, length)
        assertArrayEquals(byteArrayOf(3, 4, 5), buffer.copyOf(read))
        assertEquals(C.RESULT_END_OF_INPUT, source.read(buffer, 0, buffer.size))
        source.close()
    }

    @Test
    fun withoutAConnectionNothingOpens() {
        connected = false

        assertThrows(IOException::class.java) { source.open(DataSpec(guestMediaUri("a"))) }
    }

    @Test
    fun aForeignAddressIsRefused() {
        assertThrows(IOException::class.java) {
            source.open(DataSpec(android.net.Uri.parse("http://192.168.43.1/x")))
        }
    }
}
