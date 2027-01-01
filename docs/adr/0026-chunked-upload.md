# ADR 0026: Senden in Stücken mit Pause und Fortsetzen (Paket 4.7, AP 3 und 4)

> **Teilweise ersetzt (30.12.2026):** Die Aussagen zur Gäste-Seite entfallen ([ADR 0034](0034-nur-noch-die-app.md)). Das Senden in Stücken nutzt die Gast-App weiter.

Status: angenommen mit diesem PR.

## Kontext

Ein Upload lief als ein `POST /api/v1/media`. Jeder Abbruch (Display aus, WLAN weg, Neuladen) begann bei null. Die Seite hat auf `http` weder Service Worker noch `crypto.subtle`.

## Entscheidung

| Route | Zweck |
|---|---|
| `POST /api/v1/uploads` `{name, size, fingerprint}` | anlegen oder den eigenen offenen Upload gleicher Größe und Wiedererkennung liefern; Antwort `{uploadId, offset, chunkSize}` |
| `PUT /api/v1/uploads/{id}?offset=N` | ein Stück bis 4 MiB; falscher Stand: `409 wrong_offset` mit `offset`; läuft schon eine Anfrage: `409 upload_busy` |
| `POST /api/v1/uploads/{id}/complete` `{crc32, keepLocation}` | Prüfsumme, dann dieselbe Prüfkette wie beim Upload in einem Stück |
| `DELETE /api/v1/uploads/{id}` | verwerfen |

- **Ablage:** `upload-<id>.part` (Länge = Stand) und `upload-<id>.meta` im Space-Ordner, keine Datenbank-Migration. Bei Verbindungsabbruch bleiben die empfangenen Bytes.
- **Besitz:** nur der Teilnehmer, der angelegt hat. Für alle anderen `404`.
- **Grenzen:** je Teilnehmer 8 offene Uploads; angekündigte Bytes je Teilnehmer höchstens `max(Video-Grenze, halbes Space-Limit)`. An der Grenze weicht der älteste ruhende Teilstand desselben Teilnehmers. Eine Grenze über alle Teilnehmer gibt es nicht: Teilstände anderer dürfen niemanden aussperren, und fremde Teilstände zu verdrängen könnte einen pausierten Upload kosten. Die Gesamtzahl ist durch höchstens 50 aktive Teilnehmer auf 400 begrenzt, die Bytes durch das Space-Limit. Die zwei bzw. vier Upload-Plätze (ADR 0013) gelten für Stücke und Abschluss.
- **Speicher:** Ein offener Upload belegt nur die empfangenen Bytes und höchstens das gerade laufende Stück, gegenüber jedem Weg des Hochladens. Die angekündigte Größe wird nicht reserviert, sonst könnten wenige `begin` ohne ein Byte den Space sperren. `begin` lehnt ab, was im Moment nicht passt. Jedes Stück prüft und belegt seinen Platz in einem Zug; fehlt er, kommt `507`, der Teilstand bleibt, die Seite hält die Warteschlange an und versucht es nicht von selbst erneut. Die Obergrenze des Space gilt außerdem bei der Übernahme jeder Datei.
- **Sperre:** Teilstände werden nur unter derselben Sperre angelegt, durchgesehen und verworfen. `begin` prüft darin, ob der Teilnehmer noch dabei ist.
- **Lebensdauer:** 24 h ohne Änderung, Abmelden, Entfernen, Ende des Space. `recover()` behält gültige Teilstände nach einem Neustart der App. Fehlt beim Gastgeber ein Teilstand, beginnt die Seite von selbst neu. Nach einer Ablehnung wegen des Standorts verfällt der Teilstand schon nach 15 Minuten (ADR 0015, Nachtrag 30.12.2026). Ein Upload, an dem gerade ein Stück geschrieben oder der gerade abgeschlossen wird, verfällt nicht, weder beim regelmäßigen Aufräumen noch beim `begin` eines anderen Teilnehmers. Die Frist gilt danach wie gewohnt.
- **Prüfungen:** Format und Größe schon am ersten Stück, alles (Struktur, Standort, Dedupe) noch einmal an der fertigen Datei. Ist nur der Standort nicht entfernbar, bleibt der Teilstand für die Antwort des Gastes.
- **Prüfsumme:** CRC32 über die ganze Datei, in eigenem JavaScript. Sie findet Fehler und die falsche Datei nach dem Neuladen, **nicht** absichtliche Fälschung (der Gast darf ohnehin senden, was er will). Der SHA-256 für Ablage und Dedupe entsteht wie bisher beim Gastgeber.
- **Wiedererkennen:** Größe plus CRC32 der ersten und letzten 64 KiB. Name und Zeit zählen nicht.
- **Seite:** Dateien über 4 MiB gehen in Stücken, kleinere wie bisher in einem. Fehlt die Route (`404`), ebenfalls in einem Stück. Gelesen wird immer nur ein Stück.
- **Stehender Upload:** Kommt 15 s lang weder ein Byte durch noch eine Antwort, zeigt die Seite „Keine Verbindung zum Gastgeber … Es geht danach von selbst weiter.“ Abgebrochen wird dadurch nichts. Steht das Senden 45 s ganz, gilt die Anfrage als Netzfehler und wird wiederholt; ist alles gesendet, wartet die Seite 120 s auf die Antwort. Eine Gesamtdauer je Stück gibt es nicht mehr, langsames, aber stetiges Senden wird nie abgebrochen (die Mindestrate prüft der Gastgeber). Abfragen (`GET`) brechen nach 30 s ab, damit die Seite den Verlust bemerkt.
- **Kein Fortsetzen über einen Adresswechsel:** neue Adresse heißt neue Sitzung.

## Folgen

- Ein nie fortgesetzter Upload belegt seine empfangenen Bytes bis zu 24 h oder bis zum Ende des Space.
- Eine angenommene Datei kann unterwegs scheitern, wenn andere den Platz vorher füllen. Das Gesendete bleibt und lässt sich fortsetzen, sobald wieder Platz ist.
- Während der Prüfung fragt die Gast-App denselben Abschluss erneut ab und bekommt `409 upload_busy`. Die Pause wächst von 0,5 s auf höchstens 3 s (Nachtrag 30.12.2026). Das Ergebnis kommt dadurch höchstens 3 s später an.
- Die Wiederholung eines Abschlusses, dessen Antwort verloren ging, liefert nur im selben Prozess sofort das Medium. Nach einem Neustart der App sendet die Seite erneut und bekommt „bereits vorhanden“.
