# Messbericht Meilenstein 4: Hotspot, mobile Daten und Gast-Beitritt

> **Hinweis (31.12.2026):** Messungen zum Browser-Gast sind historisch, ersetzt durch [ADR 0034](adr/0034-nur-noch-die-app.md). Gäste brauchen die App. Die Browser-Abschnitte bleiben als Messprotokoll stehen.

Paket 4.0 (Netlab-Prototyp und Messung), Messung am 26. und 27.12.2026 bis in die Nacht zum 28.12.2026. Messung mit dem Honor als Partner in der Nacht zum 29.12.2026 (Abschnitt 8). Maßstab sind die Messpunkte M1 bis M9 aus [KONZEPT-M4.md](KONZEPT-M4.md), Abschnitt 13. Die Schwellen sind noch nicht vom Nutzer bestätigt.

Kennzeichnung: **gemessen** (aus Protokollen), **gelesen** (Quelltext), **vermutet** (nicht belegt). Jede Zahl nennt die Zahl der Versuche.

## tl;dr

- **Host und Gast über den Hotspot funktioniert (gemessen, Note 20 und Xperia, beide Richtungen):** Beitritt über den normalen Android-Dialog je 10 von 10 neu und 10 von 10 erneut, Median rund 4,5 s. Das gilt für den ersten Hotspot nach App-Start.
- **Dauerbetrieb (gemessen):** Xperia als Gastgeber 90 Minuten mit 180 von 180 Uploads, Note 20 als Gastgeber 30 Minuten mit 60 von 60. Die Testinstrumentierung hielt den Prozess am Leben (Abschnitt 6).
- **Mobile Daten beim Gastgeber (gemessen, nur Honor):** WLAN aus, Daten an, 5 von 5 Läufen zu je 5 Minuten ohne Unterbrechung.
- **Zweiter Hotspot unsichtbar:** Ursache ist ein Fehler in Android bis einschließlich Version 10 (gelesen und gemessen, Abschnitt 4). Die Korrektur in Netlab ist **nachgewiesen** (28.12.2026).
- **Alte Beitrittsquoten sind ungültig** (Abschnitt 7).
- **Honor als Gastgeber trägt den Kernfall (gemessen, 29.12.2026, Abschnitt 8):** 30 Minuten mit zwei Gästen, WLAN aus, mobile Daten an, 120 von 120 Zugriffen je Gast und 120 von 120 HTTPS-Anfragen über Mobilfunk. 10 Minuten mit gesperrtem Gerät: 40 von 40.
- **Browser-Gast mit mobilen Daten (gemessen, nur Honor, Abschnitt 8.4):** Die Gäste-Seite lud nicht, mit ausgeschalteten mobilen Daten lud sie.
- **Nur lokal (gemessen, Honor, 29.12.2026, Abschnitt 9):** 220 MB hoch und 220 MB herunter im Hotspot und im vorhandenen WLAN, **0 Byte** der App über Mobilfunk. Kein Listener auf der Mobilfunk-Schnittstelle.
- **Offen:** M5, M7, Browser-Gast über den Weg eines Nutzers (QR-Code mit der Kamera, Netz in den Einstellungen gewählt).

## 1. Geräte und Methode

| Gerät | Android (Angabe des Nutzers) | Mobilfunk | Gemessene Rollen |
|---|---|---|---|
| Honor Magic V2 | 16 | SIM mit mobilen Daten | Gastgeber allein, frühe Beitrittsläufe |
| Sony Xperia 1 IV | 14 | SIM deaktiviert | Gastgeber und Gast |
| Samsung Galaxy Note 20 Ultra | 10 | keine SIM | Gastgeber und Gast |

