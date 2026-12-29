#!/usr/bin/env python3
"""Netlab-Messreihe (Paket 4.0). Koordiniert Gastgeber und Gäste über den Netlab-Automaten (androidTest).

Aufrufe:
  python -I messreihe.py funktionstest
  python -I messreihe.py paar --name A --host Note20 --gaeste Xperia Honor
  python -I messreihe.py dfall --host Note20 --gast Xperia

Ausgabe: nur feste Wörter, Zahlen und ja/nein. Jede Statuszeile wird sofort in die CSV geschrieben.
Nie ausgegeben oder geschrieben: Beitritts-Text, WLAN-Namen, BSSIDs, Passwörter, Seriennummern. Rohausgaben von
adb und am instrument werden nur gefiltert gelesen. Fehler werden als Exception-Name gemeldet, nie mit Text.

Geräte werden über das Modell erkannt (kein Seriennummern-Eintrag im Skript).
"""

from __future__ import annotations

import argparse
import csv
import os
import re
import shlex
import statistics
import subprocess
import sys
import threading
import time
from datetime import datetime
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

# adb aus dem PATH oder über NETLAB_ADB (Pfad zu adb.exe).
ADB = os.environ.get("NETLAB_ADB", "adb")
PKG = "io.github.labushuya.emberlight.netlab"
TEST_PKG = PKG + ".test"
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
TEST_CLASS = "io.github.labushuya.emberlight.netlab.automat"
STOP_ACTION = TEST_CLASS + ".STOP_HOST"
MODELLE = {"SM-N986B": "Note20", "XQ-CT54": "Xperia", "VER-N49": "Honor"}
# Ausgabeordner für die CSV. Über NETLAB_AUSGABE setzbar, Standard: Arbeitsordner.
AUSGABE = Path(os.environ.get("NETLAB_AUSGABE", "messung-automat"))
# Diese Schlüssel gehen weder auf die Konsole noch in die CSV.
GEHEIM = {"joinText"}
STATUS_RE = re.compile(r"^INSTRUMENTATION_STATUS: automat\.([^=]+)=(.*)$")
SPERRE_MAX_S = 600
SPERRE_PAUSE_S = 30


class Geraet:
    """Ein Handy. Die Seriennummer bleibt intern und wird nie ausgegeben."""

    def __init__(self, label: str, serial: str):
        self.label = label
        self._serial = serial

    def adb(self, *args: str, timeout: int = 120) -> str:
        cmd = [ADB, "-s", self._serial, *args]
        out = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace",
                             timeout=timeout, stdin=subprocess.DEVNULL)
        return out.stdout

    def shell(self, command: str, timeout: int = 120) -> str:
        return self.adb("shell", command, timeout=timeout)


def geraete_finden() -> dict[str, Geraet]:
    out = subprocess.run([ADB, "devices"], capture_output=True, text=True, encoding="utf-8", errors="replace",
                         stdin=subprocess.DEVNULL, timeout=30).stdout
    seriennummern = [z.split()[0] for z in out.splitlines()[1:] if z.strip().endswith("device")]
    result: dict[str, Geraet] = {}
    for serial in seriennummern:
        modell = subprocess.run([ADB, "-s", serial, "shell", "getprop", "ro.product.model"], capture_output=True,
                                text=True, stdin=subprocess.DEVNULL, timeout=30).stdout.strip()
        if modell in MODELLE:
            result[MODELLE[modell]] = Geraet(MODELLE[modell], serial)
    return result


class Protokoll:
    """Schreibt jede Statuszeile sofort in die CSV. Geheime Schlüssel werden verworfen."""

    def __init__(self, pfad: Path):
        pfad.parent.mkdir(parents=True, exist_ok=True)
        neu = not pfad.exists()
        self._datei = open(pfad, "a", newline="", encoding="utf-8")
        self._writer = csv.writer(self._datei)
        if neu:
            self._writer.writerow(["zeit", "lauf", "geraet", "schluessel", "wert"])
        self._lock = threading.Lock()

    def schreibe(self, lauf: str, geraet: str, schluessel: str, wert: str) -> None:
        if schluessel in GEHEIM:
            return
        with self._lock:
            self._writer.writerow([datetime.now().isoformat(timespec="seconds"), lauf, geraet, schluessel, wert])
            self._datei.flush()


