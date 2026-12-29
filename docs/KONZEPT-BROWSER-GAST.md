# emberlight: Konzept Browser-Gast (Gäste ohne App)

Stand: 29.12.2026, Code-Stand `main` @ `51f3606`. Konzept, kein Code. Ergänzt [KONZEPT-M4.md](KONZEPT-M4.md) (Stufe 3) und [PLAN-M4.md](PLAN-M4.md) (Paket 4.7), ändert dort nichts.

Kennzeichnung: **getestet** (Versuch am PC), **gemessen** (Geräteprotokolle), **Code** (im Quelltext gelesen), **Doku** (offizielle Doku gelesen, Quellen am Ende), **vermutet** (nicht belegt).

## tl;dr

- Die Seite läuft auf `http`, also ohne „sicheren Kontext“. **Getestet** (Chrome 145, Edge 159, Firefox 152): Es fehlen Screen Wake Lock, `crypto.subtle`, Service Worker, Web Share, Dateisystemzugriff und OPFS.
- Die größte Komfortlücke ist der Upload (**Code**): Nach drei Versuchen (1, 3, 10 s) gilt eine Datei als fehlgeschlagen, ohne Knopf zum Wiederholen. Jeder Abbruch beginnt bei null.
- Empfehlung: zuerst Wiederholen und Hinweise, dann Upload in Stücken mit Fortsetzen. Downloads dem Browser überlassen und fortsetzbar machen.
- Sicherheit: `http` mit WLAN-Schutz beibehalten und ehrlich benennen. Ein Browser-Gast ist **nie** so sicher wie die App. Verschlüsselung in der Seite wird nicht empfohlen.
- Der System-Hotspot wird vom heutigen Server nicht als Netzweg erkannt (**Code**). Vor jeder Umsetzung messen.

## 1. Display wachhalten

**Heute (Code):** nur der Hinweis „Bitte die Seite offen lassen“ (`guest-upload.js`, `updateTotals`; Text `uploadKeepOpen`). Kein Wake Lock, keine Warnung beim Verlassen. Die Abfrage pausiert bei unsichtbarer Seite (`guest-space.js`, `cycle`).

**Befund:** `navigator.wakeLock` fehlt auf `http` (**getestet**; **Doku** MDN: nur sicherer Kontext). Auf `localhost` ist es vorhanden, ein Test am PC über `localhost` täuscht also.

| Ausweg | Einschätzung |
|---|---|
| Stummes Endlosvideo (`muted`, `playsinline`, `loop`) nach Antippen | Abspielen ist erlaubt (**Doku** MDN Autoplay). Ob es das Display wachhält, sagt keine Doku. **Vermutet:** je Browser und Version verschieden, Stromsparmodus kann es verhindern. Erst messen (Chrome und Samsung Internet auf Android, Safari auf iOS, Firefox). |
| Selbst signiertes `https` | schaltet Wake Lock vermutlich frei, bringt aber eine Warnung (Abschnitt 4) |
| Nur Hinweis und Fortsetzen | immer möglich, trägt auch bei Anruf und App-Wechsel |

| Ereignis | Erwartung für den laufenden Upload |
|---|---|
| Anderer Tab, andere App | Timer werden gedrosselt (**Doku** Chrome). Die laufende Übertragung geht **vermutlich** eine Weile weiter. |
| Display aus, Sperre (Android) | Chrome kann die Seite einfrieren, dann laufen Rückrufe nicht (**Doku** Page Lifecycle). Zeitpunkt **vermutet**, gerätespezifisch. |
| Display aus, Sperre (iOS) | Safari wird kurz danach angehalten (**vermutet**, WebKit-Fehlerberichte, keine zugesagte Regel). |
| Tab verworfen oder neu geladen | Warteschlange und Dateiauswahl sind weg (**Code**: nur im Arbeitsspeicher). |

Der Server bricht nach 30 s ohne Byte ab (**Code** `TransferGuard`).

