# Messbericht Meilenstein 4: Hotspot, mobile Daten und Gast-Beitritt

Paket 4.0 (Netlab-Prototyp und Messung). Messung am 26. und 27.12.2026. Auswertung per Skript aus den Messprotokollen, Stand 27.12.2026. Maßstab sind die Messpunkte M1 bis M9 aus [KONZEPT-M4.md](KONZEPT-M4.md), Abschnitt 13. Die Schwellen sind noch nicht vom Nutzer bestätigt.

Kennzeichnung: **gemessen** (aus Protokollen), **im Quelltext gelesen** (Netlab- und Automatcode, Android-Referenz), **vermutet** (nicht belegt). Jede Zahl nennt die Zahl der Versuche (n bzw. „von“).

## tl;dr

- **Kernfall gemessen:** Honor Magic V2, WLAN aus, mobile Daten an, Hotspot 5 Minuten: Internet über das Standardnetz in 30 von 30 Proben (n=1 Lauf). Geprüft wird der Netzstatus von Android (Validierung), kein eigener Abruf und keine zweite App.
- **Hotspot startet zuverlässig:** Start in 92 von 92 Sitzungen auf allen drei Geräten. Die längste Sitzung dauerte rund 6,5 Minuten. 30 Minuten (M1) und 2 Stunden (M8) sind nicht gemessen.
- **WLAN bleibt parallel verbunden, beim Xperia nicht:** Honor 18 von 19 Sitzungen, Note 20 46 von 47, Xperia 0 von 26. Die Ausnahmen sind die Kontrollläufe mit abgeschaltetem WLAN.
- **Beitritt über den Gast-Weg der App (Systemdialog) scheitert meist:** 3 von 25 Versuchen verbunden. In 18 der 22 Fehlschläge erschien kein Systemdialog. Ursache offen.
- **Beitritt über den Treffer-Rückruf gelingt häufiger:** 33 von 52 vollständigen Zuordnungsläufen. Der Weg nutzt aber versteckte Systemschnittstellen (Abschnitt 5). Er belegt, dass die Netze erreichbar sind, nicht dass der öffentliche Weg der App funktioniert.
- **Android 10 als Gast** verbindet sich über WPA2/WPA3-Übergangsnetze nur mit der WPA3-Variante (SAE): 7 von 7 vollständige Versuche. Mit WPA2 gelang es 0 von 6 Mal.
- **Nicht gemessen oder nicht prüfbar:** Browser-Gast (M3, M7), Gästezahl (M4), VPN (M5), Dauerbetrieb (M8). Mobile Daten am Gast sind mit diesen Geräten nicht prüfbar (Note 20 ohne SIM, Xperia mit deaktivierter SIM).
- **Vorberichte:** Der Kernfall bestätigt sich. Mehrere Aussagen sind zu korrigieren, siehe Abschnitt 7.

## 1. Geräte

| Gerät | Android (Angabe des Nutzers) | Mobilfunk | Rolle |
|---|---|---|---|
| Honor Magic V2 | 16 | SIM mit mobilen Daten | Gastgeber und Gast |
| Sony Xperia 1 IV | 14 | SIM deaktiviert | Gastgeber und Gast |
| Samsung Galaxy Note 20 Ultra | 10 | keine SIM | Gastgeber und Gast |

- Die Android-Versionen stehen nicht in den Protokollen. Sie sind die Angabe des Nutzers.
- Mobilfunk: Die passive Aufzeichnung zeigt beim Honor validierten Mobilfunk, beim Xperia und Note 20 keinen.
- M6 deckt Android 10, 14 und 16 sowie drei Hersteller ab. Android 8/9, 11, 12/13 und 17 fehlen.

## 2. Methode

