# ADR 0021: Ende, Aufbewahrung, Erinnerung und Löschen

Status: Angenommen, 21.10.2026 (Paket 3.6b). Umgesetzt mit den Abweichungen unten. Paket 3.6c (automatisches Löschen, Status `DELETED`, Vorlage) ist im Nachtrag am Ende beschrieben und umgesetzt, Gerätetest offen. Die Aussagen „folgen in 3.6c“ und „fehlen noch“ in den Abschnitten zu 3.6b gelten für den Stand von 3.6b.

## Kontext

Nach dem Ende bleiben die Medien eines Space für eine gewählte Frist im Space-Speicher (KONZEPT, Abschnitt „Ende und Nachhalten“). Der Gastgeber muss die Frist jederzeit ändern können, eine Erinnerung vor Fristende bekommen und die Medien vorher löschen können, ohne dass ein Versehen sie wegnimmt. Die Erinnerung ist eine Benachrichtigung mit Aktionen. Paket 3.6b liefert die Grundlage dafür: das Schema, die Regeln, die gemeinsame Löschung und die Oberfläche. Paket 3.6c baut die automatische Löschung darauf.

## Entscheidungen

### Frist

- **Speicherung.** `space.retention_until` ist nur gesetzt, wenn der Gastgeber die Frist geändert hat. Ohne Änderung gilt Ende plus Frist (`retention_days`). Die Migration 7 → 8 ist additiv, bestehende Spaces behalten ihre Frist.
- **Änderung zählt ab jetzt.** Eine neue Frist von „1 Woche“ heißt eine Woche ab dem Zeitpunkt der Änderung (Auslegung zu Paket 3.6b). Die Alternative, ab dem Ende zu zählen, hätte eine Verkürzung auf „1 Tag“ nach drei Tagen sofort fällig gemacht. Das Datum in der Liste passt damit zur gewählten Dauer.
- **Dauer.** 0 Tage heißt „sofort“. Eigene Dauern liegen zwischen 1 und 90 Tagen. `RetentionRules.isValidDays` prüft das in der Domäne, nicht im Formular.
- **„1 Tag länger aufbewahren“** setzt die Frist auf das spätere von Fristende und jetzt, plus einen Tag. Die Aktion löscht nichts.
- **Nur beendete Spaces** haben eine Frist. Ein laufender Space und ein Space, der gerade gelöscht wird, lassen sich nicht ändern (`RetentionChange.NotChangeable`).

### Erinnerung

- Ab zwei Tagen Frist: 24 h vor dem Ende der Frist.
- Kürzere Fristen (ein Tag, eigene Dauern unter zwei Tagen): nach der Hälfte der Frist, spätestens 1 h vor dem Ende der Frist, nie vor dem Ende des Space (`RetentionRules.reminderAfterEndAt`).
- „Sofort löschen“: zusammen mit der Vorwarnung zehn Minuten vor dem Ende des Space. Endete der Space früher, sofort. Der Text ist „Aufbewahrung: sofort löschen – sichere jetzt, was du behalten möchtest“. Der Benachrichtigungstyp ist eigen, die Vorwarnung aus ADR 0017 bleibt unverändert.
- **Je geplantem Zeitpunkt höchstens einmal.** `space.retention_reminded_for` merkt den gesendeten Zeitpunkt. Eine Änderung der Frist plant neu, dabei wird der Merker geleert.
- **Planung.** `RetentionReminderPlanner` ist frei von Android-Typen. Ein inexakter Wecker (`AlarmManager.setAndAllowWhileIdle`, ohne Play Services) weckt den Empfänger zum nächsten Zeitpunkt. Der Start der App setzt unterbrochene Löschungen fort und holt verpasste Erinnerungen nach. Das deckt einen Neustart des Geräts ab, weil der Wecker dabei verloren geht.
- **Ohne Berechtigung** bleibt die Erinnerung offen, ihr Merker wird nicht gesetzt. Das Detail und die Liste zeigen den Hinweis „Erinnerungen sind aus“. Sobald die Berechtigung da ist, kommt die Erinnerung beim nächsten Start oder Wecker.
- WorkManager wurde nicht eingeführt. Ein Wecker reicht, und eine neue Abhängigkeit war nicht nötig.

### Benachrichtigung und Aktionen

- Eigener Kanal „Aufbewahrung“ (`space_retention`). Eine Meldung je Space, eine neue ersetzt die alte.
- Aktionen nach dem Ende: „Ansehen“ (öffnet das Detail), „1 Tag länger aufbewahren“ (Broadcast an `RetentionReceiver`, ohne Löschung), „Jetzt löschen“ (öffnet das Detail mit geöffneter Bestätigung über `retention_purge/<id>`). Löschen erfolgt nie direkt aus der Benachrichtigung.
- Vor dem Ende eines „Sofort löschen“-Space gibt es nur „Ansehen“. Eine Verlängerung ist vor dem Ende nicht möglich, weil die Frist erst mit dem Ende beginnt.

### Löschen

- **Eine Funktion für 3.6b und 3.6c**: `SpacePurge.purge`. Sie löscht nur beendete Spaces. „Jetzt löschen“ in der App verlangt eine Bestätigung (Designentscheidung (a)).
- **Reihenfolge, damit Abbruch nichts verliert:**
  1. Merkmal `purging` setzen (der Space ist dann nicht mehr änderbar und wird als „wird gelöscht“ angezeigt).
  2. Vault des Space freigeben (`SpaceVaults.forget`), damit keine Vorschau nach dem Löschen schreibt.
  3. Speicher des Space entfernen (Titelbild, Medien, Vorschauen, Verzeichnis). Idempotent.
  4. In einer Transaktion: Medien, Teilnehmer, Pausen, Space-Eintrag.