**Empfehlung:** Hinweis vor dem Senden („Bildschirm an lassen, Seite vorn lassen“), bei Rückkehr automatisch weitermachen und sagen, was passiert ist. Endlosvideo nur, wenn die Messung es trägt, dann als sichtbarer Schalter „Display wach halten (Versuch)“. Aufwand: **klein**.

## 2. Upload in Stücken mit Fortsetzen

**Vorhanden (Code):** ein `POST /api/v1/media` je Datei, zwei parallel (`guest-upload.js`, `ServerGates`: 2 je Gast, 4 gesamt). Teildatei wird bei jedem Abbruch gelöscht (`SpaceVault.ingest`). Dubletten erkennt der Server per SHA-256 (`commit`). Grenzen: Bild 50 MiB, Video 2 GiB, Space 4 GiB, 2 GiB Gerätereserve (`SpaceLimits`); höchstens 60 min je Upload (`TransferPolicy`). Fortsetzen, Pause und Stücke gibt es nicht.

**Vorschlag (Ergänzung zu API v1, der alte Weg bleibt):**

1. `POST /api/v1/uploads` mit Name, Größe, Fingerabdruck. Antwort: `uploadId`, Stückgröße, bisheriger Stand.
2. `PUT /api/v1/uploads/{id}?offset=N` mit einem Stück (Vorschlag 4 MiB), strikt nacheinander. Falscher Offset: `409` mit dem richtigen.
3. `POST /api/v1/uploads/{id}/complete`: danach die heutige Prüfkette (Typ, Struktur, Standort, Hash). Die Standort-Rückfrage braucht dann kein zweites Senden.

| Frage | Empfehlung |
|---|---|
| Parallele Stücke | Nein. Auf einer WLAN-Strecke **vermutlich** kein Gewinn, aber viel mehr Zustand. Parallel bleiben die zwei Dateien. |
| Pause | Seite bricht die laufende Anfrage ab, der Server behält die empfangenen Bytes, Fortsetzen ab Offset. |
| Verbindungsabbruch | Unbegrenzt mit wachsender Wartezeit, solange die Seite offen ist; zusätzlich Knopf „Erneut“. |
| Tab neu geladen | Datei neu wählen. Wiedererkennen über Größe plus Prüfsumme von Anfang und Ende; Name und Zeit nur als Zusatz, weil iOS beim Auswählen umwandeln kann (**vermutet**). |
| Prüfsumme | `crypto.subtle` fehlt. CRC32 oder SHA-256 in eigenem JavaScript, ohne Bibliothek machbar. Den Hash über die ganze Datei bildet weiter der Server. |
| Host-Neustart | Teildateien und Stand dauerhaft halten. `recover()` löscht heute jede nicht gelistete Datei (**Code** `SpaceStorage.deleteUnlisted`), Teildateien müssen ausgenommen werden. Sitzungstoken überleben (Hash in der Datenbank). |
| Neue Adresse nach Hotspot-Neustart | Für den Browser eine neue Seite: Sitzung und Auswahl sind weg, neu scannen, Upload beginnt neu. Bewusst nicht lösen. Fertige Dateien entstehen nicht doppelt. |
| Aufräumen | Verfall nach 24 h, beim Space-Ende, Entfernen und Abmelden. |
| Speicher | Angekündigte Größe beim Anlegen reservieren (Space-Limit und Gerätereserve), Höchstzahl offener Uploads je Gast. |

Aufwand: **gross** (Server mittel, Seite mittel). Die Gast-App (4.5) sollte dieselben Routen nutzen.

## 3. Downloads

**Vorhanden (Code):** Einzeldownload über signierte Adresse (`/content`, `Content-Disposition: attachment`), ein Bereich per `Range` (`PartialContent`), mehrere Bereiche `416`, höchstens 4 gleichzeitige Medienantworten (`ServerGates.MEDIA_LIMIT`). Kein Sammeldownload, kein `ETag` gesetzt. Die Adresse gilt 10 Minuten (`MediaPurpose.DOWNLOAD`), der Schlüssel nur je Serverlauf.

