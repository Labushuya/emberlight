# CLAUDE.md: emberlight

Android-App: Galerie plus lokaler Sharing-Space (eigener Hotspot des Gastgebers, Gäste mit emberlight per QR-Code).
Was entschieden ist und warum, steht in [docs/KONZEPT.md](docs/KONZEPT.md). Lies es vor jeder größeren Änderung.

## Verbindliche Produktregeln

- **Eigener Hotspot als einziger Weg.** Der Gastgeber (Host) öffnet mit emberlight einen eigenen Hotspot (`LocalOnlyHotspot`): kein vorhandenes WLAN, kein Hotspot aus den Systemeinstellungen, kein Wi-Fi Direct. Ohne Hotspot-Fähigkeit kann ein Handy kein Gastgeber sein.
- **Gäste brauchen emberlight.** Der Gastgeber zeigt genau einen QR-Code, Gäste scannen ihn in der App. Gäste ohne App werden nicht unterstützt; der alte Stand liegt im Branch `archiv/gast-ohne-app`. Der verbliebene Browser-Code wird entfernt und bis dahin nicht weiterentwickelt.
- Ein Handy ist entweder Gastgeber oder Gast, nie beides gleichzeitig.
- Herein kommen nur anwesende Personen, die der Gastgeber einzeln zulässt.
- Private Medien gehen ausschließlich direkt zwischen den Beteiligten: kein öffentliches Netz, keine Cloud, kein fremder Server.
- Die Galerie zeigt nur an. In einen Space kommt nur, was jemand bewusst auswählt.
- Mindestens Android 10 (`minSdk 29`). Keine Sonderwege für ältere Geräte, keine unnötigen Abhängigkeiten.

## Harte Grenzen

- **Nur lokal.** Kein Backend, kein Relais, kein Fremdserver, keine Cloud-Dienste, kein Online-Konto (ein lokales Profil auf dem Gerät ist erlaubt), kein Tracking, keine Analytics.
- **Keine Abhängigkeit von Google Play Services** (kein ML Kit, kein Nearby, kein Firebase). Die App wird per Sideloading verteilt. Zielgruppe sind moderne Smartphones.
- Nichts einbauen, was einen späteren Play-Store-Umzug verhindert. Der In-App-Updater kommt später in einen eigenen Build-Flavor.
- **Strikte Trennung von Space und Galerie.** Ein Space gibt nur Medien preis, die ausdrücklich in ihn geteilt wurden. Die private Galerie ist für Server und Teilnehmer nie erreichbar. Space-Medien liegen nur im app-internen Space-Speicher; in eine Galerie gelangt nur, was ausdrücklich ausgewählt und heruntergeladen wurde. Technische Durchsetzung ab Meilenstein 3: `share:server` darf über keine auflösbare Konfiguration `core:media`, `:feature:*` oder `:app` erreichen (Build-Prüfung `checkServerIsolation`, transitiv). Der Quelltext von `share:server` darf keine Galerie-Medien- oder Speicherzugriffe enthalten (Build-Prüfung `checkServerSources`). Auslieferung nur aus dem Space-Speicher, Tests dafür.

## Technik (Vorgabe, begründet abweichen ist erlaubt)

- Kotlin, Jetpack Compose, Material 3 mit eigenem Theme (dunkel, warm, siehe `docs/banner.png`)
- Gradle Kotlin DSL mit Version Catalog (`gradle/libs.versions.toml`)
- `minSdk 29`, `targetSdk` und `compileSdk` aktuell
- applicationId: `io.github.labushuya.emberlight` (entschieden, siehe [ADR 0004](docs/adr/0004-versionierung-und-release.md))
- Hilt, Room, kotlinx.serialization, Coroutines/Flow
- Bilder und Video-Vorschauen: Coil 3; Wiedergabe: Media3/ExoPlayer
- Eingebetteter Server: Ktor Server (CIO)
- QR-Codes erzeugen und scannen: ZXing (core) plus CameraX
- Gäste-Webseite: statisch, im App-Assets-Ordner, ohne Build-Kette im Browser; schlank, responsiv, Deutsch und Englisch

