# Raster Java – Produktumfang und Etappen

Stand: 28. November 2026. Dieses Dokument definiert die vorgeschlagene
Arbeitsgrundlage. Nur die ausdrücklich beauftragte Etappe ist auszuführen.
B0 ist die reine Vorbereitung; die eigentliche Implementierung beginnt mit R0.

## Ziel und Grenzen

Eine eigenständige, kleine, speicherbeschränkte Java-Rasterbibliothek für
GeoTIFF, BigTIFF und COG. Primäre Verbraucher: `pointcloud-java` und
`terrainvis`. Hop ist ein späterer Verbraucher, dessen bestehende Verträge
nicht ohne separate Abnahme verändert werden.

- Bibliothek als JAR; kleine CLI als Beispiel, Diagnose und Abnahme für JVM
  und Native Image. Kein eigenes Anwendungsframework.
- Java 25 als Build-/GraalVM-Referenz, angestrebtes Library-Release-Level 21
  wegen der aktuellen Hop-Buildvorgabe. R0 prüft diese Entscheidung praktisch.
- JDK als Basis, optional nur eine begründete ZSTD-Dependency im ersten
  Produktumfang (Aircompressor Pure Java, kompatible Version in R1 ermitteln).
- numerische Datentypen ohne stillen Präzisionsverlust, Multiband und
  verlustfreie RGB/RGBA; Tiles/Strips, Window-Reads, Overviews, lokales/HTTP-I/O.
- Codecs V1: NONE, DEFLATE/ZLib (TIFF-Tags 8 und 32946), LZW, ZSTD.
  Predictor 1, 2, 3 in den jeweils gültigen Kombinationen. JPEG, PackBits,
  LERC, WebP, JPEG 2000, CCITT und weitere Codecs bleiben ausserhalb von V1.
- GeoKeys als eigenständige Metadaten; kleiner optional erweiterbarer
  textbasierter CRS-Katalog. Kein SQL-Datenbankzwang; keine vollständige
  Projektionsengine. WKT/GeoKey-Interoperabilität im beauftragten Umfang.
- Kein `java.desktop`, GeoTools, ImageIO-Ext, ImageN oder nativer
  Dritt-Codec im Kern. Kein generisches GIS- oder Image-Framework.
- Reprojektion, komplexe Farbräume, Paletten, JPEG und weitergehende
  Hop-Anforderungen sind getrennte spätere Entscheidungen. Kein Rückbau
  bestehender Hop-Funktionalität, nur weil die neue Bibliothek sie noch nicht hat.

## Reihenfolge

| Etappe | Lieferumfang |
|---|---|
| B0 | AGENTS.md, gemeinsame Codex-/OpenCode-Skills, Etappenplan und Etappenprotokoll. Kein Java-Code, kein Build. |
| R0 | Kleiner lokaler, numerischer TIFF-/GeoTIFF-Reader, CLI und echtes Native Binary. |
| R1 | Numerischer Reader: BigTIFF, weitere Typen, Multiband, LZW/ZSTD, Predictor 2/3. |
| R2 | Vollständigeres GeoTIFF-Metadatenmodell, GeoKeys, CRS-Katalog, NoData, PixelIsPoint, relevante WKT-Semantik. |
| R3 | Remote-COG, Overviews, begrenzter Cache, HTTP Range und parallele Window-Reads. |
| R4 | Eigener TIFF-/BigTIFF-/COG-Writer auf Basis des vorhandenen Hop-Codes; gemeinsame Codecs/Tagdefinitionen. |
| R5 | Benötigte Rasteroperationen: Sampling, Clip, Nearest/Bilinear/Max, Grid-Alignment, NoData-Verträge. |
| R6 | pointcloud-java: Integration und unabhängige PDAL/GDAL-Abnahme. |
| R7 | terrainvis: Integration und Regression grosser/paralleler Raster-Workloads. |
| R8 | Apache Hop: separates Integrationsaudit, bestehende Reprojektion/JPEG/Paletten bei Bedarf im bisherigen Backend erhalten. |

Der genaue Umfang und die Abnahme späterer Etappen werden vor ihrer
Beauftragung konkretisiert. Keine vorsorgliche Implementierung.

## R0 – verbindlich kleiner Reader-Prototyp

Ein Gradle-Groovy-Projekt mit Wrapper, Library und minimaler CLI ohne
zusätzliche Runtime-Dependencies. Classic TIFF (Magic 42), Little und Big
Endian, erster Haupt-IFD; Float32 IEEE, ein Band, Strips und Tiles,
NONE und beide DEFLATE-Tags, Predictor 1. Lesen kleiner Windows über
Blockgrenzen ohne Laden des gesamten Bildes.

Grundlegende GeoTIFF-Metadaten: Breite/Höhe, Datentyp, Compression,
Blockgrösse, `ModelPixelScaleTag`, `ModelTiepointTag`, einfache GeoKeys
inkl. explizitem horizontalem EPSG-Code, GDAL_NODATA. Nordorientierte
PixelIsArea-Georeferenzierung; affine Rotation/Shear und PixelIsPoint
in R0 nicht stillschweigend als PixelIsArea interpretieren (R2).
Nicht georeferenzierte TIFFs können als Pixelraster gelesen werden; keine
CRS-Defaults erfinden. Keine CRS-Datenbank, kein allgemeines WKT-Parsing.
BigTIFF, weitere Sample-Typen, Predictor 2/3, LZW/ZSTD, HTTP, automatische
Overview-Auswahl, Writer und Reprojektion sind ausdrücklich ausserhalb R0.