class Lauf:
    def __init__(self) -> None:
        self.status: dict[str, str] = {}
        self.ok = False
        self.gesperrt = False


def _instrument_once(g: Geraet, methode: str, args: dict[str, str], protokoll: Protokoll, lauf_id: str,
                     on_status=None) -> Lauf:
    teile = ["am", "instrument", "-w", "-r", "-e", "class", f"{TEST_CLASS}.{methode}"]
    if os.environ.get("NETLAB_NO_HIDDEN") == "1":
        # Versteckte WifiManager-Schnittstellen (Match-Callback) auf Android 10. Nur für die Zuordnungsmessung.
        teile.insert(2, "--no-hidden-api-checks")
    for k, v in args.items():
        teile += ["-e", k, str(v)]
    teile.append(f"{TEST_PKG}/{RUNNER}")
    befehl = " ".join(shlex.quote(t) for t in teile)  # adb shell verkettet die Argumente: sicher quoten
    proc = subprocess.Popen([ADB, "-s", g._serial, "shell", befehl], stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, text=True, encoding="utf-8",
                            errors="replace")
    lauf = Lauf()
    for zeile in proc.stdout:  # type: ignore[union-attr]
        zeile = zeile.rstrip("\r\n")
        m = STATUS_RE.match(zeile)
        if m:
            schluessel, wert = m.group(1), m.group(2)
            lauf.status[schluessel] = wert
            if schluessel == "status" and wert == "gesperrt":
                lauf.gesperrt = True
            protokoll.schreibe(lauf_id, g.label, schluessel, wert)
            if on_status:
                on_status(schluessel, wert)
        elif zeile.startswith("OK ("):
            lauf.ok = True
    proc.wait()
    return lauf


def instrument(g: Geraet, methode: str, args: dict[str, str], protokoll: Protokoll, lauf_id: str,
              on_status=None) -> Lauf:
    """Startet einen Instrumentation-Lauf. Bei gesperrtem Bildschirm wird bis zu 10 Minuten gewartet."""
    verstrichen = 0
    while True:
        lauf = _instrument_once(g, methode, args, protokoll, lauf_id, on_status)
        if not lauf.gesperrt or verstrichen >= SPERRE_MAX_S:
            return lauf
        protokoll.schreibe(lauf_id, g.label, "sperre", "wartet")
        time.sleep(SPERRE_PAUSE_S)
        verstrichen += SPERRE_PAUSE_S


def stopp_signal(g: Geraet) -> None:
    g.shell(f"am broadcast -a {STOP_ACTION} -p {TEST_PKG.removesuffix('.test')}")


def wlan_schalten(g: Geraet, an: bool) -> None:
    # Die Freigabe betrifft nur svc wifi. Kein Root, keine weiteren Einstellungen.
    g.shell(f"svc wifi {'enable' if an else 'disable'}")


def wlan_an(g: Geraet) -> bool:
    return "enabled" in g.shell("cmd wifi status").lower()


class Gastgeber:
    """Läuft in einem Hintergrundthread. Liefert den Beitritts-Text, sobald der Hotspot steht."""

    def __init__(self, g: Geraet, protokoll: Protokoll, lauf_id: str, methode: str, args: dict[str, str]):
        self.g = g
        self.join: str | None = None
        self.status: dict[str, str] = {}
        self.lauf: Lauf | None = None

        def on_status(schluessel: str, wert: str) -> None:
            if schluessel == "joinText":
                self.join = wert
            self.status[schluessel] = wert

        self._thread = threading.Thread(
            target=lambda: setattr(self, "lauf", instrument(g, methode, args, protokoll, lauf_id, on_status)),
            daemon=True,
        )
        self._thread.start()

    def warte_auf_join(self, timeout_s: int = 240) -> bool:
        end = time.time() + timeout_s
        while time.time() < end:
            if self.join is not None or not self._thread.is_alive():
                break
            time.sleep(1)
        return self.join is not None

    def beendet(self) -> bool:
        return not self._thread.is_alive()

    def stoppen(self) -> None:
        stopp_signal(self.g)

    def warten(self, timeout_s: int) -> None:
        self._thread.join(timeout_s)


def _ms(wert: str | None) -> int | None:
    try:
        return int(wert) if wert not in (None, "") else None
    except ValueError:
        return None


