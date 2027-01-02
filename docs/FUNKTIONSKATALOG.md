# Funktionskatalog

Jede für die Nutzerin bzw. den Nutzer sichtbare Funktion der App, aus dem Code ermittelt (Stand: Paket 4, Dezember 2026). Er ist der Maßstab für Rückbau und Ausbau.

Die App läuft ab Android 10 ([ADR 0030](adr/0030-mindestens-android-10.md)). Wege nur für Android 8 und 9 sind entfallen, die Funktionen selbst bleiben alle.

**Einstufung zum Umbau**

- **unberührt**: kein gemeinsamer Code mit dem Umbau.
- **grenzt an**: teilt Code, Datenbank, Dienst, Ressourcen, Navigation, Berechtigungen oder Lizenzen mit dem, was sich ändert.
- **entfällt planmäßig**: wird entfernt oder archiviert.

**Lücke**: "nein" heißt, ein automatischer Test hält das Verhalten fest. "ja" nennt, was offen ist. "Gerät" heißt, dass sich das nur auf einem echten Gerät prüfen lässt.

Testklassen ohne Modulangabe liegen im Modul der Funktion. **Neu** markiert Tests, die mit diesem Katalog dazugekommen sind.

## 1 Private Galerie

Die Galerie liest den Medienspeicher und verändert ihn nie. **Nicht vorhanden** sind: Import, Suche, wählbare Sortierung, eigene Alben, Mehrfachauswahl, Teilen oder Export aus der Galerie, Löschen, Papierkorb, Schutz oder Sperre.

| Nr | Funktion | Wichtigste Dateien | Tests | Lücke | Umbau |
|---|---|---|---|---|---|
| G1 | Zeitleiste nach Tagen, neueste zuerst, "Heute" und "Gestern" | `GalleryContent`, `TimelineGrouper`, `MediaGrid` | `TimelineGroupingTest`, `TimelineGroupingCacheTest`, `TimelineIndexTest`, `GalleryScreenTest`, `GalleryScreenshotTest` | nein | unberührt |
| G2 | Spalten per Zwei-Finger-Geste und über Bedienhilfen ändern, Stufe wird gemerkt | `PinchZoom`, `ZoomLevels`, `ZoomLevelStore` | `ZoomMathTest`, `ZoomLevelsTest`, `ZoomLevelResolveTest`, `GalleryZoomUiTest`, **neu** `StoredGallerySettingsUpgradeTest` | nein | unberührt |
| G3 | Schnell-Scrollleiste | `FastScrollBar` | `FastScrollMappingTest`, `FastScrollGripTest` | nein | unberührt |
| G4 | Alben je Ordner, "Sonstige" zuletzt, Reiter Fotos und Alben | `AlbumGrid`, `AlbumOrdering`, `GalleryViewModel` | `AlbumOrderingTest`, `AlbumCardTest`, `GalleryTabsTest`, `MediaIndexTest`, `AlbumScreenshotTest` | nein | unberührt |
| G5 | Album öffnen, Zurück, gelöschtes Album | `AlbumScreen`, `AlbumDetailViewModel` | `AlbumContentTest`, `AlbumDetailViewModelTest`, `app` `EmberlightAlbumNavigationTest` | nein | grenzt an (Navigation) |
| G6 | Vollbild: Wischen, Zoom, Zurück mit Übergang, Leisten ein und aus | `ViewerOverlay`, `ViewerImagePage`, `SwipeDismiss`, `HeroGeometry` | `Viewer*ComposeTest`, `Overlay*PhaseTest`, `HeroGeometryTest`, `ScreenPreviewRequestTest`, `Viewer*ScreenshotTest`, `app` `EmberlightViewerNavigationTest` | nein | unberührt |
| G7 | Video mit Ton: Abspielen, Pause, Stumm, Position | `ViewerVideoPage`, `VideoPlayback`, `ViewerPlaybackViewModel` | `VideoPlaybackTest`, `ViewerPlaybackViewModelTest` | Gerät (echte Wiedergabe und Ton) | unberührt |
| G8 | Angaben zum Medium (Datum, Datei, Auflösung, Kamera) | `ViewerInfoSheet`, `MediaDetails`, `InfoFormats`, `PhotoExifSource` | `InfoFormatsTest`, `MediaDetailsMappingTest`, `PhotoExifMappingTest`, `ViewerInfo*Test` | nein | unberührt |
| G9 | Medien lesen und bei Änderungen aktualisieren | `core:media` `MediaStoreMediaRepository`, `MediaIndex` | `MediaStoreMediaRepositoryTest`, `ContentResolverMediaStoreGatewayTest`, `MediaStoreQueryTest`, `MediaIndexPerformanceTest`, `MediaThumbnailFetcherTest` | nein | unberührt |
| G10 | Die Galerie wird nie verändert | gesamter Produktionscode | **neu** `app` `GalleryWriteAccessGuardTest`, **neu** `share:export` `GallerySurvivesSpaceCleanupTest`, Build-Prüfungen zur Isolation | nein | grenzt an |

