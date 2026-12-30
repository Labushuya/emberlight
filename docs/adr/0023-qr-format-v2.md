# ADR 0023: QR-Format 2 der Einladung (Meilenstein 4, Paket 4.1)

> **Ergänzt (30.12.2026):** HTTP-Port und Link `#i=` entfallen ([ADR 0034](0034-nur-noch-die-app.md)). Das Format bleibt, beide Ports sind gleich.

Status: angenommen mit Paket 4.1. Die Punkte unter „Entschieden“ sind am 28.12.2026 bestätigt. Die Wahl der TLS-Lösung trifft Paket 4.3.

## Kontext

Ein Gast mit App soll mit einem QR-Code die Einladung ohne Netz sehen und zustimmen, bevor das WLAN wechselt. Der Code aus Meilenstein 3 (`#i=`, ADR 0018) trägt nur das Einladungsgeheimnis.

## Format

`http://<ipv4>:<port>/#e2=<base64url ohne Padding>`

Alles außer Adresse und Port steht im Fragment. Ein Browser schickt es nicht an den Server.

Nutzlast in fester Reihenfolge, „L“ ist ein Längenbyte:

| Feld | Länge | Grenze |
|---|---|---|
| WLAN-Kennzeichen | 1 | 0 ohne WLAN-Zugang, 1 mit; andere Werte sind ungültig |
| Netzname (nur bei 1) | L + Bytes | 1 bis 32 Byte UTF-8, keine Steuer- oder Richtungszeichen |
| Passwort (nur bei 1) | L + Bytes | 8 bis 63 druckbare ASCII-Zeichen |
| Verschlüsselung (nur bei 1) | 1 | 0 unbekannt, 1 WPA2, 2 WPA3, 3 Übergang WPA2/WPA3 |
| TLS-Port | 2 | 1 bis 65535, darf gleich dem Port des Links sein |
| Einladungsgeheimnis | 32 | wie ADR 0018 |
| Schlüssel des Gastgebers | 65 | P-256, unkomprimierter Punkt |
| Ende | 4 | Unix-Sekunden, ohne Vorzeichen |
| Space-Name | L + Bytes | höchstens 40 Codepunkte und 80 Byte |
| Gastgeber | L + Bytes | höchstens 24 Codepunkte und 48 Byte |
| Signatur | Rest | ECDSA mit SHA-256, DER |

- **WLAN-Zugang:** als Ganzes vorhanden (eigener Hotspot) oder als Ganzes nicht vorhanden (vorhandenes WLAN). Im Code ist das `InviteContent.wifi: WifiAccess?`.
- **Ports:** Der Port des Links ist HTTP für Browser. Der TLS-Port ist für die Verbindung von App zu App. Beide liegen unter der Signatur.
- **Adresse:** IPv4 aus 10/8, 172.16/12 oder 192.168/16. Ohne WLAN-Zugang zusätzlich 100.64/10, das manche Netze intern vergeben. Öffentliche Adressen und IPv6 bleiben ausgeschlossen. Ein WLAN, das Geräten öffentliche Adressen gibt, ergibt deshalb keine Einladung im Format 2 (offen, siehe „Folgen“).
- **Namen:** Steuer-, Richtungs- und Trennzeichen werden zu Leerzeichen. ZWNJ und ZWJ bleiben. Zu lange Namen kürzt der Gastgeber an Codepunktgrenzen. Nach dem Beitritt liefert der Server den vollen Namen.
- **Versionierung:** Die Version steht in der Kennung `#e<n>=` und geht in die Signatur ein. Eine höhere Version ergibt „App aktualisieren“. Jede Änderung an Feldern oder Werten braucht eine neue Version. `#i=` bleibt unverändert und wird als Browser-Einladung erkannt.
- **Lesen:** strikt, ohne Ausnahme nach außen, nur die kanonische Base64-Schreibweise, Eingabe höchstens 2048 Zeichen.
- **Ablauf:** gültig bis 5 Minuten nach dem Ende (Abweichung der Uhren). Über das Ende entscheidet der Server.
- **Größe** (Fehlerkorrektur M, gemessen im Test): typisch 351 Zeichen, QR-Version 14 (73 Module). Längster Fall 571 Zeichen, Version 19 (93 Module). Ohne WLAN-Zugang (typische Namen) 303 Zeichen, Version 13 (69 Module).

## Schlüssel und Signatur

Vorher gab es im Projekt keinen asymmetrischen Schlüssel, nur den AES-Schlüssel der Einladungsablage und den HMAC der Medien-Links. Neu ist ein P-256-Schlüsselpaar je Installation im AndroidKeyStore (`emberlight.space.host.v1`). P-256 gibt es im Keystore ab `minSdk 26` (Ed25519 erst ab Android 13), und es taugt für TLS. Der Fingerprint ist der SHA-256 des SubjectPublicKeyInfo, also des öffentlichen Schlüssels, nicht des Zertifikats. So bleibt er gleich, wenn das Zertifikat neu erzeugt wird (im Versuch unten gezeigt).

Die Signatur deckt `emberlight-invite/2`, ein Nullbyte, IPv4, Port des Links und alle Felder ab. Die Version 2 wurde vor ihrer ersten Auslieferung noch geändert (WLAN optional, TLS-Port). Die feste Reihenfolge mit Längenbytes macht sie eindeutig.

**Was sie leistet:** Sie erkennt veränderte Felder gegenüber dem mitgelieferten Schlüssel.

