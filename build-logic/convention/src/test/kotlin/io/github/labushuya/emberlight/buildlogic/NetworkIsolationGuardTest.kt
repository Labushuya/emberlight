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
    fun theClientMayOnlyConnectOverTheGivenNetworkByHttps() {
        val lines =
            listOf(
                "import java.net.URL",
                "import javax.net.ssl.HttpsURLConnection",
                "network.openConnection(url, Proxy.NO_PROXY)",
                "val a = url.openConnection()",
                "val b = URL(target).openStream()",
                "connection as HttpURLConnection",
                "val c = URL(\"http\", host, port, path)",
                "socketFactory.createSocket(host, port)",
                "HttpsURLConnection.getDefaultSSLSocketFactory()",
                "manager.bindProcessToNetwork(net)",
            )

        val violations =
            SourceIsolationGuard.findViolations(
                mapOf("C.kt" to lines),
                NetworkIsolationGuard.FORBIDDEN_CLIENT_TOKENS,
                NetworkIsolationGuard.CLIENT_ALLOWED_FORMS,
            )

        assertEquals(
            listOf(
                "C.kt:4: openConnection",
                "C.kt:5: openStream",
                "C.kt:6: HttpURLConnection",
                "C.kt:7: \"http\"",
                "C.kt:8: Socket(",
                "C.kt:9: getDefaultSSLSocketFactory",
                "C.kt:10: bindProcessToNetwork",
            ),
            violations,
        )
    }

    @Test
    fun theTlsFrontMayOnlyConnectToTheLoopback() {
        val lines =
            listOf(
                "private val server = ServerSocket()",
                "private val inner = Socket()",
                "inner.connect(InetSocketAddress(LOOPBACK, innerPort), 2_000)",
                "context.socketFactory.createSocket(raw, address, port, true)",
                "inner.connect(InetSocketAddress(address, 80))",
                "val other = Socket(address, 80)",
                "url.openConnection()",
            )

        val violations =
            SourceIsolationGuard.findViolations(
                mapOf("F.kt" to lines),
                NetworkIsolationGuard.FORBIDDEN_FRONT_TOKENS,
                NetworkIsolationGuard.FRONT_ALLOWED_FORMS,
            )

        assertEquals(listOf("F.kt:5: connect(", "F.kt:6: Socket(", "F.kt:7: openConnection"), violations)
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