## Struktur

Modular aufbauen, damit Galerie und Sharing unabhängig wachsen:

- `app`: Einstieg, Navigation, Theme
- `core:*`: z. B. `core:media` (MediaStore-Zugriff), `core:design`, `core:data`
- `feature:gallery`, `feature:space`
- `share:server` (Ktor, Gäste-Web), `share:network` (LocalOnlyHotspot, NSD/mDNS)

## Release und Versionen

- SemVer. Version kommt aus dem Git-Tag `vX.Y.Z` oder `vX.Y.Z-(alpha|beta|rc).N`. `versionName` ist die Version ohne `v`, `versionCode = (X*10000 + Y*100 + Z)*100 + Stufe` (ADR 0004, Nachtrag).
- Conventional Commits (`feat:`, `fix:`, `chore:` …), damit Release-Notes daraus entstehen können.
- `.github/workflows/ci.yml`: bei Push und PR auf main. Zwei Jobs plus Gate: „Tests und Lint“ (`./gradlew check koverXmlReport`: Lint, Tests, Screenshots, Coverage, Isolationsprüfungen, `browserTest`) und „APK bauen“ (`assembleDebug`, `assembleRelease`) laufen parallel. Der Job „Build, Lint und Tests“ wartet auf beide und ist der Pflicht-Check für main (Name unverändert, Branch-Schutz). Caches: Gradle über `setup-gradle` je Job, Robolectric-Systemabbilder über `actions/cache` (Schlüssel aus Robolectric-Version und Test-SDK), Werkzeuge für Gegenprobe und Browser-Tests nur im Test-Job. Limits: Tests 60 min, APK 45 min, Gate 5 min. Kalte Läufe ohne Build-Cache: Dispatch mit Input `ohne_build_cache=true` (`gh workflow run ci.yml --ref <branch> -f ohne_build_cache=true`) setzt `--no-build-cache` für alle Gradle-Aufrufe; zusätzlich läuft wöchentlich (`schedule`, sonntags 02:17 UTC) ein Lauf auf main ohne Build-Cache. Caches werden dafür nie gelöscht.
- `.github/workflows/release.yml`: bei Tag `vX.Y.Z` oder Vorab-Tag signierte Release-APK bauen, als `emberlight-vX.Y.Z.apk` benennen, SHA-256 berechnen, GitHub-Release mit APK, `.sha256`-Datei und Prüfsumme in den Notes anlegen. Vorerst in diesem Repo, später im öffentlichen `emberlight-releases`.
- Signierung über Repository-Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Keystore niemals committen. Fehlen die Secrets, bricht der Release-Job mit klarer Meldung ab.
- Probelauf per Dispatch (`workflow_dispatch`, Version eingeben): baut, signiert und prüft, legt aber kein Release und keinen Tag an. Zertifikats-Pinning über die Repository-Variable `RELEASE_CERT_SHA256`. Anleitung: [docs/RELEASE.md](docs/RELEASE.md).

## Befehle

- `./gradlew check`: Spotless/ktlint, Lint, Unit-Tests, Screenshot-Verifikation, Coverage-Untergrenze (`koverVerify`), Tests der Convention-Plugins und `checkNoPlayServices`
- `./gradlew recordRoborazziDebug`: Screenshot-Goldens bewusst neu aufnehmen, die Viewer-Goldens eingeschlossen (Ablage `src/test/screenshots`, Details in [ADR 0006](docs/adr/0006-screenshot-tests-und-coverage.md)). `./gradlew verifyRoborazziDebug`: nur prüfen, Viewer-Goldens eingeschlossen. `check` verifiziert immer und nimmt nie auf.
- `./gradlew koverHtmlReport` bzw. `./gradlew koverXmlReport`: Coverage-Report (HTML unter `build/reports/kover/html`)
- `./gradlew assembleDebug`: Debug-APK
- `./gradlew assembleRelease -Pemberlight.version=X.Y.Z`: Release-APK. Ohne Property gilt `0.0.0-dev` mit versionCode 1.
- Signierte Release-APK: Umgebungsvariablen `EMBERLIGHT_KEYSTORE_FILE`, `EMBERLIGHT_KEYSTORE_PASSWORD`, `EMBERLIGHT_KEY_ALIAS`, `EMBERLIGHT_KEY_PASSWORD` setzen. Mit `-Pemberlight.requireReleaseSigning=true` bricht der Build ab, wenn eine fehlt.

