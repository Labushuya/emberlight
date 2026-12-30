# 0034: Gäste nur noch mit emberlight, der Browser-Weg ist entfernt (Paket 4)

Stand: 30.12.2026. Entscheidung des Nutzers: „Ohne App Zustand speichern und archivieren. Dann alles dazu aus der App raus.“ Setzt [ADR 0029](0029-tls-fuer-die-gast-app.md) bis [ADR 0033](0033-space-des-gasts.md) fort. Gerätetests offen ([Testkatalog](../TESTKATALOG-M3.md), Abschnitt 24).

Der letzte Stand mit Browser-Gast liegt im Branch `archiv/gast-ohne-app` (Commit `dd143cf`, Notiz [archiv/GAST-OHNE-APP.md](https://github.com/Labushuya/emberlight/blob/archiv/gast-ohne-app/docs/archiv/GAST-OHNE-APP.md)). Was danach nur auf `main` weiterentwickelt wurde, steht in dessen Historie, zuletzt in Commit `b2293a3`.

## Entscheidungen

1. **Nur TLS im Netz.** An der Hotspot-Adresse lauscht allein die TLS-Front, auf dem gespeicherten Port des Space. CIO bindet nur `127.0.0.1` und bedient dort nur Verbindungen der Front. Ohne Schlüssel oder TLS 1.3 startet der Server nicht; einen Rückfall auf HTTP gibt es nicht.
2. **Ein Weg in den Space:** Anfrage, Zulassen durch den Gastgeber ([ADR 0031](0031-zulassen.md)). Der Beitritt ohne Zulassung ist entfernt, auch in `share:space`.
3. **Entfernte Routen:** Gäste-Seite samt Dateien, `/join/preview`, `/host-proof`, `/participants`, `/invite/rotate`, `/media/{id}/view`, `/media/{id}/stream`, signierte Medien-Adressen. Teilnehmer und Einladung verwaltet der Gastgeber nur in seiner App. Die Browser-Schutzheader (CSP, CORP, Referrer) entfallen, `nosniff` und `no-store` bleiben.
4. **Zugänge früherer Browser-Gäste gelten nicht mehr.** Ohne Änderung am Schema (Room 11): Der gespeicherte Hash eines Gasts der App trägt das Kennzeichen `app:`. Einträge ohne Kennzeichen ergeben keinen Zugang. Teilnehmer und ihre Uploads bleiben sichtbar, der Gastgeber kann sie entfernen. Das trifft auch Gäste aus Testständen vor diesem Paket: Sie werden neu zugelassen.
5. **Der Gastgeber meldet sich nicht mehr über das Netz an.** Sein Eintrag bleibt für die Uploads aus der App, der Token zum Hash wird verworfen. Ausnahme ist der Debug-Einstieg ([DEBUG-SERVER](../DEBUG-SERVER.md)).
6. **Einladung:** Das Format `#e2=` bleibt unverändert, beide Ports darin sind jetzt gleich. Eine alte Einladung `#i=` wird beim Scannen weiter erkannt und mit einer Meldung beantwortet.

## Was bleibt, obwohl es aus der Browser-Zeit stammt

| Teil | Grund |
|---|---|
| Drosselung des Beitritts, Plätze für Anfragen, Uploads und Downloads, Zeit-, Größen- und Speichergrenzen, frühes Ablehnen | schützen auch gegen fremde Software mit App-Zugang |
| Prüfung von `Host` und Absender-Subnetz | ebenso |
| `POST /media` (Upload in einem Stück), `GET /media/{id}`, `DELETE /media/{id}`, `/health` | Teil der Schnittstelle v1 mit denselben Prüfungen; die Gast-App nutzt sie derzeit nicht, der Debug-Einstieg teilweise. Kandidaten für einen späteren Rückbau |
| Feld `videoCodec` der Medienliste | im Modell des Clients |
| HEIC-Ansicht (1600 px) | zeigt die App des Gastgebers |

## Folgen

- Gäste ohne App und iPhones können nicht mehr teilnehmen.
- Mit dem Browser entfällt: das Zurückziehen eigener Uploads durch den Gast (die Gast-App bietet es noch nicht an) und die Vorwarnung 10 bzw. 1 Minute vor dem Ende (die Gast-App zeigt die Restzeit).
- Build und CI brauchen weder Node noch Chrome. `checkGuestAssetsLocal` ist mit den Dateien entfallen.
