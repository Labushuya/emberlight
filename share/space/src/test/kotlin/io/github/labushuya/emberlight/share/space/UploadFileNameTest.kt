package io.github.labushuya.emberlight.share.space

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadFileNameTest {
    @Test
    fun separatorsAndQuotesAreRemoved() {
        assertEquals("etcpasswd", UploadFileName.sanitize("/etc/passwd"))
        assertEquals("abc", UploadFileName.sanitize("a\\b:\"c"))
    }

    @Test
    fun parentReferenceCannotSurvive() {
        assertEquals("passwd", UploadFileName.sanitize("../../passwd"))
    }

    @Test
    fun controlCharactersAreRemoved() {
        assertEquals("abc", UploadFileName.sanitize("a\u0000b\nc\u007F"))
    }

    @Test
    fun leadingDotsAreRemoved() {
        assertEquals("versteckt", UploadFileName.sanitize("...versteckt"))
    }

    @Test
    fun emptyResultFallsBack() {
        assertEquals(UploadFileName.FALLBACK, UploadFileName.sanitize("...  "))
        assertEquals(UploadFileName.FALLBACK, UploadFileName.sanitize("/:\\"))
    }

    @Test
    fun longNamesAreTruncatedByCodePoints() {
        val emoji = "\uD83D\uDE00" // ein Codepunkt, zwei UTF-16-Zeichen
        val result = UploadFileName.sanitize(emoji.repeat(200))

        assertEquals(UploadFileName.MAX_CODE_POINTS, result.codePointCount(0, result.length))
    }

    @Test
    fun unicodeIsNormalizedToNfc() {
        // e + kombinierender Akut wird zu é
        assertEquals("caf\u00E9.jpg", UploadFileName.sanitize("cafe\u0301.jpg"))
    }

    private fun jpeg(raw: String) = UploadFileName.forType(raw, "image/jpeg")

    @Test
    fun aForeignOrMissingExtensionBecomesTheExtensionOfTheDetectedType() {
        assertEquals("urlaub.jpg", jpeg("urlaub.exe"))
        assertEquals("urlaub.jpg", jpeg("urlaub"))
        assertEquals("urlaub.jpg", jpeg("urlaub.png"))
        assertEquals("film.mp4", UploadFileName.forType("film.bat", "video/mp4"))
        assertEquals("daten.bin", UploadFileName.forType("daten.sh", "application/unbekannt"))
    }

    @Test
    fun aMatchingExtensionStaysAsWritten() {
        assertEquals("Urlaub.JPEG", jpeg("Urlaub.JPEG"))
        assertEquals("IMG_1.HEIC", UploadFileName.forType("IMG_1.HEIC", "image/heif"))
        assertEquals("clip.MOV", UploadFileName.forType("clip.MOV", "video/quicktime"))
    }

    @Test
    fun doubleExtensionsAreRemovedAndOtherDotsStay() {
        assertEquals("foto.jpg", jpeg("foto.jpg.exe"))
        assertEquals("foto.jpg", jpeg("foto.exe.jpg"))
        assertEquals("foto.jpg", jpeg("foto.scr .bat.jpg"))
        assertEquals("Urlaub 1.5.2024.jpg", jpeg("Urlaub 1.5.2024"))
    }

    @Test
    fun trailingDotsAndSpacesDoNotProtectAnExtension() {
        assertEquals("a.jpg", jpeg("a.exe. . "))
        assertEquals("a.jpg", jpeg("a.exe\u00A0"))
        assertEquals("exe.jpg", jpeg(" .exe "))
        assertEquals("datei.jpg", jpeg(" . . "))
        assertEquals("a", UploadFileName.sanitize("a. . "))
    }

    @Test
    fun reservedWindowsNamesGetAPrefix() {
        assertEquals("_CON.jpg", jpeg("CON"))
        assertEquals("_nul.jpg", jpeg("nul.exe"))
        assertEquals("_com1.backup.jpg", jpeg("com1.backup.jpg"))
        assertEquals("_LPT\u00B9.jpg", jpeg("LPT\u00B9.jpg"))
        assertEquals("console.jpg", jpeg("console.jpg"))
    }

    @Test
    fun controlBidiAndWindowsCharactersAreRemovedButEmojiJoinersStay() {
        assertEquals("fotogpj.jpg", jpeg("foto\u202Egpj\u202C.jpg"))
        assertEquals("abcd.jpg", jpeg("a\u0000b\u2066c\u2028\u200Fd\uFEFF"))
        assertEquals("abc.jpg", jpeg("a<b>|c?*"))
        val family = "\uD83D\uDC68\u200D\uD83D\uDC67"
        assertEquals("$family.jpg", jpeg("$family.jpg"))
    }

    @Test
    fun longNamesAreCutBeforeTheExtensionAndTheResultIsStable() {
        val latin = jpeg("x".repeat(300) + ".exe")
        assertEquals("x".repeat(UploadFileName.MAX_CODE_POINTS - 4) + ".jpg", latin)
        val emoji = jpeg("\uD83D\uDD25".repeat(300))
        assertTrue(emoji.endsWith(".jpg"))
        assertTrue(emoji.toByteArray().size <= 200)
        listOf(latin, emoji, "_CON.jpg", "Urlaub 1.5.2024.jpg").forEach { assertEquals(it, jpeg(it)) }
    }

    @Test
    fun truncationLeavesNoKnownExtensionBeforeTheFinalOne() {
        // Der Stamm wird genau hinter „.exe“ abgeschnitten.
        val raw = "a".repeat(112) + ".exeabc.jpg"

        val once = UploadFileName.forType(raw, "image/jpeg")

        assertEquals("a".repeat(112) + ".jpg", once)
        assertEquals(once, UploadFileName.forType(once, "image/jpeg"))
    }
}
