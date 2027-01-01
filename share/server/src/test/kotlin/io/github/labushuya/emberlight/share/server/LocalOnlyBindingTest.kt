package io.github.labushuya.emberlight.share.server

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/** Eigene Klasse: [KtorLocalServerTest] enthält eine zeitabhängige Prüfung, die auf Vorläufe empfindlich ist. */
class LocalOnlyBindingTest {
    private val localSubnet = Ipv4Subnet("127.0.0.1", 8)

    // Grundsatz „nur lokal“: Der Server lauscht allein auf der Adresse aus der Konfiguration. Bei `0.0.0.0` oder `::`
    // wären auch die anderen Adressen des Geräts erreichbar, auf dem Handy also die des Mobilfunks.
    @Test
    fun listensOnTheConfiguredAddressOnly() {
        val others = otherLocalAddresses()
        assumeTrue("Keine zweite lokale Adresse zum Prüfen.", others.isNotEmpty())
        val server = KtorLocalServer(routes = {}, tlsIdentity = testIdentity)
        runBlocking {
            val port = server.startTls(ServerConfig(subnet = localSubnet))

            assertTrue(connects(InetAddress.getByName("127.0.0.1"), port))
            others.forEach { assertFalse("Server auch auf $it erreichbar", connects(it, port)) }
            server.stop()
        }
    }

    /** Weitere Adressen dieses Rechners, die ein Lauschen auf allen Schnittstellen nachweislich erreichen würde. */
    private fun otherLocalAddresses(): List<InetAddress> =
        ServerSocket(0).use { wildcard ->
            val interfaces =
                NetworkInterface
                    .getNetworkInterfaces()
                    .toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterNot { it.isLinkLocalAddress }
            (listOf(InetAddress.getByName("127.0.0.2"), InetAddress.getByName("::1")) + interfaces)
                .filter { connects(it, wildcard.localPort) }
        }

    private fun connects(
        address: InetAddress,
        port: Int,
    ): Boolean =
        try {
            Socket().use { it.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS) }
            true
        } catch (_: IOException) {
            false
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 500
    }
}
