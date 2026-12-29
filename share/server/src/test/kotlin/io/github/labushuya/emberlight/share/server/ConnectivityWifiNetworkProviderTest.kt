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
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.net.InetAddress

/** Nur ein echtes WLAN liefert eine Adresse für den Server, nie Mobilfunk oder ein VPN. */
@RunWith(RobolectricTestRunner::class)
class ConnectivityWifiNetworkProviderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var nextNetId = 100

    @Before
    fun noNetworks() {
        shadowOf(connectivity).clearAllNetworks()
    }

    @Test
    fun mobileDataAndVpnOverWifiAreNeverChosen() {
        add("10.64.0.2", NetworkCapabilities.TRANSPORT_CELLULAR)
        add("10.8.0.2", NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN)

        assertNull(ConnectivityWifiNetworkProvider(context).currentAddress())
    }

    @Test
    fun theWifiAddressIsChosenBesideVpnAndMobileData() {
        add("10.64.0.2", NetworkCapabilities.TRANSPORT_CELLULAR)
        add("10.8.0.2", NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN)
        add("192.168.1.20", NetworkCapabilities.TRANSPORT_WIFI)

        assertEquals("192.168.1.20", ConnectivityWifiNetworkProvider(context).currentAddress()?.ipv4)
    }

    private fun add(
        ipv4: String,
        vararg transports: Int,
    ) {
        val network: Network = ShadowNetwork.newInstance(nextNetId++)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        transports.forEach { shadowOf(capabilities).addTransportType(it) }
        val link =
            ReflectionHelpers.callConstructor(
                LinkAddress::class.java,
                ClassParameter.from(InetAddress::class.java, InetAddress.getByName(ipv4)),
                ClassParameter.from(Int::class.javaPrimitiveType!!, 24),
            )
        val properties = ReflectionHelpers.callConstructor(LinkProperties::class.java)
        ReflectionHelpers.callInstanceMethod<Any>(
            properties,
            "addLinkAddress",
            ClassParameter.from(LinkAddress::class.java, link),
        )
        shadowOf(connectivity).addNetwork(network, null)
        shadowOf(connectivity).setNetworkCapabilities(network, capabilities)
        shadowOf(connectivity).setLinkProperties(network, properties)
    }
}