## 2 Berechtigungen, Sprache, Über, Installation

| Nr | Funktion | Wichtigste Dateien | Tests | Lücke | Umbau |
|---|---|---|---|---|---|
| A1 | Medien-Berechtigung: erklären, fragen, Einstellungen öffnen | `PermissionViews`, `PermissionLaunch`, `PermissionPromptStore` | `MediaPermissionsTest`, `GalleryViewModelTest`, `GalleryWiringTest`, **neu** `StoredGallerySettingsUpgradeTest` | Gerät (Systemdialog) | grenzt an (Berechtigungen) |
| A2 | Teilzugriff ("ausgewählte Fotos"), fehlende Videos oder Fotos | `PermissionViews`, `MediaAccess` | `MissingMediaTypesTest`, `GalleryScreenTest`, `GalleryScreenshotTest` | Gerät | unberührt |
| A3 | Leere Galerie | `MediaStateBody` | `GalleryScreenTest` | nein | unberührt |
| A4 | Untere Leiste bzw. Schiene: Galerie und Spaces, Zurück | `EmberlightApp`, `TopLevelDestination` | `app` `EmberlightAppNavigationTest`, `EmberlightAppScreenshotTest`, `MainActivitySmokeTest` | nein | grenzt an (Navigation) |
| A5 | Deutsch und Englisch, Sprache je App über die Systemeinstellung | `values`, `values-de`, `generateLocaleConfig` | **neu** `app` `ResourceTextParityTest`, DE- und EN-Goldens, Lint | Gerät (Umschalten in den Systemeinstellungen) | grenzt an (Ressourcen) |
| A6 | "Über & Lizenzen": Version, Quellcode, Bibliotheken, Schriften, GPL | `app/about/*`, `GalleryOverflowMenu` | `AboutScreenTest`, `AboutLicensesTest`, `AboutScreenScreenshotTest`, `AboutNavigationTest` | nein | grenzt an (Lizenzen) |
| A6a | Einstellungen: Speicher der App (App, Daten ohne Cache, Zwischenspeicher, Gesamt), beendete Spaces mit Belegung und Löschdatum, Reste aufräumen nur bei Resten (gesperrt bei Sitzung, Übertragung, Übernahme) | `settings/*`, `GalleryOverflowMenu` | `LeftoverCleanerTest`, `StorageModelTest`, `SettingsContentTest`, `SettingsNavigationTest`, `SettingsPhoneDeScreenshotTest`, `SettingsPhoneEnScreenshotTest`, `SpaceExportQueueTest` | ja (Werte gegen App-Info, Sperren, Sprung) | grenzt an (Spaces, Übernahme) |
| A7 | Berechtigungen, Dienste, exportierte Komponenten, kein Backup | Manifeste, `data_extraction_rules.xml` | **neu** `app` `ManifestContractTest` | Release-Manifest nur über `checkReleaseManifest…` | grenzt an |
| A8 | Update über die alte Version: nichts geht verloren | `SpacesDatabase`, Einstellungen, `noBackupFilesDir` | **neu** `PublishedReleaseUpgradeTest`, `Stored*UpgradeTest` (5 Module), `SpacesDatabaseMigration*Test` | Gerät (`install -r`) | grenzt an (Datenbank) |

Es gibt keinen Einstellungsbildschirm, keine Sicherung bzw. Wiederherstellung (`allowBackup="false"`) und keinen In-App-Updater.

## 3 Spaces: Gastgeber

