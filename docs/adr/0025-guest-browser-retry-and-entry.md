# ADR 0025: Gäste ohne App, Wiederholen, Hinweise und Einstieg (Paket 4.7, AP 1 und 2)

> **Ersetzt (30.12.2026):** Der Weg ohne App ist entfernt ([ADR 0034](0034-nur-noch-die-app.md)).

Status: angenommen mit diesem PR.

## Kontext

Die Gäste-Seite läuft auf `http`, also ohne sicheren Kontext: kein Wake Lock, kein Service Worker, kein `crypto.subtle`. Ein Upload galt nach drei Versuchen (1, 3, 10 s) als endgültig fehlgeschlagen. Am Honor lud die Seite mit eingeschalteten mobilen Daten nicht (0 von 5), ohne sie 5 von 5 ([MESSUNG-M4.md](../MESSUNG-M4.md)).

## Entscheidung

- **Erneut** je Datei und für alle fehlgeschlagenen. Nicht angeboten bei Fehlern, die sich nie ändern (zu groß, Format, Dateiname).
- **Selbsttätig weiter** nur bei Netzfehlern und nur auf ein Ereignis hin: die Abfrage des Space gelingt nach einem Verlust wieder, der Browser meldet `online`, die Seite wird wieder sichtbar. Kein eigener Dauerversuch.
- **Verlassen:** Der Browser fragt nach, solange Uploads laufen, warten oder am Netz hängen.
- **Display:** nur Hinweis. Ein Wachhalten per Video bleibt ungemessen (AP 7).
- **Mobile Daten:** Hinweis in den Netzfehlern der Seite und beim Gastgeber am Code für WLAN und Einladung, weil eine nicht geladene Seite nichts erklären kann. Die Seite erkennt den Netztyp nicht.
- **Alte Browser:** `guest-check.js` (ES3) prüft die nötigen Funktionen und zeigt sonst Klartext. `Blob.arrayBuffer` hat einen Rückfall auf `FileReader`. `:focus` gilt als Rückfall für `:focus-visible`.
- **`#e2=`** ([ADR 0023](0023-qr-format-v2.md)): Die Seite liest nur den Aufbau und nimmt das Einladungsgeheimnis. **Die Signatur wird nicht geprüft**, Name, Gastgeber und Ende aus dem Code werden nicht genutzt und nichts gilt als geprüft. Ob das Geheimnis gilt, entscheidet der Server. `#i=` bleibt unverändert.
- **Eingebettete Ansichten:** Hinweis anhand der Browser-Kennung (Schätzung, kein Sperren).

## Folgen

- Ein Upload beginnt nach einem Abbruch weiter bei null. Das Fortsetzen ist AP 3 und 4.
- Die Browser-Tests dieses Pakets laufen über eine private IPv4-Adresse des Rechners, damit die Seite wie im Betrieb ohne sicheren Kontext läuft.
