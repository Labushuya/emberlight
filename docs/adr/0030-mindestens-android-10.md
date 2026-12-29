# 0030: Mindestens Android 10

Stand: 29.12.2026. Ändert `minSdk` aus [ADR 0001](0001-build-und-modulstruktur.md) (26) und die Aussage in der CLAUDE.md.

## Entscheidung

`minSdk 29`. Vom Nutzer ausdrücklich bestätigt.

## Grund

Der Beitritt per App braucht `WifiNetworkSpecifier`, den es erst ab Android 10 gibt. Mit einer Untergrenze gilt für alle dasselbe, und niemand installiert eine App, mit der er nicht beitreten kann.

## Folgen

- Auf Android 8 und 9 lässt sich die App nicht mehr installieren, auch nicht als reine Galerie. Vorhandene Installationen dort bleiben nutzbar, bekommen aber keine Updates.
- Entfallen: Vorschaubilder ohne `loadThumbnail`, die Übernahme als direkte Datei samt `WRITE_EXTERNAL_STORAGE`, `BitmapFactory` als alleiniger Dekoder, die Sonderfälle für Vordergrunddienst-Typ, MediaStore-Spalten und Videobilder.
- Bleibt: alles, was Android 10 braucht, besonders das prozessweite Halten der Hotspot-Reservierung (`Hotspots.shared`), der Rückfall auf `BitmapFactory` und `READ_EXTERNAL_STORAGE` bis API 32.
- `tools:netlab` behält `minSdk 26`: Messwerkzeug, keine Abhängigkeit zur App, nicht ausgeliefert.