def gast_beitritt(g: Geraet, join: str, prot: Protokoll, lauf_id: str, measure: int = 1, loss_s: int = 0,
                  host: Gastgeber | None = None) -> dict:
    """Ein Beitritt mit optionaler Messung. Bei loss_s > 0 bleibt der Gast danach verbunden, bis der Hotspot endet."""

    def on_status(schluessel: str, wert: str) -> None:
        # Der Gast meldet "bereit", sobald die Verlustbeobachtung steht. Erst dann stoppt der Gastgeber.
        if schluessel.endswith("verlustBereit") and host is not None:
            host.stoppen()

    args = {"joinText": join, "repeats": "1", "measure": str(measure), "holdLossSec": str(loss_s)}
    lauf = instrument(g, "GuestAutomationTest#guestJoin", args, prot, lauf_id, on_status)
    s = lauf.status
    return {
        "verbunden": s.get("rep1.verbunden") == "ja",
        "ms": _ms(s.get("rep1.verbindungMs")),
        "fehler": s.get("rep1.fehler", "keiner"),
        "dialog": s.get("rep1.systemdialog") == "ja",
        "gebunden": s.get("rep1.gebunden") == "ja",
        "ungebunden": s.get("rep1.ungebunden") == "ja",
        "upload": s.get("rep1.upload") == "ja",
        "vpn": s.get("rep1.vpn") == "ja",
        "verlust_epoch": _ms(s.get("rep1.verlustEpochMs")),
        "verlust_gesehen": s.get("rep1.verlustGesehen") == "ja",
        "getrennt": s.get("rep1.getrennt") == "ja",
        "status": s,
    }


def sichtbarkeit(g: Geraet, join: str, prot: Protokoll, lauf_id: str) -> dict:
    lauf = instrument(g, "GuestAutomationTest#scanVisibility", {"joinText": join, "timeoutSec": "120"}, prot, lauf_id)
    return lauf.status


def diagnose(g: Geraet, join: str, prot: Protokoll, lauf_id: str) -> dict:
    lauf = instrument(g, "GuestAutomationTest#diagnosisWpaVariants", {"joinText": join, "timeoutSec": "90"}, prot,
                      lauf_id)
    return lauf.status


def paar(name: str, host_label: str, gast_labels: list[str], geraete: dict[str, Geraet], prot: Protokoll) -> dict:
    """Ein Gastgeber, zwei Gäste. Ein Probelauf, bei Erfolg auf fünf Beitritte. Bei Misserfolg Diagnose."""
    host_g = geraete[host_label]
    gaeste = [geraete[l] for l in gast_labels]
    lauf_id = f"paar-{name}"
    ergebnis: dict = {"paar": name, "host": host_label, "gaeste": gast_labels, "beitritte": [], "diagnose": None,
                      "verlust_s": None}
    print(f"Paar {name}: Gastgeber {host_label}, Gäste {', '.join(gast_labels)}")
    host = Gastgeber(host_g, prot, lauf_id + "-host", "HostAutomationTest#hostRun", {"holdSec": "1800"})
    try:
        if not host.warte_auf_join():
            print(f"Paar {name}: Hotspot nicht bereit")
            host.stoppen()
            host.warten(60)
            ergebnis["ende"] = "hotspot-nicht-bereit"
            return ergebnis
        ergebnis["hotspot"] = host.status.get("hotspot.fehler", "keiner")
        ergebnis["verschluesselung"] = host.status.get("hotspot.verschluesselung", "unbekannt")
        join = host.join
        assert join is not None

        # Probelauf: der erste Gast, der funktioniert, trägt den Lauf.
        erster: Geraet | None = None
        for g in gaeste:
            sichtbar = sichtbarkeit(g, join, prot, lauf_id + f"-{g.label}-sicht")
            ergebnis.setdefault("sicht", {})[g.label] = sichtbar
            r = gast_beitritt(g, join, prot, lauf_id + f"-{g.label}-probe")
            ergebnis["beitritte"].append((g.label, r))
            print(f"Paar {name} Probelauf {g.label}: verbunden {'ja' if r['verbunden'] else 'nein'}")
            if r["verbunden"]:
                erster = g
                break
        if erster is None:
            for g in gaeste:
                ergebnis["diagnose"] = diagnose(g, join, prot, lauf_id + f"-{g.label}-diag")
                break
            ergebnis["ende"] = "probelauf-fehlgeschlagen"
            host.stoppen()
            host.warten(60)
            return ergebnis

        # Auf fünf Beitritte ergänzen, abwechselnd die Gäste. Der fünfte Beitritt misst den Verlust.
        reihenfolge = [erster] + [g for g in gaeste if g is not erster]
        for nummer in range(2, 6):
            g = reihenfolge[(nummer - 1) % len(reihenfolge)]
            loss = 120 if nummer == 5 else 0
            if nummer == 2:
                ergebnis.setdefault("sicht", {})[g.label] = sichtbarkeit(g, join, prot, lauf_id + f"-{g.label}-sicht")
            r = gast_beitritt(g, join, prot, lauf_id + f"-{g.label}-{nummer}", loss_s=loss,
                              host=host if loss else None)
            ergebnis["beitritte"].append((g.label, r))
            print(f"Paar {name} Beitritt {nummer} von 5 ({g.label}): {'ja' if r['verbunden'] else 'nein'}")
            if loss and r["verlust_gesehen"] and r["verlust_epoch"] is not None:
                stop_epoch = _ms(host.status.get("stopEpochMs"))
                if stop_epoch is not None:
                    ergebnis["verlust_s"] = round((r["verlust_epoch"] - stop_epoch) / 1000, 1)

        if not host.beendet():
            host.stoppen()
        host.warten(120)
        if not host.beendet():
            host.stoppen()
            host.warten(60)
        ergebnis["ende"] = "ok"
        return ergebnis
    finally:
        if not host.beendet():
            host.stoppen()
            host.warten(60)