- Netlab (`tools/netlab`), gesteuert von einem Testautomaten (UiAutomator, adb). Er liegt im Pull Request #79 und ist nicht gemerged.
- Beitritt: die Netlab-Oberfläche mit `WifiNetworkSpecifier` und dem normalen Android-Dialog. Auf Android 10 wählt Netlab bei WPA2/WPA3-Übergangsnetzen selbst WPA3 (gelesen).
- Keine Netznamen, Passwörter, Adressen, Kennungen oder Pfade im Bericht. Messdaten liegen nicht im Repo.

## 2. Ergebnisse je Messpunkt

| Punkt | Status | Befund |
|---|---|---|
| M1 Hotspot, mobile Daten, WLAN gleichzeitig | erfüllt auf dem Honor | 30 Minuten mit zwei Gästen (Abschnitt 8.1). Andere Geräte mit SIM nicht gemessen. |
| M2 Gast-App, mobile Daten parallel | erfüllt auf dem Honor | Netlab-Gast mit mobilem Internet parallel (Abschnitt 8.2). |
| M3 Browser-Gast | teilweise | Testseite lädt (Xperia 3 von 3, Note 20 1 von 1). Kein Upload, kein iPhone, keine mobilen Daten. |
| M4 Gästezahl | teilweise | zwei Gäste gleichzeitig (Abschnitte 8.1 und 8.3), Grenze unbekannt |
| M5 VPN-Apps | offen | nicht gemessen |
| M6 Gerätematrix | teilweise | Android 10, 14, 16. Es fehlen 8/9, 11, 12/13, 17. |
| M7 Browser-Grenze | offen | nicht gemessen |
| M8 Lange Laufzeit | teilweise | 90 Minuten (Xperia). 2 Stunden mit Akku-Ausnahme fehlen. |
| M9 Ende und Netzwechsel | teilweise | Verlustanzeige nach 1 bis 9 s |

## 3. Gemessen

### 3.1 Beitritt über den Android-Dialog

Jeweils erster Hotspot nach App-Start.

| Gastgeber → Gast | Neu | Erneut (gleicher Hotspot) | Median Verbindungszeit |
|---|---|---|---|
| Note 20 → Xperia | 10 von 10 | 10 von 10 | 4,5 s / 4,8 s |
| Xperia → Note 20 | 10 von 10 | 10 von 10 | 4,5 s / 4,5 s |

- **Android 10 als Gast mit WPA3** auf Übergangsnetzen: über den öffentlichen Weg `setWpa3Passphrase` belegt. Dass WPA2 dort nicht geht, stammt nur aus Testwegen mit versteckten Schnittstellen.
- **Liegengebliebenes Netzwahlfenster:** Ein offenes Fenster aus einem früheren Versuch blockierte spätere Anfragen am Note 20 (Zeitlimit, „keine Geräte“). Erneutes Suchen im Fenster half in 3 von 3 Versuchen.
- **Einzelne Ablehnung:** Ein Beitritt scheiterte während des Verbindens, die direkt folgende Wiederholung klappte. In einem weiteren Versuch steht `ASSOC-REJECT status_code=1` im Protokoll, dort verband Android innerhalb derselben Anfrage doch noch. Ursache offen.

### 3.2 Gastgeber Honor ohne Gäste (HTTPS-Probe alle 10 s)

| WLAN | Mobile Daten | Läufe | Befund |
|---|---|---|---|
| aus | an | 5 × 5 min | ohne Unterbrechung |
| an | an | 3 × 5 min | ohne Unterbrechung |
| an | aus | 3 × 2 min | ohne Unterbrechung |
| aus | aus | 2 × 1 min | Hotspot startet und endet (2 von 2) |

Der dritte Lauf ohne WLAN und Daten fehlt, weil sich das Gerät sperrte. **Vermutet:** Offline-Gerätesperre der Google Play-Dienste.

### 3.3 Messmatrix Note 20 und Xperia

