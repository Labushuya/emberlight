# 0035: Einstellungen mit Speicher-Übersicht und Aufräumen der Reste (Paket 3)

Stand: 01.01.2027. Anlass: Der Nutzer will sehen, wie viel Speicher emberlight belegt, und Reste aus früherer Nutzung in der App selbst löschen können. Gerätetests offen ([Testkatalog](../TESTKATALOG-M3.md), Abschnitt „Speicher-Übersicht“).

## Entscheidungen

1. **Einstieg.** Der Punkt „Einstellungen“ steht im Überlaufmenü der Galerie über „Über & Lizenzen“. Er ist auch ohne Foto-Berechtigung erreichbar, weil die Leiste unabhängig von ihr gezeigt wird. Der Reiter Spaces hat keine eigene Leiste mit Menü, dort entfällt ein zweiter Punkt.
2. **Ort.** Die Seite liegt im Modul `feature:space` (Paket `settings`). Die Belegung der Spaces, der Gast-Zustand und die Übernahme kommen dort ohnehin her, und der Rückfragebaustein `ConfirmDialogProperties` ist dort `internal`. Die Galerie hängt weiterhin nicht von Space ab, sie bekommt nur einen Rückruf.
3. **Abschnitt „Speicher“.** Die Belegung der App über `StorageStatsManager` für die eigene App, ohne Berechtigung. „Daten (ohne Cache)“ ist `dataBytes` minus `cacheBytes`, weil Android den Cache in `dataBytes` mitzählt. „Gesamt“ ist App plus Daten mit Cache, ohne Doppelzählung. Die Werte werden beim Zurückkehren auf die Seite neu berechnet und nicht im Main-Thread gelesen. Fehler zeigen eine eigene Zeile mit Wiederholen-Knopf. Ein Knopf öffnet die App-Info von Android.
4. **Abschnitt „Beendete Spaces“.** Jeder beendete, noch nicht gelöschte Space steht einzeln mit Name und Belegung (Summe aus Original, Vorschau und Ansicht), größte zuerst. Das Antippen führt auf die vorhandene Detailseite, dort liegt das endgültige Löschen mit Rückfrage. Es gibt keinen zweiten Löschweg. Ein laufender Space steht als eigene Zeile ohne Weg zum Löschen. Ohne beendete Spaces steht ein Satz.
5. **Abschnitt „Reste aufräumen“.** Zwischenkopien (`guest-upload`), Vorschauen und Originale des Gast-Zugangs (`guest-space`) und übrig gebliebene Auswahldateien (`noBackupFilesDir/space-export`) werden als eine Zeile mit Anzahl und Größe gezeigt. „Aufräumen“ fragt über `ConfirmDialogProperties` nach. Der Dialog schließt nicht beim Tipp daneben.
   - **Gelöscht wird nur Bekanntes:** `<id>.preview|original` und `part<zahl>.tmp` in `guest-space`, `upload<zahl>.tmp` in `guest-upload`, Auswahldateien laut [ADR 0022](0022-uebernahme-in-die-galerie.md) in `space-export`. Nur reguläre Dateien, keine symbolischen Links, keine Unterordner.
   - **Gesperrt** bei laufender Gast-Sitzung (`GuestState.busy`), laufender Übertragung (`GuestTransfers`, Status wartend oder läuft) oder laufender Übernahme (WorkManager). Die Sperre gilt beim Anzeigen und erneut direkt vor dem Löschen. Der Grund steht in der Oberfläche.
   - Nach dem Löschen wird neu gezählt. Teilfehler werden mit Zahl gemeldet.
   - Medien der Spaces liegen in einem anderen Ordner und sind hier nicht erreichbar.
6. **Hinweis.** Übernommene Fotos und Videos liegen in der Galerie und zählen nicht zum App-Speicher. Dafür gibt es keinen Zähler, keine neue Berechtigung und keine neue Abhängigkeit.

## Ursache: Auswahldateien blieben liegen

[ADR 0022](0022-uebernahme-in-die-galerie.md) und der Kommentar von `SpaceExportQueue.enqueue` sagten, eine Auswahl, die auf einen laufenden Auftrag trifft, werde sofort entfernt. Das Verhalten war anders: Bei `ExistingWorkPolicy.KEEP` blieb die neue Datei liegen, und ein Abbruch vor dem Start entfernte nie die Datei, weil `doWork` nie lief. Beides ist behoben.

- Einreihen prüft unter einem Schloss, ob schon ein Auftrag wartet oder läuft. Dann wird nichts geschrieben und nichts eingereiht.
- Jede Auswahldatei trägt eine Markierung mit ihrem Namen. Abbrechen entfernt die Datei eines nie gestarteten Auftrags. Der Lauf eines laufenden Auftrags räumt selbst auf.
- Reste sind nur Dateien, zu denen kein wartender, laufender oder blockierter Auftrag gehört. Das Schloss gilt für Einreihen, Abbrechen und Aufräumen.

## Folgen

- Eine Gast-Sitzung oder Übertragung blockiert das Aufräumen. Ein Zugriff während eines Ladevorgangs ist damit ausgeschlossen, bis zur letzten Prüfung vor dem Löschen.
- Gelöscht werden nur Dateien, die die App selbst ablegt. Was ein Nutzer in die Ordner legt, bleibt unangetastet.
- Die Zahlen für „App“ und „Daten“ hängen von Android ab. Die Nachprüfung gegen die App-Info erfolgt auf Android 10 und 14 am Gerät.

## Nachtrag 02.01.2027: Löschdatum und Aufräumen nur mit Resten

- **Beendete Spaces** zeigen neben der Größe das Löschdatum („Wird heute gelöscht“, „Wird morgen gelöscht“, „Wird am … gelöscht“). Die Frist ist dieselbe wie beim automatischen Löschen (siehe [ADR 0021](0021-ende-aufbewahrung-und-loeschen.md), Nachtrag 02.01.2027 Teil 2).
- **Reste aufräumen:** Der Knopf „Aufräumen“ erscheint nur, wenn es Reste gibt. Ohne Reste steht nur „Hier gibt es nichts aufzuräumen.“. Vorher stand der Knopf deaktiviert daneben, was wie ein Fehler wirkte.
- **Überschrift „Spaces“** statt „Beendete Spaces“: Die Liste nennt auch den laufenden Space (zuerst, mit Status und Größe), darunter die beendeten mit Löschdatum. Ohne Spaces steht „Hier liegen keine Spaces.“.
- **Sperrgrund** (Gast, Übertragung, Übernahme) erscheint nur, wenn es Reste gibt. Ohne Reste steht nur „Hier gibt es nichts aufzuräumen.“.
- **Nach „Beenden“** öffnet die Ansicht das Detail des beendeten Space (Löschdatum, „In Galerie übernehmen“, „Jetzt löschen“), statt der Ansicht des laufenden Space ohne diese Aktionen. Der laufende Space fliegt aus dem Stapel.

## Nachtrag 02.01.2027: Review vor v0.4.0

- Die Sperre wird vor jeder Datei erneut geprüft (`LeftoverCleaner.clean`). Entsteht sie mitten im Lauf, hört das Aufräumen dort auf. Bereits gelöschte Dateien bleiben gelöscht, das Ergebnis meldet `Blocked`.