- **Netlab** (`tools/netlab`). Ein Testautomat (UiAutomator, gesteuert per adb) führte die Läufe. Er liegt im Pull Request #79 und ist noch nicht gemerged. Der Automat-Stand enthält den Stand von PR #76.
- **Gast-Weg der App („Oberfläche“):** Die Netlab-Oberfläche verbindet über den Systemdialog. 25 Versuche.
- **Treffer-Rückruf („Zuordnung“):** Der Gast meldet sich mit `WifiNetworkSpecifier` an. Vier Varianten:
  - a: exakter Netzname, WPA2-Passphrase
  - b: exakter Netzname und BSSID aus dem Scan, WPA2
  - c: exakter Netzname, WPA3-SAE
  - d: Namensmuster (Präfix), WPA2

  Ein Treffer gilt, wenn der Rückruf zur Anfrage kam und die Verbindung danach stand.
- Jede Variante lief in einer eigenen Hotspot-Sitzung mit neuem Namen. Sonst verbindet Android nach einer früheren Freigabe ohne Zuordnung.
- **Zeiten** messen ab Start der Anfrage. Die Verlustzeit vergleicht die Uhren zweier Geräte und ist nicht korrigiert (Abschnitt 5).
- **Auswertung:** zwei Messreihen (Automat 613 Einträge, Beitritts-Reihe 2 160 Einträge), eine passive Aufzeichnung (432 Proben, drei Geräte) und Konsolenausgaben. Keine Rohzeilen im Bericht.
- **Datenschutz:** Netznamen, Passwörter, Kennungen und lokale Pfade stehen nicht im Bericht.

## 3. Ergebnisse je Messpunkt

| Punkt | Status | Befund |
|---|---|---|
| M1 Hotspot, mobile Daten, WLAN gleichzeitig | teilweise | Start 92 von 92. Kernfall 30 von 30 Proben. WLAN parallel bei Honor und Note 20. 30 Minuten nicht gemessen. |
| M2 Gast-App, Netz-Bindung, mobile Daten | nicht erfüllt (Gast-Weg der App) | Oberfläche 3 von 25 verbunden. Mobile Daten am Gast nicht prüfbar. |
| M3 Browser-Gast | offen | nicht gemessen |
| M4 Gästezahl | offen | nicht gemessen, je Lauf ein Gast |
| M5 VPN-Apps | offen | nicht gemessen |
| M6 Gerätematrix | teilweise | 3 Geräte, 3 Hersteller, Android 10, 14, 16. Hotspot startet auf allen drei. |
| M7 Browser-Grenze | offen | nicht gemessen |
| M8 Lange Laufzeit | offen | nicht gemessen. Längste Sitzung rund 6,5 Minuten. |
| M9 Ende und Netzwechsel | teilweise | Verlust in 2 von 2 Fällen mit bestehender Verbindung gesehen. Zeit nicht belastbar. Gast-Erklärung nicht gemessen. |

### M1: Gastgeber mit Hotspot, mobilen Daten und WLAN

- **Start:** Hotspot in 92 von 92 Sitzungen gestartet (Honor 19, Note 20 47, Xperia 26). Fehler: keine.
- **Ende:** In 78 Sitzungen bestätigt, 11 mit „nein“, 3 ohne Eintrag. Ursache offen.
- **WLAN während des Hotspots:** Honor 18 von 19 Sitzungen mit WLAN (eine Sitzung mit WLAN aus, Kernfall). Note 20 46 von 47 (eine Kontrollsitzung mit WLAN aus). Xperia 0 von 26.
- **Passive Aufzeichnung (Xperia):** 7 Proben ohne WLAN, danach 65 von 65 Proben mit WLAN. Das Hotspot-Ende ist in dieser Aufzeichnung nicht protokolliert. Das ist ein Hinweis, kein Beleg.
- **Mobilfunk während des Hotspots:** Honor 19 von 19 Sitzungen mit validiertem Mobilfunk, davon 18 mit WLAN.
- **Kernfall (Honor, WLAN aus, 5 Minuten):** Internet über das Standardnetz in 30 von 30 Proben, Mobilfunk validiert in 30 von 30.
- **Kontrolle Note 20 ohne SIM (WLAN aus, 5 Minuten):** 0 von 30 Proben mit Internet über das Standardnetz. Erwartet, da keine SIM. Für M1 nicht aussagekräftig.
- **Dauer:** Längste Sitzung rund 6,5 Minuten. 30 Minuten nicht erreicht.
- **Methode:** „Internet“ ist die Validierung des Standardnetzes über `NetworkCapabilities`. Die zweite App aus dem Messplan fehlt.

