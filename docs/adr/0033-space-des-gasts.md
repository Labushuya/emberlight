# ADR 0033: Der Space aus Sicht des Gasts (Paket 3b)

Stand: 29.12.2026. Baut auf [ADR 0029](0029-tls-fuer-die-gast-app.md), [ADR 0031](0031-zulassen.md) und [ADR 0032](0032-beitritt-als-gast.md) auf. Gerätetests offen ([Testkatalog](../TESTKATALOG-M3.md), Abschnitt 23).

## Entscheidungen

1. **Zugriff nur über die Sitzung.** `GuestSession.content` gibt es nur, solange die Verbindung steht. Raster, Vollbild, Videoplayer (`GuestDataSource`) und Übertragungen lesen ausschließlich darüber, also über das gebundene Netz und TLS mit geprüftem Schlüssel. Beim Verlust wird die Verbindung geschlossen, offene Ströme eingeschlossen.
2. **Übertragungen** (`GuestTransfers` in `share:client`): je Richtung eine zur Zeit. Verbindung weg: zurück auf „wartet“, danach weiter. Uploads setzen beim Stand des Gastgebers fort (ADR 0026), Downloads schreiben mit `Range` in dieselbe ausstehende Kopie weiter. Eine Auswahl gilt nur für den Space, für den sie getroffen wurde: Führt ein neuer Scan in einen anderen, wird sie abgebrochen. Nach einem Ende des Prozesses ist die Warteschlange weg: Die Auswahl und das WLAN-Passwort werden nicht gespeichert.
3. **Hochladen** nur aus der Fotoauswahl des Systems (Photo Picker, keine Medien-Berechtigung). Der Standort wird wie beim Upload der App vom Gastgeber entfernt. Geht das nicht, lehnt er ab und der Gast kann ausdrücklich „Mit Standort senden“.
4. **Herunterladen** nach `Pictures/Emberlight/<Space>` über denselben `MediaStoreExportSink` wie die Übernahme des Gastgebers: ausstehend, bis die Datei vollständig ist. Was in der Galerie liegt, ist je Space und Medium vermerkt (`emberlight.guest-downloads`) und kommt nicht doppelt. Die Medienliste nennt dafür zusätzlich den Dateinamen (`name`).
5. **Zwischenspeicher** (`cacheDir/guest-space`, nie in Sicherungen): Vorschauen und angesehene Fotos. Videos werden gestreamt, nicht gespeichert. Verworfen beim Verlassen, Entfernen, Ende und beim nächsten Start der App.
6. **Vordergrunddienst** `GuestService`, Typ `connectedDevice` (ohne Zeitlimit, `dataSync` hätte eines), nur solange der Gast im Space ist (auch während der Rückkehr). Leise Meldung mit „Verlassen“. CPU- und WLAN-Sperre nur bei stehender Verbindung: Während der Rückkehr ist nichts zu übertragen, und bei verschwundenem Gastgeber bliebe das Handy sonst wach. `START_NOT_STICKY`: Ohne Prozess gibt es keine WLAN-Verbindung zu halten. Verweigert Android den Start aus dem Hintergrund, folgt er beim nächsten Vordergrund.
7. **Nachfragen:** bei sichtbarer Gast-Ansicht alle 5 s, sonst alle 10 s. Das ersetzt Nummer 6 aus ADR 0032: So erfährt der Gast das Ende auch bei verdeckter Ansicht, und der Gastgeber sieht, wer noch da ist. Das Verdecken selbst löst nichts aus, Medien werden dabei nur übertragen, wenn der Gast es vorher angestoßen hat.
8. **Anwesenheit beim Gastgeber:** Ein Gast ohne Anfrage seit 30 s steht in der Teilnehmerliste als „Gerade nicht verbunden“, etwa nach „Verlassen“ ohne Verbindung. Er bleibt Teilnehmer, bis der Gastgeber ihn entfernt.
9. **Verlängern während der Trennung:** Nach dem zuletzt bekannten Ende sperrt der Zugang das Gastgeben nicht mehr, bleibt aber sieben Tage gemerkt. Ein neuer Scan führt ohne Zulassung zurück, sofern der Gastgeber ihn noch kennt. Ist der Gast getrennt und das bekannte Ende vorbei, meldet er „Der Space ist beendet“.
10. **Eigene Uploads zurückziehen:** Bei „von dir“ kann der Gast ein Medium aus dem Space entfernen, im Vollbild und in der Mehrfachauswahl, nach Rückfrage. Der Gastgeber lässt das nur für eigene Medien zu (`DELETE /media/{id}`, sonst `403`). Bereits heruntergeladene Kopien bleiben.

