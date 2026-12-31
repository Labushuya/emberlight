# ADR 0028: Nur eigenes Netz

Stand: 29.12.2026, Vorgabe des Nutzers. Gerätetests offen (Testkatalog Abschnitt 19). Ersetzt die Netzwahl aus [ADR 0024](0024-hotspot-mode.md) (Entscheidung 5 und „Im vorhandenen WLAN weiter“) sowie das Netz- und Fortsetzen-Verhalten im vorhandenen WLAN aus [ADR 0013](0013-schutz-gegen-manipulation.md) und [ADR 0017](0017-einrichtung-und-betrieb.md).

## Grundsatz

- Ein Space läuft nur in einem Netz, das das Handy des Gastgebers selbst anbietet. Nie in einem Netz, dem das Handy beigetreten ist, auch nicht im Heim-WLAN.
- Zugriff haben nur zugelassene Personen, die anwesend sind. Fremde lesen nicht mit.
- Ein Handy, das kein eigenes Netz anbieten kann, kann keinen Space öffnen. Dafür gibt es keinen Ersatzweg.

## Entscheidungen

1. **Ein Weg.** Der Modus „vorhandenes WLAN“ entfällt ganz: keine Netzwahl, kein Wechsel ins WLAN, keine Netzwechsel-Bestätigung. Der Space öffnet den eigenen Hotspot (`LocalOnlyHotspot`).
2. **Eine Quelle der Adresse.** Der Server bindet nur an die Adresse, die `Hotspot.start()` liefert. `share:server` fragt Android nach keinem anderen Netz. Die Build-Prüfung `checkServerOwnNetwork` bricht ab, wenn der Hauptquelltext des Servers es täte. `SpaceRunnerTest` prüft jeden Startweg.
3. **Verlust heißt Pause.** Geht der Hotspot aus, pausiert der Space. Der Gastgeber startet den Hotspot neu. Die App weicht nie aus.
4. **Nach dem Ende des Prozesses** bleibt der Space aktiv und unterbrochen, auch mit Akku-Ausnahme. Ein neuer Hotspot hat neue Zugangsdaten, deshalb öffnet ihn nur der Gastgeber („Fortsetzen“).
5. **Fehlerhilfe.** Erneut versuchen und den normalen Handy-Hotspot ausschalten. Fehlt die Berechtigung, führt ein Knopf in die Einrichtung. Kann das Gerät keinen Hotspot öffnen, sagt die Einrichtung das und lässt nicht starten.
6. **Daten.** Keine Room-Migration: Die Netzart stand nie in der Datenbank, nur in der Einstellungsdatei `emberlight.host-mode`. Sie wird nicht mehr gelesen. Vorhandene Spaces, auch unterbrochene aus dem vorhandenen WLAN, starten über den Hotspot. Port, Einladung, Teilnehmer und Medien bleiben.
7. **Offen für weitere eigene Netze.** Ein zweiter Weg, den das Handy selbst anbietet (normaler Handy-Hotspot, Wi-Fi Direct), wäre eine weitere Umsetzung von `Hotspot` in `share:network`. Er wird erst gebaut, wenn er gemessen ist.
8. **Debug-Einstieg.** Auch er läuft im Hotspot ([DEBUG-SERVER.md](../DEBUG-SERVER.md)).

## Folgen

- Ein PC oder Gast erreicht den Space nur, wenn er mit dem Hotspot verbunden ist.
- Große Gruppen sind durch die Zahl der Geräte begrenzt, die der Hotspot des Handys zulässt (nicht gemessen).
- Manche Handys verlieren beim Hosten ihr eigenes WLAN. Die App weist darauf nicht mehr eigens hin.
- Das QR-Format aus [ADR 0023](0023-qr-format-v2.md) bleibt unverändert. Seine Variante ohne WLAN-Zugang wird von der App nicht mehr gebraucht.
- Der Verkehr im Hotspot bleibt unverschlüsseltes HTTP. Wer das Hotspot-Passwort hat und mitschneidet, kann lesen.

## Nachtrag 31.12.2026: Neuer Hotspot, neue Einladung

Gemessen (2 von 2): Ein mit 0.3.0-rc.2 angelegter Space behielt nach Update und „Fortsetzen“ sein Einladungsgeheimnis. Eine alte Einladung wurde noch als Anfrage angenommen (202) und erschien beim Gastgeber zur Freigabe. Zugelassen wurde niemand ohne Tipp des Gastgebers.

- **„Fortsetzen“ und „Hotspot neu starten“ erneuern die Einladung**, über denselben Weg wie „Einladung erneuern“. Jeder alte QR-Code nennt ohnehin einen Hotspot, den es nicht mehr gibt. Das ersetzt in Entscheidung 6 das Bleiben der Einladung.
- **Reihenfolge:** erst der neue Hotspot, dann die neue Einladung, dann nimmt der Server wieder an und die App zeigt den QR-Code. Er enthält nie alte Angaben zusammen mit neuen. Scheitert das Erneuern, läuft der Server nicht: Ein fortgesetzter Space bleibt unterbrochen, ein pausierter pausiert.
- **Zugelassene Gäste** hängen nicht an der Einladung. Die Gast-App erkennt den Space am Schlüssel-Fingerabdruck aus dem QR-Code, der Server den Gast an seinem Zugangsschlüssel. Nach dem Scan kommen sie ohne neue Zulassung zurück. Entfernte bleiben draußen.
- **Offene Anfragen** verfallen wie beim Erneuern von Hand. Solange der Hotspot läuft, ändert sich nichts, auch nicht für die automatische Rückkehr eines Gasts.
- **Meldung bei fehlender Berechtigung:** Sie nennt nur, was fehlt (Berechtigung, Standort bis API 32). Zurück aus der Einrichtung verschwindet sie, wenn nichts mehr fehlt. Der Space startet dabei nicht von selbst.