### M2: Gast-Weg der App

- **Gast-Weg mit Systemdialog:** 3 von 25 Versuche verbunden. Gast Xperia 3 von 17, Honor 0 von 5, Note 20 0 von 3.
- **Erfolge:** 4,2 s (Honor als Gastgeber, Xperia als Gast), 5,8 s (dieselbe Richtung, zweite Sitzung), 8,0 s (Note 20 als Gastgeber, Xperia als Gast). In allen drei Fällen gebundener Ping und Upload ok, Upload 100 bis 135 Mbit/s. Der ungebundene Ping war in zwei Fällen ok, im dritten (Note 20 → Xperia, erster Erfolg) nicht.
- **Fehlschläge:** 22 mit `UNAVAILABLE_NETWORK`. In 20 Fällen lief die Wartezeit bis zum 30-s-Limit. Der Systemdialog erschien in 7 Versuchen (3 Erfolge, 4 Fehlschläge), in 18 Fehlschlägen nicht.
- **Wiederholungen nach dem ersten Erfolg (Note 20 → Xperia):** 0 von 5. Jede Wiederholung lief mit neuer Hotspot-Sitzung. In einer zweiten Serie 0 von 3 (ein weiterer Lauf unvollständig).
- **Mobile Daten am Gast:** nicht prüfbar. Das Xperia hat keinen aktiven Mobilfunk, das Note 20 keine SIM.
- **Kriterium (9 von 10 in höchstens 30 s):** im Gast-Weg der App nicht erfüllt.

### M2 (Treffer-Rückruf): Zuordnungsmatrix

Vollständige Läufe je Richtung und Variante, Erfolge als „Erfolge von vollständigen Versuchen“. UI-Fehler (Bedienung der Netlab-Oberfläche) und unvollständige Läufe sind getrennt ausgewiesen und nicht gewertet.

| Gastgeber → Gast | a (WPA2, Name) | b (WPA2, BSSID) | c (WPA3-SAE) | d (WPA2, Muster) |
|---|---|---|---|---|
| Note 20 → Xperia | 8 von 10 | 1 von 5 (2 Folgeverbindungen ohne Treffer) | 0 von 3 (2 unvollständig) | 1 von 3 |
| Note 20 → Honor | 6 von 7 | 1 von 1 (1 unvollständig) | 0 von 1 | 1 von 1 |
| Xperia → Note 20 | 0 von 1 (1 UI-Fehler) | 0 von 1 (1 UI-Fehler) | 6 von 6 (1 UI-Fehler) | 0 von 1 (1 UI-Fehler) |
| Xperia → Honor | 1 von 1 (1 unvollständig) | 1 von 1 | 1 von 1 | 1 von 1 |
| Honor → Note 20 | 0 von 1 | 0 von 1 | 1 von 1 | 0 von 1 |
| Honor → Xperia | 1 von 1 | 1 von 1 | 1 von 1 | 1 von 1 |

