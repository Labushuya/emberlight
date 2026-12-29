package io.github.labushuya.emberlight.netlab.report

import io.github.labushuya.emberlight.netlab.capability.Capabilities
import io.github.labushuya.emberlight.netlab.capability.DeviceFacts
import io.github.labushuya.emberlight.netlab.capability.NetworkFact
import io.github.labushuya.emberlight.netlab.capability.Transport
import io.github.labushuya.emberlight.netlab.guest.ConnectPlan
import io.github.labushuya.emberlight.netlab.guest.SecurityChoice
import io.github.labushuya.emberlight.netlab.payload.PayloadSecurity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportBuilderTest {
    private val caps =
        Capabilities.summarize(
            DeviceFacts(
                sdkInt = 34,
                manufacturer = "Acme",
                model = "Phone 1",
                staApConcurrency = true,
                staConcurrencyLocalOnly = null,
                band5GHz = true,
                networks = listOf(NetworkFact(setOf(Transport.CELLULAR), validated = true, isDefault = true)),
                permissions = emptyList(),
                locationServicesEnabled = true,
            ),
        )
    private val meta = ReportMeta(appVersion = "4.0-test", createdAt = "2026-10-25 12:00")
    private val passphrase = "geheimesPasswort"
    private val ssid = "EL-Netz-Geheim"

    private val hotspot =
        HotspotOutcome(
            started = true,
            failure = null,
            ssid = ssid,
            passphrase = passphrase,
            securityType = "WPA2-PSK",
            bands = listOf("5 GHz"),
            hostAddress = "192.168.49.1",
            interfaceName = "ap0",
            candidates = listOf("ap0: 192.168.49.1"),
        )

    private val host =
        HostRun(
            hotspot = hotspot,
            timeline = listOf(TimelineEvent(0, "WLAN verbunden"), TimelineEvent(5_000, "WLAN getrennt")),
            heartbeatsMs = listOf(0, 60_000, 120_000, 300_000),
            runMs = 300_000,
            hotspotMs = 90_000,
            wifiAtStart = true,
        )

    private val guest =
        GuestRun(
            connect = ConnectOutcome(ok = true, millis = 4200, error = ErrorKind.NONE, reason = null),
            bound = listOf(ProbeResult("gebunden /ping", ok = true, millis = 12, error = ErrorKind.NONE)),
            upload = TransferResult(ok = true, bytes = 10_000_000, millis = 2_000, error = ErrorKind.NONE),
            unbound = ProbeResult("ungebunden /ping", ok = false, millis = null, error = ErrorKind.TIMEOUT),
            timeline = listOf(TimelineEvent(1_000, "Mobilfunk validiert"), TimelineEvent(9_000, "Verbindung verloren")),
            vpnActive = false,
        )

    private val text =
        ReportBuilder.build(meta, caps, RunSummary(Role.HOST, host, guest, GuestCount(total = 3, active = 2)))

    @Test
    fun containsAllMeasurementSections() {
        listOf("M1 ", "M2 ", "M3 ", "M4 ", "M5 ", "M6 ", "M7 ", "M8 ", "M9 ").forEach { id ->
            assertTrue(text.contains(id), "Abschnitt $id fehlt")
        }
    }

    @Test
    fun masksSsidAndPassphrase() {
        assertFalse(text.contains(ssid))
        assertFalse(text.contains(passphrase))
        assertTrue(text.contains("SSID: E*** (14 Zeichen)"))
        assertTrue(text.contains("Passwort: ******** (16 Zeichen)"))
    }

    @Test
    fun reportsWifiLossAndLongestPause() {
        assertTrue(text.contains("WLAN wurde durch den Hotspot getrennt"))
        assertTrue(text.contains("Längste Pause zwischen zwei Lebenszeichen: 3 min 0 s"))
        assertTrue(text.contains("Grenze überschritten"))
    }

    @Test
    fun reportsUploadThroughput() {
        assertTrue(text.contains("Upload 10 MB: ok, 2000 ms, 40.0 Mbit/s"))
    }

    @Test
    fun unboundFailureIsShownWithReason() {
        assertTrue(text.contains("Ungebunden (Standardnetz): ungebunden /ping: fehlgeschlagen (Zeitüberschreitung)"))
    }

    @Test
    fun reportsDeviceAndStageWithoutPersonalData() {
        assertTrue(text.contains("Gerät: Acme Phone 1, Android API 34, Stufe 1 (App, WifiNetworkSpecifier)"))
        assertTrue(text.contains("Gleichzeitige lokale Verbindung (STA-Concurrency): nicht verfügbar"))
    }

    @Test
    fun guestCountAppearsInM4() {
        assertTrue(text.contains("Gäste seit Start: 3"))
        assertTrue(text.contains("Davon aktiv (Kontakt in den letzten Minuten): 2"))
    }

    @Test
    fun lostConnectionIsExplainedInM9() {
        assertTrue(text.contains("Verlust um 00:00:09: Verbindung verloren"))
    }

    @Test
    fun failedHotspotNamesCause() {
        val failed = host.copy(hotspot = hotspot.copy(started = false, failure = HotspotFailure.INCOMPATIBLE_MODE))
        val report = ReportBuilder.build(meta, caps, RunSummary(Role.HOST, failed, null, null))
        assertTrue(report.contains("Hotspot: fehlgeschlagen (inkompatibler Modus, Tethering ist aktiv)"))
        assertTrue(report.contains("Keine Gast-Messung in diesem Lauf."))
    }

    @Test
    fun maskingHandlesEmptyAndShortValues() {
        assertEquals("(leer)", ReportBuilder.maskSsid(""))
        assertEquals("A*** (1 Zeichen)", ReportBuilder.maskSsid("A"))
        assertEquals("******** (0 Zeichen)", ReportBuilder.maskPassphrase(""))
    }

    private fun reportOf(
        host: HostRun? = null,
        guest: GuestRun? = null,
    ): String = ReportBuilder.build(meta, caps, RunSummary(Role.HOST, host, guest, null))

    @Test
    fun wifiIsNotEvaluableWhenItWasAlreadyOffAtStart() {
        val report = reportOf(host = host.copy(wifiAtStart = false, timeline = emptyList()))
        assertTrue(report.contains("Ergebnis: nicht auswertbar, WLAN war schon beim Start inaktiv"))
        assertFalse(report.contains("WLAN blieb verbunden"))
    }

    @Test
    fun wifiUnknownAtStartIsNotEvaluable() {
        val report = reportOf(host = host.copy(wifiAtStart = null, timeline = emptyList()))
        assertTrue(report.contains("Ergebnis: nicht auswertbar, WLAN-Zustand beim Start unbekannt"))
    }

    @Test
    fun wifiStayedConnectedOnlyWhenConnectedAtStart() {
        val report = reportOf(host = host.copy(timeline = emptyList()))
        assertTrue(report.contains("Ergebnis: WLAN blieb verbunden"))
    }

    @Test
    fun hotspotDurationIsNamedApartFromSessionRuntime() {
        assertTrue(text.contains("Hotspot-Dauer: 1 min 30 s"))
        assertTrue(text.contains("Messlauf: 5 min 0 s"))
    }

    @Test
    fun guestSectionNamesChoicesAbortAndVisibility() {
        val failed =
            guest.copy(
                connect =
                    ConnectOutcome(
                        ok = false,
                        millis = null,
                        error = ErrorKind.UNAVAILABLE_NETWORK,
                        reason = null,
                        abort = AbortReason.TIMEOUT,
                    ),
                plan = ConnectPlan.of(SecurityChoice.AUTO, 30, PayloadSecurity.TRANSITION, null, 34),
                visibility = TargetVisibility(VisibilityState.NOT_VISIBLE, null, 30_000, null, null, null),
            )
        val report = reportOf(guest = failed)
        assertTrue(
            report.contains(
                "Auswahl: Verschlüsselung Automatisch, angefragt WPA2, Angabe im Code WPA2/WPA3-Übergang, Zeitlimit 30 s",
            ),
        )
        assertTrue(report.contains("Verbindungsaufbau: fehlgeschlagen (Netz nicht verfügbar)"))
        assertTrue(report.contains("Abbruch: Zeitlimit abgelaufen"))
        assertTrue(report.contains("Zielnetz sichtbar: nein, 30 s beobachtet"))
    }

    @Test
    fun visibleTargetLineNamesNoNetwork() {
        val visible = TargetVisibility(VisibilityState.VISIBLE, 4_000, 10_000, "5 GHz", "WPA2", null)
        val report = reportOf(guest = guest.copy(visibility = visible))
        assertTrue(report.contains("Zielnetz sichtbar: ja, nach 4 s, Band 5 GHz, Verschlüsselung WPA2"))
        assertFalse(report.contains(ssid))
    }

    @Test
    fun earlyAbortIsNotPresentedAsKnownRefusal() {
        val early =
            guest.copy(
                connect =
                    ConnectOutcome(
                        ok = false,
                        millis = null,
                        error = ErrorKind.UNAVAILABLE_NETWORK,
                        reason = null,
                        abort = AbortReason.EARLY_UNAVAILABLE,
                    ),
            )
        val report = reportOf(guest = early)
        assertTrue(
            report.contains(
                "Abbruch: vor Ablauf des Zeitlimits von Android abgebrochen, Grund nicht angegeben " +
                    "(eine Ablehnung ist möglich, aber nicht belegbar)",
            ),
        )
    }

    @Test
    fun cellularStatesAreKeptApartPerPhase() {
        val cellular =
            CellularReport(
                simPresent = true,
                samples =
                    listOf(
                        CellularSample(CellularPhase.BEFORE, CellularState.AVAILABLE, millis = 800, reason = null),
                        CellularSample(
                            CellularPhase.DURING,
                            CellularState.FAILED,
                            millis = null,
                            reason = "Android stellt kein Mobilfunknetz bereit",
                        ),
                    ),
            )
        val report = reportOf(host = host.copy(cellular = cellular))
        assertTrue(report.contains("SIM vorhanden: ja"))
        assertTrue(report.contains("Mobilfunk vor dem Start: verfügbar, von Android nach 800 ms validiert"))
        assertTrue(
            report.contains("Mobilfunk während des Betriebs: ausgefallen (Android stellt kein Mobilfunknetz bereit)"),
        )
        assertTrue(report.contains("Mobilfunk nach dem Ende: nicht gemessen"))
    }

    @Test
    fun missingSimIsShownAsNoSim() {
        val cellular =
            CellularReport(
                simPresent = false,
                samples =
                    listOf(
                        CellularSample(CellularPhase.BEFORE, CellularState.NO_SIM, millis = null, reason = null),
                    ),
            )
        val report = reportOf(host = host.copy(cellular = cellular))
        assertTrue(report.contains("SIM vorhanden: nein"))
        assertTrue(report.contains("Mobilfunk vor dem Start: keine SIM"))
    }
}
