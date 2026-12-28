# ADR 0023: QR-Format 2 der Einladung (Meilenstein 4, Paket 4.1)

Status: angenommen mit Paket 4.1. Die Punkte unter „Vorläufig“ sind Empfehlungen, die Bestätigung der Nutzerin bzw. des Nutzers steht aus.

## Kontext

Ein Gast mit App soll mit einem QR-Code die Einladung ohne Netz sehen und zustimmen, bevor das WLAN wechselt. Der Code aus Meilenstein 3 (`#i=`, ADR 0018) trägt nur das Einladungsgeheimnis.

## Format

`http://<ipv4>:<port>/#e2=<base64url ohne Padding>`

Alles außer Adresse und Port steht im Fragment. Ein Browser schickt es nicht an den Server.

Nutzlast in fester Reihenfolge, „L“ ist ein Längenbyte:

| Feld | Länge | Grenze |
|---|---|---|
| Netzname | L + Bytes | 1 bis 32 Byte UTF-8, keine Steuer- oder Richtungszeichen |
| Passwort | L + Bytes | 8 bis 63 druckbare ASCII-Zeichen |
| Verschlüsselung | 1 | 0 unbekannt, 1 WPA2, 2 WPA3, 3 Übergang WPA2/WPA3 |
| Einladungsgeheimnis | 32 | wie ADR 0018 |
| Schlüssel des Gastgebers | 65 | P-256, unkomprimierter Punkt |
| Ende | 4 | Unix-Sekunden, ohne Vorzeichen |
| Space-Name | L + Bytes | höchstens 40 Codepunkte und 80 Byte |
| Gastgeber | L + Bytes | höchstens 24 Codepunkte und 48 Byte |
| Signatur | Rest | ECDSA mit SHA-256, DER |

- **Adresse:** nur private IPv4-Adressen (10/8, 172.16/12, 192.168/16).
- **Namen:** Steuer-, Richtungs- und Trennzeichen werden zu Leerzeichen. ZWNJ und ZWJ bleiben. Zu lange Namen kürzt der Gastgeber an Codepunktgrenzen. Nach dem Beitritt liefert der Server den vollen Namen.
- **Versionierung:** Die Version steht in der Kennung `#e<n>=` und geht in die Signatur ein. Eine höhere Version ergibt „App aktualisieren“. Jede Änderung an Feldern oder Werten braucht eine neue Version. `#i=` bleibt unverändert und wird als Browser-Einladung erkannt.
- **Lesen:** strikt, ohne Ausnahme nach außen, nur die kanonische Base64-Schreibweise, Eingabe höchstens 2048 Zeichen.
- **Ablauf:** gültig bis 5 Minuten nach dem Ende (Abweichung der Uhren). Über das Ende entscheidet der Server.
- **Größe** (Fehlerkorrektur M, gemessen im Test): typisch rund 350 Zeichen, QR-Version 14 (73 Module). Längster Fall 568 Zeichen, Version 19 (93 Module).

## Schlüssel und Signatur

Vorher gab es im Projekt keinen asymmetrischen Schlüssel, nur den AES-Schlüssel der Einladungsablage und den HMAC der Medien-Links. Neu ist ein P-256-Schlüsselpaar je Installation im AndroidKeyStore (`emberlight.space.host.v1`). P-256 gibt es im Keystore ab `minSdk 26` (Ed25519 erst ab Android 13), und es taugt für TLS. Der Fingerprint ist der SHA-256 des SubjectPublicKeyInfo, also die übliche Form für Pinning.

Die Signatur deckt `emberlight-invite/2`, ein Nullbyte, IPv4, Port und alle Felder ab. Die feste Reihenfolge mit Längenbytes macht sie eindeutig.

**Was sie leistet:** Sie erkennt veränderte Felder gegenüber dem mitgelieferten Schlüssel.

**Was sie nicht leistet:** Wer den ganzen Code ersetzt, signiert mit seinem eigenen Schlüssel, und der Code ist gültig. Auch wer einen echten Code gesehen hat, kann ihn mit geänderten Feldern neu signieren. Echtheit entsteht erst, wenn der Fingerprint anders bekannt ist (bekannter Gastgeber, Paket 4.8). Die Oberfläche darf die Vorschau deshalb nicht als „geprüft“ bezeichnen. Wer den QR-Code sieht, kennt WLAN-Passwort und Einladungsgeheimnis.

## Vorläufig

- Eigenes Feld für die Verschlüsselung des Hotspots.
- `#i=`-Links funktionieren für Browser-Gäste unverändert weiter.
- Die Adresse im Link zeigt auf den Gastgeber im Hotspot, nicht auf eine öffentliche Seite. Ohne WLAN führt ein Scan mit der Kamera-App also ins Leere.

## Folgen

- Code: `share/space`, Paket `invite` (reine Kotlin-Logik, dazu `AndroidKeyStoreHostKey`). Noch ruft ihn keine Oberfläche auf: Den Code erzeugt erst Paket 4.2 (Hotspot), Scan und Anzeige kommen mit Paket 4.4.
- Die Gäste-Seite kennt `#e2=` nicht. Ob sie es lesen soll, entscheidet Paket 4.7.
- Für Paket 4.3: Die CIO-Engine von Ktor 3.6.3 unterstützt serverseitig kein HTTPS (Meldung in der Bibliothek: „CIO Engine does not currently support HTTPS“). TLS braucht eine andere Engine oder eine eigene TLS-Schicht.