| Fall | Ergebnis |
|---|---|
| Gastgeber-WLAN an | 7 von 7 |
| Gastgeber-WLAN aus, Note 20 | 3 von 3 |
| Gastgeber-WLAN nach dem Ende | Xperia kommt zurück (4 von 4, rund 2 s), Note 20 bleibt verbunden (3 von 3) |
| Gastgeber 5 Minuten im Hintergrund | 20 von 20 Uploads |
| Gast im Hintergrund | 2 von 2 |
| „Zurück“ beim Gastgeber | schließt den Gastgeber und beendet den Hotspot (beide Richtungen) |
| Browser-Gast (Testseite) | Xperia 3 von 3, Note 20 1 von 1 nach der Warnung „kein HTTPS“ |

Die Browser-Ergebnisse des Xperia sind an Bildschirmfotos abgelesen: Die Seite war geladen, ein Chrome-Hinweisfenster lag darüber. Frühere Browser-Läufe blieben ohne geladene Seite (vermutet: Bedienung durch den Automaten).

### 3.4 Korrekturen in Netlab, am Gerät belegt

| Befund | Nach der Korrektur |
|---|---|
| Xperia als Gastgeber bei WLAN aus: 0 von 6 | 5 von 5 |
| Verbindungsverlust nicht sichtbar | Anzeige nach 1 bis 9 s |
| Gast mit WLAN aus | Hinweis 2 von 2 |
| „Zurück“ beendet ohne Nachfrage | Rückfrage 4 von 4 |
| Abbrechen während der Anfrage | funktioniert mit Einschränkung: Der Knopf liegt hinter dem Systemfenster |

### 3.5 Dauertests (alle 30 s ein Upload von 10 MB)

| Gastgeber → Gast | Dauer | Uploads | Median, Spanne | Weiteres |
|---|---|---|---|---|
| Xperia → Note 20 | 90 min | 180 von 180 | 795 ms, maximal 1924 ms | 2,4 GHz Kanal 6, maximal 29 °C (Gastgeber) und 36,1 °C (Gast) |
| Note 20 → Xperia | 30 min | 60 von 60 | 913 ms, 765 bis 1643 ms | Hotspot in 123 von 123 Proben aktiv, maximal 31,5 °C |

- Beim Note-20-Lauf war Netlab die ersten 20 Minuten im Vordergrund (40 von 40 Uploads), die letzten 10 Minuten nicht (20 von 20).
- Ein früherer Lauf mit dem Note 20 brach ab, weil der Gast nicht mehr per adb erreichbar war. 15 Uploads gelangen lückenlos, danach folgten Fehlschläge, weil der Abbruch den Gastgeber beendet hatte.
- Die von Android gemeldete Linkrate beim Note-20-Lauf passt nicht zum Durchsatz und wird nicht verwendet.

### 3.6 Frühere Messungen, weiter gültig

- **Kernfall (Honor, WLAN aus, mobile Daten an, 5 Minuten):** Netzstatus „Internet“ in 30 von 30 Proben.
- **WLAN neben dem Hotspot:** Honor 18 von 19 Sitzungen, Note 20 46 von 47, Xperia 0 von 26. Die Ausnahmen bei Honor und Note 20 hatten WLAN bewusst aus.
- **Verschlüsselung des Hotspots:** Note 20 WPA2-PSK, Honor und Xperia WPA2/WPA3-Übergang.

## 4. Zweiter Hotspot unsichtbar (Android bis 10)

**Gemessen:** Am Note 20 war nach dem ersten Hotspot eines Prozesses der nächste nicht sichtbar (0 von 8 in der Matrix), obwohl die App ihn für aktiv hielt. Mit reinem Android-Aufruf ohne Netlab ließ sich der Fehler an- und abschalten: Mit erzwungener Speicherbereinigung waren Start 2 und 3 unsichtbar, mit gehaltenen alten Referenzen waren in 2 Folgen zu je 3 Starts alle sichtbar.

**Gelesen** (AOSP, `frameworks/base`, `wifi/java/android/net/wifi/WifiManager.java`, Klasse `LocalOnlyHotspotReservation`):

