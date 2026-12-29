package io.github.labushuya.emberlight.share.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.util.ReflectionHelpers
import java.net.InetAddress

/** Das „vorhandene WLAN“ ist nie Mobilfunk und nie ein VPN über WLAN. */
@RunWith(RobolectricTestRunner::class)
class WifiNetworkProviderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var nextId = 100

    @Before
    fun withoutDefaultNetworks() {
        shadowOf(connectivity).clearAllNetworks()
    }

    @Test
    fun mobileDataIsNeverTaken() {
        network("10.20.30.40", NetworkCapabilities.TRANSPORT_CELLULAR)

        assertNull(ConnectivityWifiNetworkProvider(context).currentAddress())
    }

    @Test
    fun aVpnOverWifiIsSkipped() {
        network("10.8.0.2", NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN)

        assertNull(ConnectivityWifiNetworkProvider(context).currentAddress())

        network("192.168.1.20", NetworkCapabilities.TRANSPORT_WIFI)
        assertEquals("192.168.1.20", ConnectivityWifiNetworkProvider(context).currentAddress()?.ipv4)
    }

    private fun network(
        ipv4: String,
        vararg transports: Int,
    ) {
        val network: Network = ShadowNetwork.newInstance(nextId++)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        transports.forEach { shadowOf(capabilities).addTransportType(it) }
        val link =
            ReflectionHelpers.callConstructor(
                LinkAddress::class.java,
                ReflectionHelpers.ClassParameter.from(InetAddress::class.java, InetAddress.getByName(ipv4)),
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 24),
            )
        val properties = LinkProperties()
        ReflectionHelpers.callInstanceMethod<Boolean>(
            properties,
            "addLinkAddress",
            ReflectionHelpers.ClassParameter.from(LinkAddress::class.java, link),
        )
        shadowOf(connectivity).addNetwork(network, null)
        shadowOf(connectivity).setNetworkCapabilities(network, capabilities)
        shadowOf(connectivity).setLinkProperties(network, properties)
    }
}