- Bricht der Prozess dazwischen ab, bleibt der Space mit `purging` stehen. `resumeAll` setzt ihn beim nächsten Start fort. Ein Space ohne Eintrag gilt als gelöscht.
- **Einladung.** Der Schlüssel im Android-Keystore (ADR 0018) ist für alle Spaces gemeinsam. Mit dem Space-Eintrag verschwindet das verschlüsselte Geheimnis.

### Medienraster

- Die Aufbewahrungsansicht zeigt das Medienraster aus 3.5c (`HostMediaSection`) nur lesend. Entfernen und Übernehmen gibt es hier nicht. „In Galerie übernehmen“ kommt erst mit 3.7.

## Abweichungen und offene Punkte

- **Löschung und Vorschau-Worker.** Der Worker einer geöffneten Vault läuft im Prozess weiter. `SpaceVaults.forget` ruft darum `retire()` auf der Vault: Der Worker wird abgebrochen, und das Merkmal „zurückgezogen“ wird unter dem Commit-Lock gesetzt. Danach schreibt die Vault keine Vorschau mehr. Vor dem Rendern, vor dem Übernehmen und während `purging` wird nichts geschrieben. Eine Teildatei wird in jedem Fall entfernt. Ein Test prüft den Fall „Löschung startet, während der Worker rendert“. Offen: Öffnet während der Löschung jemand eine neue Vault für denselben Space, hat sie eine eigene Sperre und eigenen Worker. Das ist im Code nicht ausgeschlossen. Ein Restrisiko bleibt bis zur Prüfung am Gerät.
- **Löschen bei Abbruch im Dateisystem.** Ein Fehler beim Entfernen einer Datei lässt den Space mit `purging` stehen. Die Oberfläche zeigt „Die Löschung ist unterbrochen“, der nächste Start setzt fort. Ein Test prüft den Abbruch nach dem Merkmal, nicht jeden einzelnen Dateischritt.
- **Frist ändern während einer Drehung.** Der Dialog hält seine Auswahl über `rememberSaveable`. Die Dauer startet bei der heutigen Restfrist, gerundet auf volle Tage.
- **Gerätetest offen.** Die Erinnerung, die Aktionen und der Wecker nach einem Neustart sind nur mit Robolectric geprüft. Der Testkatalog Abschnitt 10 (Punkte 10.16 bis 10.29) listet den Gerätetest.
- **Goldens.** Telefon de und en für Aufbewahrungsansicht, Frist ändern, Jetzt löschen und die Liste. Ein großes Display ist nicht eigens aufgenommen. Die Liste auf dem Tablet zeigt dieselbe Karte wie auf dem Telefon.
- **Liste: Status.** Die Karte zeigte bisher für jeden Space den Status „Entwurf“. Das ist mit 3.6b auf den tatsächlichen Status umgestellt. Das ist eine Korrektur über den Auftrag hinaus, sie ist nötig, damit das Löschdatum bei beendeten Spaces verständlich ist.

## Konsequenzen

- `share:space` bekommt den Unterordner `retention` mit reinen Regeln, Planung, Repository und Löschung. Die Regeln sind ohne Android testbar.
- `feature:space` bekommt den Unterordner `retention` für Wecker, Empfänger, Benachrichtigung und Routen. Der Empfänger ist im Manifest des Moduls eingetragen und nicht exportiert.
- Die Datenbankversion ist 8. Die Migration `MIGRATION_7_8` hat einen eigenen Test.
- 3.6c nutzt `SpacePurge` für die automatische Löschung nach Fristende. Der Status `DELETED` und der Listeneintrag fehlen noch.

## Nachtrag Paket 3.6c (21.10.2026): automatisches Löschen, Status `DELETED`, Vorlage

Status: umgesetzt in 3.6c, Gerätetest offen (Testkatalog Abschnitt 10, Punkte 10.30 bis 10.38). Mit diesem Nachtrag sind die offenen Punkte oben erledigt, soweit sie den Prozess betreffen.

### Automatisches Löschen

- **Fällig ist ein Space**, der beendet ist, nicht gerade gelöscht wird und dessen Aufbewahrung zu jetzt abgelaufen ist (`RetentionRules.effectiveUntil` ≤ jetzt). Die Planung (`RetentionReminderPlanner.plan`) liefert dafür `purgeDue`. Bei „Sofort löschen“ fällt die Löschung auf das Ende.
- **Vorrang vor der Erinnerung.** `RetentionReminders.checkNow` löscht zuerst, dann plant es die Erinnerungen. Ein Space, dessen Löschung fällig ist, bekommt keine Erinnerung mehr. Der Planner überspringt ihn ebenfalls.
- **Auslöser.** (1) Start der App (`startupCatchUp`, mit Fortsetzen unterbrochener Löschungen). (2) Jede Anzeige der Liste (`SpacesListViewModel`). (3) Der Wecker: Der nächste Zeitpunkt ist jetzt auch das Ende der Aufbewahrung. (4) Ein WorkManager-Lauf `RetentionWorker` (`work-runtime-ktx` 2.12.0, ohne Play Services), stündlich, `ExistingPeriodicWorkPolicy.KEEP`. Eingeplant wird er einmal je Prozessstart in `EmberlightApplication.onCreate`. Die Application liefert auch die WorkManager-Konfiguration (`Configuration.Provider`). WorkManager verlangt mindestens 15 Minuten, das System kann den Lauf verschieben. Der Wecker bleibt das engere Sicherheitsnetz.
- **Serialisierung.** `checkNow` läuft unter einer Sperre. Wecker, Lauf, Start und Liste können sich nicht überlappen und damit keine Erinnerung doppelt senden.
- **Fehler.** Scheitert eine Löschung, bleibt ihr Merkmal `purging` gesetzt. Die übrigen Löschungen laufen weiter. Der nächste Auslöser setzt die Löschung fort. Der Fehler wird nicht protokolliert (bekannte Schwäche, kein Logging im Projekt).