| Version | Tag | `close()` / `finalize()` | Schutz vor zweitem `close()` |
|---|---|---|---|
| 8.0 | `android-8.0.0_r1` | Zeile 2350 / 2360 | fehlt |
| 8.1 | `android-8.1.0_r1` | Zeile 2413 / 2423 | fehlt |
| 9 | `android-9.0.0_r1` | Zeile 2551 / 2561 | fehlt |
| 10 | `android-10.0.0_r1` | Zeile 3222 / 3232 | fehlt |
| 11 | `android-11.0.0_r1` | Zeile 3859 / 3876 | vorhanden (`mClosed`, Zeile 3826) |

`finalize()` ruft immer `close()`, und `close()` ruft `stopLocalOnlyHotspot()`. Bis Android 10 beendet deshalb eine alte, schon geschlossene Reservierung den neuen Hotspot desselben Prozesses, sobald die Speicherbereinigung sie erfasst. Ab Android 11 wirkt `close()` je Reservierung nur einmal. Eine nie geschlossene Reservierung beendet den Hotspot auch dort beim Bereinigen.

**Gegenmaßnahme:** jede Reservierung prozessweit halten und die Schnittstelle selbst überwachen, statt sich auf `onStopped` zu verlassen. Verspätet eintreffende Reservierungen zählen dazu.

**Korrektur in Netlab nachgewiesen (gemessen, 28.12.2026, Note 20 mit Android 10 als Gastgeber):**

- 2 Folgen zu je 5 Starts im selben Prozess: 10 von 10 sichtbar, verbunden, Upload ok.
- Späte Speicherbereinigung etwa 30 s nach dem zweiten Start: Mit rohem Android-Aufruf ohne Halten war der Hotspot 3 von 3 Mal weg, mit Halten 3 von 3 Mal weiter sichtbar. Der Fehler beendet auf Android 10 also auch einen **laufenden** Hotspot.
- Gegenrichtung mit dem Xperia als Gastgeber: 3 von 3.
- Zusammen 13 Beitritte, 0 abgelehnt.

Einschränkung: Verglichen wurde mit dem rohen Android-Aufruf, nicht mit der alten App-Version.

## 5. Offene Messungen

Die früher offenen Punkte zum Honor, zu zwei Gästen, zum parallelen Mobilfunk am Gast und zum Bildschirm aus sind in Abschnitt 8 gemessen. Offen:

- Browser-Gast mit mobilen Daten über den Weg eines Nutzers (Netz in den WLAN-Einstellungen gewählt, Systemfrage bejaht)
- iPhone (M3, M7), VPN (M5), 2 Stunden (M8), mehr als zwei Gäste (M4)
- Akkubetrieb ohne Ladekabel

## 6. Grenzen der Aussagekraft

- **Dauertests:** Die Testinstrumentierung hält den Prozess bevorzugt am Leben. Dass ein Foreground-Service unnötig wäre, ist damit **nicht** belegt. Gemessen wurde nur der erste Hotspot eines Prozesses.
- **Handeingriff:** Der Nutzer bediente das Note 20 in der Nacht kurz von Hand. Der Zeitpunkt ist nicht aufgezeichnet. Im 30-Minuten-Lauf war Netlab in allen Proben (Abstand rund 15 s) bis zum geplanten Wechsel in den Hintergrund vorn. Welche App danach vorn war, ist nicht aufgezeichnet. Die Uploads liefen lückenlos.
- **Stichprobe:** drei Geräte, je Fall wenige Versuche, ein Gast.
- **Testcode-Stand:** Netlab und Automat änderten sich während der Messung.
- **Android-Versionen:** Angabe des Nutzers, nicht protokolliert.

## 7. Ungültige und ersetzte Ergebnisse