**Was sie nicht leistet:** Wer den ganzen Code ersetzt, signiert mit seinem eigenen Schlüssel, und der Code ist gültig. Auch wer einen echten Code gesehen hat, kann ihn mit geänderten Feldern neu signieren. Echtheit entsteht erst, wenn der Fingerprint anders bekannt ist (bekannter Gastgeber, Paket 4.8). Die Oberfläche darf die Vorschau deshalb nicht als „geprüft“ bezeichnen. Wer den QR-Code sieht, kennt das Einladungsgeheimnis und, falls enthalten, das WLAN-Passwort.

## Entschieden (28.12.2026)

- Die Verschlüsselungsart des Hotspots steht im QR-Code.
- `#i=`-Links funktionieren für Browser-Gäste unverändert weiter.
- Die Adresse im Link zeigt auf den Gastgeber im Hotspot, nicht auf eine öffentliche Seite. Ohne WLAN führt ein Scan mit der Kamera-App also ins Leere.
- App zu App: TLS mit Pinning, Fingerprint aus dem QR-Code.
- Der zweite QR-Code (`WIFI:`) kommt in einem späteren Paket.

## TLS-Versuch (28.12.2026)

**Nur JVM (Temurin 17, Ktor 3.6.3, Loopback). Das ist kein Nachweis für Android.** Der Versuch ist nicht Teil des Repos und fügt keine Abhängigkeit hinzu.

Gezeigt:

- Ktor CIO lehnt einen `sslConnector` ab: `UnsupportedOperationException: CIO Engine does not currently support HTTPS`. Die Prüfung steht in `CIOApplicationEngine.kt`. `ktor-network-tls` bietet nur die Client-Seite (gelesen).
- **Netty-Engine:** HTTP und TLS auf zwei Ports, richtiger Pin angenommen (TLS 1.3), falscher abgelehnt.
- **TLS mit Plattformmitteln vor CIO:** ein Port. Beginnt die Verbindung mit `0x16`, endet TLS in einem `SSLServerSocket`, sonst geht sie unverändert an CIO auf Loopback. HTTP, richtiger und falscher Pin verhalten sich wie erwartet.
- Ein neues Zertifikat mit demselben Schlüssel ändert den Zertifikats-Hash, nicht den Pin auf den öffentlichen Schlüssel.
- Netty kann mit einem Schlüssel ohne Kodierung keinen TLS-Kontext bauen (`KeyStoreException`). Ktor liest den Schlüssel aus und übergibt ihn an Netty (`NettyChannelInitializer.kt`, gelesen). Ein Schlüssel im AndroidKeyStore ist nicht exportierbar, deshalb ist Netty hier **vermutlich** nicht ohne Zusatzarbeit nutzbar. Am Gerät nicht geprüft.

| Kriterium | TLS der Plattform vor CIO | Netty-Engine |
|---|---|---|
| Android ab API 26 | `SSLServerSocket` und `KeyManagerFactory` seit API 1; TLS 1.3 erst ab API 29 (gelesen). Ablauf mit AndroidKeyStore ungeprüft | Verhalten unter API 33 ungeprüft (ADR 0013, `VarHandle`) |
| Lizenz | keine neue | Apache 2.0 |
| APK | keine Bibliothek | +163 KB, 45 `-dontwarn`-Zeilen (ADR 0013, gemessen mit Ktor 3.6.0) |
| Wartung | eigener Socket-Code mit Grenzen und Timeouts | Regeln bei jedem Update prüfen |
| Ports | einer oder zwei | zwei |
| AndroidKeyStore-Schlüssel | üblicher Weg über `KeyManagerFactory` (gelesen) | Risiko, siehe oben |
| Serverschutz (ADR 0013) | CIO bleibt | Leerlauf-Timeouts schlechter als CIO (gemessen in ADR 0013) |

Nicht weiter verfolgt, nur nach Kenntnisstand und ungeprüft: Jetty (die Engine setzt ein Java voraus, das Android nicht bietet) und ein anderer kleiner HTTP-Server (zweiter Server neben Ktor, Pflegezustand unklar).

**Empfehlung für 4.3:** TLS mit Plattformmitteln vor CIO, mit eigenem TLS-Port (ein Zwischenschritt weniger und kein Mitlesen des ersten Bytes). Dabei zu lösen, weil CIO dann nur Loopback als Absender sieht:

- Subnetz-Prüfung, `JoinLimiter` und Verbindungsgrenzen brauchen die echte Absenderadresse (im Versuch über den Quellport zugeordnet).
- CIO auf Loopback ist für andere Apps auf dem Gerät erreichbar: Anfragen ohne Zuordnung abweisen.
- Die Prüfung des `Host`-Headers muss die öffentliche Adresse und den öffentlichen Port erwarten.
- Am Gerät: Handshake mit dem AndroidKeyStore-Schlüssel auf Android 8 bis 17 (M6).

Das Format passt zu allen Varianten, weil es Link-Port und TLS-Port getrennt trägt.

## Folgen

- Code: `share/space`, Paket `invite` (reine Kotlin-Logik, dazu `AndroidKeyStoreHostKey`). Noch ruft ihn keine Oberfläche auf: Den Code erzeugt erst Paket 4.2 (Hotspot), Scan und Anzeige kommen mit Paket 4.4. „Offline anzeigbar“ heißt hier: `InviteReader` liefert alle Angaben ohne Netz.
- Die Gäste-Seite kennt `#e2=` nicht. Ob sie es lesen soll, entscheidet Paket 4.7.
- Bis Paket 4.3 gibt es keinen TLS-Server. Paket 4.2 muss festlegen, welchen TLS-Port es bis dahin schreibt.
- `InviteWriter` wirft bei einer nicht zulässigen Adresse. Paket 4.2 braucht dafür im Modus „vorhandenes WLAN“ eine Meldung oder den Rückfall auf `#i=`.
