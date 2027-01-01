# 0032: Beitritt als Gast (Paket 3a)

Stand: 29.12.2026. Baut auf [ADR 0023](0023-qr-format-v2.md), [ADR 0029](0029-tls-fuer-die-gast-app.md) und [ADR 0031](0031-zulassen.md) auf. Gerätetests offen ([Testkatalog](../TESTKATALOG-M3.md), Abschnitt 22). Die Medienansicht des Gasts folgt in Paket 3b.

## Entscheidungen

1. **Ein Code.** Der Gastgeber zeigt nur `#e2=`. WLAN-Code, Name und Passwort zum Abtippen und der Link zum Teilen entfallen. Der Server-Teil des Browser-Wegs bleibt bis Paket 4. Ein Code entsteht nur, wenn die TLS-Front läuft. Er bleibt gleich, solange sich sein Inhalt nicht ändert, und entsteht neu nach jedem Hotspot-Start und nach „Einladung erneuern“.
2. **Kamera:** CameraX (`camera-core`, `-camera2`, `-lifecycle`, `-view`) liefert Bilder, ZXing `core` (schon vorhanden) liest sie. Verworfen: ML Kit (Play Services), Camera2 von Hand (viel Code für Drehung, Fokus und Geräteeigenheiten), `zxing-android-embedded` (veraltete Camera-API). Die Berechtigung `CAMERA` kommt erst beim Scannen, `uses-feature` ist nicht verlangt. Bilder werden nur im Speicher gelesen.
3. **Sitzung als Zustandsmaschine** (`GuestSession` in `share:client`, ohne Android). Das WLAN ist eine Schnittstelle (`GuestWifi`), die App setzt sie mit `WifiNetworkSpecifier` um. Kein `bindProcessToNetwork`: Nur die Verbindungen zum Gastgeber laufen über das Netz. Nach `onLost` sperrt die Sitzung das Netz, bevor sie abbricht.
4. **Verschlüsselung:** Übergang: Android 10 zuerst WPA3, ab 11 zuerst WPA2. Unbekannt: zuerst WPA2. Die andere Art erst nach Fehlschlag und auf „Erneut versuchen“. Zeitlimit 60 s.
5. **Rückkehr:** Die alte Anfrage wird gelöst, eine neue gestellt, sobald das WLAN an und die App im Vordergrund ist (nach 1 s). Ab Android 11 bis zu vier Versuche (1, 5, 15, 30 s), auf Android 10 genau einer, weil jeder einen Dialog zeigt. Nachtrag 30.12.2026 (Gerätetest): Ein zugelassener Gast gibt ab Android 11 danach nicht auf, sondern fragt nach 1, 2 und sechsmal 5 Minuten erneut, nur bei App im Vordergrund und mit derselben Verschlüsselung. „Erneut versuchen“ und die Rückkehr in den Vordergrund beenden die Pause. Nach höchstens acht weiteren Anfragen (33 Minuten Pause) ist Schluss. Die Ursache, warum das Xperia (Android 14) nach WLAN-Verlust in vier Versuchen nicht zurückkam, ist offen. `GuestTrace` hält die Zeitpunkte für den nächsten Gerätetest fest.
6. **Nachfragen nur bei sichtbarer Gast-Ansicht** (alle 5 s). So erfährt der Gast von Entfernen und Ende, und die Galerie löst nichts aus. Geändert mit [ADR 0033](0033-space-des-gasts.md), Nummer 7: auch verdeckt wird selten nachgefragt.
7. **Gastgeber oder Gast** entscheidet allein `DeviceRole` in `share:server`. Jeder Start eines Laufs (Oberfläche, Dienst per Intent) und jeder Beitritt prüfen und belegen unter derselben Sperre. Gast ist das Handy, solange ein Beitritt läuft oder ein Zugang gespeichert ist. Gastgeber, solange der Betrieb nicht ruht, ein Start wartet oder ein Space aktiv ist (auch pausiert, unterbrochen). Nichts wird selbsttätig beendet.
8. **Gespeichert** wird nur in der Einstellungsdatei `emberlight.guest`: Fingerabdruck, Space-Kennung, Space-Name, Ende, Token (mit eigenem Keystore-Schlüssel verschlüsselt) und der eigene Name. Nie Netzname, Passwort oder Einladungsgeheimnis. Deshalb braucht die Rückkehr nach dem Ende der App einen neuen Scan, aber keine neue Zulassung. Der Zugang fällt beim Verlassen, Entfernen, Ende und 5 Minuten nach dem Ablauf weg. Keine Room-Änderung.
9. **„Space voll“:** `POST /join/status` meldet zusätzlich `full: true`, solange das letzte „Zulassen“ am vollen Space scheiterte. Die Anfrage bleibt offen.

## Debug-Einstieg

`DebugGuestReceiver` (nur `src/devtools`, verlangt `DUMP`): `DEBUG_HOST_INVITE` liefert den Inhalt des Codes, `DEBUG_GUEST_SCAN` mit Extra `link` nimmt ihn an wie die Kamera, `DEBUG_GUEST_STATUS` liefert den Zustand. Nie im Release (`checkReleaseManifest`).

## Folgen

