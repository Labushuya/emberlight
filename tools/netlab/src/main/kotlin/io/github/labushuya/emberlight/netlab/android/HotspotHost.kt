package io.github.labushuya.emberlight.netlab.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.labushuya.emberlight.netlab.guest.GuestTracker
import io.github.labushuya.emberlight.netlab.net.AddressCandidate
import io.github.labushuya.emberlight.netlab.net.HotspotAddressPicker
import io.github.labushuya.emberlight.netlab.net.awaitHotspotAddress
import io.github.labushuya.emberlight.netlab.payload.JoinPayload
import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import io.github.labushuya.emberlight.netlab.payload.WifiQr
import io.github.labushuya.emberlight.netlab.report.HotspotFailure
import io.github.labushuya.emberlight.netlab.report.HotspotOutcome
import io.github.labushuya.emberlight.netlab.server.NetlabServer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.BindException
import java.net.InetAddress
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume

/** Ergebnis des Starts: Ausgang des Hotspots und, falls der Testserver läuft, der Port. */
internal data class HostSession(
    val outcome: HotspotOutcome,
    val port: Int?,
    /** Sicherheitsart für den Code. `null`, wenn Android sie nicht meldet. Dann wird nichts vermutet. */
    val security: PayloadSecurity? = null,
)

/** Laufender Testserver: Port und Stopp. */
internal class BoundServer(
    val port: Int,
    val stop: () -> Unit,
)

/**
 * Merkt sich je App-Prozess die Zugangsdaten der ersten Hotspot-Sitzung. Die Auskunft über spätere Sitzungen nennt nur
 * ja/nein, nie Netzname oder Passwort.
 */
internal class SessionHistory {
    private var count = 0
    private var first: HotspotConfig? = null

    @Synchronized
    fun record(config: HotspotConfig): String {
        count += 1
        val reference = first
        if (reference == null) {
            first = config
            return "Sitzung 1 seit Prozessstart"
        }
        return "Sitzung $count seit Prozessstart, gegenüber Sitzung 1: " +
            "Netzname geändert=${yesNo(config.ssid != reference.ssid)}, " +
            "Passwort geändert=${yesNo(config.passphrase != reference.passphrase)}"
    }

    private fun yesNo(value: Boolean) = if (value) "ja" else "nein"

    companion object {
        /** Lebt so lange wie der Prozess, auch über ein neues ViewModel hinweg. */
        val process = SessionHistory()
    }
}

/**
 * Gastgeber-Seite (Paket 4.0, Funktionen B1, B2, B4, B6): startet den LocalOnlyHotspot, ermittelt die Adresse der
 * Hotspot-Schnittstelle und bindet den Testserver nur an diese Adresse. Die Zählung der Gäste läuft über [guests].
 *
 * Der Hotspot wird nicht über die Tethering-Einstellungen gestartet, sondern als LocalOnlyHotspot. SSID und Passwort
 * vergibt Android. Die App kann beides nicht festlegen.
 */