def dfall(host_label: str, gast_label: str, geraete: dict[str, Geraet], prot: Protokoll) -> dict:
    """Kernfall D: WLAN aus, mobile Daten an, Hotspot 5 Minuten, einmal Gastbeitritt. WLAN danach immer an."""
    host_g = geraete[host_label]
    gast = geraete[gast_label]
    lauf_id = f"d-{host_label}"
    ergebnis: dict = {"host": host_label, "gast": gast_label}
    wlan_schalten(host_g, an=False)
    try:
        host = Gastgeber(host_g, prot, lauf_id + "-host", "HostAutomationTest#hostRun",
                         {"dwellSec": "300", "holdSec": "600"})
        try:
            if not host.warte_auf_join():
                ergebnis["ende"] = "hotspot-nicht-bereit"
                return ergebnis
            join = host.join
            assert join is not None
            time.sleep(120)
            r = gast_beitritt(gast, join, prot, lauf_id + "-gast", measure=0)
            ergebnis["gast_verbunden"] = r["verbunden"]
            host.warten(400)
            ergebnis["ende"] = "ok"
        finally:
            if not host.beendet():
                host.stoppen()
                host.warten(60)
    finally:
        # Immer zurück: WLAN wieder an, auch bei Fehlern.
        wlan_schalten(host_g, an=True)
    return ergebnis


ZUORDNUNG_VARIANTEN = ("a", "b", "c", "d")


def zuordnung_paar(name: str, host_label: str, gast_label: str, geraete: dict[str, Geraet], prot: Protokoll,
                   wlan_aus: bool = False) -> None:
    """Ein Gastgeber, ein Gast. Jede Anfragevariante bekommt eine eigene Hotspot-Sitzung mit neuem Namen, sonst
    verbindet Android nach einer Freigabe (Variante a) die Folgevarianten ohne Zuordnung. Nur Ja/Nein und Zahlen
    ausgeben. Mit wlan_aus: WLAN des Gastes für die Messung aus (Diagnose). Danach immer an."""
    gast = geraete[gast_label]
    if wlan_aus:
        wlan_schalten(gast, an=False)
    try:
        for v in ZUORDNUNG_VARIANTEN:
            host = Gastgeber(geraete[host_label], prot, f"z-{name}-{v}-host", "HostAutomationTest#hostRun",
                             {"holdSec": "600"})
            try:
                if not host.warte_auf_join():
                    print(f"Paar {name} Variante {v}: Hotspot nicht bereit")
                    continue
                join = host.join
                assert join is not None
                s = instrument(gast, "MatchProbeTest#matchProbe",
                               {"joinText": join, "variant": v, "timeoutSec": "90"}, prot, f"z-{name}-{v}").status
                p = f"m.{v}."
                print(f"Paar {name} Variante {v}: Treffer {s.get(p + 'treffer', '-')}, "
                      f"Fenster zeigt Ziel {s.get(p + 'fenster.zielEnde', '-')}, "
                      f"verbunden {s.get(p + 'verbunden', '-')}, Auswahl {s.get(p + 'auswahl', '-')}")
            finally:
                host.stoppen()
                host.warten(90)
    finally:
        if wlan_aus:
            wlan_schalten(gast, an=True)


