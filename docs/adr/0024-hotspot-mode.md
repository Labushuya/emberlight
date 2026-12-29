# ADR 0024: Hotspot-Modus beim Gastgeber

> **Teilweise ersetzt (29.12.2026):** [ADR 0028](0028-nur-eigenes-netz.md) streicht den Modus „vorhandenes WLAN“. Entscheidung 5 und der Nachtrag „Im vorhandenen WLAN weiter“ gelten nicht mehr.

Stand: Paket 4.2. Gerätetests teilweise (Testkatalog Abschnitt 15). Gemessen: WLAN am Gastgeber aus beendet den Hotspot auf dem Xperia 1 IV (Android 14), nicht auf dem Galaxy Note 20 Ultra (Android 10).

## Entscheidungen

1. **Baustein in `share:network`.** `HotspotController` steuert `startLocalOnlyHotspot` hinter `HotspotPlatform` und `InterfaceSource`, damit die Abläufe ohne Gerät testbar sind.
2. **Reservierungen halten.** Jede `LocalOnlyHotspotReservation` bleibt prozessweit erreichbar, auch verspätete. Bis Android 10 beendet `finalize()` einer alten Reservierung sonst den neuen Hotspot (MESSUNG-M4).
3. **Verlust selbst erkennen.** Zusätzlich zu `onStopped` prüft der Controller alle 2 s die Schnittstelle.
4. **Adresse.** Android nennt die Hotspot-Schnittstelle nicht. Zulässig sind private IPv4-Adressen auf `ap`, `swlan`, `softap` oder auf einer neu erschienenen `wlan`-Adresse, nie die eines Netzes mit Internet. Ohne passende Adresse scheitert der Start. Der Server bindet nur daran; Subnetz-, `Host`- und Beitrittsprüfung bleiben unverändert.
5. **Netzwahl.** Der Gastgeber wählt beim Start, der Hotspot ist vorausgewählt. Die App wechselt nie still: Nach einem Fehler bietet sie das vorhandene WLAN als Schaltfläche an, nach einem Prozess-Tod öffnet sie im Hotspot-Modus weder einen neuen Hotspot noch wechselt sie ins WLAN. Gespeichert wird nur die Netzart, nie Netzname oder Passwort.
6. **Lebenszyklus.** Hotspot und Server leben im Foreground-Service. „Zurück“, Hintergrund und Bildschirmsperre beenden den Space nicht; er endet über „Beenden“ oder das Space-Ende. Der Hotspot bleibt bis zum Ende des Nachlaufs. Die Regel steckt darin, dass der Dienst weder `onTaskRemoved` noch Aktivitäts-Ereignisse auswertet.
7. **QR-Codes.** Angezeigt werden nur lesbare Codes: zuerst `WIFI:` (mit Netzname und Passwort zum Abtippen), dann die Einladung `#i=`, immer nur einer. `#e2=` (ADR 0023) wird erst angezeigt, wenn ihn jemand liest (4.4, 4.7).
8. **Berechtigungen.** Bis API 32 genauer und ungefährer Standort plus eingeschalteter Standort, ab API 33 `NEARBY_WIFI_DEVICES` mit `neverForLocation`, ab API 37 wie bisher `ACCESS_LOCAL_NETWORK` (laut Android-Doku auch für eingehende Verbindungen nötig). Angefragt wird erst in der Einrichtung vor dem Start.

## Offen

- Teilnehmergrenze je Gerät und Band-Hinweis (5 GHz) sind nicht umgesetzt, die Messungen fehlen.
- Fällt der Hotspot im Betrieb aus, gibt es „neu starten“ oder „beenden“, keinen Wechsel ins WLAN.

## Nachtrag (nach Paket 4.2): Abbrechen, Weiter im WLAN, ehrliche Zustände

- **Abbrechen.** Während des Hotspot-Starts (Start, Fortsetzen, Neustart) bricht „Start abbrechen“ ab. Der Auftrag läuft nicht über den Befehlskanal, weil der Verarbeiter gerade wartet. Ein frischer Start geht auf Entwurf zurück, ein fortgesetzter Space bleibt unterbrochen, ein Neustart bleibt pausiert.
- **Offener Auftrag.** Android lässt je Prozess nur einen Hotspot-Auftrag zu und bietet kein Zurückziehen. Der Controller wartet beim nächsten Start, bis der alte beantwortet ist (höchstens 30 s). Die späte Reservierung wird wie bisher gehalten und geschlossen.
- **Im vorhandenen WLAN weiter.** Nach dem Verlust des Hotspots, nur nach Tippen. Server, Teilnehmer und Medien bleiben, Adresse und Einladung sind neu, Gäste scannen neu. Die Netzart wird gemerkt. Ohne WLAN bleibt der Space pausiert und die Ansicht erklärt es.
- **Nie Mobilfunk.** Als WLAN zählt nur ein Netz mit WLAN-Transport ohne VPN-Transport. Ein VPN über WLAN meldet beides und führte ins Internet.
- **Liste und Detail** zeigen den Stand des Betriebs, nicht nur den Datenbankstatus: „Unterbrochen“, „Pausiert“, „Hotspot wird gestartet“.
