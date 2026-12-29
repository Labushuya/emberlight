# Archiv: Gäste ohne App (Browser-Weg)

Stand: 29.12.2026. Branch: `archiv/gast-ohne-app`. Kein Tag, kein Release.

## Warum archiviert

Entscheidung: Gäste brauchen künftig emberlight. Der Beitritt läuft nur noch von App zu App, im eigenen Hotspot des Gastgebers, verschlüsselt. Der Weg ohne App wird aus der App entfernt. Dieser Branch hält den letzten Stand mit Browser-Gast fest.

Folge für diesen Stand: Er ist nicht gepflegt. Er enthält noch den Netzmodus „Vorhandenes WLAN“ und spricht `http` ohne Verschlüsselung.

## Zusammensetzung

`main` (Commit `91aacad`), darauf gemergt:

| PR | Branch | Inhalt | ADR |
|---|---|---|---|
| #90 | `fix/hotspot-rest` | Host-Ablauf nach Paket 4.2: Zustände, Abbrechen, „Im vorhandenen WLAN weiter“ | 0017, 0024 |
| #92 | `feat/gast-wiederholen` | Wiederholen, Hinweise, Einstieg (`#e2=`, Funktionsprüfung) | [0025](../adr/0025-guest-browser-retry-and-entry.md) |
| #93 | `feat/gast-stueck-upload` | Senden in Stücken mit Pause und Fortsetzen | [0026](../adr/0026-chunked-upload.md) |
| #94 | `feat/gast-host-nachweis` | Gäste-Seite prüft den Gastgeber per HMAC (enthält #93) | [0027](../adr/0027-guest-host-proof.md) |
| #88 | `docs/browser-gast` | Konzeptdokument [KONZEPT-BROWSER-GAST.md](../KONZEPT-BROWSER-GAST.md) | |

Die PRs waren beim Archivieren offen und nicht in `main`. Bereits in `main` und damit enthalten: #89 (nie an VPN-Adresse binden) und #91 (Server-Härtung).

## Was der Stand kann

- Gastgeber: Space im eigenen Hotspot (`LocalOnlyHotspot`) oder im vorhandenen WLAN, QR-Code für das WLAN und QR-Code für die Einladung (`#i=`).
- Gast ohne App: Seite aus dem Browser öffnen, mit Namen beitreten, Medien ansehen, herunterladen, hochladen, eigene Uploads zurückziehen, Ende-Ansicht. Deutsch und Englisch.
- Upload: Dateien über 4 MiB in Stücken, Pause, Fortsetzen nach Abbruch oder Neuladen, „Erneut“, selbsttätiges Weitermachen nach Netzfehlern.
- Die offene Seite schickt Token und Dateien erst, wenn der Gastgeber per HMAC nachgewiesen hat, dass er derselbe ist.

## Bauen und testen

Voraussetzungen: JDK 17 (Gradle) und JDK 21 (Robolectric), Android SDK (`ANDROID_HOME`), für die Browser-Tests Node ab 22 und Chrome.

| Zweck | Befehl |
|---|---|
| Alles (Lint, Tests, Screenshots, Coverage, Isolation, Browser-Tests) | `./gradlew check` |
| Nur Browser-Tests der Gäste-Seite | `./gradlew :share:server:browserTest` |
| Debug-APK | `./gradlew assembleDebug` |

Ohne Chrome oder Node überspringt `browserTest` lokal; mit `CI=true` schlägt er fehl. Ein grüner Lauf ohne `CI=true` belegt deshalb nur dann etwas, wenn die Testberichte keine übersprungenen Fälle zeigen.

Beim Archivieren geprüft (29.12.2026, Windows, Commit `4d24788`, mit `CI=true`): `assembleDebug` baut, `:share:server:testDebugUnitTest` 322 von 322 und `browserTest` 19 von 19 grün, nichts übersprungen. Das volle `check` (Lint, Screenshots, Coverage, übrige Module) lief dabei nicht.

## Am Gerät geprüft

Geräte: Galaxy Note 20 Ultra (Android 10), Xperia 1 IV (Android 14), Honor Magic V2 (Android 16). Gesteuert per adb und Chrome-DevTools, Testdateien in der Seite erzeugt, kein QR-Code mit einer Kamera gescannt.

Die geprüfte APK (29.12.2026) war ein lokaler Integrationsstand (Commit `930f641`, nicht gepusht). Gegenüber diesem Branch fehlte ihr die letzte Änderung aus #93 und #94: die frühe Erklärung bei stehendem Upload (`04b9be7`) samt ihren Tests.