def uhr_versatz(g: Geraet) -> int:
    """Versatz der Geräteuhr gegen den PC in ms (Gerät minus PC). adb-Aufruf zwischen zwei PC-Zeitpunkten geklammert."""
    vor = time.time() * 1000
    dev = int(g.shell("date +%s%3N", timeout=30).strip())
    nach = time.time() * 1000
    return round(dev - (vor + nach) / 2)


def beitritt_serie(host_label: str, gast_label: str, geraete: dict[str, Geraet], prot: Protokoll, wdh: int) -> None:
    """Netlab-Gastweg (Oberfläche, Systemdialog bestätigen, Messungen) mit je einer Hotspot-Sitzung pro Beitritt,
    damit jede Verbindung neu zugeordnet wird. Der letzte Beitritt misst den Verlust nach dem Stopp des Gastgebers.
    Die Verlustzeit wird um den Uhrenversatz beider Geräte gegen den PC korrigiert."""
    gast = geraete[gast_label]
    host_g = geraete[host_label]
    for n in list(range(1, wdh + 1)) + ["verlust"]:
        verlust = n == "verlust"
        lauf = f"B-{host_label}-{gast_label}-{n}"
        host = Gastgeber(host_g, prot, lauf + "-host", "HostAutomationTest#hostRun", {"holdSec": "900"})
        try:
            if not host.warte_auf_join():
                print(f"Beitritt {host_label}->{gast_label} {n}: Hotspot nicht bereit")
                continue
            join = host.join
            assert join is not None
            # Der Gast-Weg der App bricht nach 30 s ab. Deshalb erst warten, bis der Hotspot im Scan sichtbar ist.
            sicht = sichtbarkeit(gast, join, prot, lauf + "-sicht")
            print(f"Sichtbar {host_label}->{gast_label} {n}: {sicht.get('scan.sichtbar', '-')}, "
                  f"Sekunden {sicht.get('scan.sekunden', '-')}")
            off_h = uhr_versatz(host_g) if verlust else 0
            off_g = uhr_versatz(gast) if verlust else 0
            r = gast_beitritt(gast, join, prot, lauf, measure=1, loss_s=120 if verlust else 0,
                              host=host if verlust else None)
            st = r["status"]
            zeile = (f"Beitritt {host_label}->{gast_label} {n}: verbunden {'ja' if r['verbunden'] else 'nein'}, "
                     f"Ms {r['ms'] if r['ms'] is not None else '-'}, gebunden {'ja' if r['gebunden'] else 'nein'}, "
                     f"ungebunden {'ja' if r['ungebunden'] else 'nein'}, Upload {'ja' if r['upload'] else 'nein'}, "
                     f"VPN {'ja' if r['vpn'] else 'nein'}, Fehler {r['fehler']}, "
                     f"Netz {st.get('rep1.netz', '-')}")
            if verlust:
                stopp = _ms(host.status.get("stopEpochMs"))
                if r["verlust_gesehen"] and r["verlust_epoch"] is not None and stopp is not None:
                    korr = (r["verlust_epoch"] - off_g) - (stopp - off_h)
                    zeile += f", Verlust {round(korr / 1000, 2)} s (uhrkorrigiert, Versatz {off_h}/{off_g} ms)"
                else:
                    zeile += ", Verlust nicht gesehen"
                zeile += f", danach {st.get('rep1.netzNachVerlust', '-')}"
            print(zeile)
        finally:
            host.stoppen()
            host.warten(90)