### Status `DELETED` mit Listeneintrag

- **Abschluss der Löschung** (`SpacePurge.purge`): Merkmal `purging` gesetzt, Vault freigegeben, Medien und Vorschauen entfernt (`SpaceStorage.deleteAllButCovers`), dann in einer Transaktion Medien, Teilnehmer, Pausen und der Übergang nach `DELETED` (`SpaceDao.markDeleted`). Der Übergang setzt `deleted_at`, löscht Frist, Erinnerungsmerker, Einladung (Hash, Zeitstempel, verschlüsseltes Geheimnis) und Port und setzt `purging` zurück.
- **Titelbild bleibt.** Der Eintrag zeigt es. Name, Farbe und Einstellungen bleiben ebenfalls.
- **Schema 9 → 10.** Additiv: `space.deleted_at` (INTEGER, `NULL`). Migration `MIGRATION_9_10` (nach dem Hotfix mit `MIGRATION_8_9`), Test `SpacesDatabaseMigrationToVersionTenTest` (Kette 8 → 10).
- **Aus Liste entfernen** (`SpacePurge.remove`). Nur für `DELETED` und ohne `purging`. Erst die Zeile (Transaktion), dann das Verzeichnis inklusive Titelbild. Bricht es dazwischen ab, bleibt ein verwaistes Verzeichnis zurück. Das räumt `OrphanSpaceDirectories` beim ersten Zugriff je Prozess weg (ADR 0016).
- **Keine Bearbeitung und kein Start** bei `ENDED` und `DELETED`. Das war schon so, die Oberfläche zeigt nur noch „Als Vorlage für neuen Space“ und „Aus Liste entfernen“.

### Uploads und Vault

- **Uploads** (`SpaceVault.ingest`) prüfen zu Beginn `purging` und `DELETED`. Dann antworten sie mit `RejectReason.SpaceDeleting`. Der Server übersetzt das in `410` mit `space_closed`, wie nach dem Ende (ADR 0014). Der Gastgeber-Upload zeigt „Der Space wird gelöscht. Uploads werden nicht mehr angenommen.“.
- **Keine neue Vault** (`SpaceVaults`). `vaultOf` liefert `null`, `vaultFor` wirft `SpaceNotOpenableException`, wenn der Space `purging` ist oder `DELETED`. Die Prüfung läuft unter der Sperre der Vault-Registrierung, also gleichzeitig mit dem Öffnen. Damit öffnet sich nach dem Löschen im Prozess keine zweite Vault mehr. Das Restrisiko „Vault-Doppelung“ aus Paket 3.6b ist für den Prozess geschlossen, nicht für einen zweiten Prozess (es gibt keinen, die App läuft in einem Prozess).

### Vorlage für einen neuen Space

- **Aufruf.** Im Detail eines beendeten oder gelöschten Space: „Als Vorlage für neuen Space“. Das öffnet das Formular über `SpaceEditRoute(template = …)`.
- **Übernommen:** Name, Farbe, Aufbewahrung, Laufzeit-Regel und Speicherlimit. Das Titelbild kopiert die Formularlogik über `storeCover` in den neuen Entwurf, mit Standort-Entfernung wie bei jedem Titelbild. Medien und Teilnehmer nicht.
- **Neu geprüft:** Ein festes Ende, das nicht in der Zukunft und nicht höchstens 30 Tage entfernt liegt, wird auf die Voreinstellung (ein Tag) gesetzt. Ein Speicherlimit über der Obergrenze des Geräts wird wie bei einem neuen Space gewählt (`SpaceForm.forNewSpace`). Beide Fälle zeigt das Formular als Hinweis (`TemplateNote`). Die Prüfung beim Speichern bleibt unverändert.
- **Logik** in `feature:space` (`form/SpaceTemplate`), ohne Android. Ein Test für jede Grenze, für gelöschte und beendete Spaces.
- **Der Original-Space** bleibt unverändert. Die Vorlage legt nichts an, bevor gespeichert wird.

### Abweichungen und Auslegungen

1. **Sofort löschen** löscht zum Ende, nicht erst zur Erinnerung. Die Erinnerung kommt weiterhin zehn Minuten vorher. Dann ist das Löschen „sofort“ gemeint.
2. **Nachlauf während „Sofort löschen“.** Die Löschung fällt auf das Ende. Im Nachlauf (60 s) antwortet der Server ohne Medien mit `410`. Ob die Vault während des Nachlaufs schon geschlossen ist, ist am Gerät zu prüfen (Testkatalog 10.37).
3. **Port.** Der Eintrag `DELETED` hat keinen Port mehr. Ein gelöschter Space startet nie wieder.
4. **Erinnerung und Löschung zum selben Zeitpunkt.** Die Löschung gewinnt, die Erinnerung entfällt. Eine Erinnerung für einen bereits gelöschten Space geht nicht mehr raus.

### Offen