**Folge:** Ein pausierter oder spät abgebrochener Download lässt sich nach 10 Minuten **vermutlich** nicht fortsetzen (`403 url_expired`). Browser brauchen zum Fortsetzen außerdem `ETag` oder `Last-Modified` (**Doku** MDN Range); ob Ktor hier `Last-Modified` sendet, ist zu prüfen.

| Thema | Empfehlung | Aufwand |
|---|---|---|
| Große Dateien | Beim Download des Browsers bleiben. Kein `fetch` in ein Blob (Arbeitsspeicher; Dateisystemzugriff fehlt auf `http`). | keiner |
| Fortsetzen | `ETag` aus dem Inhalts-Hash, `If-Range`, Gültigkeit für Downloads z. B. 60 Minuten | klein |
| Viele Dateien | Auswahl als ZIP-Strom ohne Kompression (`java.util.zip`), über eine kurzlebige signierte Adresse. Kein Fortsetzen, deshalb Teile bis z. B. 1 GiB. Einzeldownloads in Serie blocken Browser **vermutlich**. | mittel |
| Fotos (iPhone) | Kein Web Share auf `http` (**getestet** an Desktop-Browsern, für iOS vermutet). Bild: lange drücken, „In Fotos sichern“. Video: erst „Dateien“, dann teilen und sichern. Bei HEIC zeigt die Ansicht nur eine 1600-px-Fassung (**Code** `respondView`): darauf hinweisen. ZIP landet in „Dateien“. | klein (Texte) |
| Galerie (Android) | Downloads erscheinen meist in der Galerie (**vermutet**, am Gerät prüfen). | klein |

## 4. Sicherheit

**Vorhanden (Code):** Einladung 256 bit im Fragment und sofort aus der Adresse entfernt (`guest.js`), Token je Teilnehmer nur als Hash, `Host`- und Subnetzprüfung (`ServerPipeline`), keine Cookies, strenge CSP ohne Inline-Code (`GuestSite`), Ausgabe nur per `textContent`, `nosniff`, Drosselung und Parallelitätsgrenzen, Entfernen wirkt sofort.

| Bedrohung | Heute | Rest und Maßnahme |
|---|---|---|
| Mitlesen im selben WLAN | nur WLAN-Verschlüsselung | Bei WPA2-PSK kann ein Mitwisser des Passworts mitschneiden (**vermutet**, Protokolleigenschaft). Eigener Hotspot statt fremdes WLAN; Hinweis behalten. |
| Aktiver Angreifer im Netz | kein Schutz | Kann Seite und Daten verändern. Mit `http` nicht lösbar. |
| Falscher Host unter gleicher privater Adresse | Token liegt in `localStorage` je Adresse und Port | Eine offene Seite sendet Token und Dateien an jeden, der dort antwortet, auch in einem anderen Netz; bei aktiven mobilen Daten **vermutlich** auch Verbindungsversuche über Mobilfunk. Ohne Gegenstelle fließen keine Inhalte. Maßnahme: Gegenseite prüfen (unten). |
| Weitergegebener Link | „Einladung erneuern“, Entfernen | Wer in Reichweite ist, kommt hinein. „Neue Gäste bestätigen“ (4.8). |
| Gestohlene Sitzung | Token gilt bis Space-Ende oder Entfernen | Teilnehmerliste; Verfall nach langer Inaktivität erwägen. |
| XSS über Namen | `textContent`, CSP | Tests beibehalten, auch für neue Felder der Stück-Routen. |
| CSRF, DNS-Rebinding | keine Cookies, exakte `Host`-Prüfung | für neue Routen gleich halten |
| Überlastung | `ServerGates`, `TransferGuard`, `JoinLimiter` | neue Routen mit Zeit-, Größen- und Mengenlimits, mit Tests |