- Die APK wächst um CameraX.
- Ein Gast mit gespeichertem Zugang kann keinen eigenen Space starten, bis er „Verlassen“ antippt oder der fremde Space abgelaufen ist.
- Ohne Vordergrunddienst beendet Android die Verbindung, wenn es den Prozess beendet. Paket 3b bringt den Dienst für Uploads.
- Ändert sich das Ende durch Verlängern, während der Gast nicht verbunden ist, verfällt sein Zugang zum alten Ende und er braucht eine neue Zulassung.
- Endet der Space, während die Gast-Ansicht nicht sichtbar ist, meldet der Gast beim nächsten Blick eine verlorene Verbindung statt „beendet“.

## Nachtrag 30.12.2026: Berechtigungen nicht wiederholt erfragen

Im Gerätetest kam die Kamera-Frage nach „Abbrechen“ erneut, weil der Stand „schon gefragt“ in der Scanner-Ansicht lag
und mit jedem Seitenwechsel verloren ging. Er gehört jetzt zum geöffneten Beitritts-Bildschirm: höchstens eine
automatische Frage je Öffnen, danach der Hinweis mit „Kamera erlauben“ und, nach einer Ablehnung, „Einstellungen
öffnen“.

## Nachtrag 31.12.2026: Vordergrund bei mehreren Activities

Der Vordergrund hing am letzten Start- oder Stopp-Aufruf. Startet eine neue Activity, bevor die alte stoppt (CLEAR_TASK,
zweite Instanz), blieb der Gast auf „Hintergrund“ und kam nach WLAN-Verlust nicht zurück. Maßgeblich ist jetzt, ob
mindestens eine Activity gestartet ist; ein Konfigurationswechsel zählt nicht als Verlassen. `MainActivity` ist außerdem
`singleTop`: Ein erneuter Start legt keine zweite Instanz über die vorhandene. Teilen-Intents nimmt die App nicht an.

## Nachtrag 31.12.2026: Suchzeit und Reihenfolge der Verschlüsselung

Gemessen mit Gast auf Android 10 (Note 20) und Gastgeber auf Android 14: Das Netz erscheint im Systemdialog meist nach
rund 16 s, vereinzelt erst nach 30 s oder später. Android beendet seine Suche nach rund 30 s und bietet im Dialog eine
neue an (AOSP, Android 10 bis 16). Mit 60 s brach die App oft mitten in der zweiten Suche ab, und der Dialog meldete
eine abgebrochene Anfrage.

Damit gilt, abweichend von Nummer 4:

- **Zwei Zeitlimits.** Beitritt und „Erneut versuchen“ warten 120 s (`wifiTimeoutMillis`), jede Anfrage der Rückkehr
  nach einem Verbindungsverlust weiter 60 s (`returnTimeoutMillis`). „Abbrechen“ wirkt jederzeit sofort.
- **Übergang (WPA2/WPA3), Gast mit WPA3:** Der erste erneute Versuch behält die Art, erst der nächste nimmt die andere,
  dann von vorn (Android 10: WPA3, WPA3, WPA2; ab 11: WPA2, WPA2, WPA3). Vorher führte ein reiner Zeitablauf sofort zur
  anderen Art, mit der das Netz im Test nie gefunden wurde (eine Beobachtung).
- **Unbekannt:** unverändert abwechselnd. Unbekannt meldet immer ein Gastgeber auf Android 10, ab 11 nur ein Verfahren,
  das weder WPA2, WPA3 noch der Übergang ist. Die gemessene Einladung (Gastgeber Android 14) trug den Übergang.
- **Hinweistext:** nennt die Suchdauer, „Verbinden“, sobald das Netz erscheint, und die neue Suche im Android-Fenster,
  ohne die Beschriftung des Knopfes, die je Hersteller und Sprache abweicht.

## Nachtrag 01.01.2027: Rückkehr auf Android 10 mit 120 s

Das Android-Fenster zum Verbinden bleibt nach einem WLAN-Verlust offen, bis jemand tippt. Mit 60 s gab die App auf, während das Fenster noch auf einen Tipp wartete (Geräterunde 13-3 am 01.01.2027, Note 20, Android 10: Netzeintrag nach rund 14 s, `onAvailable` 18,3 s nach der Anfrage. Das ist ein einziger Lauf; bei sofortigem neuem Versuch war der Eintrag gleich da). Deshalb gilt ab Android 10 für die Rückkehr `wifiTimeoutMillis` (120 s wie beim Beitritt). Ab Android 11 bleibt `returnTimeoutMillis` (60 s). Nummer 5 gilt für Android 10 damit nicht mehr.

Abhängigkeiten geprüft: Der Gastgeber zeigt einen Gast nach 30 s als abwesend, entfernt ihn aber nicht (`LiveAuthorizer.absent` färbt nur die Anzeige). Der Gast bleibt in der Wartezeit zugelassen und im Dienst. Teilstände eines Uploads verfallen erst nach 24 Stunden (`ChunkedUploads`), die Aufräumung löscht sie nicht nach Minuten. Der Gast-Dienst hat keine eigene 60-s-Grenze.

Die Texte: Auf Android 10 sagt die Rückkehr, dass Android gleich ein Fenster zeigt und man dort das angezeigte Netz antippt, dann „Verbinden“. Nach einem Fehlschlag sagt sie, das Android-Fenster zu schließen, falls es noch offen ist, und dann „Erneut versuchen“ zu tippen. Ab Android 11 bleiben die Texte unverändert.