- **Gerätetest** (Testkatalog 10.30 bis 10.38): Liste, Entfernen, Vorlage, Upload während der Löschung, Wecker und Lauf bei ausgeschalteter App, Doze.
- **WorkManager und Doze.** Ob der stündliche Lauf im Akkubetrieb zuverlässig greift, ist am Gerät zu beobachten. Der Wecker ist das Sicherheitsnetz, und der Start der App holt alles nach.
- **Fehler bei der automatischen Löschung** werden wiederholt und protokolliert (`EmberlightRetention`, siehe Nachtrag 3.6d). Eine Anzeige für die Nutzerin bzw. den Nutzer fehlt weiterhin.

## Nachtrag 3.6d: Löschen während des Nachlaufs, Protokoll (21.10.2026)

**Befund (vor dem Nachtrag).**
1. **Uploads im Strom.** `SpaceVault.ingest` prüfte `purging` nur am Anfang. Ein Upload, der vor dem Ende begann und während des 60-s-Nachlaufs noch Bytes empfing, konnte nach der Löschung in `commit` die Teildatei in den Space-Ordner verschieben und einen Medieneintrag anlegen. Die Löschung war da schon durch.
2. **Vorschauen.** `previewPath` legt den Ordner `previews/` bei Bedarf neu an. Ein Schreiben nach der Löschung war durch `writable()` verhindert, aber nur für den Vorschau-Worker, nicht für den Upload-Pfad.
3. **Vault im Nachlauf.** Der Server hält seine Vault bis zum Ende des Nachlaufs. `forgetVault` gibt sie frei (`retire`), danach schreibt sie keine Vorschau mehr. Für Uploads gab es keine vergleichbare Sperre.
4. **Gescheiterte Löschungen.** `RetentionRepository.purgeDue` nahm nur Spaces aus der Planung, die nicht `purging` sind. Eine gescheiterte Löschung blieb damit bis zum nächsten Start der App liegen, obwohl der stündliche Lauf sie fortsetzen soll.

**Lösung.**
- `SpaceVault.closedForUploads()` = Vault per `retire` geschlossen oder Space `purging`/`DELETED`. Die Prüfung läuft am Anfang, direkt nach dem Strom und erneut unter dem Commit-Lock. Dort gibt es `RejectReason.SpaceDeleting`, und die Teildatei wird verworfen.
- Die Reihenfolge der Löschung bleibt: Merkmal `purging` setzen, dann `forgetVault` (`retire`, wartet auf den Commit-Lock), dann Dateien. Ein Commit läuft also entweder vollständig vor der Löschung oder gar nicht.
- `purgeDue` setzt gescheiterte Löschungen (`purging`) zuerst fort, danach die fälligen.
- Ein Fehler bei `resumePurges` hält die übrigen Spaces nicht mehr auf.

**Protokoll.** `RetentionLog` schreibt mit `Log.w` unter `EmberlightRetention`: Space-Kennung, Klassenname der Ausnahme und der Versuch seit Prozessstart. Keine Fehlermeldung, keine Namen, keine Pfade. Der Versuch zählt nur im Speicher und beginnt beim Neustart neu, eine Persistenz dafür gibt es nicht.

**Absicherung.**
- `UploadAcrossPurgeTest` (share:space): Ein Upload steht mitten im Strom, die Löschung läuft ab, danach ist das Ergebnis `SpaceDeleting`. Es bleibt keine Datei im Space-Ordner und kein Medieneintrag. Zweiter Fall: `retire` allein verhindert die Übernahme.
- `RetentionFailureLogTest` (share:space): Protokoll je Versuch ohne Fehlermeldung, Zähler beginnt nach einem Erfolg neu, gescheiterte Löschung wird im nächsten Lauf fortgesetzt.

**Restrisiko.** Stürzt der Prozess mitten im Upload nach der Löschung ab, kann eine Teildatei `tmp-*.part` im Ordner des gelöschten Space liegen. Für gelöschte Spaces öffnet sich keine Vault mehr, `recover` läuft also nicht. Die Bereinigung beim Start für `DELETED` ist offen. Der Umfang ist eine Teildatei eines Uploads. (Stand: mit Nachtrag 3.6d-2 umgesetzt.)

## Nachtrag 3.6d-2 (21.10.2026): Teildatei nach Absturz beseitigen

**Befund.** Im Ordner eines `DELETED`-Space konnte nach einem Absturz mitten im Upload eine `tmp-*.part` zurückbleiben. Für `DELETED` öffnet sich keine Vault, und `recover` läuft nicht. Der Rest blieb liegen, bis der Space aus der Liste entfernt wurde.

**Lösung.**
- **Start.** `SpacePurge.resumeAll` räumt vor dem Fortsetzen unterbrochener Löschungen den Ordner jedes `DELETED`-Space auf (`SpacesDatabase`-Abfrage `allDeleted`). Der App-Start ruft das über `RetentionReminders.startupCatchUp` auf.
- **Nach der Löschung.** `SpacePurge.purge` räumt nach dem Übergang nach `DELETED` ebenfalls auf. Damit ist eine Teildatei aus einem Upload, der während der Löschung noch im Strom lag, spätestens beim nächsten Start weg.
- **Was bleibt.** `SpaceCoverStore.clearLeftovers` ruft `deleteAllButCovers` auf: Alles außer den `cover-`-Dateien geht weg. Der Eintrag (Name, Farbe, Titelbild, Status `DELETED`) bleibt unverändert. Fehlt der Ordner, wird nichts angelegt. Ein Fehler beim Aufräumen wird protokolliert (`EmberlightRetention`, `leftoversFailed`, nur Kennung und Ausnahmeklasse) und hält den Start nicht auf.
- **Kein neues Schema.** Die Datenbankversion bleibt 10. Die Abfrage `allDeleted` ist eine reine Lesefrage.