def reihe_paar(name: str, host_label: str, gast_label: str, variante: str, wdh: int,
               geraete: dict[str, Geraet], prot: Protokoll) -> None:
    """Wiederholungen des besten Wegs (Zuordnung über den Match-Callback). Je Wiederholung eine eigene
    Hotspot-Sitzung, damit keine Freigabe aus der vorigen Verbindung wirkt. Misst Sekunden bis verbunden."""
    gast = geraete[gast_label]
    for n in range(1, wdh + 1):
        host = Gastgeber(geraete[host_label], prot, f"R-{name}-{n}-host", "HostAutomationTest#hostRun", {"holdSec": "300"})
        try:
            if not host.warte_auf_join():
                print(f"Reihe {name} {n}: Hotspot nicht bereit")
                continue
            join = host.join
            assert join is not None
            s = instrument(gast, "MatchProbeTest#matchProbe",
                           {"joinText": join, "variant": variante, "timeoutSec": "60"}, prot, f"R-{name}-{n}").status
            p = f"m.{variante}."
            print(f"Reihe {name} {n} ({host_label}->{gast_label}, {variante}): verbunden {s.get(p + 'verbunden', '-')}, "
                  f"Sekunden {round(int(s[p + 'verbundenMs']) / 1000, 1) if s.get(p + 'verbundenMs') else '-'}, "
                  f"Treffer {s.get(p + 'treffer', '-')}, Trennung ms {s.get(p + 'trennungMs', '-')}")
        finally:
            host.stoppen()
            host.warten(90)


def join_teile(raw: str) -> tuple[str, str]:
    """Liest SSID und Passwort aus dem Beitritts-Text. Die Werte bleiben im Speicher, sie werden nie ausgegeben."""
    q = parse_qs(urlsplit(raw.strip()).query)
    return q["ssid"][0], q["pass"][0]


def netz_zeilen(g: Geraet, ssid: str | None) -> tuple[int, str | None, str | None]:
    """Zählt die gespeicherten Netze. Liefert die Netz-ID des Test-Hotspots und die ID des aktuellen Netzes.
    Die Zeilen selbst bleiben intern, nur Zahlen und IDs werden weitergegeben."""
    zeilen = []
    test_id = None
    aktuell = None
    for z in g.shell("cmd wifi list-networks", timeout=60).splitlines():
        teile = z.split()
        if not teile or not teile[0].isdigit():
            continue
        zeilen.append(teile[0])
        if ssid and ssid in z:
            test_id = teile[0]
        if "CURRENT" in z:
            aktuell = teile[0]
    return len(zeilen), test_id, aktuell


def wlan_eintrag(g: Geraet, raw: str, ssid: str, pw: str, prot: Protokoll, lauf_id: str, modus: str,
                 host: Gastgeber | None = None) -> dict:
    """Ein Beitritt über cmd wifi (normales WLAN). Modus `verfuegbar` misst den Verbindungsaufbau,
    Modus `verlust` misst die Zeit vom Hotspot-Stopp bis zur Verlustmeldung."""
    watch: dict[str, str] = {}
    bereit = threading.Event()

    def on_status(schluessel: str, wert: str) -> None:
        if schluessel == "wlan.bereit":
            bereit.set()

    def beobachten() -> None:
        args = {"joinText": raw, "mode": modus, "holdSec": "120" if modus == "verfuegbar" else "300"}
        watch.update(instrument(g, "MatchProbeTest#wlanWatch", args, prot, lauf_id + "-watch", on_status).status)

    t = threading.Thread(target=beobachten, daemon=True)
    t.start()
    ergebnis: dict = {"modus": modus}
    if not bereit.wait(60):
        ergebnis["ende"] = "beobachtung-nicht-bereit"
        t.join(10)
        return ergebnis
    if modus == "verfuegbar":
        t_start = time.time() * 1000
        ergebnis["befehl"] = "ja" if wlan_verbinden(g, ssid, pw) else "nein"
        t.join(150)
        ver = _ms(watch.get("wlan.verfuegbarEpoch"))
        ergebnis["verfuegbar"] = ver is not None
        ergebnis["verbindenMs"] = round(ver - t_start) if ver is not None else None
    else:
        # Der Gast ist bereits verbunden. Der Gastgeber stoppt, danach misst der Verlust.
        stopp_epoch = None
        if host is not None:
            host.stoppen()
            host.warten(60)
            stopp_epoch = _ms(host.status.get("stopEpochMs"))
        t.join(330)
        verlust = _ms(watch.get("wlan.verlorenEpoch"))
        ergebnis["verlust"] = verlust is not None
        ergebnis["verlustMs"] = round(verlust - stopp_epoch) if verlust and stopp_epoch else None
    return ergebnis