| Nr | Funktion | Wichtigste Dateien | Tests | Lücke | Umbau |
|---|---|---|---|---|---|
| S1 | Liste, leerer Zustand, Liste mit Detail auf breiten Displays | `SpacesScreen`, `SpacesListViewModel` | `SpacesScreenTest`, `SpacesListViewModelTest`, `SpacesScreenshotTest` | nein | grenzt an |
| S2 | Anlegen und Entwurf bearbeiten: Name, Vorschlag, Farbe, Laufzeit, Frist, Speicherlimit, Verwerfen | `SpaceEditScreen`, `SpaceEditViewModel`, `SpaceForm` | `SpaceEditScreenTest`, `SpaceEditViewModelTest`, `SpaceFormTest`, `NameIdeasTest`, `SpaceUntilPickersTest` | nein | unberührt |
| S3 | Titelbild wählen (System-Auswahl), Standort entfernen | `SpaceCover`, `SpaceCoverStore` | `SpaceCoverStoreTest`, `SpaceStorageCoversTest` | Gerät (Auswahldialog) | unberührt |
| S4 | Space aus Vorlage | `SpaceTemplate` | `SpaceTemplateTest`, `SpaceEditTemplateTest` | nein | unberührt |
| S5 | Detail, Entwurf löschen | `SpaceDetailScreen`, `SpaceDetailViewModel` | `SpaceDetailScreenTest`, `SpaceDetailViewModelTest`, `SpaceRepositoryTest` | nein | grenzt an |
| S6 | Jeder Gastgeber-Bildschirm erreichbar, Zurück führt zurück | `SpacesNavigation`, `EmberlightApp` | **neu** `app` `EverySpaceScreenReachableTest` | nein | grenzt an (Navigation) |
| S7 | Einrichtung: Benachrichtigung, lokales Netz, Akku, Hersteller-Einstellung | `SpaceSetupScreen`, `SetupChecks`, `OemSettings`, `AndroidSetup` | `SetupChecksTest`, `HotspotSetupChecksTest`, `AndroidSetupTest`, `OemSettingsLauncherTest`, `SpaceSetupViewModelTest`, **neu** `StoredSpaceSettingsUpgradeTest` | Gerät (Hersteller-Dialoge) | grenzt an (Berechtigungen) |
| S8 | Starten im eigenen Hotspot (einziger Netzweg, ADR 0028), Abbruch bei Fehler, Hilfe bei Fehlern | `SpaceStarter`, `SpaceRunner`, `share:network` | `SpaceStarterTest`, `SpaceRunnerTest`, `HotspotControllerTest`, `AndroidHotspotPlatformTest`, `HostFlowStateTest`, `ServerIsolationPluginTest` | Gerät (echter Hotspot) | grenzt an (Dienst) |
| S9 | Zugangsdaten des Hotspots: stehen nur noch im QR-Code (kein WLAN-Code, kein Abtippen, ADR 0032) | `HotspotSections`, `HostInvite` | `HotspotSectionsTest`, `HostInviteTest` | nein | entfallen in Paket 3a |
| S10 | Ein QR-Code für emberlight (`#e2=`), erneuern | `HostInvite`, `InviteQr`, `SpaceHostSections`, `share:space/invite` | `HostInviteTest`, `InviteQrTest`, `InviteQrFormatTwoTest`, `InviteCodecTest`, `SpaceHostInvite*ScreenshotTest` | Keystore und Kamera: Gerät | geändert |
| S11 | Laufender Space: Zustand, Restzeit, Speicher, Adresse | `SpaceRunningScreen`, `SpaceRunningViewModel` | `SpaceRunningUiStateTest`, `SpaceRunningViewModelTest`, `HostLiveUpdatesTest`, `SpaceRun*ScreenshotTest` | nein | grenzt an |
| S12 | Teilnehmer sehen und entfernen, auf Wunsch mit Uploads; Gastgeber-Namen sind reserviert | `SpaceHostSections`, `ParticipantRoster` | `ParticipantRosterTest`, `SpaceHostActionsTest`, `LiveAuthorizerTest`, `JoinApiTest`, `SpaceVaultTest` (Abschluss nach Entfernen), `HostNameReservedTest`, `ParticipantNameTest` | nein | grenzt an (Datenbank, neuer Beitritt) |
| S13 | Gastgeber fügt Fotos und Videos hinzu, mit Grenzen und Rückfrage zum Standort | `SpaceHostUpload`, `HostUploadViewModel`, `ContentHostUploadPort` | `HostUploadViewModelTest`, `HostUploadRulesTest`, `ContentHostUploadPortTest`, `SpaceVaultTest`, `ContentInspectorTest` | Gerät (Auswahldialog) | grenzt an |
| S14 | Grenzen: Speicherlimit, Geräte-Reserve, Dateigröße, Dateiart | `SpaceLimits`, `SpaceVault` | `SpaceVaultTest`, `SpaceRulesTest`, `ContentInspectorTest`, `UploadFileNameTest` | nein | grenzt an |
| S15 | Standort beim Hinzufügen entfernen | `share:space/location` | `LocationScrubberTest`, `*ScrubTest`, `HeifScrubberTest`, `ExternalToolCrossCheckTest` | nein | unberührt |
| S16 | Medienraster im Space, Filter Alle und Meine, Detail, Video, entfernen | `SpaceHostMedia`, `HostVideoDetail`, `HostMediaStore` | `HostMediaViewModelTest`, `HostMediaStoreTest`, `HostVideoPlaybackTest`, `HostMediaSectionOpenTest`, `SpaceVaultPreviewTest` | Gerät (Wiedergabe) | grenzt an |
| S17 | Pausieren durch das System erkennen und melden | `SpaceServerService`, `PauseDao` | `SpaceRunnerTest`, `SpaceRunRepositoryTest`, `SpaceRunScreenshotTest` | Gerät (echter Doze) | grenzt an (Dienst) |
| S18 | Unterbrochenen Space fortsetzen oder beenden, Neustart nach Prozess-Ende | `RestartPolicy`, `RunBeat` | `RestartPolicyTest`, `RunBeatStoreTest`, `SpaceServerServiceTest`, **neu** `StoredRunBeatUpgradeTest` | Gerät (Prozess-Ende) | grenzt an |
| S19 | Wartender Start, während der alte Space noch schließt | `QueuedStartStore`, `SpaceRunner` | `SpaceRunnerTest`, **neu** `StoredServerSettingsUpgradeTest` | nein | grenzt an |
| S20 | Verlängern | `SpaceExtendDialog` | `SpaceRunningViewModelTest`, `SpaceRunRepositoryTest`, `SpaceExtend*ScreenshotTest` | nein | grenzt an |
| S21 | Beenden mit Bestätigung, Ablauf | `SpaceRunner`, `SpaceRunPolicy` | `SpaceRunPolicyTest`, `SpaceRunnerTest`, `SpaceEndGraceSocketTest`, `SpaceClosureSocketTest`, **neu** `app` `NotificationTargetsTest` | nein | grenzt an |
| S22 | Benachrichtigungen des laufenden Space, Aktionen Öffnen und Beenden, Vorwarnung, Ende; Space-Name nicht auf dem Sperrbildschirm | `SpaceServerService`, `EndNotices` | `EndNoticesTest`, `SpaceServerServiceTest`, **neu** `NotificationTargetsTest`, `StoredServerSettingsUpgradeTest`, `SpaceServerServiceTest` (Sperrbildschirm) | Gerät (Darstellung) | grenzt an (Dienst) |
| S23 | Aufbewahrung: Frist, ändern, Erinnerung, "1 Tag länger" | `RetentionReminders`, `RetentionReceiver`, `RetentionWork` | `RetentionRulesTest`, `RetentionRepositoryTest`, `RetentionRemindersTest`, `RetentionReminderPlannerTest`, `RetentionWorkTest`, **neu** `NotificationTargetsTest` | Gerät (Wecker) | grenzt an (Datenbank) |
| S24 | Jetzt bzw. automatisch löschen: Eintrag, Medien, Verzeichnis und Titelbild ganz weg; Abbruch setzt beim Start fort (ADR 0021, Nachtrag 02.01.2027) | `SpacePurge`, `OrphanSpaceDirectories` | `SpacePurgeTest`, `OrphanSpaceDirectoriesTest`, `UploadAcrossPurgeTest`, `GallerySurvivesSpaceCleanupTest`, `RetentionDetailViewModelTest` | nein | grenzt an |
| S25 | Ausgewählte Medien in die Galerie übernehmen, mit Fortschritt | `SpaceExportScreen`, `SpaceExportWorker`, `SpaceExporter`, `MediaStoreExportSink` | `SpaceExporterTest`, `ExportSelectionTest`, `ExportNamesTest`, `SpaceExportViewModelTest`, `SpaceExportWorkerTest`, `MediaStoreExport*Test`, `ExportPurgeInteractionTest` | Gerät (echter Medienspeicher) | grenzt an |
| S26 | QR-Code anzeigen hält den Bildschirm an | `InviteQr` | keiner | ja, niedrig: Fensterflag | unberührt |
| S27 | Beitritt per App zulassen oder ablehnen (ADR 0031): Anfragen oben in der Laufansicht, Meldung, Entfernen mit neuem Code; „Einladung erneuern“ an der Karte bei gehäuften Ablehnungen | `JoinRequests`, `AdmissionRoutes`, `JoinRequestsSection`, `SpaceServerService`, `share:client` `JoinClient` | `JoinRequestsTest`, `AdmissionApiTest`, `SpaceJoinRequestsTest`, `SpaceJoinRequests*ScreenshotTest`, `SpaceServerServiceTest`, `ServerGatesMediaTest` | Gerät (Meldung, Sperrbildschirm) | neu |
| S28 | Server nur über TLS, keine Route ohne Zulassung, alte Browser-Zugänge ungültig (ADR 0034) | `KtorLocalServer`, `TlsFront`, `ServerPipeline`, `ParticipantRoster` | `AdmissionApiTest`, `TlsClientTest`, `TlsFrontTest`, `MediaApiTest`, `SpaceApiTest`, `PreviewApiTest`, `UploadSocketTest`, `LingeringCloseSocketTest`, `JoinBodySocketTest` | Gerät | neu |
| S29 | Nicht vollständig gelöschter Space: Chip „Nicht vollständig gelöscht“ und „Nochmal löschen“ an der Karte und in der Detailseite, ohne Rückfrage; laufende Löschung ohne Chip; automatisches Fortsetzen beim Start (ADR 0021, Nachtrag 02.01.2027 Teil 2) | `SpacesListViewModel`, `SpacesScreen` (`LeftoverAction`), `SpaceDetailScreen`, `SpacesDatabase` (`observeAll`, `observe`), `SpacePurge` | `SpaceLeftoverListTest`, `SpacePurgeTest` | ja (Abbruch zwischen den Schritten, Neustart) | grenzt an (Löschen, Übersicht) |
| S30 | Löschdatum beendeter Spaces: „Wird heute / morgen / am … gelöscht“ auf der Karte und in den Einstellungen, Sprache und Zeitzone des Geräts (ADR 0021, ADR 0035, Nachtrag 02.01.2027) | `DeletionDate.kt` (`deletionDay`, `formatDeletionDate`), `SpacesScreen`, `settings/StorageModel`, `settings/SettingsScreen` | `DeletionDateTest`, `SettingsContentTest` | ja (Datum in Jahreswechsel und Zeitzone) | grenzt an |