| Fall | Ergebnis |
|---|---|
| Hotspot-Grundweg | Gäste Note 20 und Xperia kamen in den geprüften Läufen ins WLAN. Der Honor als Gast scheiterte mit mobilen Daten an (Seite nicht erreichbar) und ging mit Daten aus. |
| Upload 3, 100 und 500 MiB mit Prüfsummenvergleich | gleich. Eine erste Reihe mit 3 MiB meldete ungleiche Prüfsummen, die Wiederholung in neuem Space war dreimal gleich; Ursache nicht geklärt. |
| Download bis 100 MiB | wie erwartet |
| Pause und Fortsetzen, Neuladen und neu wählen | setzt ab dem Stand fort (je 2 von 2) |
| WLAN des Gasts 45 s weg | Upload meldet „keine Verbindung“, nach Handgriff fertig |
| Space-Ende während Upload | Ende-Ansicht, keine Restdateien |
| Drossel nach falschen Beitritten | Beigetretene arbeiten weiter, neue Gäste kommen rein |
| Datei zu groß, Speicher reicht nicht | abgelehnt mit Text, App bleibt bedienbar |
| Dateiendung folgt dem Inhalt | wie erwartet (3 von 3) |
| Hängender Beitritts-Körper | anderer Gast tritt parallel bei, Antwort 408 (frühere Messvarianten des Skripts waren unbrauchbar) |
| Vorhandenes WLAN: nur gewählte Adresse, kein Mobilfunkverbrauch | 0 Byte Mobilfunk |
| Dauerlauf 15 Minuten, zwei Gäste, App-Wechsel beim Gastgeber | je 60 von 60 Anfragen |
| Hotspot-Start abbrechen, im vorhandenen WLAN weiter, Zustand nach Prozess-Ende | wie erwartet, soweit erreicht |

Frühere Messungen: [MESSUNG-M4.md](../MESSUNG-M4.md), Abschnitte 8 und 9.

## Nicht geprüft

- Scan mit einer Kamera und Dateiauswahl im Browser.
- iPhone bzw. Safari, Samsung Internet, sehr alte Browser, eingebettete Ansichten von QR-Scannern.
- Display aus beim Gast über Minuten, Upload von 2 GiB samt Prüfdauer, Speicherbedarf dabei.
- Hinweis bei stehendem Upload (17.12), weil die geprüfte APK ihn noch nicht hatte.
- „wartet“-Meldung nach Prozess-Ende (15.14): Der nötige Zustand wurde nicht erreicht.
- Anderes WLAN mit gleicher Gastgeber-Adresse (18.2), VPN beim Gastgeber.
- Die offenen Punkte in [TESTKATALOG-M3.md](../TESTKATALOG-M3.md), Abschnitte 15 bis 18.

## Bekannte Grenzen

- Kein TLS. Wer im selben Netz mitliest, sieht Medien und Sitzungstoken. Der HMAC-Nachweis schützt nur vor versehentlich oder passiv falscher Gegenstelle, nicht vor aktivem Angreifer (ADR 0027).
- Die Seite hat auf `http` keinen sicheren Kontext: kein Wake Lock, kein Service Worker, kein `crypto.subtle`.
- Gäste mit aktiven mobilen Daten erreichen die Seite auf manchen Geräten nicht (gemessen am Honor).
- Beim Gast sind zwei Codes bzw. zwei Schritte nötig (WLAN, dann Einladung). Chrome warnt vor der `http`-Adresse.
- Die Signatur im `#e2=`-Code prüft die Seite nicht.

## Zurückholen

- Aus GitHub: `git fetch origin archiv/gast-ohne-app`, dann `git switch -c <neuer-branch> origin/archiv/gast-ohne-app`.
- Aus einem Bundle dieses Branches: `git bundle verify <datei>`, dann `git clone -b archiv/gast-ohne-app <datei> <ordner>`.
- Einzelne Teile in einen neueren Stand: die betroffenen Dateien mit `git checkout origin/archiv/gast-ohne-app -- <pfad>` holen. Die wesentlichen Orte sind `share/server/src/main/assets/guest/`, `share/server/src/test/browser/`, die Routen in `share/server` und der Task `browserTest` in `share/server/build.gradle.kts`.

Nach dem Entfernen des Browser-Wegs passt nichts davon ohne Anpassung zurück, vor allem wegen Verschlüsselung und Netzmodus.