Kleine API für Öffnen, Metadaten, Window-Read und Schliessen. CLI etwa
`info`, `sample`, `stats` (definitive API und Syntax erst in R0). Keine
Factories, Provider oder unabhängige Codec-/I/O-Frameworks auf Vorrat.

Abnahme: JUnit, unabhängig erzeugte GDAL-Fixtures, echte Werte, NoData,
Georeferenzierung, beide Byte-Reihenfolgen, beide Deflate-Tags, Strips/Tiles,
Randblöcke und Window-Reads über mehrere Blöcke. Fehlerfälle für ungültige
Offsets/Grössen, abgeschnittene/defekte Streams und unsupported Formate.
Ein kleiner Window-Read auf einer grossen Datei darf nicht das ganze Raster
laden. Reproduzierbare Standardtests ohne grosse Downloads; eine unabhängige
GDAL-Abnahme und erste orientierende JVM-/Native-Messungen dokumentieren.

`./gradlew clean check`, `installDist`, `nativeCompile`, `nativeTest` und
Ausführung des realen CLI-Binary mit den entsprechenden Fixtures. Test auf
Java 21 für das gewählte Library-Release-Level. GraalVM 25 mit tatsächlicher
Versionsangabe; Linux x86_64 als kanonische Native-CI-Plattform, macOS ARM64,
Linux ARM64, Windows x86_64 als weitere Zielplattformen. Plattformen nicht
als unterstützt bezeichnen, bevor Native-Tests tatsächlich dort gelaufen
sind. R0 richtet sinnvolle Standard-CI ein; keine Infrastruktur auf Vorrat.

## Quellen für Code-Wiederverwendung

| Repository | Prioritär prüfen |
|---|---|
| [hop-raster-type-plugin](https://github.com/edigonzales/hop-raster-type-plugin) | `CogTiff`, `CogOutput`, `CogBlockStore`, `OverviewPyramid`, `CogTileCodec`, `StrictHttpRangeReader`; `CogWriteTest`, `CogJpegTest`, `RemoteCogTest`; backendneutrale Metadaten/Windows aus `hop-raster-core`. |
| [hop-vector-raster-plugin](https://github.com/edigonzales/hop-vector-raster-plugin) | `scripts/check-cog-output.py`, COG- und Rasterbeispiele; Integrationstests. |
| [pointcloud-java](https://github.com/edigonzales/pointcloud-java) | `GeoTiffOutput`, `HagDem`, `GroundGridTest`, PDAL/GDAL-Abnahme; GeoKeys in LAS, Float64, NoData, vertikales CRS, atomare Ausgabe. |
| [terrainvis](https://github.com/edigonzales/terrainvis) | `RasterSource`, `RasterMetadata`, `RasterBlock`, `GridAlignment`, Tile-/Window-Logik, diskbasierte Ausgabe und Remote-Range-Tests. |

Der vorhandene Hop-Writer ist keine dependencyfreie Komplettlösung: sein
binärer TIFF-/BigTIFF-Container ist eigenständig, nutzt aber TIFFField/Tag
von ImageIO-Ext; Metadaten/Codec-Integration hängen an GeoTools/ImageIO-Ext.
Der bestehende Reader nutzt GeoTools. Den Code in der jeweiligen Etappe
auf das notwendige Minimum reduzieren; nicht die gesamte Hop-Architektur
kopieren. Keine Änderung der Quellrepositories durch B0/R0.

Externe Codecs/Parser bei Bedarf zuerst recherchieren und Lizenz des
konkreten Quellcodes prüfen. Für übernommene/portierte Drittimplementierungen
Quelle, Revision, Lizenz und erforderliche Notices dokumentieren. Die MIT-
Lizenz des eigenen Repositories deckt nicht automatisch Drittcode ab.

## Verbindlicher Abschluss jeder Etappe

Der verbindliche Ablauf steht in [AGENTS.md](../AGENTS.md). Er gilt auch
für B0; dessen Prüfungen betreffen nur Dokumentation und Dateistruktur.
Ab R0 bleiben Standardtests, gezielte Regressionen, unabhängige
Referenzvergleiche im beauftragten Umfang und der Native-Produktsmoke Pflicht.

```mermaid
flowchart TD
    A[Implementieren] --> B[Gezielte Tests und Pflichtprüfungen]
    B --> C[Unabhängiges Review]
    C --> D[Vereinfachungsreview]
    D --> E{Beanstandungen oder offene Pflichtprüfungen?}
    E -->|Ja| F[Korrigieren und vereinfachen]
    F --> B
    E -->|Nein| G[Implementierungsstatus aktualisieren]
    G --> H[Eigenständiger Commit]
    H --> I[Nächste beauftragte Etappe]
```

Bei einer unauflösbaren Pflichtvoraussetzung bleibt die Etappe offen und
wird der Blocker dokumentiert. Insbesondere ersetzt ein Selbstreview keinen
unabhängigen Review. Keine nächste Etappe bei offenen relevanten Befunden
oder fehlenden Pflichtprüfungen. Kein eigenes Gate-Framework und keine Tests
von Tests.