- Insgesamt 33 Erfolge aus 52 vollständigen Läufen.
- **Wiederholungsreihen** (je Variante eigene Sitzung): Note 20 → Xperia (a) 5 von 5, Note 20 → Honor (a) 5 von 5, Xperia → Note 20 (c) 5 von 5. Xperia → Honor (a) fünf Sitzungen ohne Gastdaten, nicht gewertet. Zwei weitere Reihen (je fünf Sitzungen) sind nur im Konsolenlog mit „Hotspot nicht bereit“ vermerkt und haben keine Protokollzeilen.
- **Android 10 als Gast:** WPA3 (c) auf Übergangsnetzen 7 von 7, WPA2 (a, b, d) 0 von 6. Die WPA3-Variante gegen den WPA2-PSK-Hotspot des Note 20 gelang 0 von 4 (Gegenprobe).
- **Android 14 und 16 als Gast:** WPA2 (a, b, d) und WPA3 (c) gelangen je für Xperia und Honor.
- **Zeiten** (n=33 Erfolge): Verbindung ab Start 6,4 bis 32,5 s, Median 9,8 s. Zwei Erfolge über 30 s (31,1 s und 32,5 s). Treffer-Rückruf 0,03 bis 26,4 s, Median 3,7 s.
- **Sichtbarkeit im WLAN-Scan des Gasts:** Hotspot in 11 von 16 Scans sichtbar. Dauer bis zur Sichtbarkeit 3 bis 5 s in 10 Fällen, ein Ausreißer mit 75 s.

### M3, M7: Browser

Nicht gemessen. Die Netlab-Messungen enthalten keinen Browser-Gast. Im Beleg gibt es keinen Browser-Lauf.

### M4: Gästezahl

Nicht gemessen. Alle Läufe hatten genau einen Gast.

### M5: VPN

Nicht gemessen. Die VPN-Erkennung meldete in allen Beitritten „nein“, es lief aber keine VPN-App.

### M6: Gerätematrix

- Hotspot startet auf allen drei Geräten (92 von 92 Sitzungen).
- Abgedeckt: Android 10 (Note 20), 14 (Xperia), 16 (Honor). Fehlend: 8/9, 11, 12/13, 17.
- Die Stufe (1 oder 2) ist im Protokoll nicht erfasst.

### M8: Lange Laufzeit

Nicht gemessen. Die längste Sitzung dauerte rund 6,5 Minuten.

### M9: Ende und Netzwechsel

- Verlust des Hotspots beim Gast gesehen in 2 von 2 Fällen mit bestehender Verbindung: Honor → Xperia über die Oberfläche (Xperia als Gast) und Note 20 → Xperia über normales WLAN (Xperia als Gast).
- Die Zeit bis zum Verlust ist nicht belastbar (Abschnitt 5). Die Erklärung für den Gast (Text der App) ist nicht erfasst.

## 4. Konsolidierte Befunde je Gerät

- **Honor Magic V2 (Android 16):** Hotspot startet; WLAN bleibt parallel verbunden (18 von 19); validierter Mobilfunk parallel in 19 von 19 Sitzungen. Als Gast über die Oberfläche 0 von 5. Über den Treffer-Rückruf mit Xperia als Gastgeber in allen vier Varianten, mit Note 20 als Gastgeber in den WPA2-Varianten a, b und d (WPA3 nicht).
- **Sony Xperia 1 IV (Android 14):** Hotspot startet mit WPA2/WPA3-Übergang; WLAN geht während des Hotspots aus (26 von 26). Als Gast über die Oberfläche 3 von 17.
- **Samsung Galaxy Note 20 Ultra (Android 10):** Hotspot ist WPA2-PSK (Gast-Sicht, 18 Erfolge); WLAN bleibt parallel verbunden (46 von 47). Als Gast nur mit WPA3 auf Übergangsnetzen (7 von 7), über die Oberfläche 0 von 3.

## 5. Grenzen der Aussagekraft

