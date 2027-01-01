<div align="center">

<img src="docs/banner.png" alt="emberlight: eine glimmende Glut bei Nacht, aus der Funken und kleine Fotos aufsteigen" width="100%">

**Eine private Foto- und Video-Galerie für Veranstaltungen. Dein Handy ist der Server, kein fremder Dienst.**

<img alt="Status: Vorab-Version" src="https://img.shields.io/badge/Status-Vorab--Version-ff8a3d?style=flat-square">
<img alt="Android 10 oder neuer" src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white">
<img alt="Keine Cloud" src="https://img.shields.io/badge/Cloud-keine-2a1410?style=flat-square">
<img alt="Lizenz GPL-3.0-or-later" src="https://img.shields.io/badge/Lizenz-GPL--3.0--or--later-8b2635?style=flat-square">

<p><a href="README.md">English</a> · <strong>Deutsch</strong></p>

</div>

## Worum es geht

Nach einer Feier, einem Turnier oder einem Ausflug hat jeder ein paar Fotos auf dem eigenen Handy, und niemand hat alle. Geteilt wird über Messenger-Gruppen, Cloud-Alben oder gar nicht. emberlight macht das vor Ort, ohne Umweg über fremde Server:

- **Space öffnen.** Auf deinem Handy legst du einen Space an: mit Namen, Titelbild, Farbe und Laufzeit.
- **QR-Code zeigen.** Die Gäste scannen ihn in emberlight, du lässt jeden einzeln zu.
- **Teilen.** Alle laden Fotos und Videos hoch und sehen, was die anderen geteilt haben.
- **Vorbei.** Nach dem Ende schließt der Space, und die Medien werden nach der Aufbewahrungsfrist gelöscht. Wer etwas gespeichert hat, behält seine Kopie.

Kein Konto, keine Cloud, keine Plattform. Die Fotos verlassen das lokale Netz nicht.

## Was die App bietet