| Option | Schützt | Kostet | Urteil |
|---|---|---|---|
| (a) `http` mit WLAN-Schutz | vor Außenstehenden | nichts | **beibehalten** |
| (b) selbst signiertes `https` | gegen passives Mitlesen | Warnung, die zum Wegklicken erzieht; Browser kann den Fingerabdruck nicht mit dem QR-Code vergleichen; CIO kann kein TLS (ADR 0023) | nicht als Standard; mit 4.3 messen |
| (c) Verschlüsselung in der Seite (Schlüssel im Fragment) | gegen passives Mitlesen, **nicht** gegen eine ausgetauschte Seite | eigene Bibliothek (z. B. noble, MIT); Bilder und Videos müssten ganz im Speicher entschlüsselt werden (kein Service Worker), Range und Streaming entfallen; Tempo auf alten Handys ungemessen | **nein** |
| (d) echtes Zertifikat über eine Domain | wie normales `https` | Domain, Ausstellung über das Internet oder ein Schlüssel in der APK, den jeder auslesen kann | **nein** (widerspricht „nur lokal“) |

**Gegenseite prüfen, bevor Daten fließen:** Vor dem Fortsetzen und vor jedem Upload-Start schickt die Seite eine Zufallszahl, der Server antwortet mit einem HMAC aus dem Token-Hash. Erst dann folgen Token und Dateien. Hilft gegen versehentlich falsche Gegenstellen bei bereits offener Seite. Hilft **nicht** beim ersten Laden: Eine fremde Seite bekommt das Fragment. Aufwand **klein** bis **mittel** (HMAC in eigenem JavaScript).

**Rechte:** je Space einstellbar, was Gäste über `http` dürfen (ansehen, hochladen, herunterladen). Sobald die App den TLS-Port nutzt (4.3), ist der Transportweg das Unterscheidungsmerkmal; vorher nicht zuverlässig.

**Ein Browser-Gast hat nie:** Echtheitsprüfung des Gastgebers (Pinning), Schutz vor veränderter Seite, Verschlüsselung der Übertragung (ohne b), einen nicht auslesbaren Schlüssel, Hintergrund-Upload.

## 5. Mobile Daten beim Gast