- **Versteckte Systemschnittstellen:** Der Treffer-Rückruf spricht die Schnittstellen `NetworkRequestMatchCallback` und `NetworkRequestUserSelectionCallback` an. Sie sind versteckt und werden per Reflexion und `java.lang.reflect.Proxy` genutzt (Quelltext des Automaten, gelesen). Die 33 Erfolge gelten für diesen Weg. Ob der Schalter für versteckte API-Prüfungen (`--no-hidden-api-checks`) in den einzelnen Läufen gesetzt war, geht aus den Protokollen nicht hervor. Die WPA3-Ergebnisse für Android 10 stammen aus diesem Weg. Der öffentliche WPA3-Weg auf Android 10 ist nicht gemessen.
- **Gast-Weg der App:** Maßgeblich für die Entscheidung ist die Quote von 3 von 25. Die Gründe für den Ausfall sind nicht geklärt.
- **Testcode-Stand:** Der Testcode änderte sich während der Messung (z. B. Wiederholung der Registrierung, Varianten). Frühe Läufe (Z1, Z2) laufen ohne Registrierungswiederholung. Läufe sind nur eingeschränkt vergleichbar.
- **Uhrzeit:** Verlustzeiten vergleichen Uhren zweier Geräte. Die Uhrversätze wurden nicht in den Protokollen erfasst. Die einzige Verlustbeobachtung im Oberflächenweg ergibt eine negative Differenz von 1,02 s. Sie kann nur stimmen, wenn der Gast-Uhr mindestens rund 1 s nachgeht. Der Wert 0,43 s aus dem normalen WLAN ist unkorrigiert und deshalb nicht belastbar.
- **Internet-Prüfung:** Validierung des Standardnetzes, kein Abruf.
- **Stichprobe:** ein Kernfall-Lauf, 1 bis 10 Versuche je Richtung und Variante.
- **Android-Versionen:** Angabe des Nutzers, nicht protokolliert.
- **Keine Browser-, VPN- und Dauermessungen.**

## 6. Fehlversuche und Irrwege

- **Frühe Zuordnungsläufe (Z1, Z2):** 8 von 8 Versuche ohne Netz („nicht verfügbar“). Vermutlich Testcode-Stand, nicht geprüft.
- **Bedienfehler im Gast-Lauf (Note 20 als Gast, Z4):** 4 Läufe brachen bei der Bedienung ab (Oberflächenelement nicht gefunden). Kein Netzbefund. Nicht gewertet.
- **Diagnose WPA2 und WPA3 (Zeitlimit 90 s, Gast überwiegend Xperia):** WPA2 8 von 8 ohne Verbindung, WPA3 7 von 7 ohne Verbindung. Ein WPA3-Lauf war auf dem Note 20 nicht möglich (API unter 31). Ursache offen. Der Diagnosepfad ist ein anderer als der Zuordnungspfad.
- **Folgeverbindungen ohne Treffer:** 2 Fälle (Note 20 → Xperia, Variante b). Verbindung ohne Treffer-Rückruf. Nicht gewertet.
- **Unvollständige Läufe:** 6 Gastläufe ohne Ergebnis oder abgebrochen nach der Registrierung. Nicht gewertet.
- **Wiederholungsreihe R4 (Xperia → Honor):** 5 Gastsitzungen ohne Gastdaten. R5 und R6 nur als Konsolenmeldung „Hotspot nicht bereit“ (10 Meldungen), ohne Protokollzeilen.
- **Hotspot-Ende nicht bestätigt:** 11 Sitzungen mit „nein“, 3 ohne Eintrag.
- **Zuordnungsweg Note 20 als Gast über Oberfläche:** 0 von 3 (Fehlversuche).

## 7. Korrekturen gegenüber den Vorberichten