## 3b Spaces: Gast (ADR 0032, ADR 0033)

| Nr | Funktion | Wichtigste Dateien | Tests | Lücke | Umbau |
|---|---|---|---|---|---|
| B1 | Zwei Wege in der Liste: beitreten und erstellen, Hinweiskarte als Gast | `SpacesScreen` | `EverySpaceScreenReachableTest`, `Spaces*ScreenshotTest` | nein | neu |
| B2 | Code scannen, Kamera erst dann und höchstens einmal je Öffnen automatisch erfragt; fremde, alte, kaputte, abgelaufene Codes | `JoinScreen`, `QrScanner`, `ScanResult` | `ReadScanTest`, `DecodeQrTest`, `JoinPageTest`, `JoinPermissionTest` | Gerät (echte Kamera, Berechtigungsdialog) | neu |
| B3 | Verbinden mit dem Hotspot, Verschlüsselung, Zeitlimit, Wiederholen, Abbrechen | `GuestSession`, `AndroidGuestWifi` | `WifiAttemptsTest`, `GuestSessionTest`, `AndroidGuestWifiTest` | Gerät (Systemdialog, WPA2/WPA3) | neu |
| B4 | Anfragen, zugelassen, abgelehnt, verfallen, zurückgezogen, voll, falscher Schlüssel, neuer Code | `GuestSession`, `JoinClient` | `GuestSessionServerTest`, `GuestSessionTest`, `Join*ScreenshotTest` | nein | neu |
| B5 | Im Space, Entfernen und Ende erkennen, Verlassen | `GuestSession`, `JoinScreen` | `GuestSessionTest`, `GuestSessionServerTest`, `JoinScreenVisibilityTest` | nein | neu |
| B6 | Rückkehr nach Verbindungsverlust und nach dem Neustart der App | `GuestSession`, `GuestAccessStore` | `GuestSessionTest`, `GuestSessionServerTest`, `GuestAccessStoreTest` | Gerät (Xperia, Note 20) | neu |
| B7 | Entweder Gastgeber oder Gast | `DeviceRole` | `DeviceRoleTest`, `SpaceServerServiceTest`, `SpaceStarterTest` | nein | neu |
| B8 | Raster mit Vorschauen und Uploader, Vollbild, Video mit Vorspulen, neue Medien erscheinen von selbst (ADR 0033) | `GuestSpaceScreen`, `GuestSpaceViewModel`, `GuestDataSource`, `GuestMediaCache` | `GuestMediaTest`, `GuestDataSourceTest`, `GuestSessionServerTest`, `GuestSpace*ScreenshotTest` | Gerät (Wiedergabe) | neu |
| B9 | Hochladen aus der Fotoauswahl mit Fortschritt, Abbrechen, Fortsetzen, verständlichen Fehlern | `GuestTransfers`, `PickedSources` | `GuestSessionServerTest`, `TlsClientTest` | Gerät (Auswahl, 2 GiB) | neu |
| B10 | Herunterladen nach `Pictures/Emberlight/<Space>` (Videos auf Android 10 nach `Movies/Emberlight/<Space>`), ohne halbe Dateien und ohne Doppelte; nur innerhalb der angekündigten und erlaubten Größe | `GuestTransfers`, `GuestDownloads` | `GuestSessionServerTest`, `GuestDownloadsTest`, `GuestDownloadBoundsTest`, `GuestMediaTest` | Gerät (Medienspeicher) | neu |
| B11 | Dienst im Hintergrund mit Meldung und „Verlassen“, nur im Space; Benachrichtigungen höchstens einmal automatisch erfragt | `GuestService`, `GuestRuntime`, `GuestSpaceScreen` | `GuestServiceTest`, `GuestRuntimeTest`, `JoinPermissionTest` | Gerät (Display aus, Hersteller) | neu |
| B12 | Zwischenspeicher nur app-intern, verworfen bei Verlassen, Entfernen, Ende | `GuestMediaCache`, `GuestRuntime` | `GuestRuntimeTest` | nein | neu |

