# Testkatalog Meilenstein 3 (kumulativ)

Stand: 27.12.2026 (Vorab-Release `v0.3.0-rc.2`, Vorgänger `v0.3.0-rc.1`). Dieser Katalog gehört zum Endtest der Nutzerin bzw. des Nutzers beim Vorab-Release `v0.3.0-rc.2` (siehe [PLAN-M3.md](PLAN-M3.md)). Er wird von jedem Paket fortgeschrieben und ist nach Funktionen gegliedert, nicht nach Paketen.

## Endtest in Kürze

Vorab-Version `v0.3.0-rc.2`, Testversion für die Gastgeber-Seite. **`v0.3.0-rc.1` nicht mehr verwenden**, ein Update auf rc.2 wird empfohlen. **`v0.3.0-alpha.1` nicht mehr verwenden**: Dort blieb bei manchen Kamera-Fotos (z. B. Honor, zweiter Exif-Block APP10) der Standort erhalten. Die Reihenfolge ist nach Priorität geordnet. „**neu seit rc.1**“ kennzeichnet, was in `v0.3.0-rc.2` gegenüber `v0.3.0-rc.1` neu oder geändert ist. „**neu seit alpha.2**“ bezieht sich auf den Stand vor rc.1. Ohne Kennzeichen: unverändert gegenüber rc.1.