| Vorbericht | Befund aus den Protokollen |
|---|---|
| Kernfall Honor: Internet in 30 von 30 Proben | bestätigt (n=1 Lauf) |
| WLAN neben dem Hotspot: Honor ja, Note 20 ja, Xperia nein | bestätigt (18 von 19, 46 von 47, 0 von 26) |
| Hotspot-Sicherheit: Note 20 WPA2-PSK, Xperia und Honor WPA2/WPA3-Übergang | bestätigt. Note-20-Angabe stammt aus der Gast-Sicht (18 Erfolge), der Gastgeber meldete „unbekannt“. |
| „alle auf 2,4 GHz“ | Gast-Sicht in allen 33 Erfolgen. Gastgeber-Status nur für Honor (19 von 19). Xperia und Note 20 als Gastgeber: „unbekannt“. |
| Beitritt über programmatische Auswahl: alle 6 Paare erfolgreich | bestätigt, aber über den Treffer-Rückruf (versteckte Schnittstellen). Gast-Weg der App: 3 von 25. |
| Gast Android 10 nur mit WPA3 auf Übergangsnetzen | bestätigt (WPA3 7 von 7, WPA2 0 von 6). Gilt für den versteckten Weg. |
| Gäste mit Android 14 und 16 mit WPA2 | WPA2 und WPA3 gelangen beide. Korrektur: nicht nur WPA2. |
| Je 5 Wiederholungen für Note 20 → Xperia, Note 20 → Honor, Xperia → Note 20 | bestätigt (je 5 von 5). Xperia → Honor (5 Sitzungen) hat keine Gastdaten und fehlt im Vorbericht. |
| Oberfläche: erster Beitritt Honor → Xperia 4,2 s und Note 20 → Xperia 8,0 s | bestätigt. Ergänzt: 3 von 25 insgesamt, 22 Fehlschläge, Beitritt zweite Sitzung Honor → Xperia 5,8 s. |
| Erneute Beitritte „in derselben Sitzung“, 0 von 4 | Nach dem Skript je Beitritt neue Hotspot-Sitzung. Korrekt: 0 von 5 nach dem ersten Erfolg, 0 von 3 in einer zweiten Serie. |
| Zeit bis zum ersten Treffer 2 bis 33 s, 30 s Zeitlimit zu knapp | Nicht reproduziert. Treffer-Rückruf 0,03 bis 26,4 s (Median 3,7 s). Verbindung ab Start 6,4 bis 32,5 s (Median 9,8 s). Zwei Erfolge über 30 s. Das 30-s-Limit ist knapp, erklärt aber nicht alle Fehlschläge. |
| Normales WLAN Note 20 → Xperia 5 von 5 | bestätigt (wlan.verfuegbar 5 von 5). Der Gast meldete „verfügbar“, nicht „Internet“. |
| Verlustmeldung 0,43 s nach dem Hotspot-Ende | nicht belastbar, unkorrigiert (Abschnitt 5). |
| Xperia „kommt von selbst zurück“ | Hinweis aus der passiven Aufzeichnung (65 von 65 Proben), Hotspot-Ende dort nicht protokolliert. |
| Frühere Handversuche scheiterten durchgehend | nicht überprüfbar. Im Belegordner liegt nur die passive Aufzeichnung. |
| nicht im Vorbericht | Kontrolllauf Note 20 ohne SIM: 0 von 30. Diagnose WPA2 8 von 8, WPA3 7 von 7 ohne Verbindung. Gast-Weg der App mit Note 20 als Gast 0 von 3. |

## 8. Offene Punkte

- **Gast-Weg der App:** Ursache für 22 Fehlschläge (`UNAVAILABLE_NETWORK`), in 18 davon ohne Systemdialog.
- **Öffentlicher WPA3-Weg auf Android 10:** nicht gemessen. Die Ergebnisse stammen aus versteckten Schnittstellen.
- **Nicht gemessen:** M1 (30 Minuten), M8 (2 Stunden), M3, M4, M5, M7.
- **Verlustzeit (M9):** Uhrversatz erfassen, bevor Zeiten verglichen werden.
- **Hotspot-Ende:** 14 Sitzungen ohne eindeutige Bestätigung.
- **Android-Version:** in den Protokollen erfassen.
- **Schwellen M1 bis M9:** vom Nutzer bestätigen (KONZEPT-M4, Abschnitt 13).

## Belege

Zwei Messreihen (Automat 613 Einträge, Beitritts-Reihe 2 160 Einträge), eine passive Aufzeichnung (432 Proben, drei Geräte) und Konsolenausgaben beider Reihen. Testcode: Pull Request #79 (Automat, mit Stand von PR #76). Die Auswertung erfolgte per Skript, nur Zahlen und feste Wörter. Die Quelltext-Auszüge zu den Android-Versionen 10, 14 und 16 wurden in dieser Auswertung nicht geprüft.
