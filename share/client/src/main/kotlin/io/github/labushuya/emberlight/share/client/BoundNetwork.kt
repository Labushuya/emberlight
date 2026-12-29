package io.github.labushuya.emberlight.share.client

import android.net.Network
import java.net.Proxy
import java.net.URL
import java.net.URLConnection

/**
 * Das Netz, über das der Client verbindet. Ohne diese Angabe kann [SpaceClient] nicht verbinden, es gibt keinen
 * Rückfall auf das Standardnetz (ADR 0029). Die App nimmt [of]; andere Umsetzungen gibt es nur in Tests, der Wächter
 * `checkNoOutboundSources` verbietet sie im übrigen App-Code.
 */
fun interface BoundNetwork {
    fun open(url: URL): URLConnection

    companion object {
        /** Jede Verbindung läuft über [network], ohne Proxy. */
        fun of(network: Network): BoundNetwork = BoundNetwork { url -> network.openConnection(url, Proxy.NO_PROXY) }
    }
}
