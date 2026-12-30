package io.github.labushuya.emberlight.share.space

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Marken im `ftyp` gültiger Kamera- und Telefonvideos. */
class ContentBrandTest {
    private fun identify(brand: String): DetectedFormat? =
        ContentInspector.identify(
            byteArrayOf(0, 0, 0, 16) + "ftyp$brand".toByteArray(Charsets.ISO_8859_1) + ByteArray(4),
        )

    @Test
    fun cameraAndPhoneBrandsAreVideos() {
        for (brand in listOf("XAVC", "MSNV", "nvr1", "M4V ", "iso5", "iso6")) {
            assertEquals(brand, DetectedFormat("video/mp4", MediaKind.VIDEO, boxed = true), identify(brand))
        }
    }

    @Test
    fun imageSequencesStayUnknown() {
        assertNull(identify("avis"))
        assertNull(identify("msf1"))
    }
}