1. **Standort, zuerst** (unverändert): Ein eigenes Foto der Honor-Kamera mit Standort über den Browser hochladen (9.7). Die Kopie in einer Foto-App auf Standort prüfen: kein Standort.
2. **Fortsetzen mit neuer Adresse** (neu seit rc.1, Ausnahme zur Entwicklerregel wie 10.40): Den festen Port während einer Pause durch einen anderen Prozess belegen lassen (Entwicklerweg), dann WLAN wieder an. Erwartet: Der Space läuft weiter, der Hinweis „Neue Adresse. Gäste brauchen den neuen QR-Code.“ steht im Space, der QR-Code zeigt die neue Adresse (4.13a).
3. **Gäste im Browser nach dem Ktor-Update** (neu seit rc.1): Ein Gast öffnet den Link, gibt einen gültigen Namen ein, lädt ein Foto hoch und sieht die Medienliste (5.16, 7.1, 6.1).
4. **Standort in MP4, HEIC und PNG** (neu seit alpha.2): Eigene Dateien über den Browser hochladen: Video mit GoPro-Spur (9.9), Video mit DJI- oder camm-Spur (9.10), HEIC mit Zusatzbild (9.11), PNG mit komprimiertem Textfeld (9.12). Erwartet: Die Dateien öffnen sich, der Standort ist entfernt.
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
- [ ] **4.22 Speicherwarnung ab 80 %.** Handlung: Upload über den Browser bis 80 % des Limits. Erwartet: Warnung im laufenden Space. *(seit 3.3, PR #32 Punkt 17; Upload im Browser seit 3.5b)*
- [ ] **4.23 Vorwarnung 10 Minuten vorher.** Handlung: Einen Space mit festem Ende starten und bis 10 Minuten vor dem Ende warten. Erwartet: Eine Benachrichtigung „Space ‚Name‘ endet in 10 Minuten.“, genau eine. *(seit 3.5a-3, Unit-Tests `EndNoticesTest`; Gerät offen)*
- [ ] **4.24 Meldung beim Ende.** Handlung: Den Space beenden oder ablaufen lassen. Erwartet: Eine Benachrichtigung „Space ‚Name‘ wurde beendet – Aufbewahrung bis <Datum>“, genau eine, auch nach einem Neustart der App. *(seit 3.5a-3, Unit-Tests `PrefsEndNoticeStoreTest`; Gerät offen)*
- [ ] **4.25 Ohne Benachrichtigungsrecht.** Handlung: Benachrichtigungen für emberlight verbieten, den Space bis zur Vorwarnung laufen lassen. Erwartet: Keine Benachrichtigung. Die Statuszeile im laufenden Space zeigt die Restzeit. *(seit 3.5a-3; Gerät offen)*
- [ ] **4.26 Hinweis im Beenden-Dialog.** Handlung: „Space beenden“ wählen. Erwartet: Der Dialog sagt, dass Gäste mit offener Seite den Hinweis sofort sehen und andere beim nächsten Versuch sehen, dass der Space nicht mehr erreichbar ist. *(seit 3.5a-3, Golden `SpaceRunEndDialog_phone_de` und `_en`)*

## 5 Einladung und Beitritt (App und Browser)

### In der App

- [ ] **5.1 Einladung anzeigen.** Handlung: Space starten, den Bereich „Einladung“ ansehen. Erwartet: QR-Code mit dem Link darunter. Der QR-Code ist mindestens 70 % der Breite breit. *(seit 3.4, PR #35 Punkt 1)*
- [ ] **5.2 Bildschirm bleibt hell.** Handlung: QR-Ansicht offen lassen, dann verlassen. Erwartet: Der Bildschirm bleibt während der QR-Anzeige an und hell. Danach gelten die früheren Einstellungen wieder. *(seit 3.4, PR #35 Punkt 2)*
- [ ] **5.3 Teilen und Kopieren.** Handlung: „Link teilen“, dann „Kopieren“ antippen. Erwartet: Das Teilen-Menü öffnet sich mit dem Link. „Kopieren“ zeigt „Link kopiert“, der Link liegt in der Zwischenablage. *(seit 3.4, PR #35 Punkt 3)*
- [ ] **5.4 Gastgeber in der Liste.** Handlung: Teilnehmerliste ansehen. Erwartet: Der Gastgeber trägt das Kennzeichen „Gastgeber“ und hat keinen Entfernen-Knopf. *(seit 3.4, PR #35 Punkt 8)*
- [ ] **5.5 Gast entfernen ohne Häkchen.** Handlung: Gast entfernen, das Häkchen „Auch alle Uploads … löschen“ bleibt aus. Erwartet: Der Gast verschwindet. Seine Uploads bleiben und zeigen „(entfernt)“. Seine nächste Anfrage im Browser meldet, dass die Sitzung nicht mehr gültig ist. *(seit 3.4, PR #35 Punkt 12)*
- [ ] **5.6 Gast entfernen mit Uploads.** Handlung: Gast entfernen, das Häkchen „Auch alle Uploads … löschen“ setzen. Erwartet: Seine Medien verschwinden aus der Liste und aus dem Speicher. *(seit 3.4, PR #35 Punkt 13)*
- [ ] **5.7 Einladung manuell erneuern.** Handlung: „Einladung erneuern“, bestätigen. Erwartet: Der alte Link meldet „nicht mehr gültig“. Der neue QR-Code funktioniert. Beigetretene Gäste bleiben angemeldet. Der Hinweis „Einladung wurde erneuert“ erscheint dabei nicht. *(seit 3.4, PR #35 Punkt 14, bestätigt mit 3.4b)*
- [ ] **5.8 Hinweis nach automatischer Erneuerung.** Handlung: Die Einladung wurde automatisch erneuert (nur nach Restore oder Gerätewechsel, sonst Unit-Test `aLostKeyRenewsTheInviteAndSaysSo`). Erwartet: Der Hinweis „Einladung wurde erneuert – bitte neuen QR teilen“ mit dem Knopf „Verstanden“ bleibt stehen, auch wenn man die Ansicht wechselt. *(seit 3.4b, PR #35 Punkt 19, angepasst)*
- [ ] **5.9 Hinweis bestätigen.** Handlung: Bei dem Hinweis aus 5.8 „Verstanden“ antippen, dann die App neu starten. Erwartet: Der Hinweis verschwindet sofort, nach dem Neustart erscheint er nicht wieder. *(seit 3.4b, Ergänzung)*
- [ ] **5.10 Hinweis durch manuelle Erneuerung.** Handlung: Bei dem Hinweis aus 5.8 „Einladung erneuern“ wählen und bestätigen, ohne vorher „Verstanden“ zu tippen. Erwartet: Der Hinweis verschwindet, der neue QR-Code gilt. *(seit 3.4b, Ergänzung)*
- [ ] **5.11 Link nach Neustart der App.** Handlung: Gastgeber startet den Space, Gast tritt bei, Gastgeber beendet die App und öffnet sie wieder (Space gegebenenfalls über „Fortsetzen“), dann der alte Link im Browser. Erwartet: Der Link funktioniert weiterhin, die Vorschau zeigt den Space. *(seit 3.4b, Einladung übersteht den Neustart, PR #35 Umfang)*
- [ ] **5.12 Sprache und Tablet.** Handlung: Telefon auf Deutsch und auf Englisch, Tablet im Querformat. Erwartet: Texte, Dialoge und Hinweise in der Sprache des Geräts. Auf dem Tablet ist die QR-Ansicht vollständig sichtbar. *(seit 3.4, PR #35 Punkt 20)*

### Im Browser

- [ ] **5.13 Link am PC öffnen.** Handlung: Link `http://<ip>:<port>/#i=…` im Browser öffnen. Erwartet: Zuerst der Hinweis „Verbindung läuft direkt im WLAN zum Handy des Gastgebers, nicht über das Internet. Verschlüsselung folgt in einer späteren Version.“, dann „Du trittst ‚<Name>‘ bei“ in der Akzentfarbe. In der Adresse steht danach kein `#i=` mehr. *(seit 3.4, PR #35 Punkt 4)*
- [ ] **5.14 Vorschau mit ungültigem Link.** Handlung: Link mit einem anderen Geheimnis (43 Zeichen) öffnen. Erwartet: „Diese Einladung ist nicht (mehr) gültig.“ Der Fehlversuch zählt für die Drosselung. *(seit 3.4, PR #35 Punkt 5)*
- [ ] **5.15 Namensprüfung.** Handlung: Beitritt mit leerem Namen, mit `<` oder `>` im Namen, dann mit 25 Zeichen versuchen. Erwartet: Je Fall erscheint ein Hinweis, der Beitritt gelingt nicht. *(seit 3.4, PR #35 Punkt 6)*
- [ ] **5.16 Gültiger Name.** Handlung: Gültigen Namen eingeben, beitreten. Erwartet: „Du bist dabei, <Name>“ und der Name des Space. Auf dem Gerät erscheint der Gast in der Teilnehmerliste, ohne dass die Laufansicht neu geöffnet wird, und die Zahl der Teilnehmer steigt mit. *(seit 3.4, PR #35 Punkt 7; Hotfix alpha.1: Liste live aus dem Index, Test `HostLiveUpdatesTest`)*
- [ ] **5.17 Name schon vergeben.** Handlung: Zweiter Browser oder Inkognito, mit „ANNA“ beitreten, wenn „Anna“ schon vergeben ist. Erwartet: „schon vergeben“, der Vorschlag „Anna 2“ steht im Feld. *(seit 3.4, PR #35 Punkt 9)*
- [ ] **5.18 Seite neu laden.** Handlung: Nach dem Beitritt die Seite neu laden. Erwartet: Der Gast bleibt angemeldet, ohne neuen QR-Code. *(seit 3.4, PR #35 Punkt 10)*
- [ ] **5.19 Abmelden.** Handlung: „Abmelden“ antippen. Erwartet: „Du bist abgemeldet.“. Neuladen ohne Einladung ermöglicht keinen Beitritt. *(seit 3.4, PR #35 Punkt 11)*
- [ ] **5.20 Zu viele Versuche.** Handlung: Zehn falsche Einladungen hintereinander von einem Gerät (Beitritt oder Vorschau), dann einen elften Versuch. Erwartet: „Zu viele Versuche“. Nach zehn Minuten ist der Beitritt wieder möglich. *(seit 3.4, PR #35 Punkt 15)*
- [ ] **5.21 Seite ohne Einladung.** Handlung: Die Adresse ohne `#i=` öffnen. Erwartet: Der Text „Dem Space beitreten“, keine Daten des Space. *(seit 3.4b, Ergänzung aus ADR 0018)*
- [ ] **5.23 Wiederaufnahme bei kurzer Störung.** Handlung: Gast hat einen Space offen, dann die Seite neu laden, während der Server kurz belegt oder das WLAN kurz getrennt ist. Erwartet: „Verbindung wird hergestellt…“, danach wechselt die Seite in den Space, sobald der Server wieder antwortet. Der Hinweis „Scanne den QR-Code…“ erscheint dabei nicht. *(seit Fix Gäste-Wiederaufnahme, ADR 0018 Nachtrag, Browser-Test `resume.test.mjs`; Gerät offen)*
- [ ] **5.24 Gastgeber dauerhaft nicht erreichbar.** Handlung: Gast hat einen Space offen, dann die Seite neu laden, während die App des Gastgebers geschlossen oder das WLAN getrennt ist. Warten, bis nach etwa 30 Sekunden der Hinweis erscheint. Erwartet: Unter „Verbindung wird hergestellt…“ steht „Gastgeber nicht erreichbar. Bist du im selben WLAN? Ist die App des Gastgebers geöffnet?“ mit dem Knopf „Neu beitreten“. Der Knopf fragt nach, nach „Abbrechen“ bleibt alles wie es ist. Nach „Neu beitreten“ ist die gespeicherte Sitzung weg, die Seite zeigt den Beitritt (mit Einladung) bzw. den QR-Hinweis. Kommt die Verbindung vor dem Klick zurück, verschwinden Hinweis und Knopf, und die Seite wechselt in den Space. *(seit Fix Gäste-Wiederaufnahme, ADR 0018 Nachtrag, Browser-Test `resume-host.test.mjs` mit verkürzter Frist; Gerät offen)*
- [ ] **5.25 [Entwickler] Fremder Space.** Handlung: Am Gerät nicht herstellbar, weil ein Token nur in seinem Space gilt. Der Fall wird im Browser mit abgefangener Antwort geprüft (`200` mit anderer Space-ID). Erwartet: Die Seite verwirft die gespeicherte Sitzung und zeigt den Beitritt bzw. den QR-Hinweis. Sie fragt danach nicht weiter nach `/api/v1/me`. *(seit Fix Gäste-Wiederaufnahme, ADR 0018 Nachtrag, Browser-Test `resume-host.test.mjs`; Entwickler-Prüfung offen)*

### Entwickler

- [ ] **5.22 [Entwickler] curl-Prüfung.** Handlung: Die Befehle aus `docs/DEBUG-SERVER.md` ausführen. Erwartet: Beitritt mit gültiger Einladung `201`. Vorschau mit gültigem Geheimnis `200` mit genau `spaceName` und `accentColor`. Falsche Einladung bei Beitritt und Vorschau `403` (`invite_invalid`). Falscher Content-Type `415`. Gast auf `/participants` `403`. *(seit 3.4, PR #35 Punkt 21, Entwickler-Prüfung)*

## 6 Medien im Browser (3.5a-1, 3.5a-2 und 3.5a-3 umgesetzt, Gerätetests offen)

Die Punkte gelten für den Browser des Gasts, einmal auf dem Telefon (390 px breit) und einmal am PC (1280 px). Die Browser-Tests (`GuestBrowserTest`, Node mit Chrome headless) decken die Fälle ab, die sich ohne Gerät prüfen lassen. Der Gerätetest bleibt offen.

**Handy-Browser (Telefon, Hochformat)**

- [ ] **6.1 Medienliste.** Handlung: Gast öffnet den Space im Browser des Telefons. Erwartet: Raster mit „von <Name>“, bei entferntem Uploader „(entfernt)“. Der Name steht auch im Gastgeber-Raster der App, ohne Name steht „Unbekannt“ statt „von “. Ohne Vorschau zeigen Videos und HEIC den Platzhalter „Vorschau folgt“. *(3.5a-3 umgesetzt, Browser-Test „Galerie auf dem Telefon“; Gerät offen)*
- [ ] **6.2 Filter „Meine“.** Handlung: „Meine“ antippen, dann „Alle“. Erwartet: Nur eigene Uploads, danach wieder alles. *(3.5a-3, Browser-Test; Gerät offen)*
- [ ] **6.3 Foto im Detail.** Handlung: Ein Foto antippen, „Herunterladen“ antippen. Erwartet: Das Bild ist groß zu sehen. Der Download startet als Datei, nicht als Ansicht. *(3.5a-3, Browser-Test mit Download-Kopf; Gerät offen)*
- [ ] **6.4 Video im Detail.** Handlung: Video antippen, abspielen, pausieren, vorspulen. Erwartet: Die Wiedergabe läuft mit den üblichen Bedienelementen. Kann der Browser das Format nicht, steht dort „Nur Download“. *(3.5a-3, Browser-Test mit Metadaten; Gerät offen)*
- [ ] **6.5 Zurückziehen mit Bestätigung.** Handlung: Eigenes Foto öffnen, „Zurückziehen“, zuerst „Abbrechen“, dann erneut, dann „Zurückziehen“. Erwartet: Erst nach der Bestätigung verschwindet das Medium für alle. *(3.5a-3, Browser-Test; Gerät offen)*
- [ ] **6.6 [Entwickler] Video über 30 Minuten.** Handlung: Video länger als 30 Minuten spielen oder die Gültigkeit der Adresse verkürzen. Erwartet: Die Wiedergabe läuft ohne Unterbrechung weiter, die Adresse erneuert sich still. *(3.5a-3 im Code, Browser-Test nur für die Metadaten; Entwickler-Prüfung offen)*
- [ ] **6.7 Verbindungsverlust.** Handlung: WLAN am Telefon des Gasts ausschalten, Seite bedienen, dann WLAN wieder einschalten. Erwartet: Der Text „Keine Verbindung zum Space …“ erscheint, ohne Fehlerseite. Nach der Rückkehr lädt die Seite weiter. *(3.5a-3, Browser-Test mit Serverstopp; Gerät offen)*
- [ ] **6.8 Layout und Tippziele.** Handlung: Seite auf dem Telefon öffnen, Schriftgröße des Systems hochstellen. Erwartet: Kein Querscrollen, die Tippziele sind groß genug (mindestens 44 px). *(3.5a-3, Browser-Test ohne Schriftvergrößerung; Gerät offen)*

**PC-Browser (1280 px)**

- [ ] **6.9 Raster am PC.** Handlung: Seite am PC öffnen. Erwartet: Mehrere Spalten, kein Querscrollen, Namen und Platzhalter wie auf dem Telefon. *(3.5a-3, Browser-Test „Galerie am PC“; Gerät offen)*
- [ ] **6.10 Tastatur.** Handlung: Nur mit Tab und Umschalt-Tab durch Filter, Kacheln, Detail und Dialog gehen. Esc im Dialog „Zurückziehen“ schließen. Erwartet: Der Fokus ist sichtbar, bleibt im offenen Dialog und kehrt danach an den Auslöser zurück. *(3.5a-3, Browser-Test für Fokus und Esc; Tastatur am Gerät offen)*

**Beide**

- [ ] **6.11 Sprache.** Handlung: Die Seite auf Englisch stellen und öffnen. Erwartet: Alle Texte sind englisch, die Pluralformen stimmen („1 minute left“, „9 minutes left“). *(3.5a-3, Browser-Test auf Englisch; Gerät offen)*
- [ ] **6.12 Aktualisierung der Liste.** Handlung: Die Seite offen lassen, während ein anderer Gast etwas hochlädt. Erwartet: Der neue Upload erscheint innerhalb von 10 bis 15 Sekunden, ohne Neuladen. *(3.5a-3 im Code; Gerät offen; Upload im Browser seit 3.5b, siehe 7)*
- [ ] **6.13 [Entwickler] Nachlauf 60 Sekunden.** Handlung: Kurz nach dem Ende eine Anfrage senden, dann nach 60 Sekunden erneut. Erwartet: In den ersten 60 Sekunden antwortet der Server mit `410`, danach beendet er sich. Die Seite zeigt die Ende-Ansicht ohne Verbindungsfehler. *(3.5a-1 umgesetzt, Server-Tests `SpaceClosureSocketTest` und `SpaceEndGraceSocketTest` für das Ende durch den Gastgeber; Entwickler-Prüfung am Gerät offen)*
- [ ] **6.14 HEIC im Browser.** Handlung: Ein HEIC-Foto öffnen. Erwartet: Mit Vorschau (1600 px) sichtbar. Ohne Vorschau steht „Vorschau nicht verfügbar – herunterladen“. *(seit 3.5a-2)*
- [ ] **6.15 [Entwickler] Signierte Medien-URLs.** Handlung: Eine Medien-URL abrufen, nach Ablauf erneut abrufen. Erwartet: Eine abgelaufene URL wird abgewiesen, eine neue Abfrage liefert eine neue, gültige URL. *(3.5a-1 umgesetzt, Server-Tests `MediaUrlSignerTest`, `SignedMediaApiTest`; Entwickler-Prüfung am Gerät offen)*
- [ ] **6.16 HEIC-Ansicht.** Handlung: Ein HEIC-Foto (vom iPhone) hochladen, entweder über den Browser eines Gasts (Abschnitt 7) oder über die App des Gastgebers (8.1). Im Browser eines Gasts die Liste neu laden, bis die Vorschau bereit ist, dann das Foto öffnen. Erwartet: Die Ansicht zeigt das Foto als JPEG, nicht als leeres Bild. Der Download liefert weiterhin das Original. Geprüft wird im Browser; die Vorschau entsteht auf dem Gerät des Gastgebers. *(3.5a-2 Server umgesetzt, Test `PreviewApiTest`; Gerätetest mit echten HEIC-Dateien offen)*
- [ ] **6.17 Video-Vorschaubild.** Handlung: Ein MP4 hochladen (wie in 6.16), dann die Liste im Browser eines Gasts ansehen. Erwartet: Ein Vorschaubild aus dem Video, etwa bei 1 s (bei kurzen Videos bei 10 % der Länge). Die Drehung stimmt. Geprüft wird im Browser; das Vorschaubild entsteht auf dem Gerät des Gastgebers. *(3.5a-2 Server umgesetzt; Frame-Auswahl und Drehung am Gerät offen)*
- [ ] **6.18 Platzhalter bei `failed`.** Handlung: Ein Bild mit mehr als 100 Megapixeln hochladen (wie in 6.16) oder ein AVIF-Bild auf einem Gastgeber-Gerät mit Android 12. Erwartet: Im Browser erscheint der Platzhalter statt des Bildes, kein Dauerladen. Das Original lässt sich im Browser weiterhin herunterladen. *(3.5a-2 umgesetzt, Test `SpaceVaultPreviewTest`; Gerätetest offen)*
- [ ] **6.19 Speicherzählung mit Vorschauen.** Handlung: Space mit kleinem Speicherlimit füllen, dann Medien löschen. Erwartet: Die Speicheranzeige zählt die Vorschauen mit. Nach dem Löschen sinkt sie um Original und Vorschau. *(3.5a-2 umgesetzt, Tests `SpaceVaultPreviewTest`, `SpacesDatabaseMigrationToVersionSevenTest`)*
- [ ] **6.20 [Entwickler] Vorschau-Route.** Handlung: `GET /api/v1/media/{id}/preview` mit Header abrufen, vor und nach dem Rendern. Erwartet: Vorher `404` mit `preview_unavailable`, danach `200` mit `image/jpeg`. Das Medien-Gate bremst die Vorschau nicht. *(3.5a-2 Server-Test `PreviewApiTest`; Entwickler-Prüfung am Gerät offen)*
- [ ] **6.21 Vorschau ohne neuen Upload.** Handlung: Gast öffnet den Space im Browser, dann lädt der Gastgeber ein Foto hoch. Die Liste offen lassen, bis die Vorschau fertig ist, ohne dass jemand erneut etwas hochlädt. Erwartet: Das Vorschaubild erscheint innerhalb von 10 bis 15 Sekunden, ohne Neuladen. *(seit 3.6d, Entwickler-Test `SignedMediaApiTest`; Gerät offen)*
- [ ] **6.22 Scrollen und Abfragen mit vielen Medien.** Handlung: Gast öffnet den Space am Telefon mit mindestens 30 Medien und scrollt länger hin und her, während der Gastgeber etwas hochlädt. Erwartet: Das Scrollen ruckelt nicht. Bereits geladene Bilder verschwinden nicht und laden nicht neu. Der neue Eintrag erscheint ohne Neuladen. Die Verbindung wird nicht als „weg“ gemeldet. *(3.5a-4, Browser-Tests `tiles.test.mjs` für Raster, Scrollen, neuen Stand und Bildfehler; Gerät offen)*

## 6b Ende-Hinweise im Browser (3.5a-3)

- [ ] **6b.1 Restzeit.** Handlung: Die Space-Seite öffnen. Erwartet: Im Kopf steht „Noch X h Y min“, „Noch X Minuten“ bzw. „Noch X Sekunden“. Die Restzeit bleibt auch in der Detailansicht sichtbar. *(3.5a-3, Browser-Test; Gerät offen)*
- [ ] **6b.2 Banner ab 10 Minuten.** Handlung: Warten, bis noch 10 Minuten übrig sind, am Telefon und am PC. Erwartet: Banner „Der Space endet in 10 Minuten – lade jetzt herunter, was du behalten möchtest.“. Die Restzeit ist hervorgehoben, die Seite bleibt benutzbar, es erscheint noch kein Dialog. *(3.5a-3, Browser-Test mit Restzeit 9 Minuten; Wartezeit am Gerät offen)*
- [ ] **6b.3 Dialog ab 1 Minute.** Handlung: Warten, bis noch 1 Minute übrig ist. Erwartet: Dialog „Der Space endet in einer Minute“. Der Fokus liegt im Dialog, Tab bleibt darin. Nur „Verstanden“ schließt ihn, Esc nicht. *(3.5a-3, Browser-Test; Gerät offen)*
- [ ] **6b.4 Ende bei Ablauf.** Handlung: Das Ende abwarten. Erwartet: Ganzseitige Ansicht „Space ‚<Name>‘ wurde um <Zeit> beendet. Was du heruntergeladen hast, bleibt bei dir.“ *(3.5a-3, Browser-Test; Gerät offen)*
- [ ] **6b.5 Ende nach Neuladen.** Handlung: Nach dem Ende die Seite neu laden, am Telefon auch den Browser schließen und wieder öffnen. Erwartet: Die Ende-Ansicht bleibt. *(3.5a-3, Browser-Test für das Neuladen; Browser-Neustart am Gerät offen)*
- [ ] **6b.6 Ende durch den Gastgeber.** Handlung: Der Gastgeber beendet den Space vor der Frist, während der Gast die Seite offen hat. Erwartet: Die Ende-Ansicht erscheint beim nächsten Abruf, spätestens nach 15 Sekunden. Die Uhrzeit ist die Stoppzeit des Gastgebers (`endedAt`, seit dem Fix nach 3.5b). *(3.5a-3, Browser-Test mit `410`, `closed.test.mjs` prüft die Stoppzeit; Gerät offen)*
- [ ] **6b.7 Verbindungsverlust ohne Ende.** Handlung: Der Server ist nicht erreichbar, das Ende ist nicht bekannt. Erwartet: „Keine Verbindung zum Space. Vielleicht wurde er beendet …“, die Seite versucht es automatisch erneut und zeigt danach den Space wieder. *(3.5a-3, Browser-Test; Gerät offen)*
- [ ] **6b.8 Manuelles Ende: Gäste sehen die Ende-Seite mit Uhrzeit.** Handlung: Der Gastgeber beendet den Space in der App vor der Frist („Beenden“ mit Bestätigung), während der Gast die Seite offen hat. Erwartet: Die Ende-Ansicht erscheint mit der Uhrzeit des Beendens (nicht mit einer Verbindungsfehlermeldung). Die Gäste-Seite bleibt bis zum Nachlauf von 60 Sekunden erreichbar. Medien lassen sich dann nicht mehr öffnen. Die Uhrzeit stimmt mit der Stoppzeit auf dem Gastgeber-Handy überein. *(Fix Nachlauf beim manuellen Beenden: Socket-Test `SpaceEndGraceSocketTest`, Browser-Test `closed.test.mjs`; Gerät offen)*


## 7 Upload im Browser (3.5b umgesetzt, Gerätetests offen)

Die Browser-Tests decken Fortschritt, Warteschlange, Dublette, Vorabprüfung ohne Anfrage, Standort-Rückfrage, Abbrechen, Wiederholung bei 429, Ablage am PC, Speicher voll, Ende während des Uploads und den Gleichlauf der Signaturen ab. Die Punkte unten prüfen, was die Browser-Tests nicht erreichen (Telefon, WLAN, echte Dateien aus der Galerie).

- [ ] **7.1 Mehrere Fotos auswählen (Handy).** Handlung: Im Space „Dateien auswählen“ antippen, mehrere Fotos wählen. Erwartet: Jede Datei erscheint als Zeile in der Warteschlange, höchstens zwei laufen gleichzeitig, die übrigen zeigen „Wartet“. *(seit 3.5b)*
- [ ] **7.2 Fortschritt je Datei (Handy).** Handlung: Ein großes Video hochladen. Erwartet: Die Zeile zeigt „Wird hochgeladen, x %“ mit wachsendem Balken, darüber der Gesamtfortschritt. *(seit 3.5b)*
- [ ] **7.3 Ablage am PC.** Handlung: Am PC Dateien aus dem Explorer auf die Ablagezone ziehen. Erwartet: Die Dateien kommen in die Warteschlange. Fallen sie daneben, öffnet der Browser sie nicht. *(seit 3.5b)*
- [ ] **7.4 Tastatur am PC.** Handlung: Mit Tab zum Knopf „Dateien auswählen“, Enter drücken. Erwartet: Der Auswahldialog öffnet sich, der Fokus ist sichtbar, die Zeilen sind per Tab erreichbar. *(seit 3.5b)*
- [ ] **7.5 Vorabprüfung Format.** Handlung: Eine Textdatei mit der Endung „.jpg“ auswählen. Erwartet: Die Zeile zeigt „Dieses Dateiformat ist nicht erlaubt.“, es entsteht keine Anfrage (Entwickler: Netzwerkprotokoll der Seite). *(seit 3.5b, Entwickler-Prüfung)*
- [ ] **7.6 Vorabprüfung Größe und Speicher.** Handlung: Eine Datei über der Größengrenze für Bilder bzw. Videos auswählen. Dann mehrere Dateien wählen, deren Summe den freien Speicher übersteigt. Erwartet: Die Datei wird mit Grund abgewiesen, bzw. die überzähligen Dateien passen nicht mehr in den Speicher. Kein Upload startet dafür. *(seit 3.5b)*
- [ ] **7.7 Standort-Rückfrage pro Datei.** Handlung: Ein Video mit Standort hochladen, dessen Standort nicht entfernt werden kann. Erwartet: Rückfrage je Datei mit „Mit Standort hochladen“ und „Nicht hochladen“, die Rückfrage gilt nur für diese Datei. *(seit 3.5b, ADR 0015)*
- [ ] **7.8 Nicht hochladen.** Handlung: Bei 7.7 „Nicht hochladen“ wählen, bei einer zweiten Datei „Mit Standort hochladen“. Erwartet: Die erste Datei wird nicht gespeichert, die zweite erscheint mit dem Kennzeichen „Standort enthalten“. *(seit 3.5b)*
- [ ] **7.9 Bereits vorhanden.** Handlung: Ein Foto hochladen, das schon im Space liegt. Erwartet: „Bereits vorhanden“ ohne Fehler, Knopf „Zum Eintrag“ springt zum Eintrag im Raster. *(seit 3.5b)*
- [ ] **7.10 Abbrechen.** Handlung: Eine wartende oder laufende Datei mit „Abbrechen“ entfernen. Erwartet: Die Zeile zeigt „Abgebrochen“, die Datei erscheint nicht im Raster. *(seit 3.5b)*
- [ ] **7.11 Netzabbruch während des Uploads (Handy).** Handlung: Während eines Uploads das WLAN ausschalten, nach kurzer Zeit wieder einschalten. Erwartet: Die Zeile wartet, wiederholt den Upload nach 1, 3 und 10 Sekunden und erscheint danach einmal im Raster. Bleibt das WLAN aus, zeigt die Zeile „Keine Verbindung …“ nach dem dritten Versuch. *(seit 3.5b, nicht automatisiert)*
- [ ] **7.12 Speicher voll während des Uploads.** Handlung: Auf dem Gastgeber-Handy den Space bis zum Limit füllen, dann einen Upload starten. Erwartet: Die Warteschlange hält an, der Hinweis „Der Space ist voll.“ erscheint, „Fortsetzen“ ist sichtbar. *(seit 3.5b)*
- [ ] **7.13 Ende während des Uploads.** Handlung: Den Space beenden, während ein Upload wartet. Erwartet: Die Ende-Ansicht zeigt die Uhrzeit des Endes. Die Zeit stimmt mit der Stoppzeit auf dem Gastgeber-Handy überein, sofern der Gast das Ende über die Abfrage erfährt (ADR 0014, Nachtrag endedAt). *(seit 3.5b; die Abweichung beim manuellen Beenden ist durch den Nachlauf behoben, Gerät offen)*
- [ ] **7.14 Seite offen lassen.** Handlung: Während eines Uploads den Browser in den Hintergrund schalten. Erwartet: Der Hinweis „Bitte die Seite offen lassen …“ ist sichtbar, nach dem Zurückkehren laufen die Uploads weiter oder melden einen Fehler. *(seit 3.5b, Verhalten des Browsers)*
- [ ] **7.15 Eigene Uploads zurückziehen.** Handlung: Den eigenen Upload zurückziehen. Erwartet: Kurze Bestätigung, danach verschwindet der Upload. Fremde Uploads lassen sich nicht zurückziehen. *(seit 3.5a-3, Designentscheidung (e))*
- [ ] **7.16 Endung folgt dem Inhalt.** Handlung: Ein JPEG-Foto in „test.exe“ umbenennen, am PC hochladen, wieder herunterladen und in die Galerie übernehmen. Erwartet: Beide Male heißt die Datei „test.jpg“. *(Server-Härtung 29.12.2026, `UploadFileNameTest`, `SpaceApiTest`, `SpaceExporterTest`; Gerät offen)*
- [ ] **7.17 [Entwickler] Langsame und stillstehende Körper.** Handlung: `JoinBodySocketTest` und die Tests `slowButSteadyUploadIsStored` und `stalledUploadIsAbortedAsIdleAndLeavesNoFile` in `UploadSocketTest` ausführen. Erwartet: Alle grün. *(Server-Härtung 29.12.2026)*
- [ ] **7.18 [Entwickler] Falsche Einladungen sperren keine fremden Gäste.** Handlung: `JoinLimiterTest` ausführen. Erwartet: Alle grün; nach 60 Fehlversuchen anderer Adressen bleibt eine Adresse ohne Fehlversuch frei, eine mit Fehlversuch ist gesperrt. *(Server-Härtung 29.12.2026)*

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
- [ ] **9.4 Video mit Standort.** Handlung: Eigenes Video mit Standort über den Browser hochladen. Erwartet: Der Standort ist entfernt, das Video bleibt abspielbar. *(seit 3.1b, Upload im Browser seit 3.5b)*
- [ ] **9.5 [Entwickler] Foto mit Standort.** Handlung: Eigenes Foto mit Standort über den Gast-Upload oder 8.1 hochladen, dann die Kopie prüfen. Erwartet: Keine GPS-Angaben, die Bildgröße bleibt erhalten. *(seit 3.1b, Gast-Upload seit 3.5b, Gastgeber-Upload seit 3.5c, Entwickler-Prüfung)*
- [ ] **9.6 Markierung „Standort enthalten“.** Handlung: Bei nicht bereinigbarer Datei „Mit Standort hochladen“ wählen. Erwartet: Die Datei trägt in der Medienliste die Markierung „Standort enthalten“. *(seit 3.5b, ADR 0015)*
- [ ] **9.7 Honor-Kamerafoto mit Standort (APP10).** Handlung: Ein Foto der Honor-Kamera mit Standort über den Browser-Upload hochladen (Abschnitt 7). Die Kopie anschließend in einer Foto-App oder mit einer Exif-App am PC auf Standort prüfen. Erwartet: Kein Standort in EXIF, XMP und im Rest der Datei (auch nicht im zweiten Exif-Block in APP10). Die Bildgröße ändert sich nur durch das Abschneiden eines Anhangs. *(seit Hotfix 2, ADR 0015; Gerät offen)*
- [ ] **9.8 [Entwickler] Binäre Standort-Fälle.** Handlung: `./gradlew :share:space:testDebugUnitTest --tests "*BinaryLocation*"` ausführen. Erwartet: Alle 28 Fälle grün (`BinaryLocationScrubTest`): MP4-Datenspuren (`gpmd`, `camm`, `djmd`, Textspur) werden auch ohne GPS-Befund geleert, fragmentierte Datenspur und unlesbare Tabellen werden abgelehnt, unbekannte udta-Kinder und HEIF-Items werden ohne Befund geleert, PNG-Text und -Chunks mit unbekanntem Inhalt werden neutralisiert und sind mit gültigen CRCs lesbar, komprimierter Text wird neutralisiert, und die Gegenproben (Video mit `GPS5`, Bild-Items und IDAT mit zufälligem TIFF-Kopf, Viele-Samples-Regression) bleiben unverändert. *(Fix-Paket Restrisiken, ADR 0015 Nachträge 21.10.2026 und 3.6d; Entwickler-Prüfung)*
- [ ] **9.9 Video mit GoPro-Spur.** Handlung: Eigenes GoPro-Video mit aktivierter GPS-Aufzeichnung über den Browser hochladen, einmal ohne und einmal mit „Standort behalten“. Erwartet: Ohne Einwilligung spielt das Video in der App ab, und die Kopie enthält in `gpmd` keine Position mehr (ExifTool `-ee` findet keine `GPS5`/`GPS9`-Werte). Mit Einwilligung ist die Datei byteidentisch zum Original. *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*
- [ ] **9.10 Video mit DJI- oder camm-Spur.** Handlung: Video einer DJI-Drohne oder einer Insta360-Kamera mit Standort über den Browser hochladen. Erwartet: Das Video spielt ab, der Upload meldet keine Ablehnung. Die Datenspur ist geleert, ihre Länge bleibt gleich. Ein Video mit fragmentierter Datenspur (`moof`) wird mit „Standort kann nicht entfernt werden“ abgelehnt, mit Einwilligung unverändert gespeichert. *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*
- [ ] **9.11 Foto mit Zusatz-Item (HEIC).** Handlung: HEIC-Foto mit Standort hochladen, das ein Hersteller-Zusatzbild oder eigene Metadaten enthält. Erwartet: Das Foto öffnet sich, der Standort ist entfernt, die Dateigröße bleibt gleich. Das Hauptbild ist unverändert. *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*
- [ ] **9.12 PNG mit Standort im Textfeld.** Handlung: PNG mit Standort im Textfeld (Export aus einer Bildbearbeitung mit Metadaten), einmal als normaler Text und einmal komprimiert (zTXt), über den Browser hochladen. Erwartet: Das Bild öffnet sich, der Standort ist entfernt. Die komprimierte Variante wird ohne Rückfrage neutralisiert, die Dateigröße bleibt gleich. Die Rückfrage „Standort kann nicht entfernt werden“ erscheint nur, wenn ein Standort nicht sicher entfernbar ist (z. B. ein unbekannter kritischer PNG-Chunk). *(Fix-Paket Restrisiken, Nachtrag 3.6d; Gerät offen)*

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
- [ ] **10.30 Gelöscht bleibt in der Liste.** Handlung: Einen beendeten Space „Jetzt löschen“ (mit Bestätigung) oder die Frist abwarten, danach die Liste öffnen. Erwartet: Der Space bleibt mit „Gelöscht“ und „Gelöscht am <Datum>“, Name, Farbe und Titelbild stehen dabei. Medien, Vorschauen, Teilnehmer und Einladung sind weg. *(umgesetzt in 3.6c, Gerät offen)*
- [ ] **10.31 Aus Liste entfernen.** Handlung: Den gelöschten Space öffnen, „Aus Liste entfernen“ wählen, zuerst „Abbrechen“, dann „Entfernen“. Erwartet: Erst nach der Bestätigung verschwindet der Eintrag, das Titelbild ist mit entfernt. *(umgesetzt in 3.6c, Gerät offen)*
- [ ] **10.32 Gelöschter Space bleibt geschlossen.** Handlung: Einen gelöschten Space öffnen. Erwartet: Kein Start und kein Bearbeiten. Angeboten werden nur „Als Vorlage für neuen Space“ und „Aus Liste entfernen“. *(umgesetzt in 3.6c, Gerät offen)*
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
- [ ] **10.44 Aus der Liste entfernen abgelehnt.** Handlung: Einen beendeten (nicht gelöschten) Space öffnen, wenn „Aus Liste entfernen“ über einen Umweg erreichbar ist. Erwartet: „Aus der Liste entfernen geht nur bei einem gelöschten Space.“ als Meldung, der Eintrag bleibt. *(Härtung vor rc.1, Gerät offen)*
- [ ] **10.45 [Entwickler] Meldungen der Aufbewahrung.** Handlung: Die Tests `RetentionDetailViewModelTest` (abgelehnte Frist, fehlender Space, Entfernen eines beendeten Space) und `DetailProblemSnackbarTest` (deutsche Meldung, quittiert) ausführen. Erwartet: Alle grün.
- [ ] **10.46 Benachrichtigung „Jetzt löschen“ auf breitem Display.** Handlung: Auf einem Tablet oder dem aufgeklappten Faltdisplay die Erinnerung „Jetzt löschen“ antippen. Erwartet: Die Liste bleibt sichtbar, der Space steht daneben im Detail, die Bestätigung öffnet sich. „Zurück“ führt zur Galerie, nicht in den Lauf. *(Härtung vor rc.1, Gerät offen)*
- [ ] **10.47 [Entwickler] Ziele aus der Erinnerung.** Handlung: Die Tests `LaunchRouteNavigationTest` (Handy: Liste bleibt unter dem Detail; breit: Auswahl ohne eigenes Detail-Ziel) ausführen. Erwartet: Alle grün.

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
- [ ] **11.12 Keine Speicher-Berechtigung.** Handlung: Auf dem Note 20 (Android 10) übernehmen. Erwartet: Es erscheint keine Berechtigungsabfrage, die Dateien landen unter `Pictures/Emberlight/<Space>` und erscheinen in der Galerie. *(Ersetzt den Fall für Android 9, das seit ADR 0030 nicht mehr unterstützt wird)*
- [ ] **11.13 [Entwickler] Prüfungen.** Handlung: Die Tests `SpaceExporterTest`, `ExportPurgeInteractionTest`, `SpacesDatabaseMigrationToVersionElevenTest`, `ExportNamesTest`, `ExportSelectionTest`, `CaptureTimeTest` (share:space), `MediaStoreExportSinkTest`, `MediaStoreExportEndToEndTest` (share:export), `SpaceExportViewModelTest`, `SpaceExportWorkerTest`, `RetentionExportRouteTest`, `SpaceExportFoldInnerTouchTest`, `SpaceExportTabletTouchTest` (feature:space) und die Goldens `SpaceExport_phone_de`, `SpaceExport_phone_en`, `SpaceExport_tablet_de` ausführen. Erwartet: Alle grün.
- [ ] **11.14 Vorschaubilder in der Auswahl.** Handlung: Einen beendeten Space mit Fotos und einem Video öffnen, „In Galerie übernehmen“ antippen. Erwartet: Jede Kachel zeigt die Vorschau des Mediums, das Video trägt das Kennzeichen „Video“. Fehlt eine Vorschau, steht „Vorschau folgt“ bzw. das verkleinerte Original. *(Härtung vor rc.1, Gerät offen)*
- [ ] **11.15 [Entwickler] Vorschauen der Auswahl.** Handlung: Die Tests `SpaceExportViewModelTest` (Vorschau bei FAILED als Rückfall, PENDING ohne Datei, Video ohne Rückfall) und die Goldens `SpaceExport_phone_de`, `SpaceExport_phone_en`, `SpaceExport_tablet_de` (Platzhalter, Kennzeichen) ausführen. Erwartet: Alle grün.
- [ ] **11.16 Ausstehende Reste nach Absturz.** Handlung: Eine Übernahme starten und die App während des Kopierens beenden (Gerät mit `adb` oder Entwicklerweg). Danach eine neue Übernahme starten. Erwartet: In der Galerie erscheinen keine halben Dateien mit Namen aus dem Abbruch. Die neue Übernahme läuft durch. *(Härtung vor rc.1, Gerät offen)*
- [ ] **11.17 [Entwickler] Bereinigung ausstehender Kopien.** Handlung: Die Tests `MediaStoreExportSinkTest` (verwaiste eigene Kopie entfernt, fremde und laufende bleiben, veröffentlichte bleiben) und `SpaceExportWorkerTest` ausführen. Erwartet: Alle grün.
- [ ] **11.18 [Entwickler] Modulgrenze `share:export`.** Handlung: `./gradlew checkExportIsolation` und `ExportIsolationPluginTest` ausführen. Erwartet: Nur `:share:space` ist erreichbar, `:share:server`, `:core:media` und `:feature:*` brechen den Build. *(Härtung vor rc.1)*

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

## 16 Gäste ohne App: Wiederholen, Hinweise, Einstieg (Paket 4.7)

Beschreibung: [ADR 0025](adr/0025-guest-browser-retry-and-entry.md). Automatisch: `GuestBrowserTest` (`retry`, `entry`), `GuestSiteTest`. Gast jeweils mit Android (Chrome, Samsung Internet) und, falls vorhanden, iPhone (Safari).

- [ ] **16.1 WLAN weg während des Uploads.** Handlung: großes Video senden, beim Gast 60 s das WLAN ausschalten, wieder verbinden, nichts antippen. Erwartet: Der Upload läuft von selbst weiter und endet mit „Fertig“, ohne neue Auswahl.
- [ ] **16.2 Display aus und App-Wechsel.** Handlung: während eines großen Uploads Display 2 Minuten aus, danach entsperren; ebenso andere App. Festhalten: läuft er weiter, scheitert er, kommt er von selbst zurück?
- [ ] **16.3 Erneut.** Handlung: Gastgeber-Server beenden, bis eine Datei fehlschlägt, fortsetzen, „Erneut“ bzw. „Alle fehlgeschlagenen erneut“. Erwartet: Dateien laufen ohne neue Auswahl.
- [ ] **16.4 Verlassen.** Handlung: während eines Uploads Tab schließen und neu laden. Erwartet: Der Browser fragt nach. Auf dem iPhone festhalten, ob eine Nachfrage kommt.
- [ ] **16.5 Mobile Daten.** Handlung: Hotspot, Gast mit mobilen Daten, QR mit der Kamera scannen. Erwartet: Hinweis steht beim Gastgeber unter beiden QR-Codes; lädt die Seite nicht, hilft er.
- [ ] **16.6 Alter Browser.** Handlung: Seite auf einem sehr alten Gerät öffnen. Erwartet: Klartext statt leerer Seite.
- [ ] **16.7 QR-Scanner mit eingebetteter Ansicht.** Erwartet: Hinweis auf Safari bzw. Chrome. Festhalten, welche Scanner ihn zeigen und welche fälschlich nicht.

## 17 Gäste ohne App: Senden in Stücken (Paket 4.7)

Beschreibung: [ADR 0026](adr/0026-chunked-upload.md). Automatisch: `ChunkedUploadsTest`, `ChunkedUploadApiTest`, `GuestBrowserTest` (`chunked`, `stall`). Gast mit Android (Chrome, Samsung Internet) und iPhone (Safari), Datei ab 500 MiB.

- [ ] **17.1 Display aus.** Handlung: großes Video senden, Display 5 Minuten aus, entsperren. Erwartet: Der Upload läuft weiter oder setzt ab dem Stand fort, nie bei null.
- [ ] **17.2 WLAN aus.** Handlung: während des Sendens WLAN 2 Minuten aus. Erwartet: Fortsetzen ab dem Stand.
- [ ] **17.3 Pause und Fortsetzen** je Datei und für alle, auch nach 30 Minuten.
- [ ] **17.4 Neuladen.** Handlung: Seite bei etwa 50 % neu laden, dieselbe Datei wählen. Erwartet: „Wird fortgesetzt“. Auf dem iPhone festhalten, ob Fotos beim erneuten Wählen umgewandelt werden (dann beginnt es neu).
- [ ] **17.5 App des Gastgebers neu gestartet.** Handlung: bei 50 % den App-Prozess beenden, Space fortsetzen. Erwartet: Fortsetzen.
- [ ] **17.6 Abschluss großer Dateien.** Handlung: 2 GiB senden. Erwartet: Nach 100 % folgt „Fertig“; festhalten, wie lange die Prüfung dauert.
- [ ] **17.7 Speicher.** Erwartet: Der Browser des Gastes und die App bleiben bedienbar, kein Neuladen durch Speichermangel.
- [ ] **17.8 Ende während eines angehaltenen Uploads.** Erwartet: Ende-Ansicht; im Space-Speicher bleibt nichts Angefangenes.
- [ ] **17.9 Angefangenes sperrt nicht.** Handlung: Space-Limit knapp über der Dateigröße. Gast A beginnt ein großes Video und pausiert früh, Gast B und der Gastgeber laden kleine Fotos. Erwartet: Beides gelingt.
- [ ] **17.10 Speicher läuft unterwegs voll.** Handlung: Gast A pausiert bei etwa 50 %, der Gastgeber füllt den Space, Gast A setzt fort. Erwartet: „Der Space ist voll.“, kein selbsttätiger neuer Versuch. Nach dem Löschen von Medien „Erneut“: weiter ab dem Stand.
- [ ] **17.11 [Entwickler] Viele offene Uploads anderer.** Automatisch: `ChunkedUploadsTest` (vier Teilnehmer an ihrer Grenze, ein fünfter beginnt trotzdem, fremde Teilstände bleiben). `GuestBrowserTest` (`chunked`): Verschwindet der Teilstand beim Gastgeber, in der Pause oder während des Sendens, beginnt die Seite von selbst neu.
- [ ] **17.12 Hinweis bei stehendem Upload.** Handlung: Hotspot bzw. WLAN des Gastgebers, großes Video und in einem zweiten Lauf ein kleines Foto senden, das Handy des Gasts währenddessen in ein anderes WLAN wechseln, nichts antippen. Erwartet: Nach etwa 15 bis 20 s steht „Keine Verbindung zum Gastgeber. … Es geht danach von selbst weiter.“ Zurück im WLAN verschwindet der Hinweis und der Upload endet mit „Fertig“, ohne neue Auswahl. Festhalten: Dauer bis zum Hinweis und bis zum Weiterlaufen, auch nach mehr als 5 Minuten Abwesenheit.
- [ ] **17.13 Langsame Verbindung.** Handlung: weit vom Gastgeber entfernt ein großes Video senden. Erwartet: Solange der Fortschritt steigt, kein Hinweis und kein Neubeginn.

## 18 Gäste ohne App: Nachweis des Gastgebers (Paket 4.7)

Beschreibung: [ADR 0027](adr/0027-guest-host-proof.md). Automatisch: `HostProofApiTest`, `GuestBrowserTest` (`proof`), `GuestSiteTest`.

- [ ] **18.1 Anderer Space unter derselben Adresse.** Handlung: Gast-Seite offen lassen, Space beenden, neuen Space starten. Erwartet: Die Seite erklärt, dass sie nichts sendet; nach Scan des neuen Codes normaler Beitritt.
- [ ] **18.2 Anderes WLAN mit gleicher Adresse.** Handlung: offene Seite, Gast wechselt das WLAN. Erwartet: nichts wird gesendet; zurück im alten WLAN läuft alles ohne neuen Scan weiter.
- [ ] **18.3 Normalbetrieb.** Erwartet: Die Erklärung erscheint nie, auch nicht nach Display aus, WLAN kurz weg oder App-Neustart des Gastgebers.
- [ ] **18.4 Entfernen und Ende.** Erwartet: wie bisher („Sitzung nicht mehr gültig“ bzw. Ende-Ansicht).
- [ ] **18.5 Älteres iPhone und Android.** Erwartet: Seite und Upload funktionieren; keine spürbare Verzögerung.
- [ ] **18.6 Über & Lizenzen** zeigt unter „Gäste-Webseite“ js-sha256 mit Lizenztext.
- [ ] **18.7 Gedrosselter Beitritt.** Handlung: Gast tritt bei. Auf demselben Gerät im privaten Fenster einen alten QR-Code elfmal abschicken, bis „Zu viele Versuche“ erscheint. Erwartet: Die angemeldete Seite zeigt, lädt hoch und lädt herunter wie zuvor.
- [ ] **18.8 [Entwickler] Hängende Anfragen.** Automatisch: `JoinBodySocketTest` (tröpfelnde Beitritts- und Nachweis-Körper). Erwartet: Der Nachweis antwortet weiter.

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
- [x] **20.5 Vorhandene Socket-Tests durch die Front.** `LingeringCloseTlsSocketTest`, `JoinBodyTlsSocketTest`, `UploadTlsSocketTest`.
- [x] **20.6 Wächter.** `NetworkIsolationGuardTest`.

### 20b Gerätetests (offen)

- [ ] **20.7 [Entwickler] Probe auf einem Handy** (`TlsKeystoreProbeTest`, `./gradlew :share:server:assembleDebugAndroidTest`): Keystore-Schlüssel, Handshake mit TLS 1.3, falscher Fingerabdruck, 100 MiB je Richtung mit Vergleich zu HTTP. Auf Android 10, 14 und 16.
- [ ] **20.8 [Entwickler] Zwei Handys im Hotspot.** 500 MiB je Richtung, höchstens 20 % langsamer als HTTP am selben Gerätepaar. Erst mit dem Beitritt per App ohne Testhilfen möglich.
- [ ] **20.9 Browser-Weg unverändert.** Space starten, Gast per Browser: Beitritt, Hochladen, Ansehen, Beenden wie bisher.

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
- [ ] **21.11 Browser-Weg unverändert.** Space starten, Gast per Browser: Beitritt, Hochladen, Ansehen, Beenden wie bisher.

## 22 Beitritt als Gast (ADR 0032, Paket 3a)

Gilt ab diesem Stand: Der Gastgeber zeigt nur noch den App-Code. Die Schritte mit Browser-Einladung und WLAN-Code aus Abschnitt 5 und 15 sind in der App nicht mehr erreichbar.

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
adb -s A shell am broadcast -n $R -a $P.DEBUG_GUEST_DIAG --ez clear true           # ausgeben und leeren
```

Aufräumen: nur die von `DEBUG_GUEST_DOWNLOADS` gemeldeten Einträge löschen, je Zeile `adb -s B shell content delete --uri <Eintrag>`.

**WLAN-Diagnose (Rückkehr nach WLAN-Verlust).** `DIAG` liefert je Zeile Uhrzeit und Ereignis: `anfrage quelle=beitritt|auto|knopf|vordergrund wpa=2|3 wlan=an|aus vordergrund=an|aus`, `onAvailable`, `onUnavailable`, `onLost`, `eigenes-zeitlimit`, `geloest` (je mit `nach=…ms` seit der Anfrage), `wlan=an|aus`, `vordergrund=an|aus`. Jede Zeile endet mit `dienst=an|aus` (Vordergrunddienst des Gasts) und `wlan-netze=n` (Zahl der WLAN-Netze, etwa 1 = nur das normale WLAN). Keine Netznamen, Adressen oder Geheimnisse. Den Grund eines Fehlschlags kennt nur das System; er steht im Log von `WifiNetworkFactory`. Dessen Zeilen enthalten Netznamen, deshalb nur die festen Wortlaute ausgeben:

```
adb -s A logcat -v time -d -s WifiNetworkFactory | grep -oE "^[0-9-]+ [0-9:.]+|Bypassing user dialog|Approved (network|access point) found|No approved access point|Failed to trigger network connection|Timed-out connecting|Failed to connect to network|Retrying connection attempt, attempt# [0-9]|Connection failures, cancelling|Request not from foreground|wifi is off|App released (active|connected) request" 
```

Zusätzlich `adb -s A shell cmd wifi set-verbose-logging enabled` vorher, `disabled` danach (ändert eine Entwickler-Einstellung des Geräts).

Fälle:

1. A lädt `image` und `clip`, B sieht beide ohne Zutun im Raster, öffnet das Foto, spielt das Video und spult.
2. B lädt herunter: Stand `DONE`, Dateien in `Pictures/Emberlight/<Space>`, Prüfsummen gleich denen von A (Video; das JPEG darf sich nur unterscheiden, wenn der Gastgeber Angaben entfernt hat). Zweites DOWNLOAD meldet `vorhanden`.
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