Die früheren Quoten zum Beitritt über den Systemdialog (3 von 25, 0 von 25) sind **ungültig**: Fehler des Testautomaten und ein hängengebliebenes Netzwahlfenster aus einem früheren Versuch. Es gilt Abschnitt 3.1. Die frühere Zuordnungsmatrix über versteckte Systemschnittstellen ist damit ebenfalls ersetzt.

## 8. Messung mit dem Honor (28./29.12.2026)

Alles **gemessen**, sofern nicht anders gekennzeichnet. Geräte: Honor Magic V2 (Android 16, zugeklappt, SIM mit mobilen Daten), Galaxy Note 20 Ultra, Xperia 1 IV, alle am USB-Kabel. App: Debug-Build von `main` (`f0fe494`). Gäste-Zugriffe auf die App ohne Testinstrumentierung im Gastgeber-Prozess. Netlab: Stand aus PR #79 (enthält den Code von PR #76). Gäste wurden per adb bzw. Automat ins WLAN gebracht, kein QR-Code wurde mit einer Kamera gescannt. Testbilder im Browser erzeugt.

### 8.1 emberlight, Honor als Gastgeber

- **Berechtigung:** Ablehnen zeigt „Abgelehnt“ und sperrt „Space starten“, Erlauben und Start gehen.
- **QR-Codes:** WLAN-QR und Einladungs-QR aus dem Bildschirmfoto gelesen, WLAN-Daten gleich der Anzeige.
- **Beitritt im Browser:** Note 20 und Xperia mit Upload, Download und gleicher Prüfsumme.
- **Fünf Starts im selben Prozess:** 5 von 5, je ein Gast mit Seitenaufruf.
- **Kernfall, 30 Minuten** (WLAN aus, mobile Daten an, Note 20 und Xperia gleichzeitig, je ein Seitenaufruf alle 15 s, parallel am Honor eine HTTPS-Anfrage alle 15 s über die Mobilfunk-Schnittstelle):

| Phase (je 10 min) | Note 20 | Xperia | Mobilfunk |
|---|---|---|---|
| App vorn | 40 von 40 | 40 von 40 | 40 von 40 |
| nach „Zurück“ | 40 von 40 | 40 von 40 | 40 von 40 |
| Hintergrund | 40 von 40 | 40 von 40 | 40 von 40 |

  Dazu 6 von 6 Uploads mit Download und gleicher Prüfsumme an den Phasengrenzen. Antwortzeit der HTTPS-Anfrage im Median 0,19 s, höchstens 0,26 s. Höchstens 32 °C.