**Absicherung.** `SpacePurgeTest`: Eine Teildatei `tmp-*.part` ist beim Start weg, das Titelbild und der Eintrag bleiben (Status, Name, Farbe). Ein `DELETED`-Space ohne Ordner bekommt beim Start keinen Ordner.

**Restrisiko verbleibend.** Die Teildatei bleibt bis zum nächsten Start der App liegen, falls der Absturz vorher geschah. Der Ordner eines gelöschten Space ist in dieser Zeit für Gäste nicht erreichbar, weil der Space keine Vault mehr öffnet und keine Uploads mehr annimmt (3.6c).

## Nachtrag 30.12.2026: Dateien, die während eines Zugriffs verschwinden

Im Gerätetest (Integration 7) stürzte die Gastgeber-App ab, als ein Gast eigene Medien entfernte: Die Medienansicht
suchte eine Vorschau, die zwischen Prüfung und Auflösen des Pfads gelöscht wurde. Regel seitdem: Im Space-Speicher gilt
eine Datei oder ein Ordner, der während eines Zugriffs verschwindet, als „nicht vorhanden“. Die Pfadprüfung bleibt
unverändert (vorhandene Ziele müssen im Space-Ordner liegen, Symlinks werden abgewiesen). Zusätzlich fängt die
Schnittstelle der Gastgeber-Ansicht (`HostMediaStore`) Lesefehler ab, damit eine einzelne Datei nie den Prozess und
damit den laufenden Space beendet.

Ergänzung: Auch das Öffnen des Speichers selbst verträgt einen gleichzeitig verschwindenden Space-Ordner (Titelbilder
werden auf dem Haupt-Thread aufgelöst). Entfernt der Gastgeber ein Medium oder einen Gast und das Löschen der Dateien
scheitert mit einer `IOException`, protokolliert `SpaceHostActions` nur die Art und meldet „nicht gefunden“, statt die
App zu beenden. Reste räumt `SpaceVault.recover` beim nächsten Start auf.

## Nachtrag 02.01.2027: Gelöscht heißt ganz weg

Status: umgesetzt, Gerätetest offen (Testkatalog Abschnitt 10, Punkte 10.48 bis 10.52). Dieser Nachtrag ersetzt die Abschnitte „Status `DELETED` mit Listeneintrag“ und „Aus Liste entfernen“ aus dem Nachtrag 3.6c. Die übrigen Nachträge gelten, soweit sie nicht widersprechen.

**Entscheidung des Nutzers.** Ein gelöschter Space bleibt nicht mehr als Eintrag „Gelöscht“ in der Liste. „Jetzt löschen“ und die automatische Löschung nach Fristende entfernen den Space ganz: Eintrag, Medien, Vorschauen, Teilnehmer, Einladung, Verzeichnis und Titelbild. Die Aktion „Aus Liste entfernen“ entfällt.

**Begründung.** Der Eintrag „Gelöscht“ hatte außer der Vorlage und dem Löschdatum keinen praktischen Nutzen. Nach dem Löschen lässt sich nichts mehr öffnen, weiterführen oder herunterladen, und das Löschdatum brauchte niemand. Die Vorlage gibt es weiter für beendete Spaces, die noch nicht gelöscht sind. In der Praxis blieben dadurch Dutzende leere Einträge stehen.

### Ablauf des Löschens

`SpacePurge.purge` (share/space, `retention/SpacePurge.kt`) in dieser Reihenfolge:

1. Merkmal `purging` setzen. Der Space ist dann als „Löschung unterbrochen“ erkennbar, falls der Vorgang abbricht.
2. Vault freigeben (`forgetVault`), Medien und Vorschauen entfernen (`SpaceCoverStore.deleteMediaOf`). Das Titelbild bleibt.
3. In einer Transaktion Medien, Teilnehmer, Pausen und Exporte löschen und den Übergang nach `DELETED` setzen (`SpaceDao.markDeleted`). `DELETED` ist nur noch ein kurzer Zwischenzustand. Die Abfragen für Liste und Detail lassen ihn aus (`SpacesDatabase`, `observeAll` und `observe`).
4. `discard`: erst das Verzeichnis samt Titelbild (`SpaceCoverStore.deleteSpace`), dann die Zeile (`SpaceDao.delete`).

Es gibt keinen Schemawechsel. Die Spalte `deleted_at` bleibt in der Datenbank, wird aber nicht mehr angezeigt.

### Abbruch an jeder Stelle

| Abbruch nach | Zustand beim nächsten Start | Was passiert |
|---|---|---|
| vor Schritt 1 | unverändert | nichts |
| Schritt 1 bis 2, Dateien noch da | `ENDED`, `purging` | `resumeAll` setzt fort; der Eintrag bleibt sichtbar mit „Löschung unterbrochen“ und „Erneut versuchen“ |
| Schritt 2, Medien schon weg | `ENDED`, `purging` | `resumeAll` setzt fort; Medienzeilen fallen mit der Transaktion |
| Schritt 3 (Transaktion) | atomar: entweder `ENDED`+`purging` oder `DELETED` | wie oben |
| Schritt 4, Verzeichnis weg, Zeile noch da | `DELETED` | `resumeAll` entfernt den Rest |
| Schritt 4, Zeile wird entfernt | fertig | — |

