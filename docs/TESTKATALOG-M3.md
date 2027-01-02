# Testkatalog Meilenstein 3 (kumulativ)

Stand: 27.12.2026 (Vorab-Release `v0.3.0-rc.2`, Vorgänger `v0.3.0-rc.1`). Dieser Katalog gehört zum Endtest der Nutzerin bzw. des Nutzers beim Vorab-Release `v0.3.0-rc.2` (siehe [PLAN-M3.md](PLAN-M3.md)). Er wird von jedem Paket fortgeschrieben und ist nach Funktionen gegliedert, nicht nach Paketen.

## Endtest in Kürze

> **Stand 30.12.2026 ([ADR 0034](adr/0034-nur-noch-die-app.md)):** Gäste ohne App gibt es nicht mehr. Die Liste unten beschreibt `v0.3.0-rc.2`. Für den Quellstand gelten die Abschnitte 21 bis 24; wo ältere Schritte außerhalb davon „im Browser“ sagen, ist die Gast-App gemeint oder der Schritt entfällt.

Vorab-Version `v0.3.0-rc.2`, Testversion für die Gastgeber-Seite. **`v0.3.0-rc.1` nicht mehr verwenden**, ein Update auf rc.2 wird empfohlen. **`v0.3.0-alpha.1` nicht mehr verwenden**: Dort blieb bei manchen Kamera-Fotos (z. B. Honor, zweiter Exif-Block APP10) der Standort erhalten. Die Reihenfolge ist nach Priorität geordnet. „**neu seit rc.1**“ kennzeichnet, was in `v0.3.0-rc.2` gegenüber `v0.3.0-rc.1` neu oder geändert ist. „**neu seit alpha.2**“ bezieht sich auf den Stand vor rc.1. Ohne Kennzeichen: unverändert gegenüber rc.1.

1. **Standort, zuerst** (unverändert): Ein eigenes Foto der Honor-Kamera mit Standort über die Gast-App hochladen (9.7). Die Kopie in einer Foto-App auf Standort prüfen: kein Standort.
2. **Fortsetzen mit neuer Adresse** (neu seit rc.1, Ausnahme zur Entwicklerregel wie 10.40): Den festen Port während einer Pause durch einen anderen Prozess belegen lassen (Entwicklerweg), dann WLAN wieder an. Erwartet: Der Space läuft weiter, der Hinweis „Neue Adresse. Gäste brauchen den neuen QR-Code.“ steht im Space, der QR-Code zeigt die neue Adresse (4.13a).
3. **Gäste im Browser nach dem Ktor-Update** (neu seit rc.1): Ein Gast öffnet den Link, gibt einen gültigen Namen ein, lädt ein Foto hoch und sieht die Medienliste (5.16, 7.1, 6.1).
4. **Standort in MP4, HEIC und PNG** (neu seit alpha.2): Eigene Dateien über die Gast-App hochladen: Video mit GoPro-Spur (9.9), Video mit DJI- oder camm-Spur (9.10), HEIC mit Zusatzbild (9.11), PNG mit komprimiertem Textfeld (9.12). Erwartet: Die Dateien öffnen sich, der Standort ist entfernt.
5. **Standort in der Gastgeber-App** (unverändert): Die Kopie im Detail ansehen, ohne Markierung „Standort enthalten“ (8.12, 9.6).
6. **Faltdisplay: „Space starten“** (neu seit alpha.2): Aufgeklapptes Gerät, Detail eines Entwurfs, „Space starten“ reagiert sofort (4.28).
7. **Start innerhalb des Nachlaufs und Abbrechen** (neu seit alpha.2): Neuer Start innerhalb von 60 Sekunden zeigt „Start abbrechen“ statt „Space beenden“ (4.27). Wartenden Start abbrechen, auf dem Telefon und auf dem Faltdisplay: „Start abgebrochen.“, der Space ist wieder Entwurf (4.29).
8. **Übernahme in die Galerie** (neu seit alpha.2): Zwei Fotos und ein Video auswählen, übernehmen. Der Ordner `Pictures/Emberlight/<Space>` ist in der Galerie sichtbar (11.1, 11.2).
9. **Vorschauen und Standort-Kennzeichen in der Übernahme** (neu seit alpha.2): Jede Kachel zeigt eine Vorschau, das Video trägt „Video“. Ein Foto mit „Standort enthalten“ ist deutlich markiert (11.14, 11.9).
10. **Übernahme auf dem Faltdisplay** (neu seit alpha.2): Aufgeklappt, alle Knöpfe reagieren, „Alle“, „Nichts“, „Übernehmen“, „Abbrechen“ (11.11).
11. **Übernahme nach Absturz** (neu seit alpha.2): Übernahme während des Kopierens beenden, danach neu starten. Keine halben Dateien in der Galerie, die neue Übernahme läuft durch (11.16).
12. **Kacheln eines beendeten Space** (neu seit alpha.2): Fotos und Video antippen, das Video spielt ab. Eine Kachel ohne lokale Datei ist nicht antippbar (10.41).
13. **„Jetzt löschen“ auf breitem Display** (neu seit alpha.2): Erinnerung antippen, Liste bleibt sichtbar, Bestätigung öffnet sich, „Zurück“ führt zur Galerie (10.46).
14. **Meldungen statt stiller Fehler** (neu seit alpha.2): „Die Frist wurde nicht geändert.“ bei abgelehnter Frist. „Aus der Liste entfernen geht nur bei einem gelöschten Space.“ bei einem Umweg dorthin (10.43, 10.44).
15. **Teildatei nach Absturz beim Löschen** (neu seit alpha.2, [Entwickler], Ausnahme zur Regel unten): Eine Datei `tmp-test.part` im Ordner eines gelöschten Space anlegen, App neu starten. Die Datei ist weg, Titelbild und Eintrag bleiben (10.40).

Aus dem rc.1-Kopf entfallen die Punkte Teilnehmerzahl (5.16, jetzt in Punkt 3) und Gäste-Seite mit vielen Fotos (6.22). Beide bleiben in den Abschnitten 5 und 6 gültig.

**Neu seit `v0.3.0-rc.1`:** Bibliotheks-Updates (u. a. Ktor 3.6.3 für Server und Gäste-Browser), Fortsetzen mit geänderter Adresse (4.13a).

**Neu seit `v0.3.0-alpha.2`:** Standort-Bereinigung für MP4, HEIC und PNG (9.8 bis 9.12, 9.8 nur als Entwicklerlauf), Start abbrechen (4.27, 4.29, 4.30), Faltdisplay (4.28, 11.11), Übernahme in die Galerie (Abschnitt 11, Paket 3.7), Härtung (10.40 bis 10.47, 11.14 bis 11.18), schnellere CI (nicht nutzerrelevant).

**Überspringen:** Punkte mit „[Entwickler]“, außer 10.40 und 4.13a aus der Liste oben, und Punkte mit „folgt“. Umgesetzte Punkte in denselben Abschnitten gelten dagegen.

**Rückmeldung:** per Punktnummer, etwa „4.28 ok“ oder „9.9 Fehler: …“.

**Seit ADR 0028 (29.12.2026):** Ein Space läuft nur im eigenen Hotspot. Wo ein Fall „im WLAN“, „selbes WLAN“ oder eine WLAN-Adresse nennt, ist der Hotspot des Gastgebers gemeint. Die Fälle in Abschnitt 19 gehen vor.

## So liest man den Katalog

- **Checkbox**: Punkt abhaken, wenn das erwartete Ergebnis eintritt.
- **Handlung**: was zu tun ist. **Erwartet**: was man sehen muss.
- **Kennzeichen „seit x.y“**: der Punkt gilt ab diesem Paket. **„folgt (x.y)“**: das Paket ist noch nicht umgesetzt, der Punkt steht vorab fest.
- **„[Entwickler]“**: Schritt mit curl bzw. adb. Ihn führen Entwickler oder Agenten bei angeschlossenem Gerät aus, nicht die Nutzerin bzw. der Nutzer.
- **„(Ergänzung)“**: Punkt stammt nicht aus einem PR-Katalog, sondern aus dem Umfang der PR oder aus einer Entscheidung.

Quellen: die Testkataloge aus den PR-Beschreibungen von #30 (Paket 3.2), #32 (Paket 3.3) und #35 (Paket 3.4), zusammengeführt und dedupliziert. Korrigiert gegenüber den PR-Texten:

- **Uhr (Korrektur 3.3, PR #32, Punkt 12):** Bei vorgestellter Uhr endet der Space früher. Beschlossen ist: Das frühere von Wand-Uhr-Frist und gemessener Laufzeit gilt (ADR 0017).
- **Zuordnung der Ende-Hinweise:** Die Hinweise für Gäste (Restzeit, Vorwarnung, Ende-Ansicht, Nachlauf, Verbindungsverlust) gehören zu 3.5a (Abschnitt 6). Die Gastgeber-Benachrichtigungen und der Hinweis im Beenden-Dialog sind mit 3.5a-3 umgesetzt (Abschnitt 4, Ende, und Abschnitt 10, Punkte 10.6 und 10.7).
- **Erneuerte Einladung (PR #35, Punkte 14, 18, 19):** Der Hinweis erscheint nur nach automatischer Erneuerung und verschwindet mit „Verstanden“ bzw. bei manueller Erneuerung (Paket 3.4b, ADR 0018).

---

## 1 Installation bzw. Update

- [ ] **1.1 Vorab-Release installieren (verfügbar).** Handlung: APK `emberlight-v0.3.0-alpha.2.apk` von https://github.com/Labushuya/emberlight/releases/tag/v0.3.0-alpha.2 laden und die SHA-256-Prüfsumme mit der Datei `emberlight-v0.3.0-alpha.2.apk.sha256` vergleichen. Installation als Update über `v0.3.0-alpha.1` oder v0.2.0, die App dafür nicht vorher deinstallieren. Erwartet: Prüfsumme stimmt, die App startet. *(Ergänzung)*
- [ ] **1.2 Update mit bestehenden Spaces.** Handlung: Version mit Datenbank 2 bis 5 auf den aktuellen Stand aktualisieren. Erwartet: Spaces, Medien und Teilnehmer bleiben erhalten. *(seit 3.2, Migrationen 2 → 3, 3 → 4, 4 → 5; Ergänzung)*
- [ ] **1.3 Update von Datenbank 5 (Stand 3.4 vor 3.4b).** Handlung: Version mit Datenbank 5 auf den aktuellen Stand aktualisieren, Space öffnen. Erwartet: Einmalig erscheint der Hinweis „Einladung wurde erneuert – bitte neuen QR teilen“ mit dem Knopf „Verstanden“, der QR-Code ist neu. Nach „Verstanden“ und einem Neustart der App erscheint der Hinweis nicht mehr, der QR-Code bleibt gleich. *(seit 3.4b, PR #35 Punkt 18, angepasst)*
- [ ] **1.4 Release-Build.** Handlung: Release-Build (signiert) installieren, Space aus der Oberfläche starten. Erwartet: Start funktioniert, der Debug-Einstieg fehlt. *(seit 3.3, PR #32 Punkt 20)*

## 2 Space anlegen und verwalten

- [ ] **2.1 Leerzustand.** Handlung: Tab „Spaces“ öffnen. Erwartet: Erklärung und Knopf „Space anlegen“. *(seit 3.2, PR #30 Punkt 1)*
- [ ] **2.2 Formular öffnen.** Handlung: „Space anlegen“ antippen. Erwartet: Name leer, „Speichern“ ist deaktiviert. *(seit 3.2, PR #30 Punkt 2)*
- [ ] **2.3 Würfel bei leerem Namen.** Handlung: Namensfeld leer lassen, Würfel antippen. Erwartet: Der Name ist ein Vorschlag aus zwei Wörtern und bleibt editierbar. *(seit 3.2, PR #30 Punkt 3)*
- [ ] **2.4 Würfel bei eigenem Namen.** Handlung: Eigenen Namen eintippen, dann Würfel antippen. Erwartet: Rückfrage „Namen ersetzen?“. „Eigenen behalten“ lässt den Namen, „Ersetzen“ übernimmt den Vorschlag. *(seit 3.2, PR #30 Punkt 4)*
- [ ] **2.5 Namensprüfung.** Handlung: Name leeren und das Feld berühren. Dann 41 Zeichen eintippen. Erwartet: „Bitte gib einen Namen ein.“ erscheint erst nach dem Berühren. Bei 41 Zeichen: „Höchstens 40 Zeichen.“ *(seit 3.2, PR #30 Punkt 5)*
- [ ] **2.6 Speicherlimit mit Obergrenze.** Handlung: Stufen des Speicherlimits ansehen, dann einen eigenen Wert über der Obergrenze eingeben. Erwartet: Stufen darüber sind ausgegraut mit „Nicht genug freier Speicher, max. X GiB“. Am Feld steht „max. X GiB verfügbar“. Der eigene Wert ergibt einen Fehler, Speichern ist gesperrt. *(seit 3.2, PR #30 Punkt 6)*
- [ ] **2.7 Wenig freier Speicher.** Handlung: Bei weniger als 2,5 GiB freiem Speicher das Formular öffnen. Erwartet: Erklärung, dass kein Space angelegt werden kann. *(seit 3.2, PR #30 Punkt 7)*
- [ ] **2.8 Festes Ende.** Handlung: Laufzeit „Eigenes Ende“. Datum über den Kalender, Uhrzeit über das Zeitauswahl-Fenster wählen. Einen Zeitpunkt in der Vergangenheit eintragen, dann im Uhrzeitfenster abbrechen. Erwartet: Datum von heute bis 30 Tage voraus. Vergangenheit ergibt „Das Ende muss in der Zukunft liegen.“. Abbrechen ändert nichts. *(seit 3.2, PR #30 Punkt 8)*
- [ ] **2.9 Aufbewahrung nach dem Ende.** Handlung: Aufbewahrung „Eigene“ mit 0, dann 91, dann 5 eingeben. Erwartet: 0 und 91 ergeben einen Fehler, 5 ist gültig. Der Erklärtext steht unter den Auswahlen. *(seit 3.2, PR #30 Punkt 9)*
- [ ] **2.10 Titelbild wählen.** Handlung: Titelbild aus der Fotoauswahl wählen, zuerst ein Foto, dann ein Video. Erwartet: Die Auswahl zeigt nur Bilder. Das Foto wird übernommen, die Vorschau erscheint, auch im Hochformat richtig gedreht. Das Video ergibt „kein Bild“. *(seit 3.2, PR #30 Punkt 10)*
- [ ] **2.11 Speichern und Neustart.** Handlung: Space speichern, App neu starten. Erwartet: Karte mit Titelbild oder Farbe, Status „Entwurf“, Laufzeit, Aufbewahrung und Limit. Nach dem Neustart ist die Karte noch da. *(seit 3.2, PR #30 Punkt 12)*
- [ ] **2.12 Detail und Titelbild verwerfen.** Handlung: Karte antippen, Titelbild ändern, dann verwerfen. Erwartet: Bearbeiten ist aktiv. Nach dem Verwerfen bleibt das alte Bild. *(seit 3.2, PR #30 Punkt 13)*
- [ ] **2.13 Formular mit Änderungen verlassen.** Handlung: Änderungen machen, dann mit Zurück-Schaltfläche und mit der Systemgeste verlassen. Erwartet: Rückfrage. „Weiter bearbeiten“ bleibt, „Verwerfen“ kehrt ohne Änderung zurück. *(seit 3.2, PR #30 Punkt 14)*
- [ ] **2.14 Löschen mit Bestätigung.** Handlung: Space löschen, einmal „Abbrechen“, einmal „Endgültig löschen“ wählen. Erwartet: Der Dialog nennt den Namen. „Abbrechen“ löscht nichts, „Endgültig löschen“ entfernt die Karte. *(seit 3.2, PR #30 Punkt 15)*
- [ ] **2.15 Großes Display oder Foldable innen.** Handlung: Querformat, Space in der Liste wählen, Gerät drehen. Erwartet: Liste und Detail nebeneinander, der gewählte Space bleibt. Galerie-Tab und Galerie unverändert. *(seit 3.2, PR #30 Punkt 16)*
- [ ] **2.16 Schriftgröße und TalkBack.** Handlung: Schriftgröße „Größte“ einstellen, TalkBack einschalten, Liste und Formular durchgehen. Erwartet: Texte brechen um, keine abgeschnittenen Schaltflächen. Farbkreise, Würfel („Namen vorschlagen“) und Karten werden mit Namen vorgelesen. *(seit 3.2, PR #30 Punkt 17)*

## 3 Einrichtung

- [ ] **3.1 Einrichtung öffnen.** Handlung: Detail eines Entwurfs öffnen, „Einrichtung“ wählen. Erwartet: Die Punkte erscheinen. „Lokales Netzwerk“ ist auf Android 16 ausgeblendet. *(seit 3.3, PR #32 Punkt 1)*
- [ ] **3.2 Benachrichtigungen verweigern.** Handlung: Benachrichtigungen verweigern, Einrichtung prüfen. Erwartet: Der Punkt zeigt „Abgelehnt“. Der Start mit „Trotzdem starten“ ist möglich. *(seit 3.3, PR #32 Punkt 2)*
- [ ] **3.3 Hersteller-Freigabe (Honor).** Handlung: „Einstellung öffnen“ antippen. Erwartet: Die Honor-Liste „App-Start“ öffnet sich, oder die App-Info, falls die Komponente fehlt. Nach „Erledigt“ bleibt der Haken nach einem Neustart der App gespeichert. *(seit 3.3, PR #32 Punkt 3)*
- [ ] **3.4 Akku-Ausnahme.** Handlung: Akku-Ausnahme erlauben, im System-Dialog bestätigen, zurückkehren. Erwartet: Der Punkt aktualisiert sich nach der Rückkehr. *(seit 3.3, PR #32 Punkt 4)*
- [ ] **3.5 Start ohne Pflicht-Punkt.** Handlung: Nur auf Android 17 mit targetSdk 37: „Lokales Netzwerk“ nicht erlauben, dann Start versuchen. Erwartet: Der Start-Knopf ist gesperrt. *(seit 3.3, PR #32 Punkt 5)*
- [ ] **3.6 Hintergrundnutzung eingeschränkt.** Handlung: In den Akku-Einstellungen der App die Hintergrundnutzung einschränken, Einrichtung öffnen. Erwartet: Der Punkt „Hintergrundnutzung“ erscheint. *(seit 3.3, PR #32 Punkt 16)*

## 4 Betrieb

### Start

- [ ] **4.1 Space starten.** Handlung: Detail eines Entwurfs, „Space starten“ mit allen Einrichtungspunkten. Erwartet: Laufender Space mit „Läuft · noch X“, Serveradresse und Speicherbalken. *(seit 3.3, PR #32 Punkt 6)*
- [ ] **4.2 Zweiter Start.** Handlung: Bei laufendem Space einen anderen Space starten. Erwartet: „Ein anderer Space läuft bereits.“ *(seit 3.3, PR #32 Punkt 7)*
- [ ] **4.3 Speicherlimit zu hoch.** Handlung: Limit über „frei minus 2 GiB“ setzen, dann starten. Erwartet: Startfehler mit dem Weg „Bearbeiten“. *(seit 3.3, PR #32 Punkt 8)*
- [ ] **4.4 Eigenes Ende in der Vergangenheit.** Handlung: Laufzeit „Eigenes Ende“ mit einem Zeitpunkt in der Vergangenheit starten. Erwartet: Fehlermeldung, der Space startet nicht. *(seit 3.3, PR #32, Umfang Punkt 3)*
- [ ] **4.5 Bearbeiten im laufenden Space.** Handlung: Laufenden Space öffnen, „Bearbeiten“ ansehen. Erwartet: Der Knopf ist deaktiviert, ein Hinweis ist sichtbar. *(seit 3.3, PR #32 Punkt 18)*
- [ ] **4.27 Start innerhalb des Nachlaufs.** Handlung: Space in der App beenden, sofort danach (innerhalb von 60 Sekunden) einen neuen Space starten. Erwartet: Im Space erscheint der Hinweis „Der vorige Space wird noch beendet (bis zu 60 Sekunden). Dein neuer Space startet danach automatisch.“ Die Anzeige steht auf „Startet gleich“ und zeigt nicht „Unterbrochen“. Der Knopf „Start abbrechen“ ist sichtbar (siehe 4.29), „Space beenden“ fehlt. Sobald der Server läuft, verschwindet der Hinweis, der Space zeigt „Läuft · noch X“ und die Serveradresse. Gäste erhalten die 60 Sekunden für den alten Space. *(seit Vor-Alpha, ADR 0017 Nachtrag 21.10.2026, Knopf geändert 22.10.2026; Unit-Tests `SpaceRunnerTest` und `SpaceRunningBannerTest`, Goldens `SpaceRunning_startQueued_phone_de` und `_en`; Gerät offen)*
- [ ] **4.29 Wartenden Start abbrechen.** Handlung: Space in der App beenden, sofort danach einen Entwurf starten, dann im Wartezustand „Start abbrechen“ antippen. Dies auf dem Telefon und auf dem aufgeklappten Faltdisplay (673×728 dp) prüfen. Erwartet: Die Meldung „Start abgebrochen. Der Space ist wieder ein Entwurf.“ erscheint. Der Space steht wieder als Entwurf in der Liste, ohne Server, QR-Code und Laufzeit. Der vorige Space wird wie gewohnt beendet und sein Nachlauf läuft bis zu Ende. *(seit 22.10.2026, ADR 0017 Nachtrag 22.10.2026; Unit-Tests `SpaceRunnerTest` mit den Fällen zum Abbruch; Goldens `SpaceRunning_startQueued_phone_de` und `_en`; Gerät offen)*
- [ ] **4.30 Prozess-Tod im Warten.** Handlung: Wie 4.29, aber vor dem Ende des Nachlaufs die App-Prozesse beenden (`adb shell kill <pid>`, nicht `am force-stop`), dann die App öffnen. Erwartet: Der Space ist wieder Entwurf und zeigt nicht „unterbrochen“. Die Meldung „Start abgebrochen“ erscheint, und keine Dauermeldung bleibt zurück. *(seit 22.10.2026, ADR 0017 Nachtrag 22.10.2026; Unit-Test `aProcessDeathWhileTheStartWaitsIsRolledBackOnTheRestart`; Gerät offen)*
- [ ] **4.28 Space starten auf dem aufgeklappten Faltdisplay.** Handlung: Faltgerät (Honor-Foldable) aufgeklappt benutzen, Detail eines Entwurfs öffnen (im Innendisplay steht es rechts neben der Liste), „Space starten“ antippen. Erwartet: Der Knopf reagiert sofort und öffnet die Einrichtung, dann startet der Space wie in 4.1. Ebenso „Einrichtung“ bzw. bei laufendem Space „Laufenden Space öffnen“. *(Fix nach v0.3.0-alpha.2; Unit-Tests `SpaceDetailPaneActionsTest` in 411×891, 673×728, 840×900 und 891×411 dp; Gerät offen)*

### Benachrichtigung

- [ ] **4.6 Dauermeldung.** Handlung: Space starten, die Benachrichtigung ansehen, dann antippen. Erwartet: „Space ‚Name‘ läuft · noch X“. Antippen öffnet den laufenden Space. *(seit 3.3, PR #32, Umfang Punkt 6)*
- [ ] **4.7 Beenden über die Benachrichtigung.** Handlung: In der Benachrichtigung „Beenden“ antippen. Erwartet: Die App öffnet sich mit einer Bestätigung. Der Space endet nicht direkt. *(seit 3.3, PR #32 Punkt 10)*
- [ ] **4.8 Beenden über den Knopf.** Handlung: „Space beenden“ wählen, bestätigen. Erwartet: „Beendet am …“, die Dauermeldung verschwindet. *(seit 3.3, PR #32 Punkt 9)*

### Pause

- [ ] **4.9 Pausen-Banner.** Handlung: Bildschirm ausschalten, Gerät mindestens 10 Minuten ruhen lassen. Erwartet: Banner „Android hat emberlight ca. X Min. pausiert“ und eine Benachrichtigung, falls erlaubt. *(seit 3.3, PR #32 Punkt 15)*
- [ ] **4.10 [Entwickler] Pause simulieren.** Handlung: `adb shell dumpsys deviceidle force-idle`, danach `adb logcat -s EmberlightServer:I`. Erwartet: Eintrag zur Pause im Log, das Banner wie in 4.9. *(seit 3.3, PR #32, Entwickler-Prüfung)*
- [ ] **4.11 [Entwickler] Benachrichtigungs-Ziel.** Handlung: `adb shell am start -n io.github.labushuya.emberlight.debug/io.github.labushuya.emberlight.MainActivity --es io.github.labushuya.emberlight.share.server.ROUTE confirm_end`. Erwartet: Die App öffnet die Bestätigung zum Beenden, der Space endet nicht direkt. *(seit 3.3, PR #32, Entwickler-Prüfung)*

### WLAN

- ~~**4.12**~~ *Entfallen: Es gibt kein vorhandenes WLAN mehr (ADR 0028).*
- ~~**4.13**~~ *Entfallen: Es gibt kein vorhandenes WLAN mehr (ADR 0028).*
- [ ] **4.13a [Entwickler] Fester Port belegt beim Fortsetzen.** Handlung: Space läuft, WLAN aus. Den festen Port während der Pause durch einen anderen Prozess belegen lassen, dann WLAN wieder an. Auf dem Gerät schwer herstellbar, abgedeckt durch `SpaceRunnerTest.aBusyFixedPortOnResumeMovesTheSpaceSaysSoAndSavesTheNewPort`. Erwartet: Nach der Rückkehr des WLAN läuft der Space auf einem neuen Port, der Hinweis „Neue Adresse. Gäste brauchen den neuen QR-Code.“ steht im Space, der QR-Code zeigt die neue Adresse. *(Fix Port-Fortsetzen, Unit-Test; Gerät offen)*
- ~~**4.14**~~ *Entfallen: Es gibt kein vorhandenes WLAN mehr (ADR 0028).*

### Neustart nach Prozess-Tod

- [ ] **4.15 Prozess-Tod mit Akku-Ausnahme.** Handlung: Bei laufendem Space die App-Prozesse beenden (Wegwischen oder `adb shell kill <pid>`, nicht `am force-stop`), App wieder öffnen. Erwartet: Der Space läuft weiter, die Adresse bleibt gleich. *(seit 3.3b, PR #32 Punkt 19)*
- [ ] **4.16 Prozess-Tod ohne Akku-Ausnahme.** Handlung: Akku-Ausnahme für die App entziehen, App-Prozess beenden, App öffnen. Erwartet: Der Space zeigt „unterbrochen“ mit „Fortsetzen“. „Fortsetzen“ startet den Server, die Adresse bleibt gleich, die Unterbrechung erscheint im Pausen-Banner. *(seit 3.3b, PR #32 Punkte 19 und 21)*
- [ ] **4.17 Frist während der Unterbrechung.** Handlung: Wie 4.16, aber die Frist abwarten, dann die App öffnen. Erwartet: Der Space steht auf „Beendet“, das Ende liegt bei der Frist. *(seit 3.3b, PR #32 Punkt 22)*
- [ ] **4.31 Unterbrochenen Space beenden.** Handlung: Space starten (vorhandenes WLAN ohne Akku-Ausnahme oder Hotspot), App-Prozess beenden, App öffnen, „Space beenden“ bestätigen. Erwartet: Der Space steht auf „Beendet“, kein Server und kein Hotspot startet, der Hinweis „unterbrochen“ verschwindet, die Meldung zum Ende kommt, ein neuer Space lässt sich starten. *(ADR 0017 Nachtrag „Unterbrochenen Space beenden“; Unit-Tests `SpaceRunnerTest` und `SpaceServerServiceTest`)*
- [ ] **4.18 App beenden und neu öffnen.** Handlung: App über die Einstellungen beenden, während der Space läuft, dann wieder öffnen. Erwartet: Der Space bleibt aktiv (gegebenenfalls über „Fortsetzen“) und zeigt denselben QR-Code und Link. Ein angemeldeter Gast bleibt angemeldet und kann ohne neuen Code weitermachen. *(seit 3.4, PR #35 Punkt 17)*

### Ende

- [ ] **4.19 [Entwickler] Ablauf.** Handlung: Frist (10 Minuten im Testlauf) abwarten, danach eine Gast-Anfrage per curl. Erwartet: Antwort `410` mit `space_closed`, der Status ist „Beendet“. *(seit 3.3, PR #32 Punkt 11, Entwickler-Prüfung)*
- [ ] **4.20 Uhr vorstellen.** Handlung: Bei laufendem Space die Systemuhr um eine Stunde vorstellen. Erwartet: Der Space endet früher, sofort bzw. vor seiner Frist. Es gilt das frühere Ergebnis aus Wand-Uhr-Frist und gemessener Laufzeit. *(seit 3.3, PR #32 Punkt 12, korrigiert)*
- [ ] **4.21 Uhr zurückstellen.** Handlung: Bei laufendem Space die Systemuhr um eine Stunde zurückstellen. Erwartet: Der Space endet nicht später als seine gemessene Frist. Es gilt das frühere Ergebnis. *(seit 3.3, PR #32 Punkt 12, korrigiert)*
- [ ] **4.22 Speicherwarnung ab 80 %.** Handlung: Upload über die Gast-App bis 80 % des Limits. Erwartet: Warnung im laufenden Space. *(seit 3.3, PR #32 Punkt 17; Upload im Browser seit 3.5b)*
- [ ] **4.23 Vorwarnung 10 Minuten vorher.** Handlung: Einen Space mit festem Ende starten und bis 10 Minuten vor dem Ende warten. Erwartet: Eine Benachrichtigung „Space ‚Name‘ endet in 10 Minuten.“, genau eine. *(seit 3.5a-3, Unit-Tests `EndNoticesTest`; Gerät offen)*
- [ ] **4.24 Meldung beim Ende.** Handlung: Den Space beenden oder ablaufen lassen. Erwartet: Eine Benachrichtigung „Space ‚Name‘ wurde beendet – Aufbewahrung bis <Datum>“, genau eine, auch nach einem Neustart der App. *(seit 3.5a-3, Unit-Tests `PrefsEndNoticeStoreTest`; Gerät offen)*
- [ ] **4.25 Ohne Benachrichtigungsrecht.** Handlung: Benachrichtigungen für emberlight verbieten, den Space bis zur Vorwarnung laufen lassen. Erwartet: Keine Benachrichtigung. Die Statuszeile im laufenden Space zeigt die Restzeit. *(seit 3.5a-3; Gerät offen)*
- [ ] **4.26 Hinweis im Beenden-Dialog.** Handlung: „Space beenden“ wählen. Erwartet: Der Dialog sagt, dass Gäste mit offener Seite den Hinweis sofort sehen und andere beim nächsten Versuch sehen, dass der Space nicht mehr erreichbar ist. *(seit 3.5a-3, Golden `SpaceRunEndDialog_phone_de` und `_en`)*

## 5 Einladung und Beitritt

Der Beitritt selbst steht in den Abschnitten 21 und 22. Die Punkte zum Link und zum Browser (5.1, 5.3, 5.11, 5.13 bis 5.25) sind mit [ADR 0034](adr/0034-nur-noch-die-app.md) entfallen.

- [ ] **5.2 Bildschirm bleibt hell.** Handlung: QR-Ansicht offen lassen, dann verlassen. Erwartet: Der Bildschirm bleibt während der QR-Anzeige an und hell. Danach gelten die früheren Einstellungen wieder. *(seit 3.4, PR #35 Punkt 2)*
- [ ] **5.4 Gastgeber in der Liste.** Handlung: Teilnehmerliste ansehen. Erwartet: Der Gastgeber trägt das Kennzeichen „Gastgeber“ und hat keinen Entfernen-Knopf. *(seit 3.4, PR #35 Punkt 8)*
- [ ] **5.5 Gast entfernen ohne Häkchen.** Handlung: Gast entfernen, das Häkchen „Auch alle Uploads … löschen“ bleibt aus. Erwartet: Der Gast verschwindet. Seine Uploads bleiben und zeigen „(entfernt)“. Sein Handy meldet, dass er entfernt wurde.
- [ ] **5.6 Gast entfernen mit Uploads.** Handlung: Gast entfernen, das Häkchen „Auch alle Uploads … löschen“ setzen. Erwartet: Seine Medien verschwinden aus der Liste und aus dem Speicher. *(seit 3.4, PR #35 Punkt 13)*
- [ ] **5.7 Einladung manuell erneuern.** Handlung: „Einladung erneuern“, bestätigen. Erwartet: Der alte Code wird abgewiesen, der neue QR-Code funktioniert. Zugelassene Gäste bleiben. Der Hinweis „Einladung wurde erneuert“ erscheint dabei nicht.
- [ ] **5.8 Hinweis nach automatischer Erneuerung.** Handlung: Die Einladung wurde automatisch erneuert (nur nach Restore oder Gerätewechsel, sonst Unit-Test `aLostKeyRenewsTheInviteAndSaysSo`). Erwartet: Der Hinweis „Einladung wurde erneuert – bitte neuen QR teilen“ mit dem Knopf „Verstanden“ bleibt stehen, auch wenn man die Ansicht wechselt. *(seit 3.4b, PR #35 Punkt 19, angepasst)*
- [ ] **5.9 Hinweis bestätigen.** Handlung: Bei dem Hinweis aus 5.8 „Verstanden“ antippen, dann die App neu starten. Erwartet: Der Hinweis verschwindet sofort, nach dem Neustart erscheint er nicht wieder. *(seit 3.4b, Ergänzung)*
- [ ] **5.10 Hinweis durch manuelle Erneuerung.** Handlung: Bei dem Hinweis aus 5.8 „Einladung erneuern“ wählen und bestätigen, ohne vorher „Verstanden“ zu tippen. Erwartet: Der Hinweis verschwindet, der neue QR-Code gilt. *(seit 3.4b, Ergänzung)*
- [ ] **5.12 Sprache und Tablet.** Handlung: Telefon auf Deutsch und auf Englisch, Tablet im Querformat. Erwartet: Texte, Dialoge und Hinweise in der Sprache des Geräts. Auf dem Tablet ist die QR-Ansicht vollständig sichtbar. *(seit 3.4, PR #35 Punkt 20)*

## 6 Medien im Browser

Entfallen ([ADR 0034](adr/0034-nur-noch-die-app.md)). Die Medienansicht des Gasts prüft Abschnitt 23.

## 6b Ende-Hinweise im Browser

Entfallen ([ADR 0034](adr/0034-nur-noch-die-app.md)). Ende und Restzeit beim Gast prüfen 23.7 und 24.

## 7 Upload im Browser

Entfallen ([ADR 0034](adr/0034-nur-noch-die-app.md)). Den Upload des Gasts prüft Abschnitt 23.

## 8 Gastgeber-Upload und Medien in der App (3.5c umgesetzt, Gerätetests offen)

Die Punkte gelten für das Telefon des Gastgebers im laufenden Space. Die Unit-Tests und Goldens decken Regeln, Reihenfolge, Fortschritt, Abbruch, Standort-Rückfrage, Dedupe, Medienraster und Entfernen ab. Der Gerätetest prüft die Fotoauswahl, echte Dateien und die Wartezeiten.

- [ ] **8.1 Medien hinzufügen.** Handlung: Im laufenden Space „Fotos oder Videos hinzufügen“ antippen, zwei Fotos und ein Video wählen. Erwartet: Die System-Fotoauswahl zeigt Bilder und Videos. Auf Geräten ohne Foto-Auswahl öffnet sich der Dateiwähler. Die Dateien erscheinen in der Reihe, nacheinander.
- [ ] **8.2 Uploader Gastgeber.** Handlung: Nach 8.1 die Liste ansehen, dann den Filter „Meine“ antippen. Erwartet: Die Medien zeigen „von <Gastgeber>“, „Meine“ zeigt sie. Das Original in der Galerie bleibt unverändert.
- [ ] **8.3 Fortschritt je Datei.** Handlung: Ein Video von mehr als 100 MB wählen. Erwartet: Ein Balken mit „x von y“, der während des Lesens wächst. Ohne bekannte Größe bleibt der Balken unbestimmt und zeigt keine Zahl.
- [ ] **8.4 Abbrechen.** Handlung: Während des Uploads „Upload abbrechen“ antippen. Erwartet: Die laufende Datei stoppt, die übrigen stehen auf „Abgebrochen.“. Im Space-Speicher bleibt keine Teildatei zurück (Entwicklerprüfung im Ordner `spaces/<Space>`).
- [ ] **8.5 Standort-Rückfrage pro Datei.** Handlung: Zwei Aufnahmen mit Standort wählen, deren Standort sich nicht entfernen lässt (Prüfung mit eigenen Aufnahmen in 9.5). Erwartet: Je Datei der Dialog „Standort kann nicht entfernt werden. Trotzdem mit Standort hochladen?“ mit „Mit Standort hochladen“ bzw. „Nicht hochladen“. Mit „Mit Standort hochladen“ kommt das Medium mit „Standort enthalten“ in die Liste. Mit „Nicht hochladen“ steht „Nicht hochgeladen.“ bei dieser Datei, die nächste läuft weiter.
- [ ] **8.6 Hinweis „bereits vorhanden“.** Handlung: Dieselbe Datei zweimal hochladen. Erwartet: Beim zweiten Mal „Bereits vorhanden“, die Liste zeigt das Medium nur einmal.
- [ ] **8.7 Speicher voll.** Handlung: Einen Space mit kleinem Speicherlimit bis knapp unter 80 % füllen, dann weitere Dateien wählen, bis das Limit erreicht ist. Erwartet: Ab 80 % erscheint „Der Speicher des Space ist fast voll.“. Bei vollem Limit stoppt die Reihe mit „Nicht hochgeladen: Der Speicher ist voll.“, die restlichen Dateien stehen ebenfalls dort.
- [ ] **8.8 Nur im laufenden Space.** Handlung: Den Space pausieren (WLAN aus), dann die Ansicht prüfen. Danach den Space beenden und die Ansicht erneut öffnen. Erwartet: In der Pause und nach dem Ende fehlt „Fotos oder Videos hinzufügen“. Nach dem Ende bleibt die Liste lesbar, Entfernen ist nicht mehr möglich.
- [ ] **8.9 Vorschaubilder ohne Neustart.** Handlung: Nach dem Hochladen eines Fotos einige Sekunden warten, die App nicht neu starten. Erwartet: Das Foto erscheint als Vorschau. Ein Video zeigt ein Standbild und das Kennzeichen „Video“. Ohne Vorschau steht „Vorschau folgt“ oder „Keine Vorschau“.
- [ ] **8.10 Detail Bild.** Handlung: Ein Foto antippen, mit zwei Fingern vergrößern und verschieben, dann loslassen. Erwartet: Das Bild lässt sich bis etwa fünffach vergrößern. Beim Zurückzoomen springt es auf die Ganzansicht. „Schließen“ bringt die Liste zurück.
- [ ] **8.11 Detail Video.** Handlung: Ein Video antippen, abspielen, pausieren, vorspulen. Erwartet: Die Wiedergabe läuft über die Bedienelemente des Players. Ein Video, das das Gerät nicht abspielt, zeigt „Dieses Video lässt sich nicht abspielen.“.
- [ ] **8.12 Detail Angaben.** Handlung: Ein Medium mit Standort öffnen. Erwartet: „Hochgeladen von …“ (mit „(entfernt)“, wenn der Gast gegangen ist), „Hochgeladen am …“, „Größe …“ und der Hinweis „Standort enthalten“. Die Angaben stimmen mit der Kachel überein.
- [ ] **8.13 Entfernen mit Bestätigung.** Handlung: Ein Medium eines Gasts öffnen, „Entfernen“ antippen, zuerst „Abbrechen“, dann erneut „Entfernen“. Erwartet: Erst nach der Bestätigung verschwindet das Medium aus der Liste. Im Browser eines Gasts erscheint die Änderung nach der nächsten Aktualisierung nicht mehr.
- [ ] **8.14 Gäste sehen den Gastgeber-Upload.** Handlung: Ein Gast öffnet den Space im Browser, nachdem der Gastgeber Medien hinzugefügt hat. Erwartet: Die Medien erscheinen mit „von <Gastgeber>“ innerhalb von 10 bis 15 Sekunden. Der Gast kann Medien des Gastgebers nicht zurückziehen.
- [ ] **8.15 Galerie bleibt getrennt.** Handlung: Die Galerie öffnen, nachdem Space-Medien hochgeladen wurden. Erwartet: Die Space-Medien erscheinen nicht in der Galerie (Trennung nach KONZEPT).
- [ ] **8.16 Großes Display.** Handlung: Die App auf einem Tablet oder mit breitem Fenster öffnen, die Medienansicht zeigen. Erwartet: Das Raster zeigt mehr Spalten, Detail und Entfernen sind ohne Scrollen bedienbar.
- [ ] **8.17 Sprache und Barrierefreiheit.** Handlung: Die App auf Englisch stellen, die Medienansicht mit TalkBack durchgehen. Erwartet: Alle Texte sind englisch. Eine Kachel liest Uploader, „Video“ und „Standort enthalten“ vor, bevor sie „Schaltfläche“ sagt.
- [ ] **8.18 Bildschirm verlassen.** Handlung: Während eines Uploads mit mehreren Dateien den Space-Bildschirm verlassen, dann wieder öffnen. Erwartet: Die laufende Datei wird nicht gespeichert, bereits fertige Dateien bleiben in der Liste. Die übrigen Dateien werden nicht hochgeladen. Ein Hintergrund-Upload gibt es nicht (ADR 0019, Nachtrag 3.5c).
- [ ] **8.19 [Entwickler] Gleichzeitiger Upload.** Handlung: Gastgeber und Gast laden dieselbe Datei im selben Moment hoch (zwei Geräte oder Browser-Tests). Erwartet: Ein Medium, eine Antwort „Bereits vorhanden“. Automatisiert in `SpaceVaultsTest`.

## 9 Standort-Entfernung (Prüfung mit eigenen Kameraaufnahmen)

- [ ] **9.1 Titelbild mit Standort.** Handlung: Eigenes Foto mit aktiviertem Standort als Titelbild wählen, speichern. Erwartet: Das Titelbild wird übernommen. *(seit 3.2, PR #30 Punkt 10, Titelbild-Pipeline)*
- [ ] **9.2 [Entwickler] Titelbild ohne Standort.** Handlung: Titelbild im Space-Speicher des Debug-Builds prüfen (`adb shell run-as …`, dann ExifTool). Erwartet: Keine GPS-Angaben in EXIF und XMP. *(seit 3.2, Entwickler-Prüfung)*
- [ ] **9.3 Nicht bereinigbares Titelbild.** Handlung: Titelbild mit einem Standort wählen, den die Bereinigung nicht entfernen kann (falls verfügbar). Erwartet: Meldung mit Hinweis. Eine Einwilligungsoption gibt es nicht. *(seit 3.2, PR #30 Punkt 11)*
- [ ] **9.4 Video mit Standort.** Handlung: Eigenes Video mit Standort über die Gast-App hochladen. Erwartet: Der Standort ist entfernt, das Video bleibt abspielbar. *(seit 3.1b, Upload im Browser seit 3.5b)*
- [ ] **9.5 [Entwickler] Foto mit Standort.** Handlung: Eigenes Foto mit Standort über den Gast-Upload oder 8.1 hochladen, dann die Kopie prüfen. Erwartet: Keine GPS-Angaben, die Bildgröße bleibt erhalten. *(seit 3.1b, Gast-Upload seit 3.5b, Gastgeber-Upload seit 3.5c, Entwickler-Prüfung)*
- [ ] **9.6 Markierung „Standort enthalten“.** Handlung: Bei nicht bereinigbarer Datei „Mit Standort hochladen“ wählen. Erwartet: Die Datei trägt in der Medienliste die Markierung „Standort enthalten“. *(seit 3.5b, ADR 0015)*
- [ ] **9.7 Honor-Kamerafoto mit Standort (APP10).** Handlung: Ein Foto der Honor-Kamera mit Standort über die Gast-App-Upload hochladen (Abschnitt 7). Die Kopie anschließend in einer Foto-App oder mit einer Exif-App am PC auf Standort prüfen. Erwartet: Kein Standort in EXIF, XMP und im Rest der Datei (auch nicht im zweiten Exif-Block in APP10). Die Bildgröße ändert sich nur durch das Abschneiden eines Anhangs. *(seit Hotfix 2, ADR 0015; Gerät offen)*
- [ ] **9.8 [Entwickler] Binäre Standort-Fälle.** Handlung: `./gradlew :share:space:testDebugUnitTest --tests "*BinaryLocation*"` ausführen. Erwartet: Alle 28 Fälle grün (`BinaryLocationScrubTest`): MP4-Datenspuren (`gpmd`, `camm`, `djmd`, Textspur) werden auch ohne GPS-Befund geleert, fragmentierte Datenspur und unlesbare Tabellen werden abgelehnt, unbekannte udta-Kinder und HEIF-Items werden ohne Befund geleert, PNG-Text und -Chunks mit unbekanntem Inhalt werden neutralisiert und sind mit gültigen CRCs lesbar, komprimierter Text wird neutralisiert, und die Gegenproben (Video mit `GPS5`, Bild-Items und IDAT mit zufälligem TIFF-Kopf, Viele-Samples-Regression) bleiben unverändert. *(Fix-Paket Restrisiken, ADR 0015 Nachträge 21.10.2026 und 3.6d; Entwickler-Prüfung)*
- [ ] **9.9 Video mit GoPro-Spur.** Handlung: Eigenes GoPro-Video mit aktivierter GPS-Aufzeichnung über die Gast-App hochladen, einmal ohne und einmal mit „Standort behalten“. Erwartet: Ohne Einwilligung spielt das Video in der App ab, und die Kopie enthält in `gpmd` keine Position mehr (ExifTool `-ee` findet keine `GPS5`/`GPS9`-Werte). Mit Einwilligung ist die Datei byteidentisch zum Original. *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*
- [ ] **9.10 Video mit DJI- oder camm-Spur.** Handlung: Video einer DJI-Drohne oder einer Insta360-Kamera mit Standort über die Gast-App hochladen. Erwartet: Das Video spielt ab, der Upload meldet keine Ablehnung. Die Datenspur ist geleert, ihre Länge bleibt gleich. Ein Video mit fragmentierter Datenspur (`moof`) wird mit „Standort kann nicht entfernt werden“ abgelehnt, mit Einwilligung unverändert gespeichert. *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*
- [ ] **9.11 Foto mit Zusatz-Item (HEIC).** Handlung: HEIC-Foto mit Standort hochladen, das ein Hersteller-Zusatzbild oder eigene Metadaten enthält. Erwartet: Das Foto öffnet sich, der Standort ist entfernt, die Dateigröße bleibt gleich. Das Hauptbild ist unverändert. *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*
- [ ] **9.12 PNG mit Standort im Textfeld.** Handlung: PNG mit Standort im Textfeld (Export aus einer Bildbearbeitung mit Metadaten), einmal als normaler Text und einmal komprimiert (zTXt), über die Gast-App hochladen. Erwartet: Das Bild öffnet sich, der Standort ist entfernt. Die komprimierte Variante wird ohne Rückfrage neutralisiert, die Dateigröße bleibt gleich. Die Rückfrage „Standort kann nicht entfernt werden“ erscheint nur, wenn ein Standort nicht sicher entfernbar ist (z. B. ein unbekannter kritischer PNG-Chunk). *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*
- [ ] **9.13 Video vom iPhone oder als MOV.** Handlung: Eine MOV-Aufnahme mit Standort über die Gast-App hochladen und beim Gastgeber abspielen. Erwartet: Bild und Ton wie im Original, kein Standort. *(ADR 0015, Nachtrag 30.12.2026; Gerät offen)*
- [ ] **9.14 Motion Photo.** Handlung: Ein Motion Photo mit Standort hochladen. Erwartet: Standbild und Bewegtbild unverändert sichtbar, kein Standort. *(ADR 0015, Nachtrag 30.12.2026; Gerät offen)*
- [ ] **9.15 Drohnenfoto.** Handlung: Ein JPEG einer DJI-Drohne hochladen und die Kopie mit ExifTool prüfen. Erwartet: Keine Koordinaten und Höhen in EXIF und XMP. *(ADR 0015, Nachtrag 30.12.2026; Gerät offen)*
- [ ] **9.16 Motion Photo von Samsung und Pixel.** Handlung: Je ein Motion Photo eines Samsung- und eines Pixel-Handys über die Gast-App hochladen, beim Gastgeber öffnen und in Google Fotos bzw. der Samsung-Galerie ansehen. Erwartet: Standbild und Bewegtbild spielen, kein Standort. *(ADR 0015, Nachtrag „Befunde aus echten Dateien“; Gerät offen)*
- [ ] **9.17 Langes iPhone-Video.** Handlung: Ein iPhone-Video über 10 Sekunden mit Standort hochladen. Erwartet: Keine Rückfrage, Bild und Ton wie im Original, kein Standort (ExifTool `-ee` und Textsuche). *(ADR 0015, Nachtrag „Befunde aus echten Dateien“; Gerät offen)*
- [ ] **9.18 Panorama- oder Cardboard-Foto.** Handlung: Ein Foto mit mehrteiligem Extended XMP (Panorama, Porträt mit Tiefe, Cardboard-Kamera) mit Standort hochladen. Erwartet: Keine Ablehnung, der Zusatzinhalt (3D-Ansicht, Ton) funktioniert weiter, kein Standort, auch nicht im eingebetteten Ton oder Bild. *(ADR 0015, Nachtrag „Befunde aus echten Dateien“; Gerät offen)*
- [ ] **9.19 Kameravideos.** Handlung: Videos einer Sony-Kamera (XAVC S, MSNV), einer Dashcam (`nvr1`) und eine `.m4v`-Datei hochladen. Erwartet: Die Dateien werden angenommen und spielen wie das Original. Bei Sony XAVC S kann die Rückfrage „Standort kann nicht entfernt werden“ erscheinen. *(ADR 0015, Nachtrag „Befunde aus echten Dateien“; Gerät offen)*

## 10 Ende bzw. Aufbewahrung bzw. Verlängern bzw. Vorlage (3.6a, 3.6b und 3.6c umgesetzt, Gerätetests offen)

Die Hinweise für Gäste zum Ende stehen in Abschnitt 6 (Vorgabe 3.5a). Die Punkte hier betreffen den Gastgeber, die Aufbewahrung und das Verlängern.

- [ ] **10.1 Aufbewahrung nach dem Ende.** Handlung: Nach dem Ende die Medien ansehen. Erwartet: Die Medien bleiben nur in der App, die Aufbewahrungsfrist steht dabei. *(umgesetzt in 3.6b, siehe 10.16; Gerät offen)*
- [ ] **10.2 Erinnerung mit Aktionen.** Handlung: Die Erinnerung zum Ende der Aufbewahrung öffnen. Erwartet: Vorauswahl „nichts behalten“, „Alles auswählen“ und „Nichts auswählen“ sind vorhanden. *(umgesetzt in 3.6b, siehe 10.19 bis 10.22; Gerät offen)*
- [ ] **10.3 Jetzt löschen mit Bestätigung.** Handlung: In der Erinnerung „Jetzt löschen“ wählen. Erwartet: Erst nach einer Bestätigung wird gelöscht. *(umgesetzt in 3.6b, siehe 10.18 und 10.21; Gerät offen)*
- [ ] **10.4 Sofort löschen.** Handlung: Aufbewahrung „Sofort löschen“ wählen, den Space beenden. Erwartet: Die Erinnerung kommt kurz vor dem Ende. *(umgesetzt in 3.6b, siehe 10.23; Gerät offen)*
- [ ] **10.5 Automatische Löschung.** Handlung: Die Aufbewahrungsfrist abwarten. Erwartet: Die nicht behaltenen Medien sind gelöscht, der Speicher ist frei. *(umgesetzt in 3.6c, siehe 10.37; Gerät offen)*
- [ ] **10.6 Gastgeber-Benachrichtigung.** Handlung: Auf eine Benachrichtigung 10 Minuten vor dem Ende und auf eine beim Ende warten. Erwartet: Zwei Benachrichtigungen zum richtigen Zeitpunkt. *(umgesetzt in 3.5a-3, siehe 4.23 und 4.24)*
- [ ] **10.7 Hinweis im Beenden-Dialog.** Handlung: „Space beenden“ wählen. Erwartet: Der Dialog weist auf die Folgen für die Medien und die Aufbewahrung hin. *(umgesetzt in 3.5a-3, siehe 4.26)*
- [ ] **10.8 Verlängern.** Handlung: Während der Laufzeit den Space verlängern. Erwartet: Die neue Frist gilt. Gäste sehen ein Banner mit der Verlängerung. *(umgesetzt in 3.6a, Punkte 10.11 bis 10.15)*
- [ ] **10.9 Als Vorlage für neuen Space.** Handlung: Nach dem Ende „Als Vorlage für neuen Space“ wählen. Erwartet: Ein neuer Entwurf mit den Einstellungen des Space, ohne Medien. *(umgesetzt in 3.6c, siehe 10.33 und 10.34; Gerät offen)*
- [ ] **10.10 Beendeter Space bleibt geschlossen.** Handlung: Einen beendeten Space öffnen und versuchen, ihn zu starten oder zu verlängern. Erwartet: Beides ist nicht möglich, der Space bleibt geschlossen. *(umgesetzt in 3.6c, siehe 10.32; Nutzerentscheidung „a“ vom 21.10.2026)*
- [ ] **10.11 Verlängern um eine Stunde und einen Tag.** Handlung: Im laufenden Space „Verlängern“ öffnen, „+1 Std.“ wählen, danach erneut „Verlängern“ und „+1 Tag“ wählen. Erwartet: Das Ende verschiebt sich jeweils um die Dauer, die Restzeit in der Statuszeile und in der Dauermeldung passt. *(umgesetzt in 3.6a, Gerät offen)*
- [ ] **10.12 Eigenes Ende.** Handlung: „Eigenes Ende“ wählen, Datum und Uhrzeit angeben, „Verlängern“ antippen. Erwartet: Das Ende ist die gewählte Zeit. Ohne Datum oder ohne Uhrzeit bleibt die Bestätigung aus. *(umgesetzt in 3.6a, Gerät offen)*
- [ ] **10.13 Grenzen beim Verlängern.** Handlung: Ein Ende wählen, das mehr als 30 Tage nach dem Start liegt, und ein Ende, das vor dem bisherigen liegt. Erwartet: Der Dialog bleibt offen und nennt den Grund. Der Space bleibt unverändert. *(umgesetzt in 3.6a, Gerät offen)*
- [ ] **10.14 Gäste sehen die Verlängerung.** Handlung: Die Gäste-Seite offen lassen, während die Ein-Minuten-Warnung läuft, dann am Gastgeber verlängern. Erwartet: Nach dem nächsten Abruf schließt sich der Dialog, die Vorwarnung verschwindet, das Banner „Der Space wurde bis … verlängert.“ erscheint, und die Restzeit rechnet mit dem neuen Ende. *(umgesetzt in 3.6a, Browser-Test `extension.test.mjs`, Gerät offen)*
- [ ] **10.15 Vorwarnung nach dem Verlängern.** Handlung: Die Vorwarnung 10 Minuten vor dem Ende abwarten, danach verlängern. Erwartet: Die Vorwarnung kommt zur neuen Endzeit noch einmal, nicht doppelt zur alten. *(umgesetzt in 3.6a, Gerät offen)*

- [ ] **10.16 Aufbewahrungsansicht.** Handlung: Einen beendeten Space öffnen. Erwartet: „Wird am <Datum> gelöscht.“ mit dem Datum aus Ende plus Frist. Darunter das Medienraster, nur lesend, ohne Entfernen. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.17 Frist ändern.** Handlung: „Frist ändern“ wählen, eine neue Frist setzen (sofort, 1 Tag, 1 Woche, eigene Dauer). Erwartet: Das Datum in der Ansicht und in der Liste passt zur neuen Frist, gezählt ab jetzt. Eine eigene Angabe von 0 oder über 90 Tage wird nicht gesetzt. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.18 Jetzt löschen mit Bestätigung.** Handlung: „Jetzt löschen“ wählen, zuerst „Abbrechen“, dann erneut und „Endgültig löschen“. Erwartet: Abbrechen ändert nichts. Nach dem Bestätigen ist der Space aus der Liste verschwunden. Medien und Speicher sind weg (am PC unter `Android/data` bzw. im Space-Speicher nicht mehr vorhanden). *(umgesetzt 3.6b, Gerät offen, Designentscheidung (a))*
- [ ] **10.19 Erinnerung zur Frist.** Handlung: Einen beendeten Space mit einer Woche Frist anlegen und die Zeit vorstellen oder bis 24 h vor dem Ende der Frist warten. Erwartet: Eine Benachrichtigung „Aufbewahrung von „<Name>““ mit dem Datum und den Aktionen „Ansehen“, „1 Tag länger aufbewahren“, „Jetzt löschen“. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.20 Ein Tag länger.** Handlung: In der Erinnerung „1 Tag länger aufbewahren“ wählen. Erwartet: Die Frist verlängert sich um einen Tag, der Space und alle Medien bleiben. Die Erinnerung verschwindet, die Ansicht zeigt das neue Datum. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.21 Jetzt löschen aus der Erinnerung.** Handlung: In der Erinnerung „Jetzt löschen“ wählen. Erwartet: Die App öffnet das Detail mit der Bestätigung. Ohne Bestätigung wird nichts gelöscht. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.22 Ansehen aus der Erinnerung.** Handlung: In der Erinnerung „Ansehen“ wählen. Erwartet: Das Detail des richtigen Space öffnet sich. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.23 Sofort löschen.** Handlung: Einen Space mit „Sofort löschen“ anlegen, starten und laufen lassen. Erwartet: Zehn Minuten vor dem Ende kommt zusammen mit der Vorwarnung die Erinnerung „Aufbewahrung: sofort löschen – sichere jetzt, was du behalten möchtest“. Vor dem Ende gibt es in dieser Erinnerung nur „Ansehen“. *(umgesetzt 3.6b, Gerät offen, Designentscheidung (f))*
- [ ] **10.24 Keine Doppelten.** Handlung: Nach einer gesendeten Erinnerung die App beenden und neu starten. Erwartet: Es kommt keine zweite Erinnerung zum selben Zeitpunkt. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.25 Verpasste Erinnerung.** Handlung: Das Gerät zum Fristende ausschalten, danach einschalten und die App öffnen. Erwartet: Die verpasste Erinnerung kommt beim Start der App nach. Ist das Fristende überschritten, bleibt der Space bis zur Löschung (Abschnitt 10.5, folgt 3.6c) bestehen. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.26 Ohne Benachrichtigungsrecht.** Handlung: Benachrichtigungen für emberlight in den Einstellungen ausschalten, dann das Detail eines beendeten Space öffnen. Erwartet: Der Hinweis „Erinnerungen sind aus …“ steht im Detail. Eine fällige Erinnerung erscheint nicht, bis das Recht wieder erlaubt ist. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.27 Löschdatum in der Liste.** Handlung: Die Liste der Spaces öffnen. Erwartet: Beendete Spaces zeigen „Beendet“ und „Löschung am <Datum>“. Entwürfe zeigen weiterhin „Entwurf“. *(umgesetzt 3.6b, Gerät offen)*
- [ ] **10.28 Löschung unterbrochen.** Handlung: Eine Löschung eines beendeten Space durch Beenden der App während des Vorgangs unterbrechen (kurz nach dem Bestätigen). Danach die App neu starten. Erwartet: Der Space ist entweder noch da (mit „Wird gerade gelöscht“) oder vollständig gelöscht. Nach dem Start ist kein halb gelöschter Space mehr übrig. *(umgesetzt 3.6b, Gerät offen, Entwickler-Prüfung: `SpacePurgeTest`)*
- [ ] **10.29 Entwickler: Erinnerungslogik.** Handlung: Die Tests `RetentionRulesTest`, `RetentionReminderPlannerTest`, `RetentionRepositoryTest`, `RetentionRemindersTest`, `SpacePurgeTest`, `RetentionDetailViewModelTest`, `RetentionRoutesTest` und `SpacesDatabaseMigrationToVersionEightTest` laufen lassen. Erwartet: Alle grün. Die Goldens `SpaceRetention*` und `SpacesRetentionList*` (de und en) stimmen. *(umgesetzt 3.6b)*
- [ ] **10.30 Gelöscht bleibt in der Liste.** Handlung: Einen beendeten Space „Jetzt löschen“ (mit Bestätigung) oder die Frist abwarten, danach die Liste öffnen. Erwartet: Der Space bleibt mit „Gelöscht“ und „Gelöscht am <Datum>“, Name, Farbe und Titelbild stehen dabei. Medien, Vorschauen, Teilnehmer und Einladung sind weg. *(umgesetzt in 3.6c, Gerät offen)* **Entfällt** (ADR 0021, Nachtrag 02.01.2027, ersetzt durch 10.48).
- [ ] **10.31 Aus Liste entfernen.** Handlung: Den gelöschten Space öffnen, „Aus Liste entfernen“ wählen, zuerst „Abbrechen“, dann „Entfernen“. Erwartet: Erst nach der Bestätigung verschwindet der Eintrag, das Titelbild ist mit entfernt. *(umgesetzt in 3.6c, Gerät offen)* **Entfällt** (ADR 0021, Nachtrag 02.01.2027: „Aus Liste entfernen“ gibt es nicht mehr).*
- [ ] **10.32 Gelöschter Space bleibt geschlossen.** Handlung: Einen gelöschten Space öffnen. Erwartet: Kein Start und kein Bearbeiten. Angeboten werden nur „Als Vorlage für neuen Space“ und „Aus Liste entfernen“. *(umgesetzt in 3.6c, Gerät offen)* **Entfällt** (ADR 0021, Nachtrag 02.01.2027: gelöschte Spaces sind weg, ersetzt durch 10.48).*
- [ ] **10.33 Vorlage übernimmt Einstellungen und Titelbild.** Handlung: Einen beendeten Space mit Titelbild, Farbe und Aufbewahrung öffnen, „Als Vorlage für neuen Space“ wählen. Erwartet: Das Formular ist mit Name, Farbe, Titelbild, Laufzeit-Regel, Aufbewahrung und Speicherlimit vorbefüllt, ohne Medien und Teilnehmer. Speichern legt einen neuen Entwurf an. *(umgesetzt in 3.6c, Gerät offen)*
- [ ] **10.34 Vorlage mit abgelaufenem festem Ende.** Handlung: Einen Space mit „Eigenes Ende“ beenden und die Vorlage nach dem Ende öffnen. Erwartet: Die Laufzeit steht auf der Voreinstellung, der Hinweis erscheint. *(umgesetzt in 3.6c, Gerät offen)*
- [ ] **10.35 Vorlage mit verringertem Speicher.** Handlung: Einen Space mit großem Speicherlimit beenden, danach die Vorlage öffnen, wenn das Gerät weniger freien Speicher hat. Erwartet: Das Limit steht auf der größten zulässigen Voreinstellung, der Hinweis erscheint. *(umgesetzt in 3.6c, Gerät offen)*
- [ ] **10.36 Uploads während des Löschens abgelehnt.** Handlung: Während einer Löschung von einem Gast (Browser) oder vom Gastgeber aus etwas hochladen. Erwartet: Der Upload wird mit „Der Space wird gelöscht“ bzw. im Browser mit der Ende-Ansicht abgelehnt. Eine Datei bleibt nicht zurück. *(umgesetzt in 3.6c, Entwickler-Test und Gerät offen)*
- [ ] **10.37 Automatisches Löschen ohne Öffnen der App.** Handlung: Einen beendeten Space mit kurzer Frist liegen lassen, die App nicht öffnen, die Frist abwarten. Erwartet: Die Medien sind gelöscht, der Eintrag steht als „Gelöscht“ in der Liste, sobald die App geöffnet wird. Wecker und Hintergrundlauf (etwa stündlich) decken den Fall ab. *(umgesetzt in 3.6c, Gerät offen)*
- [ ] **10.38 Entwickler: Löschlogik und Lauf.** Handlung: Die Tests `SpacePurgeTest`, `RetentionRepositoryTest`, `RetentionReminderPlannerTest`, `RetentionRemindersTest`, `RetentionWorkTest` (WorkManager-Testhilfe), `SpaceVaultsTest`, `SpaceTemplateTest`, `SpacesDatabaseMigrationToVersionNineTest` und die Goldens `SpacesDeletedList`, `SpaceRemoveDialog` und `SpaceTemplateForm` (de und en) laufen. *(umgesetzt in 3.6c)*
- [ ] **10.39 Löschen „Sofort löschen“ während eines Uploads am Ende.** Handlung: Einen Space mit „Sofort löschen“ anlegen und starten. Kurz vor dem Ende einen größeren Upload aus dem Browser eines Gasts beginnen, den Upload während des Nachlaufs (60 Sekunden) laufen lassen. Erwartet: Der Upload wird abgelehnt, der Browser zeigt den Hinweis zum Ende, kein Medium erscheint. Danach ist der Space gelöscht, und im Speicher des Space liegt keine neue Datei. *(seit 3.6d, Gerätetest offen; Entwickler: `UploadAcrossPurgeTest`)*
- [ ] **10.40 [Entwickler] Teildatei nach Absturz.** Handlung: Einen Space löschen lassen. Danach im Debug-Build mit `adb shell run-as io.github.labushuya.emberlight` im Ordner dieses Space eine Datei `tmp-test.part` anlegen und die App neu starten. Erwartet: Die Datei ist nach dem Start weg. Das Titelbild (`cover-…`) und der Eintrag „Gelöscht“ bleiben. Entwickler-Prüfung: `SpacePurgeTest`. *(Fix-Paket Restrisiken, ADR 0021 Nachtrag 3.6d-2; Gerät offen)*
- [ ] **10.41 Kacheln eines beendeten Space öffnen.** Handlung: Einen beendeten Space mit Fotos und einem Video öffnen, eine Kachel antippen (mit TalkBack: Doppeltipp). Erwartet: Die Detailansicht öffnet sich ohne Entfernen-Knopf, das Video spielt ab. Eine Kachel ohne lokale Datei ist nicht antippbar und wird von TalkBack nicht als Schaltfläche angesagt. *(Härtung vor rc.1, Gerät offen)*
- [ ] **10.42 [Entwickler] Öffnen der Kacheln.** Handlung: Die Tests `HostMediaSectionOpenTest` (Schaltfläche und Rückruf, keine Schaltfläche ohne Datei) und `HostMediaViewModelTest.aTileIsOpenableOnlyWhenItsFileIsStoredLocally` ausführen. Erwartet: Alle grün.
- [ ] **10.43 Abgelehnte Frist sichtbar.** Handlung: Einen laufenden Space nicht beenden, aber über die Liste oder eine Route die Frist ändern wollen (nur Entwickler-Weg möglich, sonst nicht erreichbar). Alternativ: Einen beendeten Space öffnen, „Frist ändern“ wählen, während er gerade gelöscht wird. Erwartet: Eine Meldung „Die Frist wurde nicht geändert.“ erscheint kurz, der Space bleibt unverändert. *(Härtung vor rc.1, Gerät offen)*
- [ ] **10.44 Aus der Liste entfernen abgelehnt.** Handlung: Einen beendeten (nicht gelöschten) Space öffnen, wenn „Aus Liste entfernen“ über einen Umweg erreichbar ist. Erwartet: „Aus der Liste entfernen geht nur bei einem gelöschten Space.“ als Meldung, der Eintrag bleibt. *(Härtung vor rc.1, Gerät offen)* **Entfällt** (ADR 0021, Nachtrag 02.01.2027: „Aus Liste entfernen“ gibt es nicht mehr).*
- [ ] **10.45 [Entwickler] Meldungen der Aufbewahrung.** Handlung: Die Tests `RetentionDetailViewModelTest` (abgelehnte Frist, fehlender Space, Entfernen eines beendeten Space) und `DetailProblemSnackbarTest` (deutsche Meldung, quittiert) ausführen. Erwartet: Alle grün.
- [ ] **10.46 Benachrichtigung „Jetzt löschen“ auf breitem Display.** Handlung: Auf einem Tablet oder dem aufgeklappten Faltdisplay die Erinnerung „Jetzt löschen“ antippen. Erwartet: Die Liste bleibt sichtbar, der Space steht daneben im Detail, die Bestätigung öffnet sich. „Zurück“ führt zur Galerie, nicht in den Lauf. *(Härtung vor rc.1, Gerät offen)*
- [ ] **10.47 [Entwickler] Ziele aus der Erinnerung.** Handlung: Die Tests `LaunchRouteNavigationTest` (Handy: Liste bleibt unter dem Detail; breit: Auswahl ohne eigenes Detail-Ziel) ausführen. Erwartet: Alle grün.
- [ ] **10.48 Gelöscht heißt weg.** Handlung: Einen beendeten Space „Jetzt löschen“ wählen und bestätigen. Erwartet: Die Detailansicht geht zur Liste zurück, der Eintrag ist nicht mehr da, auch nicht als „Gelöscht“. Fotos und Videos sind in der App nicht mehr abrufbar. Kopien in der Galerie bleiben. Rückfrage: „Die Fotos und Videos in … werden endgültig gelöscht. Der Space verschwindet aus der Liste. In die Galerie übernommene Kopien bleiben.“ *(Nachtrag ADR 0021 vom 02.01.2027, Gerät offen)*
- [ ] **10.49 Automatisches Löschen ohne Eintrag.** Handlung: Einen beendeten Space mit kurzer Frist liegen lassen, die App nicht öffnen, bis die Frist abgelaufen ist, danach öffnen. Erwartet: Der Space ist weg, ohne „Gelöscht“-Eintrag in der Liste. Eine offene Detailseite eines solchen Space führt zur Liste. *(Nachtrag 02.01.2027, Gerät offen)*
- [ ] **10.50 Löschung unterbrochen.** Handlung: Während einer Löschung die App beenden (Entwickler: Prozess beenden), danach die Liste und das Detail des Space öffnen. Erwartet: Der Space ist entweder noch da und zeigt „Löschung unterbrochen“ mit „Erneut versuchen“, oder er ist ganz weg. Nach einem Neustart bleibt keine halbe Löschung sichtbar. *(Nachtrag 02.01.2027, Gerät offen)*
- [ ] **10.51 Altbestand mit „Gelöscht“.** Handlung: Auf einem Gerät mit alten Einträgen „Gelöscht“ (Stand v0.3.0-rc.2) die App starten. Erwartet: Die Einträge sind nach dem Start weg, samt Ordner. Beendete Spaces mit Medien bleiben unberührt. *(Nachtrag 02.01.2027, Gerät offen; Entwickler: `SpacePurgeTest`)*
- [ ] **10.52 [Entwickler] Löschlogik nach Nachtrag 02.01.2027.** Handlung: Die Tests `SpacePurgeTest`, `RetentionRepositoryTest`, `RetentionFailureLogTest`, `ExportPurgeInteractionTest`, `GallerySurvivesSpaceCleanupTest`, `RetentionRemindersTest`, `RetentionDetailViewModelTest`, `SpaceEditTemplateTest`, `SpaceTemplateTest`, `DetailProblemSnackbarTest` und das Golden `SpaceRetentionPurge` (de und en) ausführen. Erwartet: Alle grün.

## 11 Übernahme in die Galerie (3.7, umgesetzt, Gerätetests offen)

Die Übernahme kopiert die gespeicherte Space-Datei nach `Pictures/Emberlight/<Space>` und prüft jede Kopie per SHA-256 (ADR 0022). Die Punkte hier sind Gerätefälle. Die Entwicklerfälle (Robolectric, Fake-Medienspeicher) stehen am Ende des Abschnitts.

- [ ] **11.1 Auswahl, Vorauswahl.** Handlung: Einen beendeten Space öffnen, „In Galerie übernehmen“ antippen. Erwartet: Nichts ist ausgewählt, „Übernehmen“ ist aus. „Alle“ wählt alle Medien aus, „Nichts“ hebt die Auswahl auf. Anzahl und Größe stimmen mit der Auswahl überein.
- [ ] **11.2 Übernahme und Galerie.** Handlung: Zwei Fotos und ein Video auswählen, „Übernehmen“. Erwartet: Nach dem Ende ist der Ordner `Pictures/Emberlight/<Space>` in der Galerie sichtbar. Die drei Dateien erscheinen mit Aufnahmedatum (bei Fotos mit EXIF-Zeit), das Video in der Videoansicht.
- [ ] **11.3 Bereinigter Ordnername.** Handlung: Einen Space mit „/“, „:“ oder „?“ im Namen übernehmen. Erwartet: Der Ordner heißt ohne diese Zeichen (sie sind durch „_“ ersetzt), die Galerie zeigt ihn.
- [ ] **11.4 Keine Duplikate.** Handlung: Dieselben Medien erneut auswählen. Erwartet: Bereits übernommene Medien sind mit „Bereits übernommen“ markiert und lassen sich nicht wählen. Die Galerie zeigt keine zweite Kopie.
- [ ] **11.5 Zweiter Space mit gleichem Namen.** Handlung: Zwei Spaces mit demselben Namen übernehmen. Erwartet: Der zweite Ordner heißt „<Name> (2)“. Keine Datei überschreibt eine andere.
- [ ] **11.6 Zu wenig Platz.** Handlung: Bei fast vollem Speicher übernehmen. Erwartet: Vor dem Start erscheint die Meldung „Nicht genug Platz“ mit benötigtem und freiem Platz. Es entsteht keine Kopie.
- [ ] **11.7 Hintergrund.** Handlung: Eine größere Übernahme starten, dann in eine andere App wechseln. Erwartet: Die Übernahme läuft weiter, eine Benachrichtigung zeigt „x von y Dateien“. „Abbrechen“ in der Benachrichtigung beendet sie. Die gerade laufende Kopie verschwindet dabei aus der Galerie.
- [ ] **11.8 Löschen während der Übernahme.** Handlung: Während einer Übernahme den Space löschen (nach dem Ende). Erwartet: Die Löschung wartet auf die laufende Datei, danach stoppt die Übernahme. Die bereits fertigen Kopien bleiben in der Galerie.
- [ ] **11.9 Standort enthalten.** Handlung: Ein Foto mit „Standort enthalten“ auswählen. Erwartet: Die Kachel ist deutlich als „Standort enthalten“ markiert. Die Kopie hat keinen GPS-Eintrag (Prüfung mit einer EXIF-App).
- [ ] **11.10 Erinnerung „Ansehen“.** Handlung: Die Erinnerung zur Aufbewahrung antippen, dann die Aktion „Ansehen“. Erwartet: Die Auswahl dieses Space öffnet sich direkt.
- [ ] **11.11 Faltdisplay innen.** Handlung: Das Gerät aufklappen, das Space-Detail und die Auswahl öffnen. Erwartet: Alle Knöpfe reagieren auf Antippen (auch „Alle“, „Nichts“, „Übernehmen“, „Abbrechen“). Das Raster bricht nicht ab. *(offener Fehler „Knopf reagiert auf dem aufgeklappten Faltdisplay nicht“)*
- [ ] **11.12 Keine Speicher-Berechtigung.** Handlung: Auf dem Note 20 (Android 10) übernehmen. Erwartet: Es erscheint keine Berechtigungsabfrage, Fotos landen unter `Pictures/Emberlight/<Space>`, Videos (MP4 und MOV) unter `Movies/Emberlight/<Space>`, beides erscheint in der Galerie. Der Hinweistext nennt beide Ordner. *(Ersetzt den Fall für Android 9, das seit ADR 0030 nicht mehr unterstützt wird)*
- [ ] **11.13 [Entwickler] Prüfungen.** Handlung: Die Tests `SpaceExporterTest`, `ExportPurgeInteractionTest`, `SpacesDatabaseMigrationToVersionElevenTest`, `ExportNamesTest`, `ExportSelectionTest`, `CaptureTimeTest` (share:space), `MediaStoreExportSinkTest`, `MediaStoreDirectoryTest` (Zielordner je Android-Version), `MediaStoreExportEndToEndTest` (share:export), `SpaceExportViewModelTest`, `SpaceExportWorkerTest`, `RetentionExportRouteTest`, `SpaceExportFoldInnerTouchTest`, `SpaceExportTabletTouchTest` (feature:space) und die Goldens `SpaceExport_phone_de`, `SpaceExport_phone_en`, `SpaceExport_tablet_de` ausführen. Erwartet: Alle grün.
- [ ] **11.14 Vorschaubilder in der Auswahl.** Handlung: Einen beendeten Space mit Fotos und einem Video öffnen, „In Galerie übernehmen“ antippen. Erwartet: Jede Kachel zeigt die Vorschau des Mediums, das Video trägt das Kennzeichen „Video“. Fehlt eine Vorschau, steht „Vorschau folgt“ bzw. das verkleinerte Original. *(Härtung vor rc.1, Gerät offen)*
- [ ] **11.15 [Entwickler] Vorschauen der Auswahl.** Handlung: Die Tests `SpaceExportViewModelTest` (Vorschau bei FAILED als Rückfall, PENDING ohne Datei, Video ohne Rückfall) und die Goldens `SpaceExport_phone_de`, `SpaceExport_phone_en`, `SpaceExport_tablet_de` (Platzhalter, Kennzeichen) ausführen. Erwartet: Alle grün.
- [ ] **11.16 Ausstehende Reste nach Absturz.** Handlung: Eine Übernahme starten und die App während des Kopierens beenden (Gerät mit `adb` oder Entwicklerweg). Danach eine neue Übernahme starten. Erwartet: In der Galerie erscheinen keine halben Dateien mit Namen aus dem Abbruch. Die neue Übernahme läuft durch. *(Härtung vor rc.1, Gerät offen)*
- [ ] **11.17 [Entwickler] Bereinigung ausstehender Kopien.** Handlung: Die Tests `MediaStoreExportSinkTest` (verwaiste eigene Kopie entfernt, fremde und laufende bleiben, veröffentlichte bleiben) und `SpaceExportWorkerTest` ausführen. Erwartet: Alle grün.
- [ ] **11.18 [Entwickler] Modulgrenze `share:export`.** Handlung: `./gradlew checkExportIsolation` und `ExportIsolationPluginTest` ausführen. Erwartet: Nur `:share:space` ist erreichbar, `:share:server`, `:core:media` und `:feature:*` brechen den Build. *(Härtung vor rc.1)*

## Nachtrag Gerätetest Runde 7 (30.12.2026)

- [ ] **R7.1 Entfernen während der Ansicht.** Handlung: Der Gastgeber hält die Medienansicht offen. Ein Gast lädt 8 Bilder hoch und entfernt sie sofort wieder, dreimal nacheinander. Erwartet: Die Gastgeber-App läuft weiter, der Space bleibt aktiv, entfernte Kacheln verschwinden.
- [ ] **R7.2 Videos auf Android 10.** Handlung: Auf Android 10 als Gast ein MP4 und ein MOV herunterladen, als Gastgeber ein Video „In Galerie übernehmen“. Erwartet: Alle gelingen und liegen unter `Movies/Emberlight/<Space>`.
- [ ] **R7.3 Kamera-Frage.** Handlung: Den Scanner öffnen, die Kamera-Frage mit Zurück schließen; außerdem einen Beitritt abbrechen. Erwartet: Keine zweite Frage von selbst, ein Hinweis mit „Kamera erlauben“ und „Einstellungen öffnen“.
- [ ] **R7.4 Benachrichtigungs-Frage.** Handlung: Ab Android 13 als Gast beitreten, die Frage mit Zurück schließen, die Ansicht verlassen und erneut öffnen, App neu starten. Erwartet: Keine weitere Frage von selbst, Beitritt und Übertragungen laufen.
- [ ] **R7.5 [Entwickler] Prüfungen.** Handlung: `SpaceStorageTest`, `SpaceStorageCoversTest`, `SpaceExporterTest` (share:space), `HostMediaStoreTest`, `SpaceHostActionsTest`, `JoinPermissionTest` (feature:space), `MediaStoreDirectoryTest` (share:export) ausführen. Erwartet: Alle grün.

## Nachtrag Gerätetest Runde 7-3 (31.12.2026)

- [ ] **R8.1 Keine Meldung ohne Anfrage.** Handlung: Beim Gastgeber mindestens drei andere Meldungen der App stehen lassen (Space läuft, Hinweise), dann einen Gast anfragen lassen und zulassen. Erwartet: Danach meldet `DEBUG_NOTIFICATIONS` keinen Eintrag `space_join_requests`, auch nicht nach Ende des Space.
- [ ] **R8.2 Meldung nach Prozess-Ende.** Handlung: Während eine Anfrage wartet, den App-Prozess vom System beenden lassen (kein „Stopp erzwingen“, das räumt selbst), dann die App öffnen. Erwartet: Keine Meldung zur Anfrage.
- [ ] **R8.3 Neuer Entwurf sichtbar.** Handlung: Bei einer Liste, die länger als der Bildschirm ist, einen Space anlegen (einmal von oben, einmal nach unten gescrollt, einmal „Als Vorlage für neuen Space“). Erwartet: Der neue Eintrag ist nach dem Speichern sichtbar. Ohne neuen Eintrag (Detail öffnen und zurück) bleibt die Position.
- [ ] **R8.4 [Entwickler] Prüfungen.** `SpaceServerServiceTest`, `JoinApiTest` (share:server, Dateifehler beim Entfernen), `SpacesListNewEntryTest` (feature:space), `StaleJoinNoticeTest` (app). Erwartet: Alle grün.

## 12 Über & Lizenzen (vorgezogen aus 3.7, umgesetzt, Gerätetests offen)

- [ ] **12.1 Seite erreichbar.** Handlung: In der Galerie das Überlaufmenü (drei Punkte oben rechts) öffnen und „Über & Lizenzen“ wählen. Erwartet: Die Seite öffnet sich, die Galerie bleibt in der Leiste markiert. Mit „Zurück“ kommt man in die Galerie. *(umgesetzt, ADR 0020)*
- [ ] **12.2 Version.** Handlung: Auf der Seite die Version ablesen. Erwartet: Sie stimmt mit der installierten Version überein (Einstellungen, Apps, emberlight). *(umgesetzt)*
- [ ] **12.3 Freie Software.** Handlung: Den Satz unter dem Namen lesen. Erwartet: „emberlight ist freie Software unter der GPL-3.0-or-later.“ *(umgesetzt)*
- [ ] **12.4 Quellcode-Link.** Handlung: „Quellcode auf GitHub“ antippen. Erwartet: Der Systembrowser öffnet `https://github.com/Labushuya/emberlight`. Ohne Browser erscheint ein Hinweis, die App stürzt nicht ab. *(umgesetzt)*
- [ ] **12.5 Bibliotheksliste.** Handlung: Die Liste „Bibliotheken“ durchsehen. Erwartet: Jede mitgelieferte Laufzeitbibliothek mit Version und Lizenz. Keine Test- oder Debug-Werkzeuge. Eine Bibliothek ohne Lizenzangabe steht als „Lizenz unbekannt“ da. *(umgesetzt)*
- [ ] **12.6 Lizenztext.** Handlung: Eine Bibliothek antippen. Erwartet: Ein Dialog zeigt den Volltext ihrer Lizenz, „Schließen“ schließt ihn. *(umgesetzt)*
- [ ] **12.7 Schriften.** Handlung: „Fraunces“ und „Inter“ antippen. Erwartet: Jeweils der Text der SIL Open Font License 1.1 mit der Copyright-Zeile. *(umgesetzt)*
- [ ] **12.8 GPL-Text.** Handlung: „GPL-Text anzeigen“ antippen, danach „GPL-3.0 online öffnen“. Erwartet: Der Volltext der GPL-3.0 steht im Dialog. Der Link öffnet gnu.org im Browser. *(umgesetzt)*
- [ ] **12.9 Sprache.** Handlung: Die Seite auf Deutsch und auf Englisch öffnen. Erwartet: Alle Texte sind übersetzt. Lizenznamen, Versionen und Schriftnamen bleiben unverändert. *(umgesetzt)*
- [ ] **12.10 Großes Display.** Handlung: Die Seite im Querformat auf einem Tablet öffnen. Erwartet: Keine abgeschnittenen Texte, die Navigation bleibt erreichbar. *(umgesetzt, Gerät offen)*

## 13 Netlab-Prototyp (Paket 4.0, Meilenstein 4, umgesetzt, Gerätetests offen)

Eigenständiges Messwerkzeug unter `tools/netlab`, getrennt von der Haupt-App. Die Messanleitung steht in `tools/netlab/README.md`.

### 13a Automatisierte Tests (`./gradlew :tools:netlab:check`)

- [x] **13.1 Payload.** `JoinPayloadTest`, `WifiQrTest`: Kodierung, Dekodierung, Fehlergründe, Sonderzeichen, Token.
- [x] **13.2 Fähigkeiten.** `CapabilitiesTest`, `NetworkChangesTest`: „nicht verfügbar“ statt Annahme, Standardnetz, Mobilfunk-Validierung, VPN, Zustandswechsel.
- [x] **13.3 Gäste.** `GuestTrackerTest`: verschiedene Adressen zählen einmal, eigene Adresse ausgenommen, Fenster „aktiv“.
- [x] **13.4 Testserver.** `HttpWireTest`, `NetlabServerTest`: `/ping`, `/upload`, `/browser`, Token, Größengrenzen, Fehlercodes, echte Sockets auf Loopback.
- [x] **13.5 Netzwahl.** `HotspotAddressPickerTest`, `SubnetCheckTest`, `ErrorClassifierTest`: Hotspot-Schnittstelle, Subnetz, Fehlerarten.
- [x] **13.6 Bericht.** `ReportBuilderTest`: Abschnitte M1–M9, Maskierung von SSID und Passwort, Durchsatz, Gästezählung.
- [x] **13.7 Bedienung.** `NetlabScreensTest`: Touch-Injection auf Telefon- und Faltdisplay-Größe (`w673dp-h728dp`).
- [x] **13.8 Isolation.** `checkNetlabIsolation`: Das Modul erreicht keine Module der Haupt-App. `checkNoPlayServices` ist grün.
- [x] **13.17 Adresse des Hotspots.** `AwaitHotspotAddressTest`, `HotspotHostTest`: Adresse kommt verspätet, nie oder der Start wird abgebrochen, Heim-WLAN wird nie gewählt.
- [x] **13.18 Zweite Sitzung.** `HotspotHostTest`: neue Zugangsdaten, alte Reservation geschlossen, verspätetes Stopp-Ereignis ohne Wirkung.
- [x] **13.19 Verlust, WLAN aus, neuer Beitritt.** `GuestRulesTest`, `GuestViewModelTest`, `NetlabScreensTest`: Verlustanzeige, abgebrochene Messung, WLAN-Hinweis, Abbrechen, Rückfrage bei „Zurück“.

### 13b Gerätetests (Nutzer, mit zwei Geräten)

- [ ] **13.9 Hotspot starten (M1, M6).** Handlung: Gastgeber, „Hotspot starten“. Erwartet: SSID, Passwort und QR-Codes erscheinen, der Bericht nennt die Schnittstelle.
- [ ] **13.10 Gast verbindet (M2).** Handlung: Gast scannt den App-QR-Code, „Mit Hotspot verbinden“, „Messungen starten“. Erwartet: Verbindung höchstens 30 s, gebundener Ping und Upload ok.
- [ ] **13.11 Ungebundener Ping (M2, M3).** Handlung: Gast-Lauf bei aktiven mobilen Daten. Erwartet: Befund wird im Bericht ehrlich ausgewiesen (ok oder fehlgeschlagen mit Grund).
- [ ] **13.12 Browser-Gast (M3, M7).** Handlung: Gerät ohne App scannt WLAN-QR und Browser-QR. Erwartet: Seite zeigt „Verbunden“.
- [ ] **13.13 Gästezahl (M4).** Handlung: Gäste schrittweise zuschalten. Erwartet: Zähler stimmt mit den Geräten überein.
- [ ] **13.14 Ende und Verlust (M9).** Handlung: Gastgeber beendet den Hotspot. Erwartet: Gast sieht „Verbindung verloren“ und kann neu verbinden, im Verlauf steht „Hotspot-Verbindung verloren“, der Bericht erklärt es.
- [ ] **13.20 Adresse bei ausgeschaltetem WLAN.** Handlung: Gastgeber mit ausgeschaltetem WLAN startet den Hotspot. Erwartet: höchstens 10 s „Adresse wird ermittelt“, danach QR-Codes, sonst eine klare Fehlermeldung.
- [ ] **13.21 Gast mit ausgeschaltetem WLAN.** Handlung: „Mit Hotspot verbinden“. Erwartet: „WLAN ist aus“ mit Knopf zu den Einstellungen, kein Hinweis auf ein altes Fenster.
- [ ] **13.22 Zurück beim Gastgeber.** Handlung: bei laufendem Hotspot „Zurück“. Erwartet: Rückfrage, der Hotspot läuft bis zur Bestätigung weiter.
- [ ] **13.23 Zweiter Hotspot ohne Neustart der App.** Handlung: Hotspot starten, beenden, erneut starten. Erwartet: Der Verlauf nennt „Netzname geändert“, „Passwort geändert“ und „QR-Text passt zur Reservation“, der Gast findet das Netz.
  - Automatisierte Messung 28.12.2026 (Note 20 mit Android 10 als Gastgeber): 2 Folgen zu je 5 Starts, 10 von 10 sichtbar, verbunden, Upload ok. Späte Speicherbereinigung etwa 30 s nach dem zweiten Start: roher Android-Aufruf ohne Halten der Reservierungen 3 von 3 Mal Hotspot weg, mit Halten 3 von 3 Mal sichtbar. Xperia als Gastgeber 3 von 3. 13 Beitritte, 0 abgelehnt. Verglichen wurde mit dem rohen Aufruf, nicht mit der alten App-Version. Die Verlaufsmeldungen sind damit nicht abgenommen.
- [ ] **13.15 Langlauf (M8).** Handlung: Zwei Stunden mit offener App. Erwartet: Keine Pause über 2 Minuten. Hintergrundbetrieb ist nicht umgesetzt.
- [ ] **13.16 Berechtigungen.** Handlung: Frische Installation, Gastgeber und Gast. Erwartet: Abfrage für Standort oder „Geräte in der Nähe“ und für „Lokales Netzwerk“ (Android 17). Ablehnung führt zu einer klaren Meldung, kein Absturz.

## 14 QR-Format 2 der Einladung (Paket 4.1, Meilenstein 4)

Noch ohne Funktion in der App, deshalb keine Gerätetests für Nutzer. Format: [ADR 0023](adr/0023-qr-format-v2.md).

- **Automatisch:** `InviteCodecTest` (`share:space`) und `InviteQrFormatTwoTest` (`feature:space`): Rundlauf mit und ohne WLAN-Zugang, veränderte und abgeschnittene Eingaben, Ablauf, neuere Version, `#i=` unverändert, QR-Größe.
- **Offen, am Gerät (mit Paket 4.2):** Der Schlüssel entsteht im AndroidKeyStore und signiert. Der QR-Code mit Version 19 lässt sich von Display zu Kamera scannen.

## 15 Hotspot beim Gastgeber (Paket 4.2, Meilenstein 4, umgesetzt, Gerätetests teilweise)

Beschreibung: [ADR 0024](adr/0024-hotspot-mode.md). Automatisch: `HotspotControllerTest`, `HotspotAddressPickerTest`, `WifiQrCodeTest`, `AndroidHotspotPlatformTest` (`share:network`), `SpaceRunnerTest` (`share:server`), `HotspotSetupChecksTest`, `SpaceSetupViewModelTest`, `HotspotSectionsTest` (`feature:space`).

- [x] **15.1 Start.** Handlung: Entwurf, „Space starten“, Netzwerk „Eigener Hotspot“, Berechtigung erlauben. Erwartet: WLAN-QR mit Netzname und Passwort, danach „2. Einladung“.
- [ ] **15.2 Gast.** Handlung: Zweites Handy scannt den WLAN-QR mit der Kamera, dann die Einladung. Erwartet: Beitritt im Browser, Upload und Download gehen.
- [ ] **15.3 Mobile Daten.** Handlung: Beim Hosten beim Gastgeber eine Internetseite öffnen. Erwartet: lädt über Mobilfunk.
- [x] **15.4 Ablehnung.** Handlung: Berechtigung ablehnen. Erwartet: Erklärung, „Space starten“ gesperrt.
- [ ] **15.5 Standort aus (bis Android 12).** Erwartet: Pflicht-Punkt „Standort eingeschaltet“ ist offen.
- [x] **15.6 Zurück, Hintergrund, Sperre.** Handlung: Je 10 Minuten. Erwartet: Gast erreicht den Space weiter.
- [x] **15.7 WLAN am Gastgeber aus.** Geräteabhängig. Xperia 1 IV (Android 14): „Hotspot ist aus“ und Meldung; „Hotspot neu starten“ zeigt neue Zugangsdaten und den Hinweis zum Neu-Scannen. Note 20 Ultra (Android 10): Der Hotspot läuft weiter, der Gast erreicht den Space, es erscheint nur der Hinweis zum eigenen WLAN.
- [x] **15.8 Neustart mehrfach (Android 10).** Handlung: Space beenden und dreimal neu im Hotspot starten, je 5 Minuten warten. Erwartet: Der Hotspot bleibt an.
- ~~**15.9**~~ *Entfallen: Der Hinweis zum eigenen WLAN entfällt (ADR 0028).*
- [x] **15.10 Ende.** Handlung: „Beenden“. Erwartet: Gast sieht die Ende-Ansicht, nach rund 60 s verschwindet das WLAN.
- [x] **15.11 Ohne Passwortspuren.** Erwartet: Benachrichtigungen nennen weder Netzname noch Passwort.

- [x] **15.12 Hinweis nach Neustart.** Handlung: Hotspot verlieren (WLAN aus), „Hotspot neu starten“. Erwartet: Die Meldung „Der Hotspot ist aus“ verschwindet, ebenso beim Space-Ende.
- [ ] **15.13 Zustand nach Prozess-Ende.** Handlung: Space starten, App-Prozess beenden, App öffnen. Erwartet: Liste und Detail zeigen „Unterbrochen“, der Knopf heißt „Zum unterbrochenen Space“. Nach „Beenden“ steht dort „emberlight war nicht aktiv“, nicht „Android hat emberlight pausiert“. *(Unit-Tests `HostFlowStateTest`)*
- [ ] **15.14 Meldung „wartet“.** Handlung: Space beenden, sofort den nächsten starten, im Nachlauf den App-Prozess beenden. Erwartet: Nach dem Neustart des Dienstes ist die Meldung „wartet“ weg. *(`SpaceRunnerTest`)*
- [ ] **15.15 Hotspot-Start abbrechen.** Handlung: Start im Hotspot, sofort „Start abbrechen“, danach neu starten. Ebenso beim Fortsetzen und bei „Hotspot neu starten“. Erwartet: Kein Hotspot bleibt an, der neue Start gelingt. *(`SpaceRunnerTest`, `HotspotControllerTest`)*
- ~~**15.16**~~ *Entfallen: Kein Wechsel ins vorhandene WLAN (ADR 0028).*

Messung am 28.12.2026, Debug-App, Galaxy Note 20 Ultra (Android 10) und Xperia 1 IV (Android 14), beide am USB-Ladekabel, je beide Richtungen. Gast: zweites Handy mit den Daten aus dem WLAN-QR (nicht mit der Kamera gescannt), Gäste-Seite in Chrome, Testbild im Browser erzeugt (ohne Dateiauswahl), Prüfsummen gleich.

- 15.1, 15.4: auf beiden Geräten wie erwartet.
- 15.2: Beitritt, Upload und Download auf beiden Geräten. Offen: Scannen mit der Kamera und Dateiauswahl.
- 15.3, 15.5: nicht geprüft (keine SIM, Standort-Einstellung nicht umgeschaltet).
- 15.6: je 10 Minuten vorn, nach „Zurück“ und im Hintergrund, Zugriff alle 15 s: je Gerät 120 von 120 erfolgreich. Bildschirm aus nur auf dem Xperia, Ergebnis siehe unten.
- 15.8: je Gerät fünf Starts im selben Prozess, jeder vom Gast erreicht (ohne die fünfminütige Wartezeit je Start).
- 15.9: Das Xperia verliert beim Hosten sein WLAN, der Hinweis erscheint, nach dem Ende kommt das WLAN zurück.
- 15.10: über „Beenden“ und über die Benachrichtigung (dort mit Rückfrage in der App). Ende-Ansicht beim Gast, das WLAN verschwindet nach rund 60 s.
- 15.11: Die gezeigten Meldungen nennen weder Netzname noch Passwort.
- 15.12: Fehler gefunden und behoben (die Meldung blieb stehen). Nachgemessen auf dem Xperia; das Note 20 verliert den Hotspot auf diesem Weg nicht.
- Entfallen: Regression im vorhandenen WLAN (ADR 0028).
- Bildschirm aus (nur Xperia 1 IV als Gastgeber, am Ladekabel): 10 Minuten, 40 von 40 Zugriffen erfolgreich. Akkubetrieb ohne Ladekabel ist nicht geprüft.
- Behoben nach Paket 4.2 (siehe 4.31): Bei einem unterbrochenen Space (App-Prozess beendet) hatte „Space beenden“ keine Wirkung. Im Hotspot-Modus setzt die App nie von selbst fort, der Zustand tritt dort also eher auf.

Messung am 29.12.2026, Debug-App, Honor Magic V2 (Android 16, am USB-Ladekabel) als Gastgeber, Note 20 Ultra und Xperia 1 IV als Gäste (Einzelheiten: [MESSUNG-M4.md](MESSUNG-M4.md), Abschnitt 8):

- 15.1, 15.4: wie erwartet. 15.2: Beitritt, Upload und Download auf beiden Gästen (ohne Kamera und Dateiauswahl).
- 15.3: HTTPS-Anfragen über Mobilfunk 120 von 120 (per adb, keine Seite im Browser geöffnet).
- 15.6: je 10 Minuten vorn, nach „Zurück“ und im Hintergrund mit zwei Gästen je 120 von 120, gesperrtes Gerät 10 Minuten 40 von 40.
- 15.7: Der Hotspot läuft bei WLAN aus weiter, Hinweis zum eigenen WLAN.
- 15.8: fünf Starts im selben Prozess, 5 von 5. 15.10: wie erwartet. 4.31 bzw. „Space beenden“ bei unterbrochenem Space: wirkt.

## 16 Gäste ohne App: Wiederholen, Hinweise, Einstieg

Entfallen ([ADR 0034](adr/0034-nur-noch-die-app.md)). Kein Nachfolger.

## 17 Gäste ohne App: Senden in Stücken

Entfallen ([ADR 0034](adr/0034-nur-noch-die-app.md)). Das Senden in Stücken nutzt die Gast-App, Abschnitt 23.

## 18 Gäste ohne App: Nachweis des Gastgebers

Entfallen ([ADR 0034](adr/0034-nur-noch-die-app.md)). Die Gast-App prüft den Schlüssel des Gastgebers (20.1).

## 19 Nur eigenes Netz (ADR 0028)

### 19a Automatisierte Tests (`./gradlew check`)

- [x] **19.1 Jeder Startweg.** `SpaceRunnerTest`: frischer Start, Neustart des Hotspots, Fortsetzen und wartender Start binden nur an die Hotspot-Adresse. Ohne Hotspot wird kein Server gebunden.
- [x] **19.2 Wächter.** Build-Prüfung `checkServerOwnNetwork` mit `ServerIsolationPluginTest`: Der Hauptquelltext des Servers fragt kein beigetretenes Netz ab.
- [x] **19.3 Oberfläche.** `SpaceSetupViewModelTest`, `HostFlowStateTest`: kein Hotspot möglich, Berechtigung fehlt, Hotspot verloren.

### 19b Gerätetests (offen)

- [ ] **19.4 Ein Knopf.** Space anlegen, „Space starten“. Erwartet: keine Netzwahl, der Hotspot öffnet, WLAN-Code, danach Einladung.
- [ ] **19.5 Heim-WLAN verbunden.** Gastgeber ist im WLAN. Starten. Erwartet: Der Einladungslink trägt die Hotspot-Adresse. Ein Gerät im WLAN erreicht den Server weder über die Hotspot-Adresse noch über die WLAN-Adresse des Gastgebers.
- [ ] **19.6 Normaler Handy-Hotspot an.** Erwartet: Start scheitert mit der Hilfe, ihn auszuschalten, oder der Space läuft trotzdem im eigenen Hotspot. Nie im WLAN.
- [ ] **19.7 Hotspot verlieren** (WLAN aus am Xperia). Erwartet: Pause, nur „Hotspot neu starten“, kein Ausweichen ins WLAN.
- [ ] **19.8 Update mit altem Space.** Vorher mit dem alten Stand einen Space im vorhandenen WLAN anlegen und unterbrechen, dann `install -r`. Erwartet: Space, Medien und Teilnehmer sind da, „Fortsetzen“ öffnet den Hotspot. Fehlt die Berechtigung, führt „Einrichtung öffnen“ zum Erlauben.
- [ ] **19.9 App beendet.** Prozess während des Betriebs beenden, auch mit Akku-Ausnahme. Erwartet: kein Hotspot von selbst, Hinweis „unterbrochen“, „Fortsetzen“ geht.
- [ ] **19.10 Debug-Einstieg.** Start und `DEBUG_SERVER_STATUS` nach [DEBUG-SERVER.md](DEBUG-SERVER.md). Erwartet: Adresse, Netzname und Passwort in der adb-Ausgabe, nicht im Logcat.

## 20 TLS-Zugang und Client für die Gast-App (ADR 0029, Paket 1 Gast-App)

Ohne Oberfläche, für Nutzer ändert sich nichts Sichtbares.

### 20a Automatisierte Tests (`./gradlew check`)

- [x] **20.1 Pin.** `TlsClientTest`: richtiger Schlüssel geht; fremder Schlüssel bricht vor jeder Anfrage und vor jedem Upload-Byte ab; abgelaufenes Zertifikat zählt nur nach seinem Schlüssel; kein Rückfall auf HTTP, keine Weiterleitung.
- [x] **20.2 Übertragung.** `TlsClientTest`: Upload und Download mit `Range`, Fortsetzen nach Abbruch auch mit neuem Client, 256 MiB ohne Puffern im Speicher, Abbrechen und Schließen beenden hängende Anfragen.
- [x] **20.3 Innerer Port.** `TlsClientTest`: ohne Eintrag `403`, auch mit richtigem `Host` und Token; eine andere Loopback-Adresse mit dem Quellport der Front ebenso. Grenzen und Protokoll sehen den echten Absender.
- [x] **20.4 Grenzen der Front.** `TlsFrontTest`: stehender und tröpfelnder Handshake, Abbruch mitten darin, viele stehende Verbindungen, Klartext, TLS 1.2, fremder Absender, Leerlauf, Stopp gibt Ports und Threads frei.
- [x] **20.5 Socket-Tests durch die Front.** `LingeringCloseSocketTest`, `JoinBodySocketTest`, `UploadSocketTest`, `KtorLocalServerTest`, `SpaceClosureSocketTest`, `SpaceEndGraceSocketTest`.
- [x] **20.6 Wächter.** `NetworkIsolationGuardTest`.

### 20b Gerätetests (offen)

- [ ] **20.7 [Entwickler] Probe auf einem Handy** (`TlsKeystoreProbeTest`, `./gradlew :share:server:assembleDebugAndroidTest`): Keystore-Schlüssel, Handshake mit TLS 1.3, falscher Fingerabdruck, 100 MiB je Richtung. Auf Android 10, 14 und 16.
- [ ] **20.8 [Entwickler] Zwei Handys im Hotspot.** 500 MiB je Richtung, Zeiten notieren.

## Mindestens Android 10 (ADR 0030)

- [ ] **A10.1 Update.** Handlung: Die neue APK mit `install -r` über die vorhandene Installation auf Note 20, Xperia und Honor. Erwartet: Installation gelingt, Spaces, Einstellungen und Zeitleisten-Stufe bleiben.
- [ ] **A10.2 Galerie am Note 20.** Handlung: Zeitleiste scrollen, ein Album und ein Video öffnen. Erwartet: Vorschaubilder und Videobilder erscheinen wie vorher.
- [ ] **A10.3 Space am Note 20.** Handlung: Space starten, ein Foto (auch HEIC) und ein Video als Gastgeber hinzufügen, beenden, in die Galerie übernehmen. Erwartet: Vorschauen entstehen, Benachrichtigungen des Space und der Übernahme erscheinen, die Kopien liegen in der Galerie.

## 21 Zulassen (ADR 0031)

### 21a Automatisierte Tests (`./gradlew check`)

- [ ] **21.1 Zustände und Grenzen.** `JoinRequestsTest`.
- [ ] **21.2 Kein Zugang ohne Zulassung.** `AdmissionApiTest`: alle angemeldeten Routen über TLS, Ablehnen, Entfernen mitten im Download, Pause, neuer Code, voller Space, Ende.
- [ ] **21.3 Meldung und Oberfläche.** `SpaceServerServiceTest`, `SpaceJoinRequestsTest`, Goldens `SpaceJoinRequests_phone_de` und `_en`.
- [ ] **21.4 Debug-Einstieg nicht im Release.** `DebugServerReleaseBoundaryTest`.

### 21b Gerätetests (offen)

Ein Gast per App gibt es erst mit Paket 3. Bis dahin lassen sich 21.5 bis 21.9 nur mit einem Testclient im Hotspot prüfen.

- [ ] **21.5 Anfrage bei App vorn.** Note 20, Xperia, Honor als Gastgeber: Anfrage steht oben in der Laufansicht, „Zulassen“ und „Ablehnen“ wirken, mehrere untereinander.
- [ ] **21.6 Anfrage im Hintergrund.** Xperia und Honor: App im Hintergrund, Meldung erscheint mit Ton, Antippen öffnet die Anfragen. Note 20 ebenso.
- [ ] **21.7 Gesperrtes Gerät.** Meldung auf dem Sperrbildschirm ohne Namen und Space. Honor mit Akku-Sparen 10 Minuten gesperrt: kommt die Meldung noch.
- [ ] **21.8 Hotspot aus und neu.** Offene Anfrage verschwindet, zugelassener Gast kommt nach neuem Scan ohne neue Zustimmung zurück.
- [ ] **21.9 Entfernen beim Download.** Großes Video laden, Gast entfernen: Übertragung bricht ab.
- [ ] **21.10 Entfernen-Dialog.** Note 20, Xperia, Honor: Häkchen „Neuen Code erzeugen“ erneuert den Code.

## 22 Beitritt als Gast (ADR 0032, Paket 3a)

Der Gastgeber zeigt nur den App-Code. Die Schritte mit WLAN-Code aus Abschnitt 15 sind in der App nicht mehr erreichbar.

### 22a Automatisierte Tests (`./gradlew check`)

- `share:client`: `WifiAttemptsTest`, `GuestSessionTest` (Zustandsmaschine mit falschem WLAN-Rand).
- `share:server`: `GuestSessionServerTest` (gegen den echten Server mit TLS), `DeviceRoleTest`, `SpaceServerServiceTest`, `JoinRequestsTest`.
- `share:space`: `GuestAccessStoreTest`.
- `feature:space`: `ReadScanTest`, `HostInviteTest`, `JoinPageTest`, `DecodeQrTest`, `AndroidGuestWifiTest`, `JoinScreenVisibilityTest`, `HotspotSectionsTest`, `SpaceStarterTest`, `Join*ScreenshotTest`.

### 22b Automatisierter Gerätetest (Debug-Build, offen)

Geräte: G = Gastgeber, A und B = Gäste. Paket `io.github.labushuya.emberlight.debug`. Der Inhalt des Codes ist geheim: nicht in Protokolle oder Dateien schreiben.

```
R=io.github.labushuya.emberlight.debug/io.github.labushuya.emberlight.debugserver.DebugGuestReceiver
# 1 Auf G in der App einen Space starten (UI-Automation).
# 2 Code holen, nur in eine Variable:
LINK=$(adb -s G shell am broadcast -n $R -a io.github.labushuya.emberlight.DEBUG_HOST_INVITE | sed -n 's/.*data="\(.*\)".*/\1/p')
# 3 Auf A übergeben, dann in der App Spaces > "Space beitreten" öffnen:
adb -s A shell "am broadcast -n $R -a io.github.labushuya.emberlight.DEBUG_GUEST_SCAN --es link '$LINK'"
# 4 "Beitreten" tippen, im Systemdialog "Verbinden" (UiAutomator), auf G "Zulassen".
# 5 Zustand lesen: ruht, verbindet, wartet, wartet-voll, drin, weg, weg-wlan-aus, "fehler N", "ende N"
adb -s A shell am broadcast -n $R -a io.github.labushuya.emberlight.DEBUG_GUEST_STATUS
```

Die Nummern hinter `fehler` und `ende` sind die Reihenfolge in `GuestProblem` bzw. `GuestEnd`.

Fälle:

1. Alle Paarungen G/A: Beitritt mit einem Scan, einem Systemdialog, einem „Zulassen“. Bis `drin` Zeit messen.
2. Android-10-Gast an Gastgeber mit WPA2/WPA3-Übergang: erster Versuch gelingt. Nach Abbruch im Dialog nimmt „Erneut versuchen“ die andere Art.
3. A mit mobilen Daten und Heim-WLAN: kein Byte der App über ein anderes Netz (`dumpsys netstats`).
4. WLAN von A aus und wieder an: ohne neuen Scan und ohne neue Zulassung `drin` (Xperia ohne Dialog, Note 20 mit einem Dialog).
5. A außer Reichweite und zurück; App von A beendet und neu gestartet (Code neu übergeben, ohne Zulassung).
6. G startet den Hotspot neu: A meldet verlorene Verbindung, neuer Code führt ohne Zulassung hinein.
7. Mit A und B: B wartet, während A drin ist; G lehnt B ab, entfernt A, beendet den Space. Je eigene Meldung.
8. Sperre: als Gast auf A „Space starten“; als Gastgeber auf G „Space beitreten“; Fortsetzen aus der Benachrichtigung.
9. Echte Kamera: Code bei verschiedenen Abständen und Helligkeit scannen; Berechtigung ablehnen und über die Einstellungen erlauben.
10. Android 17 (falls vorhanden): Berechtigung für das lokale Netz.

## 23 Space des Gasts (ADR 0033, Paket 3b)

### 23a Automatisierte Tests (`./gradlew check`)

- `GuestSessionServerTest` (echter Server, TLS): Liste, Vorschau, Original, Video ab einer Stelle, Hoch- und Herunterladen mit Prüfsumme, Fortsetzen in beide Richtungen, Entfernen während beider, Abbrechen, Speicher voll, nicht unterstützte Datei, Pause mit neuem Code, Ende bei verdeckter Ansicht, kein Zugriff nach `onLost`, Anwesenheit beim Gastgeber.
- `GuestRuntimeTest`, `GuestServiceTest`, `GuestDownloadsTest`, `GuestDataSourceTest`, `GuestMediaTest`, `JoinScreenVisibilityTest`, Goldens `GuestSpace*` und `JoinJoined`.

### 23b Automatisierter Gerätetest auf drei Handys (Debug-Build, offen)

G = Gastgeber, A und B = Gäste. Beitritt wie in 22b. Testmedien erzeugt die App selbst, private Fotos werden nicht gelesen.

```
R=io.github.labushuya.emberlight.debug/io.github.labushuya.emberlight.debugserver.DebugGuestReceiver
P=io.github.labushuya.emberlight
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_UPLOAD --es kind image      # JPEG
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_UPLOAD --es kind clip       # abspielbares Video
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_UPLOAD --es kind video --ei kib 2000000   # knapp 2 GiB
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_TRANSFERS   # Nummer Richtung Stand Problem getan/gesamt Abschluss-ms
adb -s B shell am broadcast -n $R -a $P.DEBUG_GUEST_DOWNLOAD    # nur Testmedien
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_CHECKSUMS   # "quelle name sha256"
adb -s B shell am broadcast -n $R -a $P.DEBUG_GUEST_CHECKSUMS   # "galerie name sha256"
adb -s A shell am broadcast -n $R -a $P.DEBUG_NOTIFICATIONS     # Kanal=Anzahl, als Gast "guest_space=1"
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_LEAVE
adb -s G shell am broadcast -n $R -a $P.DEBUG_HOST_UPLOAD --es kind image          # Gastgeber, ohne Fotoauswahl; auch clip, video (--ei kib, bis 200 MiB)
adb -s G shell am broadcast -n $R -a $P.DEBUG_GUEST_CHECKSUMS                      # beim Gastgeber nur "quelle name sha256"
adb -s B shell am broadcast -n $R -a $P.DEBUG_GUEST_DOWNLOADS                      # "Eintrag<TAB>Zielpfad<TAB>sha256", nur Testmedien
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_DIAG                           # Zeitpunkte der WLAN-Anfragen
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_DIAG --ez clear true           # ausgeben und leeren; auf dem Gastgeber: abgelehnte-koepfe=n (400/431)
```

Zurückziehen eigener Medien: Gast A lädt ein Testmedium hoch, B sieht es und lädt es herunter. Dann `adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_REMOVE_OWN` („entfernt 1, fehlgeschlagen 0“): Es verschwindet beim Gastgeber und bei B von selbst, B behält die heruntergeladene Datei. In der Oberfläche: Vollbild und Mehrfachauswahl bieten „Entfernen“ nur bei „von dir“ und fragen nach.

Aufräumen: nur die von `DEBUG_GUEST_DOWNLOADS` gemeldeten Einträge löschen, je Zeile `adb -s B shell content delete --uri <Eintrag>`.

**WLAN-Diagnose (Rückkehr nach WLAN-Verlust).** `DIAG` liefert je Zeile Uhrzeit und Ereignis: `anfrage quelle=beitritt|auto|knopf|vordergrund wpa=2|3 wlan=an|aus vordergrund=an|aus`, `onAvailable`, `onUnavailable`, `onLost`, `eigenes-zeitlimit`, `geloest` (je mit `nach=…ms` seit der Anfrage), `wlan=an|aus`, `vordergrund=an|aus`. Jede Zeile endet mit `dienst=an|aus` (Vordergrunddienst des Gasts) und `wlan-netze=n` (Zahl der WLAN-Netze, etwa 1 = nur das normale WLAN). Keine Netznamen, Adressen oder Geheimnisse. Den Grund eines Fehlschlags kennt nur das System; er steht im Log von `WifiNetworkFactory`. Dessen Zeilen enthalten Netznamen, deshalb nur die festen Wortlaute ausgeben:

```
adb -s A logcat -v time -d -s WifiNetworkFactory | grep -oE "^[0-9-]+ [0-9:.]+|Bypassing user dialog|Approved (network|access point) found|No approved access point|Failed to trigger network connection|Timed-out connecting|Failed to connect to network|Retrying connection attempt, attempt# [0-9]|Connection failures, cancelling|Request not from foreground|wifi is off|App released (active|connected) request" 
```

Zusätzlich `adb -s A shell cmd wifi set-verbose-logging enabled` vorher, `disabled` danach (ändert eine Entwickler-Einstellung des Geräts).

Fälle:

1. A lädt `image` und `clip`, B sieht beide ohne Zutun im Raster, öffnet das Foto, spielt das Video und spult.
2. B lädt herunter: Stand `DONE`, Dateien in `Pictures/Emberlight/<Space>` (Videos auf Android 10 in `Movies/Emberlight/<Space>`), Prüfsummen gleich denen von A (Video; das JPEG darf sich nur unterscheiden, wenn der Gastgeber Angaben entfernt hat). Zweites DOWNLOAD meldet `vorhanden`.
3. 2 GiB von A: Fortschritt, Abschluss in Millisekunden notieren. Währenddessen Display 5 Minuten aus: Upload läuft weiter.
4. WLAN von A während Upload und Download aus und an (Android 10: ein Dialog): beide setzen fort, keine zweite Datei. Auf dem Xperia mindestens dreimal, je mit `DIAG` und dem Log oben. Zu klären: Endet ein Versuch mit `onUnavailable` (nach wie vielen ms, wie oft `Retrying connection attempt`) oder mit `eigenes-zeitlimit`? Gelingt der erste Versuch, nachdem `dienst=aus` ist (nach „Erneut versuchen“), wo die mit `dienst=an` scheitern? Unterscheidet sich `wlan-netze`?
4a. Gastgeber 8 Minuten außer Reichweite oder Hotspot aus: A versucht es in Abständen weiter, ohne Dialog, „Erneut versuchen“ wirkt sofort.
5. `adb shell dumpsys netstats` auf A: kein Byte der App über Mobilfunk oder ein anderes WLAN.
6. Im Gastzustand Galerie, Alben, Einstellungen öffnen: `dumpsys netstats` wächst nur um die kleine Nachfrage.
7. G entfernt A während eines Downloads; G beendet den Space bei B im Hintergrund: je eigene Meldung, `guest_space` verschwindet, keine halbe Datei, `run-as … ls cache/guest-space` leer.
8. `LEAVE` ohne WLAN: G zeigt nach 30 s „Gerade nicht verbunden“.
9. Speicherlimit klein, A lädt zu viel: „Der Space ist voll“.
10. G verlängert, während A getrennt ist und das alte Ende verstreicht: neuer Scan ohne Zulassung.
11. G stellt mit `HOST_UPLOAD` ein `clip` ein: A sieht es, spielt und zieht die Suchleiste.
12. Fotoansicht und Video bei A und G decken den ganzen Bildschirm ab (besonders Android 10). „Verlassen“ und „OK“ führen zur Übersicht, ohne Kamera-Frage.

## 24 Nur noch die App (ADR 0034, Paket 4)

### 24a Automatisierte Tests (`./gradlew check`)

- [ ] **24.1 Alle Routen.** `AdmissionApiTest`: der Server meldet genau die bekannten Routen, keine liefert ohne Zulassung Inhalt; die Wege der Gäste-Seite gibt es nicht mehr.
- [ ] **24.2 Nur TLS.** `AdmissionApiTest.theHotspotAddressSpeaksTlsOnly`: CIO bindet nur den Loopback, Klartext-HTTP an die Hotspot-Adresse bekommt keine Antwort.
- [ ] **24.3 Alte Zugänge.** `AdmissionApiTest`, `ParticipantRosterTest`: der Zugang eines früheren Browser-Gasts gilt nicht, der Eintrag bleibt sichtbar.
- [ ] **24.4 Alte Stände.** `PublishedReleaseUpgradeTest`, `SpacesDatabaseMigration*Test`.

### 24b Gerätetests (offen)

- [ ] **24.5 Alter Space.** Ein Space mit früheren Browser-Gästen (aus `v0.3.0-rc.2`) nach `install -r`: öffnet sich, Medien mit Uploader sichtbar, Teilnehmer entfernbar.
- [ ] **24.6 Klartext.** Vom Gast im Hotspot `http://<adresse>:<port>/`: keine Antwort mit Inhalt.
- [ ] **24.7 Alte Einladung.** Ein `#i=`-Code (Ausdruck oder Bild) in emberlight gescannt: Meldung statt Beitritt.

## 25 Härtung Gast und Gastgeber (ADR 0013, 0018, 0019, 0033, Nachträge 30.12.2026)

### 25a Automatisierte Tests (`./gradlew check`)

- [ ] **25.1 Gastgeber-Namen und unsichtbare Zeichen.** `ParticipantNameTest`, `HostNameReservedTest` (vergleicht die reservierten Namen mit den Texten).
- [ ] **25.2 Größengrenzen beim Gast.** `GuestDownloadBoundsTest`, `GuestMediaTest`: größer als gemeldet oder erlaubt wird nicht gespeichert, doppelte Kennungen und Seiten ohne Neues beenden das Blättern.
- [ ] **25.3 Downloads je Teilnehmer.** `ServerGatesMediaTest`, `MediaApiTest`: höchstens zwei zugleich, der dritte erhält `503`; Vorschauen zählen nicht.
- [ ] **25.4 Gehäufte Ablehnungen.** `JoinRequestsTest`, `SpaceJoinRequestsTest`.
- [ ] **25.5 Entfernen während eines Uploads.** `SpaceVaultTest`: der Abschluss eines Entfernten kommt nicht in den Space.
- [ ] **25.6 Sperrbildschirm.** `GuestServiceTest`, `SpaceServerServiceTest`, `RetentionRemindersTest`: Meldungen mit Space-Namen sind vertraulich und haben eine neutrale öffentliche Fassung.

### 25b Gerätetests (offen)

G = Gastgeber, A und B = Gäste.

- [ ] **25.7 Vom Gastgeber.** G stellt ein Medium ein. Erwartet: Bei A steht „vom Gastgeber“, auch in der Bildbeschreibung für die Bedienungshilfen.
- [ ] **25.8 Reservierter Name.** A tritt mit „Gastgeber“ bzw. „host“ bei. Erwartet: Der Name wird mit Hinweis abgelehnt, kein „Beitreten“.
- [ ] **25.9 Drei Ablehnungen.** G lehnt innerhalb von fünf Minuten dreimal ab (von mindestens zwei Geräten, je Gerät höchstens zweimal). Erwartet: Bei der nächsten offenen Anfrage stehen Hinweis und „Einladung erneuern“ an der Anfragekarte; nach dem Erneuern sind Hinweis und alter Code weg.
- [ ] **25.10 Laden und Spulen zugleich.** A lädt ein großes Video herunter und spielt und spult währenddessen ein anderes. Erwartet: Beides läuft weiter; ein kurzes `503` unterbricht die Wiedergabe nicht sichtbar.
- [ ] **25.11 Entfernen während Upload.** G entfernt A kurz vor dem Ende eines Uploads. Erwartet: Das Medium erscheint nicht im Space.
- [ ] **25.12 Sperrbildschirm.** Sperrbildschirm so eingestellt, dass vertrauliche Inhalte verborgen sind: Meldungen von Gast und Gastgeber zeigen keinen Space-Namen.

## 26 Grenze für den Anfragekopf (ADR 0013, Nachtrag 30.12.2026)

### 26a Automatisierte Tests (`./gradlew check`)

- [ ] **26.1 Regeln des Lesers.** `RequestGateTest`: jede Grenze knapp darunter und darüber, auch in Einzelbytes, mehrere Anfragen je Verbindung.
- [ ] **26.2 Gegenprobe gegen CIO.** `RequestGateCioTest`: CIO sieht dieselben Anfragen mit denselben Körperlängen.
- [ ] **26.3 Durch die echte Front.** `RequestLimitSocketTest`, `TlsFrontTest`: riesiger Kopf wird abgelehnt, auch als zweite Anfrage; langsame Köpfe enden; andere werden weiter bedient.
- [ ] **26.4 Echter Client.** `ClientWireTest`, `TlsClientTest`, `AdmissionApiTest`, `GuestSessionServerTest`.

### 26b Gerätetests (offen)

- [ ] **26.5 Alles über die Front.** Gast auf Android 10 und auf aktuellem Android: Beitritt, Liste, Vorschau, Video abspielen und spulen, großes Video senden (mit Abbruch und Fortsetzen), herunterladen, löschen, verlassen. Erwartet: nichts wird mit „400“ oder „431“ abgewiesen. Damit ist belegt, dass auch der HTTP-Stack von Android nur die erlaubte Teilmenge sendet. Gegenprobe auf dem Gastgeber (Debug-Build): `DEBUG_GUEST_DIAG` endet mit `abgelehnte-koepfe=0`.
- [ ] **26.6 Ruhende Verbindung.** Gast-Ansicht länger als eine Minute offen lassen bzw. verdecken, dann ein Medium öffnen. Erwartet: ohne Fehlermeldung.
- [ ] **26.7 Tempo.** Großes Video senden und laden: Dauer wie vorher.

## 27 Tempo des Abschlusses (ADR 0015, ADR 0026, Nachträge 30.12.2026)

### 27a Automatisierte Tests (`./gradlew check`)

- [ ] **27.1 Gleiche Funde.** `LocationTextEquivalenceTest`: Die Suche auf Ausschnitten findet genau das, was die Suche über den ganzen Text findet, auch an Fenstergrenzen.
- [ ] **27.2 Ruhigeres Nachfragen.** `TlsClientTest`: Während eines langen Abschlusses fragt der Client mit wachsender Pause.

### 27b Messung am Gerät (Debug- oder Mess-Build)

- [ ] **27.3 Abschluss messen.** App im Vordergrund, `adb shell am broadcast -n $R -a $P.DEBUG_MEASURE_COMPLETE --ei kib 1048576` (bzw. `--es name <datei>` für eine vorhandene Testdatei), Ergebnis in `adb logcat -s EmberlightMeasure`. Erwartet bei 1 GiB auf dem Note 20: Abschluss unter 30 s. Die Testdatei liegt in `cache/debug-media` und wird danach gelöscht.

## Nachtrag Gerätetest Runde 8-1 (31.12.2026)

- [ ] **R9.1 Vordergrund nach zweitem Start.** Handlung: Als Gast die App erneut starten (`am start -f 0x10008000` bzw. mit Launcher-Intent), WLAN 30 s aus und wieder an. Erwartet: Der Gast ist ohne HOME und zurück wieder `drin`.
- [ ] **R9.2 Doppeltipp beim Start.** Handlung: In „Nicht gestartet“ zweimal schnell „Space starten“. Erwartet: ein Start, kein Abbruch. Nach gut einer Sekunde bricht „Start abbrechen“ ab.
- [ ] **R9.3 Doppeltipp bei Anfragen.** Handlung: Zwei Gäste fragen an, der Gastgeber tippt zweimal schnell „Zulassen“ (ebenso „Ablehnen“). Erwartet: genau eine Antwort, die zweite Anfrage wartet weiter.
- [ ] **R9.4 [Entwickler] Prüfungen.** `ForegroundWatcherTest`, `TapGuardTest`, `SpaceHostActionsTest` (feature:space), `MainActivityLaunchModeTest` (app). Erwartet: Alle grün.
- [ ] **R9.5 Akkutest ohne Kabel.** Handlung: Gastgeber und zwei Gäste, Gäste mit `DEBUG_SOAK_START` (`--ei minutes 20 --ei pause 60 --ei kib 32768`, Höchstwerte 60 min, 600 s, 256 MiB), Kabel ab, Displays aus, 20 min. Danach `run-as $APP cat cache/debug-media/soak.log`, `DEBUG_GUEST_DIAG`, `dumpsys battery`. Erwartet: jede Runde `fertig` ohne `FAILED`, Zustand durchgehend `Joined`, Abstände der Runden rund 60 bis 90 s. `DEBUG_SOAK_STOP` beendet vorzeitig.

## Nachtrag Gerätetest Runde 12 (31.12.2026)

- [ ] **R12.1 Doppeltipp auf „Space starten“.** Handlung: In der Einrichtung mit offenen Empfehlungen zweimal schnell „Space starten“ tippen, mehrmals wiederholen. Erwartet: Die Rückfrage „Trotzdem starten?“ bleibt offen. Zurück und „Abbrechen“ schließen sie.
- [ ] **R12.2 Tipp neben eine Rückfrage.** Handlung: Rückfragen mit „Abbrechen“ (Beenden, Löschen, Entfernen, Zurückziehen, Verlassen, Verlängern) öffnen und neben den Dialog tippen. Erwartet: Der Dialog bleibt offen. Zurück und „Abbrechen“ schließen ihn.
- [ ] **R12.3 [Entwickler] Prüfungen.** `ConfirmDialogDismissTest` (feature:space) ausführen. Erwartet: Alle grün.

## Nachtrag Upload-Liste nach dem Entfernen (31.12.2026)

- [ ] **R13.1 Zurückgezogener Upload.** Handlung: Ein Gast lädt ein Testbild hoch und zieht es nach „Im Space“ über die Oberfläche zurück. Erwartet: Der Eintrag verschwindet auch aus seiner Upload-Liste.
- [ ] **R13.2 Vom Gastgeber entfernt.** Handlung: Ein Gast lädt ein Testbild hoch, der Gastgeber entfernt es. Erwartet: Beim Gast verschwinden Medium und Upload-Eintrag, ohne dass er etwas antippt.
- [ ] **R13.3 Verbindung weg.** Handlung: Nach einem Upload beim Gast das WLAN aus und wieder an. Erwartet: Der Eintrag „Im Space“ bleibt. Entfernt der Gastgeber das Medium währenddessen, verschwindet der Eintrag nach der Rückkehr.
- [ ] **R13.4 [Entwickler] Prüfungen.** `GuestUploadListTest` (feature:space). Erwartet: Alle grün.

## Nachtrag Gerätetest Runde 14 (31.12.2026)

- [ ] **R14.1 Tipp neben die Standort-Rückfrage.** Handlung: Als Gastgeber zwei Dateien hochladen, deren Standort sich nicht entfernen lässt, neben die Rückfrage tippen. Erwartet: Der Dialog bleibt offen, keine Datei wird übersprungen. Zurück und „Nicht hochladen“ überspringen die Datei.
- [ ] **R14.2 Meldung beim Gast.** Handlung: Als Gast eine Datei senden, deren Standort sich nicht entfernen lässt. Erwartet: Die Meldung sagt, dass sie nicht im Space ist und die Kopie beim Gastgeber gelöscht wird, wenn sie nicht mit Standort gesendet wird. „Mit Standort senden“ ist in der Liste erreichbar.
- [ ] **R14.3 [Entwickler] Prüfungen.** `ConfirmDialogDismissTest` (feature:space) ausführen. Erwartet: Alle grün.

## Nachtrag Beitritt: Suchzeit und Verschlüsselung (31.12.2026)

Ersetzt in 22b, Fall 2, den Satz zu „Erneut versuchen“ (ADR 0032, Nachtrag 31.12.2026).

- [ ] **R15.1 Zweite Suche im Android-Fenster.** Handlung: Gast auf Android 10 tritt bei. Meldet Android, dass nichts gefunden wurde, im Fenster die Suche erneut starten und beim Erscheinen des Netzes verbinden. Erwartet: Der Beitritt gelingt, die App bricht nicht vor 120 s ab.
- [ ] **R15.2 Zeitablauf.** Handlung: Beitritt, ohne im Fenster zu verbinden, Suche dort jeweils neu starten. Erwartet: Nach 120 s meldet die App den Fehlschlag mit „Erneut versuchen“.
- [ ] **R15.3 Abbrechen.** Handlung: Während der Suche abbrechen, einmal im Android-Fenster, einmal in der App (soweit das Fenster sie freigibt). Erwartet: Sofort zurück, keine zweite Anfrage.
- [ ] **R15.4 Reihenfolge der Verschlüsselung.** Handlung: Gast auf Android 10 an Gastgeber mit WPA2/WPA3-Übergang, die erste und zweite Anfrage ablaufen lassen, je „Erneut versuchen“. Erwartet (`adb`, Debug-Verlauf `anfrage … wpa=`): 3, 3, 2.
- [ ] **R15.5 Hinweistext.** Handlung: Vorschau und Suche auf einem kleinen Display, auch mit großer Schrift. Erwartet: Text vollständig lesbar, „Beitreten“ bzw. „Abbrechen“ durch Scrollen erreichbar.
- [ ] **R15.6 [Entwickler] Prüfungen.** `GuestSessionTest`, `WifiAttemptsTest` (share:client), `JoinPreview*ScreenshotTest` (feature:space). Erwartet: Alle grün.

## Nachtrag Runde 16: Standort schon beim Gast (31.12.2026)

Zwei Handys mit dem Debug-Build, G = Gastgeber, A = Gast. Testdateien ohne private Inhalte (ADR 0015, Nachtrag).

- [ ] **R16.1 Video mit Standort.** Handlung: A sendet ein selbst aufgenommenes Testvideo mit Standort (Kamera mit Standort-Markierung, neutraler Ort). Erwartet: Kurz „Wird vorbereitet“, dann „Im Space“; die Datei bei G enthält keinen Standort und ist nicht als „Standort enthalten“ markiert, Bild und Ton laufen.
- [ ] **R16.2 Datei ohne Standort.** Handlung: `DEBUG_GUEST_UPLOAD --es kind video --ei kib 1048576`, danach `DEBUG_GUEST_DIAG`. Erwartet: `vorbereitung dauer=…ms groesse=…` ohne Dateinamen (Richtwert unter 30 s), keine Kopie (`run-as … ls cache/guest-upload` leer), Prüfsumme bei G gleich der Quelle.
- [ ] **R16.3 Nicht entfernbar.** Handlung: A sendet eine Datei, deren Standort sich nicht entfernen lässt. Erwartet: „… Sie wurde nicht gesendet.“, bei G kommt nichts an (kein Teilstand); „Mit Standort senden“ sendet sie, bei G als „Standort enthalten“ markiert.
- [ ] **R16.4 Abbrechen beim Vorbereiten.** Handlung: Große Datei senden, während „Wird vorbereitet“ abbrechen. Erwartet: Sofort „Abgebrochen“, `cache/guest-upload` leer, die nächste Datei beginnt.
- [ ] **R16.5 Verbindungsabbruch.** Handlung: Großes Video mit Standort, beim Senden WLAN aus und wieder ein. Erwartet: Fortsetzen ohne Neubeginn, bei G ohne Standort.
- [ ] **R16.6 Prozess-Ende.** Handlung: Beim Senden mit Kopie die App beenden (`am force-stop`), neu starten. Erwartet: `cache/guest-upload` leer.
- [ ] **R16.7 Wenig Speicher.** Handlung: Datei mit Standort bei fast vollem Speicher senden. Erwartet: „Speichern nicht möglich. Ist auf deinem Handy genug Platz?“, nichts gesendet.
- [ ] **R16.8 Android 10 und Fotoauswahl.** Handlung: Foto und Video mit Standort über „Hochladen“ wählen. Erwartet: Bei G ohne Standort, auch wenn Android selbst nichts schwärzt.
- [ ] **R16.9 [Entwickler] Prüfungen.** `GuestTransfersPreparationTest` (share:client), `GuestUploadLocationWireTest`, `UploadPreparationTest` (feature:space). Erwartet: Alle grün.

## Nachtrag Gerätetest Runde 17 (31.12.2026)

- [ ] **R17.1 Alte Einladung nach Fortsetzen.** Handlung: Gast A zulassen, QR-Code bzw. Einladung festhalten, Gastgeber-Prozess beenden, „Fortsetzen“. Mit der alten Einladung anfragen (Debug-Client). Erwartet: 403 `invite_invalid`, beim Gastgeber erscheint keine Anfrage.
- [ ] **R17.2 Alte Einladung nach Hotspot-Neustart.** Handlung: WLAN bzw. Hotspot so ausschalten, dass der Space pausiert, „Hotspot neu starten“, alte Einladung wie in R17.1. Erwartet: 403.
- [ ] **R17.3 Zugelassener Gast.** Handlung: Nach R17.1 und R17.2 scannt Gast A den neuen QR-Code. Erwartet: ohne neue Zulassung wieder `drin`. Ein vorher entfernter Gast kommt nur über eine neue Anfrage.
- [ ] **R17.4 Kurzer WLAN-Verlust.** Handlung: Beim Gast WLAN 30 s aus und wieder an, Hotspot läuft weiter. Erwartet: automatisch zurück, der QR-Code beim Gastgeber ist unverändert.
- [ ] **R17.5 Berechtigung fehlt.** Handlung: Die Hotspot-Berechtigung entziehen, „Fortsetzen“. Erwartet: Die Meldung nennt nur die Berechtigung. „Einrichtung öffnen“, erteilen, zurück: Die Meldung ist weg, der Space läuft nicht, „Fortsetzen“ startet ihn.
- [ ] **R17.6 Standort aus (bis Android 12).** Handlung: Wie R17.5 mit ausgeschaltetem Standort, auch über die Schnelleinstellungen statt über die Einrichtung einschalten. Erwartet: Die Meldung nennt nur den Standort und verschwindet nach der Rückkehr. Meldet Android hier etwas anderes als eine fehlende Berechtigung, den Wortlaut notieren.
- [ ] **R17.7 [Entwickler] Prüfungen.** `SpaceRunnerTest`, `SpaceServerServiceTest`, `GuestSessionServerTest`, `AdmissionApiTest` (share:server), `SpaceRunningViewModelTest`, `HostFlowStateTest`, `HotspotSetupChecksTest` (feature:space). Erwartet: Alle grün.

## Nachtrag Gerätetest Runde 18 (01.01.2027)

Am Gerät noch nicht gelaufen. Die Punkte sind offen, bis sie jemand auf einem Handy ausführt.

- [ ] **R18.1 Erneut versuchen nach „Mit Standort senden“.** Handlung: Als Gast eine Datei senden, deren Standort sich nicht entfernen lässt, „Mit Standort senden“ wählen, dann die Verbindung mitten im Senden unterbrechen, bis der Eintrag scheitert, und „Erneut versuchen“ tippen. Erwartet: Die Datei wird mit Standort zu Ende gesendet, es folgt keine erneute Ablehnung wegen des Standorts. Bei G ist sie als „Standort enthalten“ markiert.
- [ ] **R18.2 Zustimmung nur für den Eintrag.** Handlung: Wie R18.1, danach eine zweite Datei mit nicht entfernbarem Standort auswählen, außerdem dieselbe Datei erneut auswählen. Erwartet: Die zweite und die neue Auswahl verlangen erneut „Mit Standort senden“, nichts davon wird ohne Zustimmung gesendet.
- [ ] **R18.3 Berechtigung fehlt, Rückkehr ohne fehlende Voraussetzung.** Handlung: Gastgeber mit Meldung „Der Hotspot braucht …“ (Berechtigung ist da), Zurück aus dem Space und wieder öffnen. Erwartet: Die Meldung bleibt stehen, bis bei der Rückkehr die genannte Voraussetzung erfüllt ist (dann verschwindet sie) oder der Hotspot neu gestartet wurde. Das bloße Lesen beendet sie nicht.
- [ ] **R18.4 Berechtigung fehlt, nach der Einrichtung erteilt.** Handlung: Wie R17.5, „Einrichtung öffnen“, erteilen, zurück. Erwartet: Die Meldung ist weg, der Space startet nicht, „Fortsetzen“ startet ihn. Wiederholt R17.5 mit dem Stand nach diesem Paket.
- [ ] **R18.5 [Entwickler] Prüfungen.** `GuestTransfersPreparationTest` (share:client), `GuestUploadSourceWireTest`, `GuestUploadLocationWireTest`, `UploadPreparationTest` (feature:space), `SpaceRunningViewModelTest` (feature:space). Erwartet: Alle grün.
- [x] **R18.6 [Entwickler, reiner Unit-Test, kein Gerätetest] Einladung kann nicht erneuert werden.** `SpaceRunnerTest.aResumeThatCannotRenewTheInvitationBindsNothingAndCanBeTriedAgain` (Fortsetzen) und `aRestartAfterAFailedRenewalStaysPausedWithoutHotspotAndCanBeTriedAgain` (Hotspot-Neustart), share:server. Erwartet: Kein Server bindet mit der alten Einladung, kein Hotspot bleibt offen, der Space bleibt aktiv bzw. pausiert, ein zweiter Versuch gelingt.

## Nachtrag Runde 19: Grenzen bei großen Dateien (01.01.2027)

- [x] **R19.1 [Entwickler, reiner Unit-Test, kein Gerätetest] Große Dateien bleiben bereinigbar, Grenzen sind gemessen.** `ScrubBudgetTest` (share:space, synthetische Dateien): HEIC mit 40 MB Kachel-Items, 20 MB Bild-Item und 21 MB Motion-Video; JPEG mit 20 MB Bilddaten und 15 MB COM; MP4 mit 1 h bei 60 fps und 2 h bei 240 fps. Erwartet: bereinigt. Gemessene Ablehnungen: JPEG-COM ab 17 MB, Samsung-SEF-Fremdblock 20 MB, MP4 mit über 1 Mio. Chunks, `free`-Box 9 MB. Begründung und Tabelle in ADR 0015, Nachtrag 01.01.2027.

## Nachtrag Gerätetest Runde 20 (01.01.2027)

Am Gerät noch nicht gelaufen. Gast auf Android 10 (Note 20), Gastgeber auf Android 14. Die Punkte sind offen, bis sie jemand auf einem Handy ausführt.

- [ ] **R20.1 Android-Fenster, Tipp nach 20 s.** Handlung: Gast ist drin, Upload läuft. WLAN-Verbindung zum Gastgeber unterbrechen, 20 s warten, im Android-Fenster das angezeigte Netz antippen und dann „Verbinden“. Erwartet: Gast ist ohne neue Zulassung wieder drin, der Upload läuft am selben Byte weiter, kein Eintrag „Fehler“.
- [ ] **R20.2 Android-Fenster, Tipp nach 70–100 s.** Handlung: Wie R20.1, der Tipp erst nach 70 bis 100 s. Erwartet: Wie R20.1. Die App gibt vorher nicht auf.
- [ ] **R20.3 Kein Tipp.** Handlung: Wie R20.1, ohne Tipp warten. Erwartet: Nach rund 120 s Zustand „Fehler“ mit dem Text „Schließe das Android-Fenster, falls es noch offen ist …“. Fenster schließen, „Erneut versuchen“ tippen. Erwartet: Gast ist wieder drin, ohne neue Zulassung.
- [ ] **R20.4 Android 11 unverändert.** Handlung: Gleicher Ablauf auf einem Gerät ab Android 11, falls verfügbar. Erwartet: Kein Hinweis auf ein Android-Fenster, Rückkehr wie bisher nach 60 s.
- [ ] **R20.5 [Entwickler] Prüfungen.** `GuestSessionTest` (share:client): `androidTenReturnWaitsTwoMinutesAndKeepsTheGuest`, `androidElevenReturnStillWaitsOneMinute`. `JoinContentTest` (feature:space): die Texttests je Android-Stand, de und en. Erwartet: Alle grün.

## 28 Speicher-Übersicht und Aufräumen der Reste (01.01.2027, ADR 0035)

### 28a Automatisierte Tests

- Werteableitung: Cache wird aus „Daten“ herausgerechnet, „Gesamt“ ohne Doppelzählung, negative Werte werden auf 0 gesetzt (`StorageModelTest`).
- Fehlerzweig: Eine fehlgeschlagene Abfrage wird zur Zeile „Fehler“, der Abbruch der Coroutine bleibt erhalten (`StorageModelTest`).
- Zählen nur erlaubter Ordner: Nur bekannte Dateien in `guest-space` und `guest-upload` zählen, unbekannte und Dateien außerhalb bleiben außen vor (`LeftoverCleanerTest`).
- Sperre: Laufende Gast-Sitzung, Übertragung oder Übernahme verhindert das Löschen, bevor eine Datei entfernt ist. Die Sperre wird direkt vor dem Löschen erneut geprüft (`LeftoverCleanerTest`, `SettingsContentTest`).
- Teilfehler: Nicht entfernbare Dateien werden gezählt und gemeldet (`LeftoverCleanerTest`).
- Medien beendeter Spaces bleiben beim Aufräumen unberührt, mit echten Dateien im Testordner (`LeftoverCleanerTest`).
- Symbolische Links werden weder gezählt noch verfolgt noch gelöscht (`LeftoverCleanerTest`).
- Auswahldateien: Ein abgebrochener, nie gestarteter Auftrag und ein durch KEEP verworfener Auftrag lassen keine Datei zurück. Wartende und laufende Auswahl zählt nie als Rest (`SpaceExportQueueTest`, Rot-Nachweis im Commit `59f7ee2`).
- Bedienung: Tippen auf einen beendeten Space öffnet dessen Detailseite, der laufende Space hat keinen Weg zum Löschen, Aufräumen fragt vor dem Löschen (`SettingsContentTest`).
- Navigation: Überlaufmenü öffnet „Einstellungen“ und kehrt zur Galerie zurück (`SettingsNavigationTest`).
- Goldens: `Settings_phone_de.png`, `Settings_phone_en.png` (über `recordRoborazziDebug`, jeweils angesehen).

- Nicht vollständig gelöscht (`SpaceLeftoverListTest`, Compose): Eintrag mit Chip „Nicht vollständig gelöscht“ und Knopf „Nochmal löschen“, der Knopf löst ohne Rückfrage aus. Läuft die Löschung gerade, gibt es keinen Chip und der Knopf ist gesperrt („Wird gelöscht …“). Ein normal beendeter Space bekommt keinen Hinweis.
- Zwischenzustand `DELETED` (`SpacePurgeTest`): Bleibt ein Verzeichnis übrig, steht der Eintrag weiter in der Liste, bis er ganz weg ist. Während des Vorgangs ist die Löschung als laufend gemerkt, danach nicht mehr. Rot-Nachweis: Mit dem alten Filter `status != 'DELETED'` schlägt `aDeletedLeftoverStaysInTheListUntilItIsGoneAndIsNoLongerRunning` fehl, ohne die Chip-Anzeige schlägt `SpaceLeftoverListTest` fehl.
- Löschdatum (`DeletionDateTest`, Robolectric): heute, morgen, Datum, Jahreswechsel, Zeitzone des Geräts, Sprache Deutsch und Englisch, dieselbe Frist wie beim automatischen Löschen, Sofort-Löschung.
- Einstellungen (`SettingsContentTest`): ohne Reste fehlt der Knopf „Aufräumen“ ganz. Das Löschdatum steht neben der Größe.
- Update-Test (`PublishedReleaseUpgradeTest.rc2SpaceResumesWithNewInviteAndKeepsMedia`, Robolectric): Der Name ist kürzer als zuvor. Ein Lauf mit dem langen Namen brach einmal mit `SQLiteCantOpenDatabaseException` ab, danach fünf Läufe grün. Die Ursache ist nicht belegt (Vermutung: Pfadlänge unter Windows, nicht geprüft). Offen, kein Befund am Update-Pfad, siehe Testkommentar.
- Goldens `SpacesRetentionList_phone_de` und `SpacesRetentionList_phone_en` neu aufgenommen: Die Karte zeigt jetzt „Wird am … gelöscht“ statt „Löschung am …“. Die Uhr für „heute“ ist dort fest gesetzt (`LocalDeletionClock`), damit der Text nicht vom Kalendertag des Prüflaufs abhängt.
- Golden `SpacesLeftover_phone_de` (neu, angesehen): Der Eintrag mit Chip „Nicht vollständig gelöscht“ und Knopf „Nochmal löschen“, darunter ein normal beendeter Space mit „Wird am 21. Oktober gelöscht“.

### 28b Messung am Gerät (offen)

- Werte gegen die App-Info auf Android 10 und auf Android 14 vergleichen (App, Daten ohne Cache, Zwischenspeicher).
- Sperre bei laufender Gast-Sitzung: Aufräumen ist gesperrt, mit dem passenden Grund.
- Aufräumen: Zahl und Größe stimmen nach dem Löschen, die Zeile wird neu gezählt.
- Sprung zum Space: Antippen eines beendeten Space führt zu seiner Detailseite, dort bleibt das endgültige Löschen mit Rückfrage.
- Sperre bei laufender Übernahme in die Galerie.
- [ ] **R28.6 Nicht vollständig gelöscht, Neustart.** Handlung: Beendeten Space mit Medien über „Jetzt löschen“ bestätigen, während des Löschens die App beenden (aus dem Speicher wischen), danach neu öffnen. Erwartet: Beim Öffnen setzt die App die Löschung fort, der Eintrag verschwindet ohne Chip. Medien und Verzeichnis sind weg.
- [ ] **R28.7 Nochmal löschen ohne Rückfrage.** Handlung: Falls ein Eintrag mit „Nicht vollständig gelöscht“ stehen bleibt, in der Liste „Nochmal löschen“ tippen. Erwartet: Die Löschung startet sofort ohne Rückfrage, der Knopf zeigt „Wird gelöscht …“, danach verschwindet der Eintrag. Lässt sich der Zustand am Gerät nicht herstellen, Punkt als „nicht herstellbar“ markieren. Die automatischen Tests decken ihn ab.
- [ ] **R28.8 Löschdatum.** Handlung: Space mit Aufbewahrung „1 Tag“ beenden, danach Übersicht und Einstellungen ansehen. Erwartet: „Wird morgen gelöscht“ auf der Karte und neben der Größe unter „Beendete Spaces“. Bei „Sofort löschen“: „Wird heute gelöscht“.
- [ ] **R28.9 Aufräumen ohne Reste.** Handlung: Einstellungen öffnen, wenn keine Reste da sind. Erwartet: Nur „Hier gibt es nichts aufzuräumen.“, kein Knopf „Aufräumen“. Mit Resten erscheint der Knopf.
- [ ] **R28.10 Überschrift „Spaces“.** Handlung: Einstellungen öffnen, während ein Space läuft und ein weiterer beendet ist. Erwartet: Abschnitt „Spaces“, oben „Läuft · … MB“ ohne Löschknopf, darunter der beendete Space mit Löschdatum. Ohne Spaces: „Hier liegen keine Spaces.“. *(Unit-Tests `SettingsContentTest`, Golden `Settings_phone_de`)*
- [ ] **R28.11 Sperrgrund ohne Reste.** Handlung: Als Gast in einem Space sein, danach Einstellungen öffnen, ohne Reste. Erwartet: Nur „Hier gibt es nichts aufzuräumen.“, kein Sperrtext. Mit Resten steht „Gesperrt: Du bist gerade als Gast in einem Space.“. *(Unit-Test `SettingsContentTest`)*
- [ ] **R28.12 Nach Beenden zum Detail.** Handlung: Einen laufenden Space über „Beenden“ und Bestätigung beenden. Erwartet: Sofort die Ansicht des beendeten Space mit Löschdatum, „In Galerie übernehmen“ und „Jetzt löschen“. „Zurück“ führt zur Liste, nicht in den Lauf. *(Unit-Test `SpaceRunningEndedTest`; Gerät offen)*


## Nachtrag Navigation nach dem Beenden (02.01.2027)

### Automatisierte Tests (`./gradlew check`)

- `SpaceRunningAfterEndTest`: Beenden aus einer geöffneten Kennung führt ins Detail (Frist größer 0). Beenden aus der Benachrichtigung (ohne Kennung) führt ins Detail. „Sofort“ führt in die Liste, nicht ins Detail. Ein Space, der sofort nach dem Ende gelöscht ist, lässt die Ansicht nicht hängen. Eine Ansicht, die noch nicht geladen ist, navigiert nicht.
- `SpacesNavigationStackTest`: Nach dem Beenden liegt das Detail über der Liste, „Zurück“ führt in die Liste, auch beim Einstieg über die Benachrichtigung. „Sofort“ landet in der Liste, von beiden Einstiegen aus.

## 29 Pausenhinweis des Gasts (ADR 0033, Nachtrag 02.01.2027)

### 29a Automatisierte Tests (`./gradlew check`)

- `GuestPauseNoticeTest` (share:client, gestellte Uhr): Lücke über 60 s → Hinweis. WLAN-Abbruch, langsame Antwort, Wechsel offen/verdeckt → kein Hinweis. Verzögerung von 50 s → kein Hinweis. Schließen, erneutes Anhalten, neuer Beitritt und Verlassen setzen zurück.
- `GuestPauseCardTest` (feature:space, Compose): Titel, Text und Hersteller-Hinweis, Knöpfe rufen je einmal auf, fehlgeschlagenes Öffnen wird gesagt.
- `GuestPauseNoticeScreenshotTest`: Golden `GuestPauseNotice_phone_de` und `_en`. Die übrigen `GuestSpace*`-Goldens bleiben unverändert.

### 29b Gerätetests (offen)

- [ ] **R29.1 Honor als Gast, 20 Minuten ohne Kabel.** Handlung: Gast im Space, Display aus, kein Kabel, 20 Minuten warten, danach Display an und die App öffnen. Erwartet: Karte „emberlight war angehalten“ erscheint beim Öffnen. Knopf „Einstellung öffnen“ führt zur Honor-Einstellung, „Verstanden“ schließt sie.
- [ ] **R29.2 Honor mit „App-Start manuell“.** Handlung: Wie R29.1, vorher in der Honor-Einstellung emberlight auf „Manuell verwalten“ mit allen drei Schaltern stellen. Erwartet: Keine Lücke, keine Karte.
- [ ] **R29.3 WLAN-Abbruch ohne Anhalten.** Handlung: Gast im Space, Gastgeber-WLAN 2 Minuten aus, danach wieder an. Erwartet: Rückkehr ohne Karte.
- [ ] **R29.4 Langsame Antwort.** Handlung: Gast im Space, Gastgeber unter Last (große Uploads). Erwartet: Keine Karte, solange die App nicht angehalten war.
- [ ] **R29.5 Zweites Anhalten.** Handlung: Karte schließen, erneut 20 Minuten Display aus. Erwartet: Karte erscheint wieder.

## 30 Befunde des Reviews vor v0.4.0 (ADR 0021, Nachtrag 02.01.2027 (3))

### 30a Automatisierte Tests (`./gradlew check`)

- `SpaceDetailScreenTest`: „Sofort löschen“ über das Detail fragt erst nach der Löschbestätigung, vorher ändert sich nichts.
- `EndDialogSofortTest`: Der Beenden-Dialog warnt bei „Sofort löschen“.
- `RetentionRemindersTest`: Abgelaufene Frist ohne Warnung wird einmal verlängert und gewarnt (auch nach dem Start und mit Wecker). Eine gewarnte Frist wird gelöscht. Ein Sprung der Uhr verlängert kein zweites Mal, auch ohne Berechtigung. Das Löschen läuft zu Ende, wenn die Ansicht vorher verlassen wird.
- `RetentionReminderPlannerTest`: `extendDue` für ungewarnte, `purgeDue` für gewarnte und für eine Warnung zu einer älteren Frist `extendDue`.
- `RetentionRepositoryTest`: Eine laufende Übernahme hält nur ihren Space zurück, die anderen werden gelöscht.
- `UploadAcrossPurgeTest`: Der Strom eines Uploads liest nach der Kennzeichnung `purging` nicht weiter.
- `SpaceExporterTest`: Eine sichtbare Kopie wird nie verworfen, auch wenn der Vermerk scheitert (Fehler `UNKNOWN`).
- `SpaceRepositoryTest`: `delete` löscht nur Entwürfe, ein beendeter Space mit Medien bleibt.
- `LeftoverCleanerTest`: Eine Sperre, die mitten im Lauf entsteht, stoppt das Aufräumen vor der nächsten Datei.

### 30b Gerätetests (offen)

- Frist „Sofort löschen“ im Detail: Bestätigung erscheint, Abbrechen lässt die Frist, Bestätigen löscht.
- Beenden mit „Sofort löschen“: der Dialog zeigt den Warnhinweis.
- Space mit abgelaufener Frist nach Neustart des Geräts oder mit vorgestellter Uhr: Warnung erscheint, Löschdatum ist einen Tag später, danach wird gelöscht.
- Die Liste verlassen während einer Löschung: die Löschung ist danach trotzdem vollständig.

## 31 Sofort löschen beim Beenden (ADR 0021, Nachtrag 02.01.2027 (4))

### 31a Automatisierte Tests (`./gradlew check`)

- `SpacePurgeTest`: Bestätigtes „Sofort“ entfernt Medien, Teilnehmer, Verzeichnis und Zeile direkt. Frist größer null, geänderte Frist und laufender Space bleiben unberührt. Ein Abbruch mitten in der Löschung wird beim nächsten Start fortgesetzt.
- `SpaceRunnerTest`: Die Löschung wird erst nach dem Nachlauf gemeldet. Ohne Bestätigung gibt es keine Meldung. Ein Ende des Dienstes im Nachlauf meldet die bestätigte Löschung trotzdem. Ein unterbrochener Space ohne Server wird sofort gemeldet. Ohne Ende gibt es nichts.
- `SpaceRunningViewModelTest`: Das Beenden mit Frist 0 gibt die Bestätigung an den Dienst weiter, mit Frist 7 nicht.

### 31b Gerätetests (offen)

- Space mit „Sofort löschen“ beenden: Der Space verschwindet nach dem Nachlauf von 60 s aus Liste und Detail, ohne weiteren Tipp.
- Während des Nachlaufs die Liste öffnen: Der Space bleibt bis zum Ende des Nachlaufs erhalten.
- Beenden mit „Sofort löschen“ und die App danach in den Hintergrund legen: Die Löschung läuft trotzdem zu Ende.
- Beenden mit „Sofort löschen“ und die App während des Nachlaufs beenden: Nach dem nächsten Start ist der Space vollständig weg oder als „Nicht vollständig gelöscht“ mit „Nochmal löschen“ zu sehen.
- Frist „1 Tag“ beenden: Der Space bleibt erhalten, Medien sind weiter da.