## Arbeitsweise

- Repo ist öffentlich. `main` ist geschützt: Änderungen nur per PR, grüne CI „Build, Lint und Tests“ ist Pflicht, kein Force-Push, kein Löschen. Merge per Squash.
- Dokumentation, README und Commit-Beschreibungen auf Deutsch, Code und Bezeichner auf Englisch.
- Alle Nutzertexte in `strings.xml` (de und en), keine fest eingebauten Texte.
- Nach jedem Meilenstein: bauen, testen, kurz in `docs/KONZEPT.md` nachtragen, wenn sich eine Entscheidung geändert hat.
- UI-Änderungen brauchen aktualisierte Screenshot-Goldens im selben PR.
- Coverage-Untergrenze: 70 % Zeilen (Kover, in CI erzwungen); nicht ohne begründete ADR senken.
- Gemergte Branches und vom Assistenten angelegte Test-Branches dürfen ohne Rückfrage gelöscht werden (Freigabe 17.10.2026). Tags, `main` und fremde Branches nie ohne Rückfrage.
- Kumulierter Testkatalog in [docs/TESTKATALOG-M3.md](docs/TESTKATALOG-M3.md). Jedes Paket schreibt ihn fort, gegliedert nach Funktionen.
- Paket-PRs werden bei grüner CI gemergt (Freigabe der Nutzerin bzw. des Nutzers vom 21.10.2026).
- Endtest durch die Nutzerin bzw. den Nutzer beim Vorab-Release (Testkatalog in `docs/TESTKATALOG-M3.md`).
- Gerätetests durch Agenten, wenn das Gerät angeschlossen ist.
- Chrome bzw. Edge für Browser-Tests nur headless starten (`--headless=new`), auch nicht `--version` ohne Headless-Flags.
- Gradle-Temp für Agenten einheitlich `C:/Users/Christopher/AppData/Local/Temp/emberlight-work/gradle-tmp` (`GRADLE_OPTS=-Djava.io.tmpdir=…`), vermeidet viele Daemons.

## Meilensteine

1. **Grundgerüst**: Gradle-Projekt, Module, Theme, Navigation, CI und Release-Workflow. Ergebnis: `v0.1.0` baut als signierte APK.
2. **Galerie**: MediaStore-Zugriff mit Berechtigungen (inkl. „ausgewählte Fotos“ ab Android 14), Zeitleiste mit Pinch-Zoom der Spalten, Alben, Vollbild mit Wischen/Zoom, Video-Wiedergabe, flüssige Übergänge.
3. **Space im vorhandenen WLAN** (Paketplan: [docs/PLAN-M3.md](docs/PLAN-M3.md); vorhandenes WLAN und Gäste ohne App später zurückgenommen):
   - Space anlegen (Name, Titelbild, Farbe, Laufzeit, Nachhaltefrist, Speicherlimit)
   - Beitritt mit Anzeigenamen
   - Ktor-Server im Foreground-Service, QR-Code
   - Gäste-Webseite mit Upload, Download und Uploader-Anzeige
   - getrennter Space-Speicher, Ablauf erzwingen
   - Schutz gegen Manipulation (Details als ADR)
   - GPS-Entfernung beim Upload
   - Nachhalten mit Erinnerung und automatischer Löschung
   - gezielte Übernahme ausgewählter Medien in `Pictures/Emberlight/<Space>`
4. **Eigenes WLAN**: LocalOnlyHotspot, ein QR-Code, Hinweise für Gäste ohne Internet, klare Meldung bei Geräten ohne Unterstützung.
5. **Beitritt per App**: QR-Scan, nativer Space-Bildschirm für Mitglieder.
6. Danach: Rechte verfeinern, In-App-Updater, öffentliches Releases-Repo.