## 4 Entfallen

| Nr | Funktion | Stand |
|---|---|---|
| E1 | Modus "Vorhandenes WLAN" mit Wahl in der Einrichtung, WLAN-Prüfung, "WLAN weg", "Neues WLAN erkannt" | entfernt 29.12.2026, [ADR 0028](adr/0028-nur-eigenes-netz.md) |
| E2 | Gästeseite im Browser: Beitritt, Medien ansehen, Upload, Download | entfernt 30.12.2026, [ADR 0034](adr/0034-nur-noch-die-app.md); Archiv `archiv/gast-ohne-app` |
| E3 | Einladung als Link: kopieren, teilen, `#i=` | entfernt 30.12.2026; eine alte `#i=`-Einladung wird beim Scannen noch erkannt (`ReadScanTest`) |

Mit E2 sind zwei Möglichkeiten für Gäste weggefallen, die die Gast-App noch nicht hat: eigene Uploads zurückziehen und die Vorwarnung 10 bzw. 1 Minute vor dem Ende.

Debug- und Benchmark-Build (Demo-Bibliothek, Debug-Server) und das Messmodul `tools/netlab` sind keine Funktionen der veröffentlichten App.

## Prüfung bei Rückbau und Umbau

Jeder PR, der etwas entfernt oder umbaut:

1. **Liste**: Die Ausgabe von `scripts/pruefung-umbau.sh origin/main HEAD` steht im PR. Jeder entfernte oder umbenannte Test, jedes entfernte oder geänderte Golden, jeder entfernte Text, jede Änderung an Berechtigungen, Manifest, Room-Schema und Abhängigkeiten hat einen Grund.
2. **Bestand**: Funktionen mit "unberührt" oder "grenzt an" behalten ihre Tests unverändert. Muss sich ein solcher Test ändern, sagt der PR, welches Verhalten sich ändert.
3. **Manifest**: Ändert sich `app/src/test/resources/regression/manifest-*.txt`, ist das eine bewusste Änderung mit Grund. Der neue Stand liegt nach dem Testlauf unter `app/build/manifest-contract/`.
4. **Update mit Daten**: `PublishedReleaseUpgradeTest` und die `Stored*UpgradeTest` sind grün. Jede Schema-Änderung erhöht die Version und hat eine Migration. Mit jedem veröffentlichten Tag, der ein neues Schema trägt, kommt ein Fall dazu. Spalten und Tabellen mit Nutzerdaten werden nicht entfernt, ohne dass der PR das ausdrücklich nennt.
5. **Coverage**: nicht unter der Projektgrenze von 70 % Zeilen (`koverVerify`).
6. **Katalog**: Dieser Katalog wird im selben PR fortgeschrieben.

Auf dem Gerät prüft `install -r` über die vorherige Debug-App zusätzlich, dass nichts verschwindet (Skript außerhalb des Repos, nur mit selbst erzeugten Testbildern).