def wlan_verbinden(g: Geraet, ssid: str, pw: str) -> bool:
    """Speichert und verbindet über cmd wifi. Der Befehl enthält das Passwort, er wird nie angezeigt oder gespeichert."""
    befehl = "cmd wifi connect-network " + " ".join(shlex.quote(t) for t in [ssid, "wpa2", pw])
    out = g.shell(befehl, timeout=90).lower()
    return not any(w in out for w in ("fail", "error", "exception", "unknown"))


def wlan_paar(host_label: str, gast_label: str, geraete: dict[str, Geraet], prot: Protokoll, wdh: int) -> None:
    """WLAN-Beitritt: ein Gastgeber, ein Gast. Vorher und nachher wird die Zahl gespeicherter Netze verglichen."""
    gast = geraete[gast_label]
    lauf = f"w-{host_label}-{gast_label}"
    vorher_anzahl, _, vorher_aktuell = netz_zeilen(gast, None)
    print(f"WLAN {host_label} zu {gast_label}: gespeicherte Netze vorher {vorher_anzahl}")
    host = Gastgeber(geraete[host_label], prot, lauf + "-host", "HostAutomationTest#hostRun", {"holdSec": "3600"})
    ssid = pw = ""
    try:
        if not host.warte_auf_join():
            print(f"WLAN {host_label} zu {gast_label}: Hotspot nicht bereit")
            return
        raw = host.join
        assert raw is not None
        ssid, pw = join_teile(raw)
        _, bereits, _ = netz_zeilen(gast, ssid)
        if bereits is not None:
            print(f"WLAN {host_label} zu {gast_label}: Netz schon gespeichert, Abbruch ohne Änderung")
            return
        for n in range(1, wdh + 1):
            e = wlan_eintrag(gast, raw, ssid, pw, prot, f"{lauf}-{n}", "verfuegbar")
            _, eigene, _ = netz_zeilen(gast, ssid)
            if eigene is not None:
                # Nur der eigene Eintrag, über seine ID, und erst nach dem Treffer auf den Test-Hotspot.
                g_aktiv = instrument(gast, "GuestAutomationTest#networkState",
                                     {"label": f"{lauf}-{n}-nachVerbindung"}, prot, f"{lauf}-{n}-netz")
                print(f"WLAN {host_label} zu {gast_label} Wdh {n}: Befehl {e.get('befehl', '-')}, "
                      f"verfuegbar {'ja' if e.get('verfuegbar') else 'nein'}, Ms {e.get('verbindenMs', '-')}, "
                      f"Netz {g_aktiv.status.get(f'netz.{lauf}-{n}-nachVerbindung', '-')}")
                wlan_vergessen(gast, eigene)
            else:
                print(f"WLAN {host_label} zu {gast_label} Wdh {n}: kein eigener Eintrag gefunden")
        # Verlust: Gast verbindet, Hotspot stoppt, Zeit bis zur Verlustmeldung.
        e = wlan_eintrag(gast, raw, ssid, pw, prot, f"{lauf}-verlust", "verfuegbar")
        if e.get("verfuegbar"):
            _, eigene, _ = netz_zeilen(gast, ssid)
            e = {**e, **wlan_eintrag(gast, raw, ssid, pw, prot, f"{lauf}-verlust", "verlust", host=host)}
            print(f"WLAN {host_label} zu {gast_label} Verlust: gesehen {'ja' if e.get('verlust') else 'nein'}, "
                  f"Ms {e.get('verlustMs', '-')}")
            if eigene is not None:
                wlan_vergessen(gast, eigene)
    finally:
        if not host.beendet():
            host.stoppen()
            host.warten(60)
        if ssid:
            nachher_anzahl, rest, aktuell = netz_zeilen(gast, ssid)
            if rest is not None:
                print(f"WLAN {host_label} zu {gast_label}: eigener Eintrag noch vorhanden, nicht entfernt")
            print(f"WLAN {host_label} zu {gast_label}: gespeicherte Netze nachher {nachher_anzahl}, "
                  f"vorher {vorher_anzahl}, altes Netz wieder aktiv {'ja' if aktuell == vorher_aktuell else 'nein'}")


