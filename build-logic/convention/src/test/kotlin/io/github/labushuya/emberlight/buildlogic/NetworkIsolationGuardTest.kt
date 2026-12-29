package io.github.labushuya.emberlight.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkIsolationGuardTest {
    @Test
    fun outboundCallsAndWildcardBindsAreReported() {
        val lines =
            listOf(
                "val connection = url.openConnection()",
                "val socket = Socket(host, 80)",
                "host = \"0.0.0.0\"",
                "// Der Server bindet nie an `0.0.0.0`.",
            )

        val violations =
            SourceIsolationGuard.findViolations(mapOf("A.kt" to lines), NetworkIsolationGuard.FORBIDDEN_SOURCE_TOKENS)

        assertEquals(
            listOf("A.kt:1: openConnection", "A.kt:2: Socket(", "A.kt:3: \"0.0.0.0\""),
            violations,
        )
    }

    @Test
    fun absoluteTargetsInTheGuestPageAreReported() {
        val violations =
            SourceIsolationGuard.findViolations(
                mapOf("g.js" to listOf("fetch('/api/v1/space')", "fetch('https://example.org')")),
                NetworkIsolationGuard.FORBIDDEN_ASSET_TOKENS,
            )

        assertEquals(listOf("g.js:2: https://"), violations)
    }

    @Test
    fun networkClientsAreReportedAndTheServerIsNot() {
        val coordinates =
            listOf(
                "io.ktor:ktor-server-cio:3.6.3",
                "io.coil-kt.coil3:coil-compose:3.6.3",
                "io.coil-kt.coil3:coil-network-okhttp:3.6.3",
                "io.ktor:ktor-client-core:3.6.3",
                "com.squareup.okhttp3:okhttp:5.0.0",
            )

        assertEquals(coordinates.drop(2), NetworkIsolationGuard.findViolations(coordinates))
    }
}
