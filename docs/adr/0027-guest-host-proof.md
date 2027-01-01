# ADR 0027: Gäste ohne App prüfen die Gegenstelle (Paket 4.7, AP 6)

> **Ersetzt (30.12.2026):** Entfernt, das Pinning über TLS ersetzt den Nachweis ([ADR 0034](0034-nur-noch-die-app.md)).

Status: angenommen mit diesem PR.

## Kontext

Die Gäste-Seite spricht `http` mit einer privaten Adresse. Sitzungstoken liegen je Adresse und Port im Browser. Eine offene Seite schickte Token und Dateien an jeden, der unter dieser Adresse antwortet, etwa nach einem Wechsel in ein anderes Netz.

## Entscheidung

- `POST /api/v1/host-proof` `{participantId, nonce}` ohne Schlüssel. Antwort `{proof}`.
- `proof = HMAC-SHA-256(SHA-256(token), "emberlight-host-proof/1" \n Host \n participantId \n nonce)`. Die Zufallszahl (128 bit) kommt von der Seite, `Host` ist die eigene Adresse samt Port.
- **Geheimnis:** Der Gastgeber speichert vom Token nur den SHA-256. Dieser Hash ist deshalb der HMAC-Schlüssel, die Seite berechnet ihn aus ihrem Token. Weder Token noch Hash gehen über das Netz. Folge: Wer die Datenbank des Gastgebers lesen kann, kann sich gegenüber dessen Gästen als Gastgeber ausgeben. Er hat dann ohnehin Zugriff auf den Space. Als Gast anmelden kann er sich mit dem Hash nicht.
- **Verfahren:** kein eigenes. `sha256.js` ist js-sha256 0.11.1 (MIT), unverändert bis auf die Adresse im Kopfkommentar (ohne Schema), per Test festgeschrieben, mit den Vektoren aus RFC 4231 geprüft.
- **Seite:** Jede Anfrage mit Token (API und Uploads) geht erst nach einem gelungenen Nachweis. Vor jedem Upload-Start wird neu gefragt, sonst gilt ein Nachweis 5 s. Netzfehler, `online`, `offline` und Wechsel der Sichtbarkeit heben ihn auf. Ohne Nachweis sendet die Seite nichts und erklärt es. Überlast und Netzfehler sind „nicht erreichbar“, nicht „falsch“.
- Entfernte Teilnehmer und das Ende des Space: Der Nachweis bleibt möglich, damit die Seite den Gastgeber erkennt und dann `401` bzw. `410` erfährt.
- **Eigene Grenzen:** Der Nachweis hängt nicht an der Beitritts-Drossel und teilt sich keine Plätze mit Beitritt, Vorschau oder den übrigen Anfragen. Sonst verlören Beigetretene den Zugriff, weil andere Anfragen den Server beschäftigen. Eigener Vorrat: 4 gleichzeitige je Adresse, 32 gesamt, sonst `503` (die Seite wertet das als „nicht erreichbar“ und fragt erneut). Körper höchstens 256 Bytes, 3 s zum Lesen. Eine Seite fragt höchstens einmal zugleich; erst acht Adressen zusammen können den Vorrat füllen.

## Was es leistet und was nicht

| Fall | Wirkung |
|---|---|
| Offene Seite, unter der Adresse antwortet etwas anderes (anderes Netz, anderer Space, anderes Gerät) | Token und Dateien bleiben auf dem Gerät |
| Aufgezeichnete Antwort wiederholen | wirkungslos, jede Frage hat eine neue Zufallszahl |
| Weiterreichen an den echten Gastgeber unter **anderer** Adresse | wirkungslos, die Adresse steht im HMAC |
| Weiterreichen durch jemanden, der **dieselbe** Adresse besetzt und den echten Gastgeber erreicht (aktiver Angreifer im Netz) | **kein Schutz** |
| Aktiv ausgetauschte oder veränderte Seite, erstes Laden bei einem falschen Gastgeber | **kein Schutz**, die Prüfung steckt in der Seite selbst |
| Mitlesen im Netz | **kein Schutz**, Token steht weiter im Klartext in der Anfrage |
| Netzwechsel innerhalb der 5 s nach einem Nachweis, ohne Netzfehler und Ereignis | **eine** Anfrage mit Token kann an das neue Ziel gehen |

Signierte Medien-Adressen (Vorschau, Download) tragen kein Token und werden nicht geprüft. Der Beitritt und die Vorschau senden das Einladungsgeheimnis ohne Nachweis: Die Seite kommt dabei gerade frisch von diesem Gastgeber.
