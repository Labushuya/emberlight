# ADR 0028: Im vorhandenen WLAN nur das eigene

Stand: umgesetzt, Gerätetests offen (Testkatalog Abschnitt 19).

## Anlass

Im vorhandenen WLAN überträgt die App unverschlüsselt (HTTP). Grundsatz des Nutzers: „Emberlight soll private Medien ausschließlich untereinander versenden und kein "öffentliches" Netz jeglicher Art nutzen.“

## Entscheidungen

1. **Ohne Passwort gesperrt.** Offen, „Enhanced Open“ (OWE, jeder kann beitreten), OSEN und WEP (leicht zu knacken): kein Server, auch nicht nach Bestätigung. Die App bietet den eigenen Hotspot an.
2. **Sonst einmal fragen.** „Ist das dein eigenes WLAN?“ Nur „Ja“ wird gemerkt. „Nein“ und Schließen werden nirgends festgehalten.
3. **Unbekannt heißt fragen**, mit dem Hinweis, kein WLAN ohne Passwort zu verwenden.
4. **Eine Stelle.** `SpaceRunner.bind()` ist der einzige Aufruf von `LocalServer.start`. Dort steht die Prüfung (`RunHost.wifiVerdict`, ohne Vorgabewert). Oberfläche und `SpaceRunner.start` prüfen zusätzlich früh, damit der Grund sichtbar wird. `WifiGateGuardTest` schlägt fehl, wenn ein zweiter Weg entsteht.
5. **Wechsel im Betrieb.** Gleiche IPv4-Adressen reichen nicht. Ein neuer Verbindungsaufbau (`Network.getNetworkHandle`) muss erlaubt sein, sonst pausiert der Server. Aus der Pause kommt man mit „Hier fortsetzen“ (mit Frage) oder neu mit dem eigenen Hotspot.
6. **Keine neue Berechtigung, kein Standort.** `ACCESS_WIFI_STATE` hat die App schon über `share:network`; `share:server` nennt sie jetzt auch.

## Sicherheitsart ohne Standort

| Android | Quelle | Ergebnis |
| --- | --- | --- |
| ab 12 (API 31) | `NetworkCapabilities.transportInfo` als `WifiInfo.getCurrentSecurityType()` | bekannt |
| 10 und 11 (API 29, 30) | keine öffentliche Quelle ohne Standort | unbekannt, es wird gefragt |
| 8 bis 9 (API 26 bis 28) | `getConnectionInfo().networkId` in `getConfiguredNetworks()` | offen, WEP oder geschützt |

Belege: [`WifiInfo`](https://developer.android.com/reference/android/net/wifi/WifiInfo#getCurrentSecurityType()); in AOSP kopiert der Schwärzungs-Konstruktor `mSecurityType` unverändert, während SSID, BSSID und `networkId` geschwärzt werden ([WifiInfo.java, android14](https://android.googlesource.com/platform/packages/modules/Wifi/+/refs/heads/android14-release/framework/java/android/net/wifi/WifiInfo.java)). Android 9: `getConfiguredNetworks` verlangt nur `ACCESS_WIFI_STATE`, `getConnectionInfo` schwärzt SSID und BSSID, nicht `networkId` ([WifiServiceImpl.java, pie](https://android.googlesource.com/platform/frameworks/opt/net/wifi/+/refs/heads/pie-release/service/java/com/android/server/wifi/WifiServiceImpl.java)). Ab Android 10 ist die Liste für normale Apps leer ([Datenschutz-Änderungen](https://developer.android.com/about/versions/10/privacy/changes#configure-wifi)).

## Wiedererkennen ohne Netzname

Ohne Standort gibt es weder SSID noch BSSID. `LinkProperties` wird für normale Apps nur um Captive-Portal-Angaben gekürzt ([ConnectivityService.java](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/android14-release/service/src/com/android/server/ConnectivityService.java), `linkPropertiesRestrictedForCallerPermissions`). Adressbereich, DNS und Domain sind auf Routern desselben Modells gleich und zählen allein nicht.

**Merkmal:** die IPv6-Link-Local-Adresse des Standard-Gateways, wenn sie aus der Hardware-Adresse (EUI-64) oder zufällig gebildet ist. `fe80::1`, andere von Hand vergebene Kennungen und virtuelle Adressen (VRRP, HSRP) zählen nicht. Gespeichert wird `HMAC-SHA256(Salz, IPv4-Gateway/Präfix/Merkmal)` mit zufälligem Salz in `emberlight.wifi-trust`, vom Backup ausgeschlossen wie alle Einstellungen. Nichts davon steht im Log.

**Stabilität:** EUI-64 bleibt, solange der Router derselbe ist. Zufällige Kennungen nach RFC 7217 bleiben je Präfix gleich; ein Router, der bei jedem Neustart neu würfelt, führt zu einer neuen Frage.

**Geprüft und verworfen:** DHCP-Server-Adresse und DNS (gleich je Modell), globale IPv6-Präfixe (wechseln), ULA-Präfix (bei manchen Routern fest `fd00::/64`; möglich als spätere Ergänzung), Gateway-MAC (seit Android 10 nicht lesbar), `NetworkCallback` mit `FLAG_INCLUDE_LOCATION_INFO` (braucht Standort).

## Wann erneut gefragt wird

„Einmal fragen“ gilt nicht, wenn
- der Router kein IPv6 ankündigt oder nur `fe80::1` und Ähnliches nutzt: Die Antwort gilt für diese Verbindung, solange der Prozess lebt. Nach neuem Verbinden, Neustart der App oder Dienst-Neustart wird erneut gefragt, ein laufender Space pausiert dann.
- Router, Router-Adresse, Gateway oder Präfix sich ändern.
- App-Daten gelöscht oder „Gemerkte WLANs vergessen“ gewählt wurde.

Kommt die IPv6-Ankündigung nach einem Wiederverbinden verzögert, pausiert der Server kurz und läuft dann von selbst weiter.

## Grenzen

- Das Merkmal ist eine Wiedererkennung, kein Nachweis. Wer das WLAN betreibt und die Adresse absichtlich nachbildet, wird nicht erkannt. Verschlüsselung (TLS) ersetzt das nicht.
- Auf Android 10 und 11 kann die App ein WLAN ohne Passwort nicht sperren, nur fragen.
- Zwischen einem WLAN-Wechsel und der Meldung des Systems lauscht der Server für einen kurzen Moment noch auf der alten Adresse.
- Der Debug-Einstieg (ADR 0014) unterliegt derselben Prüfung: Im Test-WLAN muss einmal in der App bestätigt worden sein.