## Berechtigungen und Abhängigkeiten

Keine neuen Abhängigkeiten. Im Manifest von `feature:space` stehen `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS` und `WAKE_LOCK`; die App hatte sie schon durch `share:server`. Die Meldungs-Berechtigung wird beim Betreten des Space einmal erfragt.

## Folgen

- Hält der Gastgeber pausiert, zeigt der Gast die Rückkehr. Nach einem neuen Hotspot braucht es den neuen Code.
- Die Warteschlange überlebt das Ende des Prozesses nicht. Eine unfertige Kopie bleibt unsichtbar und wird beim nächsten Aufenthalt entfernt (ab Android 11), sonst räumt Android sie auf.
- Wachsender Akkuverbrauch des Gasts, solange er im Space ist.

## Nachtrag 30.12.2026: Grenzen gegenüber dem Gastgeber

- Der Gast schreibt je Vorschau höchstens 4 MB, je Original und Download höchstens die gemeldete Größe, und die nur bis 50 MB je Foto und 2 GB je Video. Darüber bricht die Übertragung ab, die Teildatei wird verworfen.
- Die Medienliste führt jede Kennung nur einmal. Eine Seite ohne Neues beendet das Blättern.
- Meldungen mit Space-Namen (Gast und Gastgeber) sind vertraulich und haben eine neutrale öffentliche Fassung. Sie wirkt, wenn das Gerät vertrauliche Inhalte auf dem Sperrbildschirm verbirgt.
- Offen: Der Zwischenspeicher der Vorschauen hat keine Gesamtgrenze über alle Medien.

## Nachtrag 30.12.2026: Benachrichtigungs-Frage

Der Gast wird ab Android 13 höchstens einmal von selbst nach Benachrichtigungen gefragt. Der Vermerk liegt dauerhaft im
selben Speicher wie beim Gastgeber (`SetupStore`), eine Frage des Gastgebers zählt also mit. Beitritt und Übertragungen
laufen ohne die Erlaubnis.

## Nachtrag 31.12.2026: Standort beim Gast

Ersetzt in Entscheidung 3 die Sätze zum Standort: Der Gast entfernt ihn schon vor dem Senden, der Gastgeber prüft weiterhin. Lässt er sich nicht entfernen, wird nichts gesendet, bis der Gast „Mit Standort senden“ wählt. Einzelheiten in [ADR 0015](0015-entfernung-von-standortdaten.md), Nachtrag „Bereinigung schon auf dem Gerät des Gastes“.

## Nachtrag 02.01.2027: Pausenhinweis beim Gast

Messung (01.01.2027): Ein Honor mit Android 16 hielt die App als Gast im Dauertest ohne Kabel bei dunklem Display nach rund 8 Minuten an, insgesamt etwa 15 Minuten. Der Vordergrunddienst lief. Der Gast merkte davon nichts, seine Übertragungen standen still. Für den Gastgeber gibt es Banner und Einrichtungshinweise (ADR 0017, ADR 0012), für den Gast fehlten sie.

- **Erkennen:** `GuestSession.stay()` misst jedes Warten zwischen zwei Nachfragen mit `elapsedMillis` (`SystemClock.elapsedRealtime` auf dem Gerät, läuft im Ruhezustand weiter). Ist das Warten um mehr als `GuestTiming.pauseThresholdMillis` (60 s) länger als geplant (5 s offen, 10 s verdeckt), gilt die App als angehalten. Gemessen wird nur das Warten. Eine langsame Antwort und ein WLAN-Abbruch zählen nicht, denn sie verlängern die Anfrage, nicht das Warten. Ein WLAN-Abbruch beendet `stay()` ohnehin, die nächste Wartezeit beginnt erst nach der Rückkehr.
- **Zeigen:** `GuestSpaceUi.pauseNotice` bleibt gesetzt, bis der Gast die Karte schließt (`closePauseNotice`). Ein neues Anhalten zeigt sie wieder. Ein neuer Beitritt und das Verlassen setzen sie zurück. Die Karte nutzt `OemSettingsLauncher` und `oemTextRes` aus der Einrichtung des Gastgebers.
- **Grenzen:** Der Zustand liegt im Speicher der Sitzung. Beendet Android den Prozess, erscheint die Karte beim nächsten Öffnen nicht. Eine Pause, die genau während einer Anfrage geschieht, wird nicht erkannt, weil sie von einer langsamen Antwort nicht zu unterscheiden ist.
- **Offen am Gerät:** siehe [Testkatalog](../TESTKATALOG-M3.md), Abschnitt 28.
