---
name: raster-correctness
description: Verify raster values, GeoTIFF and COG metadata, codecs, grids, CRS, resampling, statistics, transport, writer and failure behavior against independent references.
---

# Raster-Korrektheit

Bestimme den betroffenen Vertrag. Wähle kleine deterministische Fixtures
und unabhängige Erwartungen für die relevanten Varianten. Nutze GDAL zur
Erzeugung und zum Gegencheck, wo es die Variante abdeckt. Begründe bei
abweichender Semantik die analytischen Sollwerte. Dokumentiere den
unterstützten Teilumfang und prüfe die Ablehnung unzulässiger Eingaben.

## Dateien und Metadaten

- Prüfe bei TIFF und BigTIFF beide Byte-Reihenfolgen, Inline- und Offset-Werte
  der IFDs, unsigned Offsets und Counts, Zyklen, ungültige Verweise, Tiles,
  Strips, Randblöcke und blockübergreifende Windows. Prüfe Überläufe vor
  Multiplikation, Cast, Allokation und Zugriff. Trenne EOF von Formatfehlern.
- Vergleiche Rohwerte im gespeicherten Typ einschliesslich Float32, Float64
  und unsigned Werten, Bandreihenfolge, PlanarConfiguration und zulässige
  Predictor-/Codec-Paare. Begrenze die dekomprimierte Blockgrösse. Defekte
  oder abgeschnittene Blöcke müssen scheitern. Datenfehler sind kein NoData.
- Unterscheide fehlendes NoData, explizites NaN und numerische Sentinels.
  Vergleiche pro Band Beschreibung, Einheit, Scale, Offset, Farbbedeutung,
  Alpha und effektive Maske vor und nach der Operation. Eine CRS-Einheit
  ersetzt keine explizite Bandeinheit. Prüfe bei nicht darstellbarer
  Semantik die Fehlermeldung und den unveränderten Zielzustand.
- Öffne geschriebene COGs mit dem externen Validator und GDAL. Kontrolliere
  IFD-Reihenfolge, Tile-Offsets und Pyramide. Prüfe am Hauptbild und direkt
  an **jeder Overview** Abmessungen, Rohwerte, `GetNoDataValue()`,
  `GetMaskBand()` und gültige Extremwerte. Verwende gültige Pixel sowie
  vollständig und teilweise ungültige Gruppen. Die Vererbung im eigenen
  Reader kann fehlende Tags verdecken.

## Georeferenzierung und Operationen

- Prüfe PixelIsArea und PixelIsPoint, Ecke und Zentrum, negative Y-Richtung,
  affine Transformation und GeoKeys getrennt von der CRS-Auflösung. Erhalte
  unbekannte gültige GeoKeys beim unterstützten Roundtrip.
- Prüfe die Raster-Integration von `ch.so.agi.crs` anhand echter Dateien.
  Prüfe horizontale und vertikale CRS separat. Unterscheide fehlende,
  deklarierte unaufgelöste, widersprüchliche und übereinstimmende Angaben.
  Bei HAG mit WKT und beim Alignment müssen zwei deklarierte Höhenbezüge
  nachweislich übereinstimmen. Prüfe auch den zulässigen Fall eines fehlenden
  Höhenbezugs. Name oder WKT-EPSG-ID allein belegen keine Gleichheit.
- Prüfe halboffene Grenzen und beide Seiten einer inneren Kante. Für gültige
  Grids gilt `column(centerX(i)) == i` und `row(centerY(j)) == j`. Nearest auf
  demselben Grid ohne Sentinel-Wechsel erhält die Rohwerte. Teste grosse
  Ursprünge, kleine Schritte, Grenzen nahe null und ungerade Overview-Grössen
  mit nicht ganzzahligen Schrittverhältnissen. Pixel-Clip braucht keine Zentren.
- Prüfe Resampling mit bekannten Nachbarn, Gewichten, Rundung und
  Sentinel-Kollisionen. Originalauflösung und explizite Overview-Auswahl
  getrennt prüfen. Teste Aggregationen auf Auslöschung, Überlauf und die
  jeweilige Behandlung von NoData, NaN und Unendlichkeiten.

## Transport und Publikation

- Prüfe HTTP `206`, Content-Range, Länge und Identität anhand verfügbarer
  Validatoren. Teste mit lokalem Range-Server Requests, übertragene Bytes,
  Retry, Abbruch und Quellenwechsel. Kein stiller vollständiger Download.
- Vergleiche beim Writer die fertige Datei einschliesslich der Randblöcke.
  Prüfe Alias-Schutz, atomare Publikation, Fehler, Abbruch, Ressourcenschluss
  und Entfernung temporärer Dateien. Halte verglichene Werte, Toleranzen und
  Formatgrenzen gemäss [Auftrag](../../../AGENTS.md#prüfungen-nach-auftrag) fest.
