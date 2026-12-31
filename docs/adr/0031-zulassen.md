# 0031: Der Gastgeber lässt jeden Gast einzeln zu

> **Ergänzt (30.12.2026):** Zulassen ist der einzige Weg in den Space ([ADR 0034](0034-nur-noch-die-app.md)).

Stand: 29.12.2026. Ergänzt [ADR 0018](0018-einladung-und-beitritt.md) und [ADR 0029](0029-tls-fuer-die-gast-app.md).

## Entscheidung

Über den TLS-Zugang (App-Gäste) legt der Beitritt nur eine Anfrage an. Teilnehmer und Token entstehen erst, wenn der Gastgeber zulässt. Anfragen leben nur im Speicher.

## Protokoll (nur TLS)

| Aufruf | Antworten |
|---|---|
| `POST /api/v1/join {inviteSecret, displayName}` | `202 {requestId}`, `403 invite_invalid`, `403 rejected`, `422 name_invalid`, `429 too_many_requests` |
| `POST /api/v1/join/status {requestId}` | `200 {status: pending}`, `201 {token, participantId, displayName, spaceId}`, `403 rejected`, `410 request_expired`, `410 request_withdrawn`, `410 space_closed` |
| `POST /api/v1/join/cancel {requestId}` | `204` |

`requestId` ist ein 256-Bit-Geheimnis, gespeichert wird nur sein Hash. Es steht nie in URL oder Header (Grundsatz aus ADR 0018), deshalb `POST` statt `GET`.

## Grenzen

| Grenze | Wert |
|---|---|
| Offene Anfragen je Absenderadresse | 1 |
| Offene Anfragen insgesamt | 8 |
| Ablauf ohne Antwort | 2 Minuten |
| Ablauf ohne Nachfrage des Gasts (Abfrage alle 2 s) | 15 s |
| Nach der ersten Ablehnung | 30 s Pause für diesen Absender |
| Nach der zweiten Ablehnung | für diesen Serverlauf abgewiesen |
| Teilnehmer (Prüfung beim Zulassen) | 50 wie bisher |

## Verhalten

- **Vor der Zulassung** erfährt der Gast nur den Stand seiner Anfrage. Ein vergebener Name und ein voller Space zeigen sich erst beim Zulassen, der Name bekommt dann eine Nummer. `/join/preview` und signierte Medien-URLs gibt es über TLS nicht.
- **Entfernen:** Token sofort ungültig, laufende Uploads und Downloads brechen ab. Zurück geht es nur über eine neue Anfrage und Zulassung. Im Dialog kann der Gastgeber zugleich den Code erneuern.
- **Wiederkommen:** Der Token gilt, solange der Space läuft oder pausiert, auch nach dem Neustart des Hotspots. Keine neue Zustimmung.
- **Pause** (Hotspot weg) und jeder Serverstopp verwerfen offene Anfragen. Zugelassene bleiben.
- **Neuer Code** verwirft offene Anfragen.
- **Meldung beim Gastgeber:** eigener Kanal mit hoher Wichtigkeit, ohne Namen und Space, ohne Aktionen, Antippen öffnet den laufenden Space. Sie erscheint immer, solange Anfragen warten, auch bei App im Vordergrund: Sonst sähe sie nicht, wer gerade in der Galerie ist. Sie hat eine eigene Gruppe: Ab vier Meldungen bündelt Android sonst selbst, und die Sammelmeldung bliebe im Anfragen-Kanal stehen (Nachtrag 31.12.2026). Jeder Prozessstart räumt eine Meldung aus dem vorigen Prozess weg, weil Anfragen nur im Speicher liegen.

## Der Browser-Weg

`POST /api/v1/join` über HTTP bleibt bis Paket 4 unverändert und **ohne Zulassung**. Ein dort ausgestellter Token gilt auch über TLS. Deshalb gibt es vor Paket 4 kein Release. Entfernen lässt er sich, indem die Verzweigung an `call.viaTls` in `SpaceRoutes.kt` und die HTTP-Beitrittsrouten wegfallen.

## Restrisiken

- Der Name stammt vom Gast. Die Oberfläche prüft ihn nicht und sagt das.
- Wer die Einladung hat und in Funkreichweite ist, kann mit wechselnden Adressen die 8 Plätze für Anfragen belegen.
- Anfragen verfallen nach der Uhr des Prozesses. Der Wakelock des Dienstes hält sie in Gang, am Gerät ist das ungeprüft.

## Nachtrag 31.12.2026: Doppeltipp auf nachrückende Knöpfe

Im Gerätetest brach ein Doppeltipp auf „Space starten“ den Start sofort wieder ab. Dieselbe Falle hätte nach „Zulassen“
oder „Ablehnen“ mit der nachrückenden Anfrage einen zweiten Gast zulassen können. Knöpfe, die an die Stelle eines anderen
rücken, nehmen deshalb erst 1 s nach dem Erscheinen an (`rememberTapGuard`, Uhr über `LocalTapClock` ersetzbar):
„Start abbrechen“ und „Space starten“, „Zulassen“ und „Ablehnen“ (die Frist beginnt nach jeder Änderung der Anfrageliste
und der Zeilen darüber neu), „Abbrechen“ beim Beitritt und bei Übertragungen, die Standort-Rückfrage sowie „Übernehmen“
und „Abbrechen“ beim Export. Die Knöpfe bleiben dabei aktiv und vorlesbar, ein früher Tipp bewirkt nichts.