- **WLAN und mobile Daten umschalten:** je aus und wieder an, der Hotspot blieb an, der Gast erreichte den Space in jeder der fünf Proben (3 von 3 Aufrufe). Bei WLAN aus erschien der Hinweis zum eigenen WLAN.
- **App-Prozess beendet, dann „Space beenden“** (PR #86): Der Space zeigt „unterbrochen“, „Space beenden“ beendet ihn, Hotspot und Dienst sind aus.
- **Bildschirm aus, Gerät gesperrt, 10 Minuten:** 40 von 40 Zugriffen, gesperrt in 40 von 40 Proben.
- **Ende:** Hotspot und Dienst laufen nach „Beenden“ noch für den Nachlauf und sind danach aus.

### 8.2 Netlab, Honor als Gast und als Gastgeber

Je Paarung 5 neue Beitritte (jeweils neuer Hotspot) und 3 erneute, jeder mit Upload. Zeit: Verbindungszeit laut Netlab, Median.

| Gastgeber → Gast | Neu | Erneut | Zeit neu / erneut |
|---|---|---|---|
| Note 20 → Honor | 5 von 5 | 3 von 3 | 28,4 s / 1,9 s |
| Xperia → Honor | 5 von 5 | 3 von 3 | 26,0 s / 1,1 s |
| Honor → Note 20 | 5 von 5 | 3 von 3 | 18,3 s / 18,1 s |
| Honor → Xperia | 5 von 5 | 3 von 3 | 5,0 s / 4,8 s |

- **Mobiles Internet am Honor als Gast:** lief parallel. Netlab-Proben während der Verbindung: Mobilfunk 33 von 33 und 31 von 31, Standardnetz blieb Mobilfunk.
- **Lange erste Verbindung:** Beim Honor als Gast erschien das Zielnetz im Android-Dialog erst nach rund 25 s. Ein Zeitlimit von 30 s wäre dafür knapp.
- **Testkatalog aus PR #76, am Honor:** Start ohne WLAN (13.20), Gast ohne WLAN (13.21), Rückfrage bei „Zurück“ (13.22), zweiter Hotspot ohne Neustart (13.23): wie erwartet.

### 8.3 Zwei Gäste gleichzeitig (Netlab, je 5 Minuten)

| Gastgeber | Gast 1 | Gast 2 |
|---|---|---|
| Note 20 | Honor 10 von 10 Uploads | Xperia 10 von 10 |
| Xperia | Honor 10 von 10 Uploads | Note 20 10 von 10 |

Beim Honor lief Mobilfunk in 31 von 31 Proben je Lauf parallel.

### 8.4 Honor als Browser-Gast an emberlight (Gastgeber Xperia)

- **Mobile Daten an:** Gäste-Seite lud nicht. Aufruf der Gastgeber-Adresse aus der adb-Shell ebenfalls ohne Antwort.
- **Mobile Daten aus:** Aufruf beantwortet, Beitritt ok, die Seite meldete den Upload als fertig. Der Download ist nicht belegt (Zeitlimit der Automatik).
- **Grenze:** Das WLAN wurde per adb gespeichert. Ob Androids Nachfrage zum WLAN ohne Internet bei einem Nutzer etwas ändert, ist offen. **Vermutet:** Android führt den Verkehr über das Standardnetz Mobilfunk.

### 8.5 Beobachtungen an der App

- Nach dem Beenden des App-Prozesses zeigt die Detailseite den Space als „Läuft“, erst „Zum laufenden Space“ zeigt „unterbrochen“.
- Nach dem Beenden dieses Space steht der Hinweis „Android hat emberlight pausiert“, obwohl der Prozess gezielt beendet wurde.

### 8.6 Fehlversuche der Automatik

Nicht der App zugerechnet: Chromes http-Warnung am Note 20 nicht getippt (2), zweiter Gast mit gleichem Teilnehmernamen (2, die App lehnt doppelte Namen ab; Ursache erschlossen, danach mit eigenem Namen erfolgreich), Ende-Prüfung vor Ablauf des Nachlaufs, ein vom Zeitlimit des Skripts abgebrochener Browser-Lauf am Honor.

## 9. Nachweis „nur lokal“ und Nachmessungen (29.12.2026, nachts)

Grundsatz des Nutzers: „Emberlight soll private Medien ausschließlich untereinander versenden und kein ‚öffentliches‘ Netz jeglicher Art nutzen.“ Mobile Daten dürfen für andere Apps an bleiben.

App: Debug-Build von `main` (`f0fe494`), Verbrauch und Sockets im Hotspot zusätzlich mit dem Stand aus PR #89 wiederholt (gleiches Ergebnis). Honor als Gerät unter Test, Gast Xperia, künstliche Daten.

### 9.1 Verbrauch und Bindung (gemessen)

Verbrauch je Netzart aus `dumpsys netstats` für die UID der App. Gegenprobe der Zählung: sechs kleine Mobilfunk-Zugriffe von Netlab erschienen mit 26.835 Byte.

| Modus | Hoch / herunter | Mobilfunk | WLAN-Zähler |
|---|---|---|---|
| Hotspot, WLAN aus, Daten an (2 Läufe) | je 220.000.128 Byte | 0 Byte | 0 Byte (die Hotspot-Schnittstelle zählt Android nicht) |
| Vorhandenes WLAN, Daten an | je 220.000.128 Byte | 0 Byte | +457.923.210 Byte |

Seit der Installation der Debug-App steht für sie kein einziges Byte Mobilfunk in der Statistik.

- **Sockets:** genau ein lauschender TCP-Socket, an der gewählten lokalen Adresse.
- **Eigene Mobilfunkadresse mit dem Port des Space** (IPv4 und IPv6, im WLAN-Modus nur IPv6 vorhanden): Verbindung abgelehnt. Ein Testlistener auf allen Adressen war auf demselben Weg erreichbar, die Probe taugt also.
- **Grenze:** Geprüft wurde vom Gerät selbst, nicht aus dem Mobilfunknetz von außen.

### 9.2 Code (gelesen)

- `KtorLocalServer` bindet an `ServerConfig.subnet.address`, nie an `0.0.0.0` oder `::`. Die Zugriffskette prüft Host-Header und Absender im Subnetz.
- Hotspot: `HotspotAddressPicker` nimmt nur private IPv4-Adressen auf WLAN-artigen Schnittstellen ohne Internet-Netz.
- Keine ausgehenden Verbindungen im App-Code, keine absoluten Ziele in der Gäste-Seite, kein Netzwerk-Client und keine Analyse- oder Absturzbibliothek im Release. Die beiden Links unter „Über & Lizenzen“ öffnen auf Tippen den Browser.
- **Lücke, behoben in PR #89:** Ein VPN über WLAN trägt auch `TRANSPORT_WIFI`. Im Modus „vorhandenes WLAN“ konnte die VPN-Adresse gewählt werden. Nicht am Gerät nachgestellt.

### 9.3 Honor als Browser-Gast (gemessen)

| Variante (WLAN per adb gespeichert) | Seite geladen |
|---|---|
| Mobile Daten aus | 5 von 5 (dazu 2 von 2 aus früheren Läufen), Upload und Download mit gleicher Prüfsumme 2 von 2 |
| Mobile Daten an | 0 von 5 (dazu 0 von 2 früher); ein weiterer Versuch wurde vom Zeitlimit des Skripts abgebrochen |

- **Daten an:** Das Hotspot-WLAN gilt als nicht validiert. Rund 12 s nach dem Verbinden war Mobilfunk das Standardnetz, Aufrufe der Gastgeber-Adresse blieben ohne Antwort.
- **Rückwechsel:** Das Honor verließ das Hotspot-WLAN nach 4 bis 8 s und ging in das bekannte WLAN mit Internet in Reichweite (Chrome: `ERR_NETWORK_CHANGED`). Auch mit Daten aus geschah das einmal nach rund 23 s. Ohne bekanntes WLAN in Reichweite ist das nicht gemessen.
- **Nicht geprüft:** Netz in den WLAN-Einstellungen gewählt, Systemfrage „trotzdem verbunden bleiben“ bejaht. Im Bildschirmfoto war kein Dialog zu sehen, Benachrichtigungen wurden nicht gelesen.
- **Was die Seite sendet:** nur Pfade derselben Adresse, keine Cookies, das Fragment `#` in keiner Anfrage. Die Sitzung liegt in `localStorage`, Anfragen tragen sie als `Authorization`-Header.
- **Risiko (vermutet):** Verlässt ein beigetretener Gast das Hotspot-WLAN, richtet die offene Seite Anfragen samt Token und Uploads an dieselbe private Adresse im dann gültigen Netz. Dort müsste zufällig oder absichtlich ein HTTP-Server auf demselben Port antworten. Ohne TLS prüft die Seite den Gastgeber nicht.

### 9.4 Offline und Akku

- **Honor ganz offline als Gastgeber, 5 Minuten:** 20 von 20 Aufrufe. Das Gerät sperrte sich nach rund 180 s, der Server lief weiter.
- **Nachgestellter Akkubetrieb:** nicht gemessen. Das Gerät blieb nach dem Offline-Lauf gesperrt und wurde nicht entsperrt.