| Bereich | Stand | Inhalt |
|---|---|---|
| Galerie | stabil ([v0.2.0](https://github.com/Labushuya/emberlight/releases/tag/v0.2.0)) | Zeitleiste, Alben, Pinch-Zoom, Vollbild mit Wischen und Zoom, Videowiedergabe, Infobereich, eigenes dunkles Design |
| Spaces | Vorab-Version ([v0.3.0-rc.2](https://github.com/Labushuya/emberlight/releases/tag/v0.3.0-rc.2), älterer Stand mit Browser-Gästen); der aktuelle Quellstand ist noch nicht veröffentlicht | siehe Liste unten |

Spaces im Einzelnen (aktueller Quellstand, noch nicht veröffentlicht):

- Space anlegen: Name, Titelbild, Farbe, Laufzeit, Aufbewahrung nach dem Ende, Speicherlimit
- Gäste treten per QR-Code in emberlight bei, mit einem Anzeigenamen; der Gastgeber lässt jeden einzeln zu
- Fotos und Videos hochladen (Fortschritt je Datei) und ansehen oder herunterladen
- Der Standort wird schon auf dem Gerät des Gastes entfernt, bevor die Datei gesendet wird, und beim Gastgeber noch einmal geprüft. Lässt er sich nicht sicher entfernen, fragt die App pro Datei nach. Bei Einwilligung wird nichts entfernt
- Laufzeit ansehen und verlängern (höchstens 30 Tage ab Start)
- Gastgeber-Kontrolle: Teilnehmer und Uploads entfernen, Einladung erneuern
- Aufbewahrung nach dem Ende mit Erinnerung und automatischem Löschen
- Vorlagen: ein neuer Space übernimmt Name, Farbe, Titelbild und Einstellungen, ohne Medien

Ohne Google-Play-Dienste. Open Source unter GPL-3.0-or-later.

<p align="center">
  <img src="docs/images/gallery-timeline-en.png" alt="Galerie mit Zeitleiste (Demodaten)" width="30%">
  <img src="docs/images/spaces-list-en.png" alt="Liste der Spaces (Demodaten)" width="30%">
  <img src="docs/images/space-detail-en.png" alt="Detail eines Space (Demodaten)" width="30%">
</p>

Die Bilder zeigen Demodaten aus den Tests, keine echten Aufnahmen.

## Anwendungsfälle

Überall dort, wo viele Leute Bilder haben und niemand sie auf einer fremden Plattform ablegen möchte:

- **Geburtstag.** Die Gäste laden Fotos vom Buffet, von den Spielen und aus dem Garten hoch. Am nächsten Tag hat jeder die Bilder der anderen, ohne eine Gruppe mit achtzig Leuten.
- **Hochzeit.** Gäste aus verschiedenen Familien und Freundeskreisen teilen ihre Fotos vom Tag. Die Brautleute bestimmen, wie lange der Space läuft und wann er löscht.
- **Turniere und Sportveranstaltungen.** Teams und Eltern am Spielfeldrand teilen Szenen vom Spiel. Die Bilder bleiben auf dem Handy des Veranstalters, nicht auf einer fremden Plattform.
- **Schulfeste und Schulfotos.** Eltern erhalten Bilder vom Fest, ohne dass Kinderfotos auf einem Server landen, dessen Betreiber man nicht kennt.
- **Klassenfahrt, Kita, Vereinsfest, Familientreffen.** Dieselbe Idee in kleinerem Rahmen.

**Datenschutz und Kinderschutz.** Bei Fotos von Kindern und bei intimen Aufnahmen ist entscheidend, wo die Dateien liegen. Bei emberlight liegen sie auf dem Handy des Gastgebers. Es gibt keinen Server, der sie aufbewahrt, keine Plattform, die sie auswertet oder für Werbung nutzt, und sie werden nach der Aufbewahrungszeit automatisch gelöscht.

Ehrlich gesagt: Gäste sehen die Bilder und können alles, was sie sehen, selbst speichern und weitergeben. emberlight kann das nicht verhindern.

## So funktioniert es

1. **Space anlegen** auf dem Handy des Gastgebers: Name, Laufzeit, Speicherlimit.
2. **Space starten.** Das Handy öffnet einen eigenen Hotspot ohne Internet, startet darin einen Server und zeigt den QR-Code.
3. **Gäste scannen den QR-Code** in emberlight unter Spaces, „Space beitreten“, und geben einen Anzeigenamen an. Der Gastgeber lässt sie zu.
4. **Gäste teilen.** Der Standort wird auf dem Gerät des Gastes entfernt, dann gehen Fotos und Videos an das Gerät des Gastgebers, das noch einmal prüft, bevor die Datei im Space erscheint (mit Einwilligung wird nichts entfernt). Alle sehen die gemeinsame Ansicht und können herunterladen.
5. **Ende.** Der Space schließt zur festgelegten Zeit. Nach der Aufbewahrungsfrist werden die Medien gelöscht.

```mermaid
flowchart LR
  subgraph WLAN["Hotspot des Gastgeber-Handys"]
    host["Handy des Gastgebers<br/>betreibt den Space-Server"]
    g1["emberlight eines Gastes"]
    g2["emberlight eines Gastes"]
  end
  host <-->|"TLS über die Hotspot-Adresse"| g1
  host <-->|"TLS über die Hotspot-Adresse"| g2
```

## Voraussetzungen und Netzwerk-Tipps

- **Nur eigenes Netz.** Ein Space läuft ausschließlich im Hotspot, den das Handy des Gastgebers selbst öffnet, nie im WLAN von jemand anderem, auch nicht im Heim-WLAN. Gäste müssen anwesend sein.
- **Handys ohne eigenen Hotspot** können keinen Space öffnen. Einen Ersatzweg gibt es nicht.
- **Startet der Hotspot nicht,** versuche es erneut und schalte den normalen Handy-Hotspot (Internet teilen) aus.
- **VPN und Diensthandys.** Ein VPN auf dem Gast-Handy oder Vorgaben der Firma (MDM) können die Verbindung verhindern.
- **Berechtigung „Lokales Netzwerk“.** Ab Android 17 fragt die App danach. Ohne sie nimmt der Server keine Verbindungen an.
- **Hotspot weg.** Der Space pausiert, bis du den Hotspot neu startest. Ein neuer Hotspot hat neue Zugangsdaten, die Gäste scannen neu.
- **Akku.** Lass emberlight von der Akkuoptimierung ausnehmen, sonst kann Android den Dienst während der Feier beenden. Die App führt dich dorthin.
- **Gäste brauchen emberlight** (Android 10 oder neuer). Ohne die App, auch mit dem iPhone, kann niemand teilnehmen.
- Das beschreibt den aktuellen Quellstand, der noch nicht veröffentlicht ist. Die letzte Vorab-Version `v0.3.0-rc.2` nutzt noch das vorhandene WLAN und Gäste im Browser; im aktuellen Quellstand ist das entfernt.

## Sicherheit und Datenschutz, ehrlich

**Geschützt** (laut Quellcode und Tests des Projekts):

- Der Server hört nur auf die Adresse des Hotspots, den das Handy selbst geöffnet hat, nicht auf alle Netze. Anfragen aus anderen Netzen werden abgewiesen.
- Niemand kommt ohne Zulassung durch den Gastgeber hinein.
- Die Verbindung ist mit TLS verschlüsselt. Die Gast-App prüft den Schlüssel des Gastgebers aus dem QR-Code; HTTP gibt es nicht.
- Jeder Gast hat einen eigenen Zugangsschlüssel. Das Gastgeber-Handy speichert davon nur den SHA-256-Hash.
- Falsche Einladungen werden gedrosselt.
- Hochgeladene Dateien erkennt die App am Inhalt, nicht an der Endung.
- Standortdaten werden bei Gästen vor dem Senden auf dem eigenen Gerät entfernt und auf dem Gerät des Gastgebers noch einmal geprüft, bevor die Datei im Space erscheint. Dateien des Gastgebers werden auf seinem Gerät bereinigt. Bei Einwilligung wird nichts entfernt. Details und Grenzen (etwa Ortsnamen in Stichwörtern und Dateinamen): [ADR 0015](docs/adr/0015-entfernung-von-standortdaten.md).

**Grenzen, bitte lesen:**

- Wer den QR-Code abfotografiert, kennt das Hotspot-Passwort und kann um Zulassung bitten. Der Name in der Anfrage ist selbst gewählt: Lass nur zu, wen du vor dir siehst.
- Der Gastgeber vertraut dem eigenen Gerät. Gäste können gesehene Bilder speichern und weitergeben.
- Der Standort lässt sich nicht bei jedem Dateiformat sicher entfernen. Dann wird die Datei eines Gastes nicht oder erst nach Einwilligung gesendet. Entdeckt erst der Gastgeber den Standort, liegt die Datei für die Rückfrage schon auf seinem Gerät. Bekannte Restrisiken stehen in [ADR 0015](docs/adr/0015-entfernung-von-standortdaten.md).
- Die Aussagen oben beschreiben Entwurf und Tests dieses Projekts. Sie sind keine Garantie.

## Stand und Ausblick

- **Meilenstein 1, Grundgerüst:** abgeschlossen mit [v0.1.0](https://github.com/Labushuya/emberlight/releases/tag/v0.1.0).
- **Meilenstein 2, Galerie:** stabil mit [v0.2.0](https://github.com/Labushuya/emberlight/releases/tag/v0.2.0).
- **Meilenstein 3, Spaces:** Vorab-Versionen bis [v0.3.0-rc.2](https://github.com/Labushuya/emberlight/releases/tag/v0.3.0-rc.2), zum Testen gedacht. Der Plan steht in [docs/PLAN-M3.md](docs/PLAN-M3.md).
- **Als Nächstes:** Übernahme ausgewählter Medien in die Galerie (Paket 3.7), danach Version 0.3.0.
- **Im Quellstand, noch nicht veröffentlicht:** Beitritt direkt in der App über eine verschlüsselte Verbindung; der Weg ohne App ist entfernt ([ADR 0034](docs/adr/0034-nur-noch-die-app.md)).

## Installation

Einen Release des aktuellen Quellstands gibt es noch nicht. Die letzte Vorab-Version ist `v0.3.0-rc.2` mit dem oben beschriebenen älteren Stand.

1. Aus den [Releases](https://github.com/Labushuya/emberlight/releases) die APK und die zugehörige `.sha256`-Datei laden.
2. Die Prüfsumme vergleichen: `sha256sum -c emberlight-vX.Y.Z.apk.sha256` (Linux, macOS, Git Bash) oder `certutil -hashfile emberlight-vX.Y.Z.apk SHA256` (Windows) mit dem Wert in den Release-Notes.
3. Das Signaturzertifikat prüfen: `apksigner verify --print-certs emberlight-vX.Y.Z.apk` aus den Android-Build-Tools. Der SHA-256-Digest muss `633d1c795eb14f06d02b3e985baf4b0d0e8a34b1d2471928fa2e060e93bd1e36` sein.
4. Auf dem Gerät öffnen. Android erlaubt die Installation aus unbekannten Quellen dafür einmalig.

Voraussetzung ist Android 10 oder neuer.

**Vorab-Versionen:** Die letzte ist `v0.3.0-rc.2`. Eine Version 0.4.0 gibt es noch nicht. Bitte **`v0.3.0-alpha.1` nicht mehr verwenden**. Dort blieb bei manchen Kamerafotos (zum Beispiel von Honor-Handys) der Standort erhalten. Das ist in späteren Vorab-Versionen behoben. Ein Rückschritt auf eine ältere Version geht nur per Deinstallation, dabei gehen die Space-Daten verloren.

## Aus dem Quellcode bauen

Voraussetzungen: JDK 17 für Gradle und den Build, Android SDK mit API 37. JDK 21 für die Unit-Tests lädt Gradle automatisch.

```sh
./gradlew check                 # Lint, ktlint, Unit-Tests, Screenshot-Prüfung, Coverage, Prüfung auf Play Services
./gradlew assembleDebug         # Debug-APK
./gradlew assembleRelease -Pemberlight.version=0.2.0   # Release-APK, Version ohne Property: 0.0.0-dev
```

Signierte Release-APKs brauchen eigene Schlüssel, die nie im Repository liegen. Die Anleitung steht in [docs/RELEASE.md](docs/RELEASE.md).

## Dokumentation

- [Konzept und Entscheidungen](docs/KONZEPT.md)
- [Architekturentscheidungen (ADR)](docs/adr/)
- [Hinweise für die Entwicklung mit Claude Code](CLAUDE.md)
- [Sicherheitsrichtlinie](SECURITY.md)

## Lizenz

emberlight ist freie Software unter der **GNU General Public License, Version 3 oder später** (SPDX: `GPL-3.0-or-later`). Der Lizenztext steht in [LICENSE](LICENSE). Copyright (C) 2026 Labushuya.

## Drittanbieter

**Bibliotheken.** emberlight nutzt Bibliotheken anderer Projekte, unter anderem AndroidX, Jetpack Compose, Kotlin, Coil, Media3, Ktor, Room, Hilt, Telephoto, kotlinx und ZXing (QR-Codes, `com.google.zxing:core`, Version 3.5.4). Sie stehen unter der [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). ZXing: [Lizenz](https://github.com/zxing/zxing/blob/master/LICENSE). Die vollständige Liste mit Lizenzhinweisen steht in der App unter „Über & Lizenzen“ (Galerie, Überlaufmenü, drei Punkte). Sie entsteht beim Build mit [AboutLibraries](https://github.com/mikepenz/AboutLibraries) (Apache-2.0). Die Entscheidung steht in [ADR 0020](docs/adr/0020-lizenzhinweise-in-der-app.md).

**Schriften.** Die App liefert Fraunces (Titel) und Inter (Text) mit, beide unter der [SIL Open Font License 1.1](https://openfontlicense.org/). Die Lizenztexte liegen unter [`core/design/src/main/assets/licenses`](core/design/src/main/assets/licenses). Die Schriftdateien sind unverändert übernommen.

Die Schriften liegen als eigenständige Dateien neben dem Programmcode, sie sind kein Teil des GPL-Codes. Diese Einordnung ist eine Auskunft des Projekts und keine Rechtsberatung.