def wlan_vergessen(g: Geraet, netz_id: str) -> None:
    g.shell(f"cmd wifi forget-network {netz_id}", timeout=60)


def funktionstest(geraete: dict[str, Geraet], prot: Protokoll) -> None:
    for label, g in geraete.items():
        lauf_id = f"funk-{label}"
        status = instrument(g, "GuestAutomationTest#networkState", {"label": "funktion"}, prot, lauf_id).status
        print(f"Funktionstest {label}: Netzzustand {'ja' if 'netz.funktion' in status else 'nein'}")
        host = Gastgeber(g, prot, lauf_id + "-host", "HostAutomationTest#hostRun", {"holdSec": "20"})
        host.warten(200)
        print(f"Funktionstest {label}: Hotspot {'ja' if host.status.get('hotspot.gestartet') == 'ja' else 'nein'}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Netlab-Messreihe")
    sub = parser.add_subparsers(dest="befehl", required=True)
    sub.add_parser("funktionstest")
    p = sub.add_parser("paar")
    p.add_argument("--name", required=True)
    p.add_argument("--host", required=True)
    p.add_argument("--gaeste", nargs="+", required=True)
    d = sub.add_parser("dfall")
    d.add_argument("--host", required=True)
    d.add_argument("--gast", required=True)
    z = sub.add_parser("zuordnung")
    z.add_argument("--paar", action="append", required=True, help="Name:Gastgeber:Gast")
    z.add_argument("--wlan-aus", action="store_true", help="Gast-WLAN für die Messung aus (Diagnose)")
    rr = sub.add_parser("reihe")
    rr.add_argument("--paar", action="append", required=True, help="Name:Gastgeber:Gast:Variante")
    rr.add_argument("--wdh", type=int, default=5)
    b = sub.add_parser("beitritt")
    b.add_argument("--host", required=True)
    b.add_argument("--gast", required=True)
    b.add_argument("--wdh", type=int, default=5)
    w = sub.add_parser("wlan")
    w.add_argument("--host", required=True)
    w.add_argument("--gast", required=True)
    w.add_argument("--wdh", type=int, default=5)
    args = parser.parse_args()

    geraete = geraete_finden()
    fehlend = [l for l in MODELLE.values() if l not in geraete]
    if fehlend:
        print("Fehlende Geräte: " + ", ".join(fehlend))
    prot = Protokoll(AUSGABE / "messreihe.csv")
    try:
        if args.befehl == "funktionstest":
            funktionstest(geraete, prot)
        elif args.befehl == "paar":
            e = paar(args.name, args.host, args.gaeste, geraete, prot)
            zusammenfassung(e)
        elif args.befehl == "zuordnung":
            for eintrag in args.paar:
                name, host_label, gast_label = eintrag.split(":")
                zuordnung_paar(name, host_label, gast_label, geraete, prot, wlan_aus=args.wlan_aus)
        elif args.befehl == "reihe":
            for eintrag in args.paar:
                name, host_label, gast_label, variante = eintrag.split(":")
                reihe_paar(name, host_label, gast_label, variante, args.wdh, geraete, prot)
        elif args.befehl == "beitritt":
            beitritt_serie(args.host, args.gast, geraete, prot, args.wdh)
        elif args.befehl == "wlan":
            wlan_paar(args.host, args.gast, geraete, prot, args.wdh)
        elif args.befehl == "dfall":
            e = dfall(args.host, args.gast, geraete, prot)
            print(f"D {args.host}: Gast verbunden {'ja' if e.get('gast_verbunden') else 'nein'}, Ende {e.get('ende')}")
    except Exception as exc:  # Nur der Typ, nie die Meldung (sie kann Befehlsargumente enthalten).
        print(f"Abbruch: {type(exc).__name__}")
        return 1
    return 0


def zusammenfassung(e: dict) -> None:
    b = e.get("beitritte", [])
    ok = [r for _, r in b if r["verbunden"]]
    ms = [r["ms"] for r in ok if r["ms"] is not None]
    print(f"Paar {e['paar']}: Beitritte {len(ok)} von {len(b)}, "
          f"Median {statistics.median(ms) if ms else '-'} ms, Maximum {max(ms) if ms else '-'} ms, "
          f"Verlust {e.get('verlust_s', '-')} s, Ende {e.get('ende')}")


if __name__ == "__main__":
    sys.exit(main())