Ein Eintrag verschwindet nie aus der Liste, solange Medien im Space liegen. Die Liste zeigt `DELETED` nicht. Scheitert das Entfernen des Verzeichnisses nach dem Übergang, liegen nur noch Titelbild und Zwischenzustand vor, keine Medien. Der Eintrag ist dann aus der Liste verschwunden und wird beim nächsten Start ganz entfernt.

**Start.** `resumeAll` entfernt zuerst alle `DELETED`-Reste samt Verzeichnis (auch Altbestand aus v0.3.0-rc.2). Danach setzt es alle `purging`-Spaces fort. Beendete, nicht gelöschte Spaces mit Medien bleiben unberührt.

### Oberfläche

- Liste und Detail zeigen keinen Status „Gelöscht“, kein „Gelöscht am“ und keinen Eintrag „Aus Liste entfernen“. Texte, Dialoge und toter Code sind entfernt (`space_status_deleted`, `space_deleted_at`, `space_deleted_note`, `space_list_remove*`, `space_problem_remove_not_deleted`, `DetailProblem.REMOVE_NOT_DELETED`, `RemoveResult`, `SpacePurge.remove`, `SpaceCoverStore.clearLeftovers`).
- Ein beendeter Space mit `purging` zeigt im Detail „Löschung unterbrochen“ mit „Erneut versuchen“. Während des Vorgangs in diesem Prozess steht „Wird gerade gelöscht …“. Laufende Löschungen meldet `SpacePurge.runningIds`, im Speicher dieses Prozesses.
- Nach dem Löschen im Detail verlässt die Anzeige das Detail von selbst, sobald der Eintrag fehlt (`SpaceDetailScreen`, Effekt über `state.record == null`). Das gilt auch für eine offene Detailseite eines automatisch gelöschten Space und für einen Link auf einen entfernten Space. Beides führt zur Liste, ohne Absturz.
- Die Rückfrage sagt: „Die Fotos und Videos in „…“ werden endgültig gelöscht. Der Space verschwindet aus der Liste. In die Galerie übernommene Kopien bleiben.“ (de) bzw. „The photos and videos in “…” will be deleted permanently. The space disappears from the list. Copies already saved to your gallery stay.“ (en).
- „Als Vorlage für neuen Space“ bleibt für beendete, nicht gelöschte Spaces. Die Vorlage nimmt keinen gelöschten Space mehr an (`SpaceEditViewModel`).
- Ein Bestätigungshinweis nach dem Löschen entfällt. Die App hat dafür keinen Baustein; die Meldungsleiste ist für Fehler gedacht (`DetailProblem`).

### Randfälle

- Erinnerung, Wecker und WorkManager für entfernte Spaces: Die Planung liest nur `ENDED` und `ACTIVE`. Ein entfernter Space bekommt keine Erinnerung mehr.
- Laufende Übernahme (`exportGate`): Die Löschung wartet weiter auf die Übernahme, wie in 3.7 (ADR 0022).
- Gäste mit altem Zugang: Während des Nachlaufs antwortet der Server mit `410 space_closed` (ADR 0014). Danach läuft kein Server mehr, der Gast bekommt eine Verbindungsablehnung. Das entspricht dem Verhalten beendeter Spaces vor diesem Nachtrag.
- Exportierte Medien in der Galerie werden nie angefasst.

### Geänderte und entfallene Tests

Siehe Testkatalog, Abschnitt 10, Punkte 10.30 bis 10.32, 10.44 (entfallen) und 10.48 bis 10.52 (neu, offen). Die Goldens `SpaceRemoveDialog` und `SpacesDeletedList` (de und en) entfallen. Geändert hat sich nur `SpaceRetentionPurge` (de und en), wegen des neuen Dialogtexts.

## Nachtrag 02.01.2027 (2): Rest bleibt sichtbar, Löschdatum

Status: umgesetzt, Gerätetest offen (Testkatalog Abschnitt 28b). Dieser Nachtrag ändert den Abschnitt „Oberfläche“ des vorigen Nachtrags: Die Abfragen `SpaceDao.observeAll` und `SpaceDao.observe` lassen `DELETED` nicht mehr aus, solange die Zeile da ist. Ein Eintrag bleibt damit sichtbar, bis wirklich alles weg ist, auch wenn nur noch das Verzeichnis oder das Titelbild übrig ist.

**Nicht vollständig gelöscht.** Ein Eintrag mit `purging` oder im Zwischenzustand `DELETED`, dessen Löschung in diesem Prozess nicht läuft (`SpacePurge.runningIds`), zeigt:

- an der Karte in der Übersicht den Chip „Nicht vollständig gelöscht“ und direkt darunter den Knopf „Nochmal löschen“,
- in der Detailseite denselben Text und den Knopf.

Ein Tipp auf „Nochmal löschen“ startet `SpacePurge.purge` sofort, ohne Detailseite und ohne erneute Rückfrage, denn das Löschen wurde schon bestätigt (`SpacesListViewModel.retryDelete`). Während die Löschung läuft, gibt es keinen Chip. Der Knopf ist gesperrt und zeigt „Wird gelöscht …“.

Scheitert die erneute Löschung, bleibt der Eintrag mit Chip stehen. Der nächste Start (`resumeAll`) und jede Prüfung (`checkNow`) setzen die Löschung fort. Ist der Eintrag danach weg, ist er ganz weg.

`DELETED` läuft in `SpacePurge.purge` jetzt ebenfalls als laufende Löschung, also auch beim Entfernen des Verzeichnisses.

