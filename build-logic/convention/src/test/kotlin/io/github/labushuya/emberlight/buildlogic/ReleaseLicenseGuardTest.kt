package io.github.labushuya.emberlight.buildlogic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Erkennung der Lizenzliste im Release-APK (ADR 0020). Geprüft wird der Inhalt, nicht der Dateiname, weil der Pfad im APK
 * verkürzt sein kann.
 */
class ReleaseLicenseGuardTest {
    @Test
    fun aListWithOneLibraryIsFound() {
        val head =
            """{"libraries":[{"uniqueId":"androidx.activity:activity","artifactVersion":"1.13.0"}],"licenses":{}}"""
        assertTrue(ReleaseLicenseGuard.hasLicenseList(head))
    }

    @Test
    fun aPrettyPrintedListIsFound() {
        val head =
            """
            {
              "libraries": [
                {
                  "uniqueId": "io.example:lib"
                }
              ]
            }
            """.trimIndent()
        assertTrue(ReleaseLicenseGuard.hasLicenseList(head))
    }

    @Test
    fun anEmptyListIsNotFound() {
        assertFalse(ReleaseLicenseGuard.hasLicenseList("""{"libraries":[],"licenses":{}}"""))
    }

    @Test
    fun aListWithoutUniqueIdIsNotFound() {
        assertFalse(ReleaseLicenseGuard.hasLicenseList("""{"libraries":[{"name":"x"}]}"""))
    }

    @Test
    fun otherJsonIsNotFound() {
        assertFalse(ReleaseLicenseGuard.hasLicenseList("""{"name":"emberlight","version":1}"""))
    }

    @Test
    fun binaryContentIsNotFound() {
        assertFalse(ReleaseLicenseGuard.hasLicenseList("\u0000\u0001\u0002 PK\u0003\u0004"))
    }

    @Test
    fun aListNotAtTheStartIsNotFound() {
        assertFalse(ReleaseLicenseGuard.hasLicenseList("""xx{"libraries":[{"uniqueId":"a:b"}]}"""))
    }
}
