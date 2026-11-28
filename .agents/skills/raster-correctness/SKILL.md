---
name: raster-correctness
description: Verify actual TIFF, BigTIFF, GeoTIFF and COG raster semantics, codecs, georeferencing, CRS, transport, writer and failure behavior.
---

# Raster-Korrektheit

Bestimme den betroffenen Vertrag und wähle die kleinste geeignete Fixture.
Prüfe nur relevante, unterstützte Varianten; für nicht unterstützte Varianten
muss ein klarer Fehler oder ein explizit dokumentierter Teilumfang vorliegen.
Bei nicht unterstützter Georeferenzierung kann etwa der Zugriff im Pixelraum
verfügbar bleiben. Erweiterung des Umfangs ist kein impliziter Auftrag.

- TIFF/BigTIFF: beide Byte-Reihenfolgen, Inline-/Offset-IFD-Werte, unsigned
  Offsets und Counts, Grenzen, Zyklen/ungültige Verweise, Tiles/Strips,
  Randblöcke und Fenster über Blockgrenzen. Prüfe integer overflow vor
  Multiplikationen, Casts, Allokation und Zugriff. Trenne EOF von Formatfehlern.
- Samples/Codec: vergleiche rohe Werte im tatsächlichen Datentyp (Float32,
  Float64 und unsigned Typen ohne Präzisionsverlust), Bandreihenfolge,
  PlanarConfiguration, gültige Predictor-/Codec-Kombinationen, NoData
  (inkl. NaN), gegebenenfalls Scale/Offset, Alpha, Masken und Bandnamen.
  Keine stille Umwandlung von Datenfehlern in NoData. Begrenze die erwartete
  dekomprimierte Blockgrösse; fehlerhafte oder abgeschnittene Blöcke ablehnen.
- GeoTIFF: PixelIsArea/PixelIsPoint, Ecke vs. Zentrum, Achsen, negative
  Y-Richtung, affine Transformation und GeoKeys getrennt von CRS-Auflösung
  prüfen. Horizontales und vertikales CRS unterscheiden. Unbekannte gültige
  GeoKeys bei unterstütztem Metadaten-Roundtrip erhalten; unbekannte CRS
  nicht annehmen. Keine Gleichheit anhand blossen Namens oder ungeprüfter
  WKT-EPSG-ID behaupten. Für HAG vertikale Kompatibilität nicht verschweigen.
- Rasteroperationen: Randkonvention, gültige Nachbarn, NoData, Rundung,
  Resampling und Overviews anhand bekannter Werte prüfen. Originalauflösung
  darf nicht unbemerkt durch eine Overview ersetzt werden.
- HTTP/COG: `206`, Content-Range, tatsächliche Länge und Identität der Quelle
  (verfügbare Validatoren) prüfen; kein stiller Full-Download-Fallback.
  Tests mit lokalem Range-Server, relevanten Requests, Retry/Abbruch und
  begrenzten Bytes. COG-Ausgabe mit externem Validator und GDAL öffnen;
  IFD-Anordnung, Overview-Pyramide, Tile-Offsets und Pixel kontrollieren.
- Writer: vollständige Metadaten und Werte vergleichen, einschliesslich
  Randblöcken; Fehler oder Abbruch dürfen keine Teil-Zieldatei publizieren.
  Temporäre Dateien und Ressourcen zuverlässig entfernen. Keine Tests, die
  nur die eigene Implementierung gegen sich selbst prüfen.

Verwende kleine deterministische Fixtures und unabhängige Erwartungen. Nutze
GDAL zur Fixture-Erzeugung und zum Referenzvergleich, wo es die Variante
abdeckt. GDAL bleibt ein Entwicklungs- und Testwerkzeug. Dokumentiere tatsächlich
verglichene Werte, Toleranzen und Formatgrenzen im Etappenprotokoll.