internal class HotspotHost(
    private val platform: HotspotPlatform,
    private val onEvent: (String) -> Unit,
    /** Wird aufgerufen, wenn Android den Hotspot selbst beendet. Ein Stopp durch Netlab löst es nicht aus. */
    private val onSystemStop: () -> Unit,
    private val candidates: () -> List<AddressCandidate> = DeviceProbe::interfaceCandidates,
    /** Adressen der Netze mit Internet (Heim-WLAN, Mobilfunk, VPN). Sie gehören nie zum Hotspot. */
    private val foreignAddresses: () -> Set<String> = { emptySet() },
    private val startServer: (address: String, token: String, guests: GuestTracker) -> BoundServer? = ::bindServer,
    private val history: SessionHistory = SessionHistory.process,
) {
    private var reservation: HotspotReservation? = null
    private var server: BoundServer? = null

    /**
     * Zählt jeden Start und Stopp. Rückrufe einer früheren Sitzung tragen eine alte Nummer und ändern nichts mehr.
     */
    private var generation = 0

    val guests = GuestTracker()

    /** Lebt, solange der Hotspot läuft. */
    var session: HostSession? = null
        private set

    /**
     * Startet den Hotspot, wartet auf den Rückruf und danach auf die Adresse der Schnittstelle. Fehler kommen als
     * [HotspotOutcome] mit Ursache zurück, nie als Ausnahme. Ein Abbruch beendet den Hotspot und wird weitergereicht.
     * [onAwaitingAddress] meldet, dass die Adresse noch fehlt. Der Testserver startet mit dem gegebenen [token].
     */
    suspend fun start(
        token: String,
        onAwaitingAddress: () -> Unit = {},
    ): HotspotOutcome {
        stop()
        val own = generation
        guests.reset()
        try {
            val failure = awaitReservation(own)
            if (failure != null) return failed(failure)
            val current = reservation ?: return failed(HotspotFailure.GENERIC)
            val config = current.config()
            onEvent(history.record(config))
            var choice = pickAddress()
            if (choice == null) {
                onAwaitingAddress()
                choice = awaitHotspotAddress(read = ::pickAddress)
            }
            // Das System kann den Hotspot während des Wartens beendet haben.
            if (own != generation || reservation !== current) return failed(HotspotFailure.GENERIC)
            return finish(config, choice, token)
        } catch (e: CancellationException) {
            if (own == generation) stop()
            throw e
        }
    }

    /** Beendet Testserver und Hotspot. Ohne laufenden Hotspot ohne Wirkung. */
    fun stop() {
        generation += 1
        server?.stop?.invoke()
        server = null
        reservation?.close()
        reservation = null
        session = null
    }

    /** Passen beide QR-Texte zu dem, was die aktuelle Reservation jetzt meldet? */
    fun matchesReservation(
        appQr: String,
        wifiQr: String,
    ): Boolean {
        val config = reservation?.config() ?: return false
        val ssid = config.ssid ?: return false
        val passphrase = config.passphrase ?: return false
        val decoded = JoinPayload.decode(appQr) as? JoinPayload.DecodeResult.Success ?: return false
        return decoded.payload.ssid == ssid &&
            decoded.payload.passphrase == passphrase &&
            wifiQr == WifiQr.encode(ssid, passphrase)
    }

    /** `null` bei Erfolg, dann steht die Reservation in [reservation]. */
    private suspend fun awaitReservation(own: Int): HotspotFailure? =
        suspendCancellableCoroutine { continuation ->
            platform.start(
                object : HotspotCallback {
                    override fun onStarted(reservation: HotspotReservation) {
                        // Zu spät: abgebrochen oder schon eine neue Sitzung. Sonst bliebe der Hotspot liegen.
                        if (own != generation || !continuation.isActive) {
                            reservation.close()
                            return
                        }
                        this@HotspotHost.reservation = reservation
                        continuation.resume(null)
                    }

                    override fun onFailed(failure: HotspotFailure) {
                        onEvent("Hotspot fehlgeschlagen: ${failure.name}")
                        if (continuation.isActive) continuation.resume(failure)
                    }

                    override fun onStopped() {
                        if (own != generation) return
                        server?.stop?.invoke()
                        server = null
                        this@HotspotHost.reservation = null
                        session = null
                        onEvent("Hotspot durch das System beendet")
                        onSystemStop()
                        if (continuation.isActive) continuation.resume(HotspotFailure.GENERIC)
                    }
                },
            )
        }

    private fun pickAddress(): AddressCandidate? {
        val foreign = foreignAddresses()
        return HotspotAddressPicker.pick(candidates().filter { it.address !in foreign })
    }

    private fun finish(
        config: HotspotConfig,
        choice: AddressCandidate?,
        token: String,
    ): HotspotOutcome {
        server = choice?.let { startServer(it.address, token, guests) }
        val outcome =
            HotspotOutcome(
                started = true,
                failure = null,
                ssid = config.ssid,
                passphrase = config.passphrase,
                securityType = config.securityType,
                bands = config.bands,
                hostAddress = choice?.address,
                interfaceName = choice?.interfaceName,
                candidates = candidates().map { "${it.interfaceName}: ${it.address}" },
            )
        session = HostSession(outcome, server?.port, config.security)
        onEvent(
            if (choice == null) {
                "Hotspot läuft, aber keine Adresse erkannt"
            } else {
                "Hotspot läuft auf ${choice.interfaceName} (${choice.address})"
            },
        )
        return outcome
    }

    private fun failed(failure: HotspotFailure): HotspotOutcome =
        HotspotOutcome(
            started = false,
            failure = failure,
            ssid = null,
            passphrase = null,
            securityType = null,
            bands = null,
            hostAddress = null,
            interfaceName = null,
            candidates = emptyList(),
        )

    companion object {
        /** Standardport des Testservers. Ist er belegt, wählt das System einen freien. */
        const val DEFAULT_PORT = 8787

        /** Adressen aller Netze mit Internet-Fähigkeit. Ein LocalOnlyHotspot ist keins davon. */
        @Suppress("DEPRECATION")
        fun internetAddresses(context: Context): Set<String> {
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return emptySet()
            return connectivity.allNetworks
                .filter {
                    connectivity
                        .getNetworkCapabilities(it)
                        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                }.flatMap { connectivity.getLinkProperties(it)?.linkAddresses.orEmpty() }
                .mapNotNull { it.address?.hostAddress }
                .toSet()
        }
    }
}

/** Bindet mit dem Standardport, bei Belegung mit einem freien Port. `null`, wenn gar nichts bindet. */
private fun bindServer(
    address: String,
    token: String,
    guests: GuestTracker,
): BoundServer? {
    val netlab = NetlabServer(token = token, tracker = guests)
    val inet = InetAddress.getByName(address)
    val port =
        try {
            netlab.start(inet, HotspotHost.DEFAULT_PORT)
            netlab.boundAddress?.port
        } catch (_: BindException) {
            try {
                netlab.start(inet, 0)
                netlab.boundAddress?.port
            } catch (_: java.io.IOException) {
                null
            }
        } catch (_: java.io.IOException) {
            null
        }
    return port?.let { BoundServer(it, netlab::stop) }
}