**Löschdatum.** Beendete Spaces zeigen auf der Karte und in den Einstellungen neben der Größe, wann sie gelöscht werden: „Wird heute gelöscht“, „Wird morgen gelöscht“ oder „Wird am 9. Januar gelöscht“. Das Jahr steht nur dabei, wenn es vom laufenden Jahr abweicht. Der Tag kommt aus derselben Rechnung wie das automatische Löschen (`RetentionRules.effectiveUntil`) in der Zeitzone des Geräts (`DeletionDay`, `deletionDay`). Eine Frist „ohne Ablauf“ gibt es nicht. Die Frist liegt zwischen 0 und 90 Tagen, deshalb entfällt die Variante „Bleibt, bis du ihn löschst“.

**Begründung.** Ein Rest darf nicht unsichtbar sein: Dann bleiben Medien im Speicher, ohne dass jemand sieht, dass der Space noch da ist. Der Hinweis steht deshalb am Eintrag selbst, nicht in einer eigenen Ansicht.


## Nachtrag 02.01.2027 (3): Review vor v0.4.0 (Löschen, Fristen, Übernahme)

Status: umgesetzt, Gerätetest offen (Testkatalog Abschnitt 30b). Ergänzt die Nachträge oben. Wo sie sich widersprechen, gilt dieser.

**Sofort löschen über das Detail.** Wählt man bei einem beendeten Space „Sofort löschen“, erscheint dieselbe Bestätigung wie bei „Jetzt löschen“. Erst nach dem Bestätigen wird gelöscht. Abbrechen lässt die alte Frist stehen (`SpaceDetailScreen`). Der Beenden-Dialog warnt bei einem Space mit „Sofort löschen“, dass das Beenden alle Medien sofort löscht.

**Abgelaufene Frist ohne Vorwarnung.** Eine Löschung erfolgt nur, wenn die Warnung zu dieser Frist gesendet ist oder „Sofort löschen“ ausdrücklich bestätigt wurde. Ist die Frist abgelaufen und wurde für sie keine Warnung ausgelöst (Handy aus, Uhr vorgesprungen, Start nach langer Pause), wird die Frist **einmal** auf jetzt plus einen Tag verlängert. Die Warnung zum neuen Ende wird gezeigt, bzw. als gesendet vermerkt, wenn Benachrichtigungen nicht erlaubt sind. Das neue Löschdatum steht im Detail und in der Liste. Der Vermerk `retention_reminded_for` ist dafür der einzige Zustand, kein Schemawechsel. Ein späterer Ablauf löscht, weil die Warnung vermerkt ist, auch nach Zeitsprüngen. Es gibt also kein wiederholtes Verlängern. Planung: `RetentionReminderPlanner.plan` liefert `extendDue`, `RetentionRepository.extendExpired` verlängert. Die Regel in einem Satz: Gelöscht wird nur nach gesendeter Warnung oder bestätigtem „Sofort“, sonst einmal um einen Tag verlängern und warnen.

**Keine Löschung, während eine Übernahme läuft.** Die automatische Löschung (Start, Lauf, Wecker, Liste, Änderung der Frist) wartet nicht auf die Übernahmesperre `SpaceExportGate`. Sie überspringt den Space (`PurgeResult.Busy`) bis zum nächsten Lauf und hält die übrigen Spaces nicht auf. Die Löschung aus dem Detail wartet weiter (`purge`). `SpaceExportGate.tryExclusive` ist dafür die nicht wartende Variante.

**Löschen und Prüfen sind vom Bildschirm entkoppelt.** `RetentionReminders` führt Löschen, Verlängern und Prüfen in einem prozessweiten Scope aus (Muster wie `GuestRuntime`). Der Aufrufer wartet nur auf das Ergebnis. Verlässt die Nutzerin bzw. der Nutzer die Ansicht, läuft die Löschung zu Ende.

**Uploads während der Löschung.** Der Strom eines Uploads prüft alle 16 Stücke, ob der Space gelöscht wird oder die Vault geschlossen ist. Dann bricht er ab und liest nicht weiter (`SpaceVault.writeBody`). Die Teildatei wird entfernt.

**Fertige Kopien.** Nach dem Sichtbarmachen einer Kopie in der Galerie wird sie nie mehr verworfen (`SpaceExporter.copyOne`, `GuestDownloads.commit`). Scheitert der Vermerk, wird das als Fehler gemeldet. Der Vermerk wird in `NonCancellable` nachgeholt.

**Gelöscht werden nur Entwürfe über den Speicher-Zugriff.** `SpaceRepository.delete` löscht nur `DRAFT`. Ein gespeicherter Space geht nur über die Aufbewahrung (ADR 0021).

**Nicht geändert.** Das Verzeichnis eines Space wird beim Öffnen des Speichers weiter angelegt (`SpaceStorage.init`). Das Anlegen hängt an Lese- und Schreibwegen (Titelbild, Vorschau, Temp). Eine Änderung dort könnte Gast-Uploads brechen. Folge: Ein leerer Ordner kann nach dem Löschen wieder entstehen, ohne Medien. Bleibt so.

**Nicht bestätigt.** Ein offenes Datei-Handle nach dem Löschen (Note 20, Android 10) ließ sich im Code nicht belegen. Vorschau-Renderer und Stückuploads schließen ihre Handles über `use` oder `finally`. Einzige nicht selbst geschlossene Stelle ist die Auslieferung über Ktor (`LocalFileContent`). Ein Gerätetest wäre nötig.

## Nachtrag 02.01.2027 (4): „Sofort löschen“ beim Beenden

