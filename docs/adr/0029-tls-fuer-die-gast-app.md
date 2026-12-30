# ADR 0029: TLS-Zugang und Client für die Gast-App

> **Ergänzt (30.12.2026):** TLS ist jetzt der einzige Zugang, HTTP daneben gibt es nicht mehr ([ADR 0034](0034-nur-noch-die-app.md)).

Stand: 29.12.2026. Paket 1 auf dem Weg zum Beitritt nur per App. Kein Gerätetest bisher (Testkatalog Abschnitt 20). Baut auf dem Schlüssel und dem Fingerabdruck aus [ADR 0023](0023-qr-format-v2.md) auf, das QR-Format bleibt unverändert.

## Kontext

Die Gast-App soll den Gastgeber am öffentlichen Schlüssel aus dem QR-Code erkennen und verschlüsselt mit ihm sprechen. Ktor CIO kann serverseitig kein TLS (gemessen auf der JVM, siehe ADR 0023), eine andere Engine bräuchte neue Abhängigkeiten. Der Schlüssel liegt nicht exportierbar im AndroidKeyStore.

## Entscheidungen

1. **TLS-Front vor CIO** (`TlsFront` in `share:server`). Sie bindet an die Adresse des Hotspots mit eigenem Port, beendet TLS mit dem Keystore-Schlüssel `emberlight.space.host.v1` und reicht die Bytes an einen zweiten CIO-Connector auf `127.0.0.1` weiter. Nur Plattform (`SSLSocket`), keine neue Bibliothek. Der HTTP-Zugang für Browser-Gäste bleibt bis Paket 4 unverändert.
2. **Nur TLS 1.3.** Die App läuft ab Android 10 ([ADR 0030](0030-mindestens-android-10.md)), das TLS 1.3 kann. Kein Rückfall auf TLS 1.2.
3. **Innerer Port.** Er ist für andere Apps desselben Handys erreichbar, Android trennt den Loopback nicht. Er bedient deshalb nur die Front: Sie verbindet, trägt danach ihren Quellport mit dem echten Absender ein und erst dann fließen Daten. Der Server verlangt Quelle genau `127.0.0.1` (eine andere Loopback-Adresse könnte denselben Quellport nutzen) und einen Eintrag, sonst `403` ohne weitere Verarbeitung: keine Route, keine Drossel, kein Platz. Solange die Verbindung der Front besteht, kann kein anderer Prozess dasselbe Paar aus Quelle und Ziel haben. Ausgetragen wird vor dem Schließen.
4. **Echter Absender.** Subnetz-Prüfung, `JoinLimiter`, Plätze je Adresse und Protokoll sehen die Adresse des Gasts, nicht den Loopback. Der erwartete `Host` ist je Zugang Hotspot-Adresse mit dem jeweiligen Port.
5. **Grenzen vor der Anfrage.** Fremdes Subnetz wird vor dem Handshake getrennt. Handshake höchstens 10 s ab Annahme (Tröpfeln verlängert nicht), 16 gleichzeitig, 8 je Adresse. 64 Verbindungen, 24 je Adresse. 60 s ohne ein Byte in beiden Richtungen schließt, auch wenn der Gast eine Antwort nicht abholt. Zwei Threads je Verbindung.
6. **Frühe Ablehnung.** Schließt der innere Server, liest die Front den Rest des Gasts noch bis zu 2 s und höchstens 16 MiB weg, damit die Antwort ankommt. Android kann TLS nicht halb schließen; dort endet die Verbindung mit dem Nachlauf.
7. **Fehler kosten nur den TLS-Zugang.** Kein Schlüssel, kein TLS 1.3 oder kein Port: Der Server läuft per HTTP weiter, `ServerState.Running.tlsPort` ist `null`.
8. **Client** (`share:client`, ohne Oberfläche). `HttpsURLConnection` über ein vorgegebenes Netz (`BoundNetwork.of(Network)`), ohne dieses gibt es keinen Client. Angenommen wird nur der Schlüssel, dessen SHA-256 (SubjectPublicKeyInfo) zum Fingerabdruck passt. Ablauf, Name und Systemzertifikate zählen nicht. Keine Weiterleitung, kein HTTP, keine Namensauflösung (nur IPv4). Umfang: `space`, `me`, Liste, Vorschau, Download mit `Range`, Upload in Stücken mit Fortsetzen (ADR 0026). Beitritt folgt mit dem Zulassen.
9. **Wächter.** `checkNoOutboundSources` bleibt für alles andere. `share:client` hat `checkClientNetwork` (einzig erlaubtes Verbinden: `network.openConnection(url, Proxy.NO_PROXY)`), die Front `checkTlsFrontNetwork` (einzig erlaubtes Ziel: Loopback), dazu `checkClientIsolation` und `checkClientSources`.

## Verworfen

- **Netty oder ein anderer Server:** neue, große Abhängigkeit, und mit nicht exportierbarem Schlüssel unsicher.
- **CIO ohne TCP (Unix-Socket):** unter Android für CIO nicht verfügbar.
- **Eigene Ktor-Engine** auf den TLS-Strömen: viel Nachbau interner Teile.
- **Geheimnis im inneren Verkehr:** Die Front müsste HTTP zerlegen.

## Folgen

- Andere Apps können den inneren Port öffnen und dort nur `403` bekommen. CIO begrenzt Verbindungen und Kopfgröße nicht (ADR 0013), eine bösartige App auf dem Gastgeber-Handy kann ihn also belasten.
- Jeder volle Handshake signiert im Keystore. Der Client hält Verbindungen offen und nimmt Sitzungen wieder auf.
- Der Abschluss eines Uploads prüft die ganze Datei und kann länger dauern als das Lesezeitlimit des Clients (30 s) oder der Leerlauf der Front (60 s). Der Gastgeber arbeitet dann weiter; der Client fragt denselben Upload erneut ab, bis das Ergebnis vorliegt, höchstens 10 Minuten. Ein solcher Abbruch hatte in der CI zu `409 upload_busy` geführt.
- Eine Wiedergabe, die länger als 60 s nichts abnimmt, verliert die Verbindung und muss mit `Range` neu ansetzen.
- Der Port der Front wird bei jedem Start neu gewählt. Für das Wiederkommen ohne neuen Scan ist das in Paket 3 zu klären.