**Gemessen** (Honor, PR #87, Messbericht Abschnitt 8.4): Mit mobilen Daten lud die Seite nicht, ohne lud sie. Ursache **vermutet**: Android nutzt Mobilfunk als Standardnetz, weil der Hotspot kein Internet hat. Die Messung per Kamera-QR-Code steht aus.

- **Lädt die Seite nicht, kann sie nichts erklären.** Der Hinweis gehört auf den Bildschirm des Gastgebers (beim WLAN-QR-Code): „Bei ‚Kein Internet‘ verbunden bleiben. Lädt die Seite nicht: mobile Daten kurz ausschalten.“
- **Gastgeber:** Apps sehen nicht, wer im Hotspot hängt (**vermutet**). Deshalb zeitgesteuert: Kommt nach dem Anzeigen der Einladung 60 s keine Anfrage, „Noch niemand angekommen?“ mit denselben Schritten.
- **Seite, schon geladen:** Bei Netzfehlern denselben Hinweis zeigen (ergänzt `unreachableHint`). Den Netztyp kann die Seite nicht verlässlich erkennen (**vermutet**).
- **WLAN mit Internet** (vorhandenes WLAN): Es bleibt Standardnetz, das Problem sollte nicht auftreten (**vermutet**, messen). Mobile Daten des Gastes sind dann unbeteiligt. Lokaler Verkehr läuft nicht über das Internet.
- iPhone: ungemessen. Aufwand: **klein**.

## 6. System-Hotspot mit Beitrittsanfrage

**Heute (Code):** Der Modus „vorhandenes WLAN“ sucht nur ein Netz mit `TRANSPORT_WIFI` (`WifiNetworkProvider`); der System-Hotspot ist dort **vermutlich** nicht dabei. Ist das eigene WLAN an, bindet der Server an dieses. Die Hotspot-Erkennung (`HotspotAddressPicker`) läuft nur nach dem App-eigenen Start; sie nähme `ap*`, `swlan*`, `softap*`, aber weder eine schon vorhandene `wlan`-Adresse noch `p2p*`. Der System-Hotspot wird also nicht unterstützt.

**Konzept:**

1. Gastgeber schaltet den Hotspot in den Einstellungen ein. emberlight zeigt die gefundene Schnittstelle und lässt bestätigen. Netzname und Passwort kann eine App **vermutlich** nicht lesen: Das WLAN teilt der Gastgeber über den QR-Code des Systems.
2. Gast-App findet den Gastgeber über die Gateway-Adresse und einen festen Port (mit Ausweichliste, oder NSD).
3. Gast stellt eine Anfrage, beide sehen einen kurzen Code, Gastgeber tippt „Zulassen“. Der Code muss aus beiden Schlüsseln mit vorheriger Festlegung (Commit) entstehen und setzt TLS voraus (4.3), sonst lässt er sich nachahmen.
4. **Browser-Gast:** öffnet eine angezeigte oder getippte Adresse und fragt an. „Zulassen“ mit Code schützt den **Space** vor Fremden, aber nicht den **Gast** vor einem falschen Gastgeber und nicht vor Mitlesen. Anfragen drosseln und begrenzen, vor „Zulassen“ keine Space-Angaben ausliefern.

**Folgen:** WLAN und mobile Daten am Gastgeber können ausgehen oder ausgeschaltet werden. Der Server darf daran nicht hängen und bindet nur an die Hotspot-Adresse. Der System-Hotspot kann sich ohne Gäste abschalten (**Doku** AOSP: einstellbare Automatik); Adresse und Name können wechseln, dann pausieren und neu anzeigen. Hat der Gastgeber mobile Daten, bekommen Gäste darüber Internet: Die Seite lädt dann **vermutlich** ohne Umstellen, aber andere Apps der Gäste verbrauchen das Datenvolumen. Medien bleiben in beiden Fällen zwischen den Geräten.

**Alternative Wi-Fi Direct:** Ab Android 10 Gruppe mit festem Namen (`DIRECT-xy…`) und Passwort (**Doku** `WifiP2pConfig.Builder`). Andere Geräte sollen als normale WLAN-Gäste beitreten können (**vermutet**). Vorteil: ein QR-Code ohne Einstellungen, stabiler Name. Nachteil: ohne Internet (Problem aus Abschnitt 5 bleibt), Berechtigungen, gleichzeitiges WLAN geräteabhängig.

**Messplan** (Netlab, vor jedem Produktivcode; Honor Android 16, Xperia 14, Note 20 Android 10; je Gastgeber, zwei Gäste):

| Nr | System-Hotspot (S) und Wi-Fi Direct (D) | Festhalten |
|---|---|---|
| 1 | Start bei WLAN an und aus, mobile Daten an und aus | Schnittstellenname, Adresse, Präfix, ob die heutige Auswahl sie nähme |
| 2 | Server daran binden, Gast lädt die Seite | Erfolg 10 von 10, Gateway beim Gast gleich Serveradresse |
| 3 | WLAN, mobile Daten am Gastgeber während des Betriebs umschalten | Hotspot bzw. Gruppe und Adresse bleiben |
| 4 | 20 Minuten ohne Gast, gesperrt | Selbstabschaltung |
| 5 | Dreimal neu starten | Name, Passwort, Adresse gleich? |
| 6 | Gast mit mobilen Daten, Browser über Kamera-QR; iPhone, falls vorhanden | Lädt die Seite? Welche Nachfrage? |
| 7 | D: Beitritt ohne Wi-Fi-Direct-Unterstützung (als normales WLAN) | Erfolg, Dauer |

**Empfehlung:** erst messen. Aufwand Messung **klein** bis **mittel**, Umsetzung **gross**.

## 7. Weitere Konflikte

| Thema | Befund | Maßnahme |
|---|---|---|
| Warnung vor `http` in Chrome | Ab Chrome 154 „Immer sichere Verbindungen“ als Standard (**Doku** Chrome-Release-Notes); die Variante für öffentliche Seiten nimmt private Adressen aus (**Doku** Google Security Blog). Trotzdem trat in der Messung am Note 20 eine Warnung auf (**gemessen**, PR #87). | Hinweis beim QR-Code, je Browser messen |
| Lokale Netzwerk-Berechtigung (Chrome) | gleiche Herkunft im lokalen Netz braucht keine Abfrage (**Doku**) | beobachten |
| Privater Modus | Sitzung geht beim Schließen verloren; Speicherfehler fängt die Seite ab (**Code** `guest-core.js`) | Hinweis |
| VPN, Private DNS, Werbeblocker | VPN kann lokale Ziele sperren (**vermutet**); Adresse ohne Namen, DNS spielt keine Rolle | Hinweis „VPN pausieren“ |
| Client-Isolation | Geräte sehen sich nicht | eigener Hotspot |
| HEIC, HDR, Live Photos | HEIC-Ansicht wird erzeugt (**Code**). iOS kann beim Auswählen umwandeln, Live Photos werden zum Einzelbild (**vermutet**). | am iPhone messen, Hinweis |
| Standort, Aufnahmezeit | Android-Fotoauswahl entfernt Ortsdaten **vermutlich** schon vorher; die Zeit kann sich ändern | messen; „Standort enthalten“ nur nach Server-Befund |
| Dubletten | SHA-256 (**Code**). Umgewandelte Fassungen gelten als neu. | so lassen |
| Voller Speicher | `507` hält die Warteschlange an, Knopf „Fortsetzen“ (**Code**) | mit Reservierung (Abschnitt 2) |
| Hitze, Akku, Gästezahl | bis 50 Teilnehmer (**Code**), 16 Anfragen gleichzeitig; gemessen nur zwei Gäste | 8 bis 10 Gäste messen |
| Alte Browser | Grenze siehe KONZEPT-M4, Abschnitt 5; kein Feature-Check im Code | 4.7 |
| Barrierefreiheit | Live-Region, Fokusfallen vorhanden (**Code**); `:focus`-Rückfall fehlt. Neue Zustände (Pause, Fortsetzen) ansagen und per Tastatur bedienbar machen. | in jedem Paket |
| Browser im QR-Scanner | eingebettete Ansichten verlieren die Sitzung, Downloads gehen oft nicht (**vermutet**) | „In Safari bzw. Chrome öffnen“ |
| Neues QR-Format `#e2=` | Seite liest nur `#i=` (**Code** `guest.js`) | vor dem ersten `#e2=`-Release nachrüsten |

## 8. Arbeitspakete (Reihenfolge = Priorität)

Jedes Paket: ein PR, Texte de und en, Browser-Tests (`GuestBrowserTest`), Testkatalog. Browser-Tests müssen die Seite über eine Adresse ohne sicheren Kontext laden, nicht über `localhost`.

| AP | Inhalt | Akzeptanzkriterien | Tests | Aufwand, Bezug |
|---|---|---|---|---|
| 1 | Wiederholen und Hinweise: Knopf „Erneut“, automatisches Weitermachen bei Rückkehr, `beforeunload`-Warnung, Bildschirm-Hinweis, Mobilfunk-Text auf Seite und Gastgeber | 60 s Netzverlust: Upload endet ohne neue Auswahl erfolgreich | Browser-Test Netzfehler, Sichtbarkeit; Screenshots Gastgeber | klein, 4.7 |
| 2 | Einstieg: `#e2=` lesen, Feature-Check, `:focus`-Rückfall, Hinweis eingebetteter Browser | Beitritt mit `#i=` und `#e2=`; alter Browser bekommt Klartext | Browser-Tests je Format | klein, 4.7 |
| 3 | Stück-Upload, Server: Routen, Stand, Reservierung, Aufräumen, `recover()` | Fortsetzen nach Server-Neustart; Limits und Rechte gelten wie beim Einzel-Upload | JVM- und Socket-Tests, Grenzfälle Offset, Größe, fremder Teilnehmer | mittel, 4.7; vor 4.5 |
| 4 | Stück-Upload, Seite: Pause, Fortsetzen, Wiedererkennen nach Neuladen | 500 MiB mit drei Abbrüchen, gleicher Hash | Browser-Tests; Gerät: Android, iPhone | mittel, 4.7 |
| 5 | Downloads fortsetzbar, iPhone-Hinweise | Abbruch nach 15 Minuten lässt sich fortsetzen | `Range`/`If-Range`-Tests; Gerät | klein, 4.7 |
| 6 | Gegenseite prüfen | falsche Gegenstelle bekommt weder Token noch Datei | Browser-Test mit zweitem Server | klein bis mittel, 4.7 |
| 7 | Messung Wachhalten, danach Schalter oder Verwerfen | Ergebnis je Browser dokumentiert | Gerät | klein, 4.7 |
| 8 | ZIP-Auswahl | 100 Dateien, konstanter Speicherbedarf am Gastgeber | JVM-Test Strom; Gerät | mittel, nach 4.7 |
| 9 | Messung System-Hotspot und Wi-Fi Direct (Netlab) | Tabelle aus Abschnitt 6 ausgefüllt | Gerät | mittel, Nachtrag 4.0, vor 4.4 |
| 10 | Rechte für `http`-Gäste | Server setzt sie durch, nicht nur die Seite | Route-Tests | mittel, nach 4.3 |
| 11 | Beitrittsanfrage ohne QR-Geheimnis | nach Messung festzulegen | noch offen | gross, mit 4.4 und 4.8 |

4.3 (TLS App zu App) ändert für Browser-Gäste nichts, außer dass AP 10 darauf aufbaut.

## 9. Offene Entscheidungen

| Nr | Frage | Empfehlung |
|---|---|---|
| 1 | Sicherheitsweg für Browser | (a) beibehalten, ehrlich benennen; (b) nur messen |
| 2 | Wachhalten per Endlosvideo | nur nach Messung, als Schalter |
| 3 | Stück-Upload jetzt | ja, vor 4.5, damit die App dieselben Routen nutzt |
| 4 | Fortsetzen über Adresswechsel | nein |
| 5 | Teildateien aufheben | 24 h, höchstens bis Space-Ende |
| 6 | Gültigkeit der Download-Adresse | 60 Minuten statt 10 |
| 7 | ZIP | ja, nach den anderen Punkten |
| 8 | Rechte für Browser-Gäste | einstellbar, Standard wie heute |
| 9 | System-Hotspot oder Wi-Fi Direct | erst nach AP 9 entscheiden |

## Versuch am PC

Testseite auf `127.0.0.1`, von den Browsern headless unter einem lokal umgebogenen Namen ohne sicheren Kontext geöffnet, `localhost` als Gegenprobe. Alle drei: `isSecureContext` falsch; vorhanden bleiben `getRandomValues`, `localStorage`, `indexedDB`, `Blob.slice`, `Blob.arrayBuffer`, WebAssembly und Worker. Nicht geprüft: Safari, mobile Browser, Verhalten bei Display aus.

## Quellen

- MDN: [Screen Wake Lock](https://developer.mozilla.org/en-US/docs/Web/API/Screen_Wake_Lock_API), [Web Crypto](https://developer.mozilla.org/en-US/docs/Web/API/Web_Crypto_API), [Autoplay](https://developer.mozilla.org/en-US/docs/Web/Media/Guides/Autoplay), [Range requests](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/Range_requests)
- WebKit: [Safari 18.4](https://webkit.org/blog/16574/webkit-features-in-safari-18-4/)
- Chrome: [Page Lifecycle](https://developer.chrome.com/docs/web-platform/page-lifecycle-api), [Timer-Drosselung](https://developer.chrome.com/blog/timer-throttling-in-chrome-88), [Local Network Access](https://developer.chrome.com/blog/local-network-access), [Release-Notes](https://support.google.com/chrome/a/answer/10314655), [Security Blog](https://security.googleblog.com/2025/07/advancing-protection-in-chrome-on.html)
- Android: [WifiP2pConfig.Builder](https://developer.android.com/reference/android/net/wifi/p2p/WifiP2pConfig.Builder), [Soft AP](https://source.android.com/docs/core/connect/wifi-softap)