Status: umgesetzt, Gerätetest offen (Testkatalog Abschnitt 30b). Ergänzt den Nachtrag (3). Wo sie sich widersprechen, gilt dieser.

**Befund (Integration 17, Xperia Android 14 und Note 20 Android 10).** Das Beenden mit bestätigtem „Sofort löschen“ setzte nur den
Status `ENDED`. Die Löschung lief erst mit dem nächsten Prüflauf `RetentionReminders.checkNow`. Nach dem Beenden startete niemand
einen Prüflauf. Der Space stand als „Wird heute gelöscht“, bis ein anderer Auslöser kam.

**Entscheidung.** Bestätigt die Nutzerin bzw. der Nutzer im Beenden-Dialog „Sofort löschen“ (Frist 0 Tage, ohne geänderte Frist),
löscht der Betrieb den Space direkt nach dem Ende: sobald Server und Hotspot aus sind. Der Nachlauf von 60 s bleibt, damit Gäste das
Ende wie bisher erfahren. Die Löschung folgt danach und läuft wie „Jetzt löschen“ (`SpacePurge.purgeSofortAfterEnd`).

**Weg der Bestätigung.**
- `SpaceRunningViewModel.end` gibt die Bestätigung nur weiter, wenn die Frist 0 Tage ist. Der Stopp-Intent trägt das Extra
  `EXTRA_PURGE_SOFORT`. Der Dienst ist nicht exportiert, also kann nur die App selbst diesen Stopp mit Löschung senden.
- `RunCommand.Stop(USER, purgeSofort = true)` merkt den Space im Betrieb (`SpaceRunner.sofortPurge`). Gemeldet wird er über
  `RunHost.purgeSofort` erst dann: nach dem Nachlauf (`finishClosing`), bei einer Pause direkt nach dem Stopp des Servers, bei einem
  unterbrochenen Space ohne Server direkt nach dem Ende. Ein Abbruch des Nachlaufs durch den Dienst (`DESTROYED`) meldet ebenfalls.
- Die Löschung läuft im Prozess (`SpacePurge.launchSofortAfterEnd`, eigener Prozess-Scope). Sie hängt nicht an der Ansicht und nicht am
  Dienst. Die Bedingung (beendet, Frist 0, keine geänderte Frist) wird unter der Sperre der Löschung erneut geprüft.
- Oberfläche und Dienst teilen sich eine Instanz (`SpacePurge.shared`). Eine Sperre serialisiert Löschungen je Instanz, damit zwei
  Läufe nie denselben Space gleichzeitig räumen.

**Während des Nachlaufs.** Der Prüflauf `checkNow` löscht dann nichts. Er plant nach dem Nachlauf erneut (Wecker), damit der Fall
„Ablauf ohne Bestätigung“ nach dem Nachlauf trotzdem gelöscht wird.

**Wege, auf denen ein Space endet (Stand nach diesem Nachtrag).**

| Weg | Frist | Verhalten |
|---|---|---|
| Beenden im Dialog, bestätigt | 0 Tage, keine Änderung | `ENDED`, Nachlauf 60 s, dann direkt gelöscht (neu) |
| Beenden im Dialog, bestätigt | 1 bis 90 Tage | unverändert: `ENDED`, Löschung nach Frist |
| Beenden im Dialog, bei Unterbrechung ohne Server | 0 Tage | Ende, sofort gelöscht (neu) |
| Frist läuft ab, Server läuft | 0 Tage | `ENDED`, Vorwarnung zehn Minuten vor dem Ende, Nachlauf; Löschung durch den Wecker nach dem Nachlauf (Prüflauf ist im Nachlauf gesperrt, der Wecker plant erneut) |
| Frist läuft ab, kein Server | 0 Tage | wie oben ohne Nachlauf, Löschung durch den Wecker |
| Frist abgelaufen ohne Vorwarnung | beliebig | einmal um einen Tag verlängert und gewarnt (Nachtrag 3), keine Löschung |
| Benachrichtigung „Ansehen“ | beliebig | nur Detail öffnen, kein Ende |
| Benachrichtigung „1 Tag länger“ | beliebig | Frist verlängern, nichts löschen |
| Benachrichtigung „Jetzt löschen“ | nach Ende | öffnet die Bestätigung im Detail, Löschung nur nach dem Bestätigen |
| Hotspot fällt aus | beliebig | Space bleibt aktiv, Pause, kein Ende, keine Löschung |
| App-Abbruch oder Prozess-Tod (`DESTROYED`) | beliebig | Space bleibt aktiv, kein Ende, keine Löschung; der nächste Start setzt ihn fort |
| Neustart des Handys | beliebig | wie App-Abbruch: aktiv, kein Ende, keine Löschung |
| Unterbrechung ohne Server, Gastgeber beendet nicht | 0 Tage | Ende erst durch Bestätigung oder Fristende |

**Was unverändert bleibt.** Die Löschung ohne Bestätigung folgt nur nach gesendeter Warnung oder bestätigtem „Sofort“ (Nachtrag 3).
Scheitert eine Löschung, bleibt der Space `purging`. Die Liste zeigt „Nicht vollständig gelöscht“ mit „Nochmal löschen“.

**Tests.** `SpacePurgeTest` (Sofort mit Medien, Frist größer null, geänderte Frist, laufender Space, Abbruch mitten in der Löschung),
`SpaceRunnerTest` (Sofort erst nach dem Nachlauf, ohne Bestätigung nichts, Abbruch im Nachlauf, unterbrochener Space, `DESTROYED`).
