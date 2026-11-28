# Raster Java – Produktumfang und Etappen

Dieser Plan definiert die Etappen und ihre Reihenfolge. Die Implementierung
beginnt mit R0 nach ausdrücklichem Auftrag.

**Stand** — R2 ist auf macOS ARM64 abgenommen. Die Nachweise stehen im
[Etappenprotokoll](implementation-log.md).

## Ziel und Grenzen

Eine eigenständige, kleine, speicherbeschränkte Java-Rasterbibliothek für
GeoTIFF, BigTIFF und COG. Primäre Verbraucher: `pointcloud-java` und
`terrainvis`. Hop ist ein späterer Verbraucher, dessen bestehende Verträge
nicht ohne separate Abnahme verändert werden.

- Bibliothek als JAR; kleine CLI als Beispiel, Diagnose und Abnahme für JVM
  und Native Image. Kein eigenes Anwendungsframework.
- JDK 25 für den Build und GraalVM 25 für Native Image. Java 21 ist das
  angestrebte Library-Release-Level mit Blick auf Hop. R0 prüft es auf einer
  Java-21-JVM. [Apache Hop – Java-Voraussetzungen](https://hop.apache.org/manual/latest/getting-started/hop-download-install.html)
- JDK als Basis, optional nur eine begründete ZSTD-Dependency im ersten
  Produktumfang (Aircompressor Pure Java, kompatible Version in R1 ermitteln).
- numerische Datentypen ohne stillen Präzisionsverlust, Multiband und
  verlustfreie RGB/RGBA; Tiles/Strips, Window-Reads, Overviews, lokales/HTTP-I/O.
- Codecs V1: NONE, DEFLATE (zlib, `Compression` 8 und 32946), LZW, ZSTD.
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
| B0 | [Projektvorbereitung und Abnahme](#b0--vorbereitung). |
| R0 | Kleiner lokaler, numerischer TIFF-/GeoTIFF-Reader, CLI und echtes Native Binary. |
| R1 | Reader: BigTIFF, weitere numerische Typen, Multiband und verlustfreies RGB/RGBA, LZW/ZSTD, Predictor 2/3. |
| R2 | Vollständigeres GeoTIFF-Metadatenmodell über die Grundmetadaten aus R0 hinaus, GeoKeys, CRS-Katalog, NoData-Semantik, PixelIsPoint und relevante WKT-Semantik. |
| R3 | Remote-COG, Overviews, begrenzter Cache, HTTP Range und parallele Window-Reads. |
| R4 | Eigener TIFF-/BigTIFF-/COG-Writer auf Basis des vorhandenen Hop-Codes; gemeinsame Codecs/Tagdefinitionen. |
| R5 | Benötigte Rasteroperationen: Sampling, Clip, Nearest/Bilinear/Max, Grid-Alignment, NoData-Verträge. |
| R6 | pointcloud-java: Integration und unabhängige PDAL/GDAL-Abnahme. |
| R7 | terrainvis: Integration und Regression grosser/paralleler Raster-Workloads. |
| R8 | Apache Hop: separates Integrationsaudit, bestehende Reprojektion/JPEG/Paletten bei Bedarf im bisherigen Backend erhalten. |

Der genaue Umfang und die Abnahme von R1 bis R8 werden vor Beauftragung
der jeweiligen Etappe konkretisiert.

## B0 – Vorbereitung

B0 umfasst die Projektanweisungen, die fünf gemeinsamen Repository-Skills,
den Etappenplan, das Etappenprotokoll und den README-Einstieg. Prüfe für die
Abnahme den vollständigen Dokumentationsstand und Dateibaum.

- Prüfe Umfang, Abhängigkeiten und Abnahmekriterien der Etappen sowie die
  Konsistenz der Vorgaben in Plan, AGENTS.md und Skills.
- Prüfe UTF-8, lokale Markdown-Links, die Skill-Verweise, Frontmatter und
  Übereinstimmung von Skill-Namen und Verzeichnissen. Prüfe den Git-Diff auf
  Whitespace-Fehler und den Dateibaum auf Einhaltung des B0-Umfangs.
- Gleiche Erkennung von `AGENTS.md` und `.agents/skills/` sowie unabhängige
  Delegation mit der offiziellen Dokumentation beider Werkzeuge ab. Halte fest,
  welche Funktionen lokal belegt sind. [Herstellerdokumentation](../README.md#einstieg-mit-codex-oder-opencode)

B0 enthält keine Implementierung, Build-Konfiguration oder CI. Für Reviews,
Protokoll und Commit gilt der [Etappenabschluss](../AGENTS.md#verbindlicher-abschluss-jeder-etappe).

## R0 – verbindlich kleiner Reader-Prototyp

Ein Gradle-Groovy-Projekt mit Wrapper, Library und minimaler CLI ohne
zusätzliche Runtime-Dependencies. Der Reader öffnet das Hauptbild aus dem
ersten IFD eines lokalen Classic TIFF (Magic 42) in beiden Byte-Reihenfolgen.
Unterstützt werden ein numerisches IEEE-Float32-Band, Strips und Tiles,
`Compression` 1 (NONE), 8 und 32946 (DEFLATE) und Predictor 1. Window-Reads
laden nur die überlappenden Rasterblöcke und liefern die angeforderten
Float32-Werte zeilenweise von links oben im Window. Leere oder ausserhalb
des Rasters liegende Windows werden mit einem eindeutigen Fehler abgelehnt.

Die Grundmetadaten umfassen Dimensionen, Datentyp, Kompression, Blockgrösse,
einfache GeoKeys inklusive explizit hinterlegtem horizontalem EPSG-Code und
`GDAL_NODATA`. NoData bleibt Metadatum, der Window-Read liefert die gespeicherten
Werte. Unterstützt wird die nordorientierte Georeferenzierung für PixelIsArea
mit `ModelPixelScaleTag` und `ModelTiepointTag`. Die Transformation bezieht
sich auf die Pixelecken und berücksichtigt die Rasterkoordinaten des Tiepoints.
TIFF ohne Georeferenzierung ist als Pixelraster lesbar. R0 lehnt Dateien mit
PixelIsPoint, `ModelTransformationTag` oder einer anderen Georeferenzierung
ausserhalb des unterstützten Umfangs mit einem eindeutigen Fehler ab.
Es gibt keine CRS-Defaults, CRS-Datenbank oder allgemeines WKT-Parsing.
BigTIFF, weitere Sample-Typen, Predictor 2/3, LZW/ZSTD, HTTP, automatische
Overview-Auswahl, Writer und Reprojektion sind ausdrücklich ausserhalb R0.

Kleine API für Öffnen, Metadaten, Window-Read und Schliessen. CLI etwa
`info`, `sample`, `stats` (definitive API und Syntax erst in R0). Keine
Factories, Provider oder unabhängige Codec-/I/O-Frameworks auf Vorrat.

Prüfe mit JUnit und kleinen, unabhängig erzeugten Fixtures echte Werte,
NoData, die unterstützte Georeferenzierung sowie beide Byte-Reihenfolgen,
beide DEFLATE-Werte, Strips, Tiles und Randblöcke. Teste Window-Reads über
Blockgrenzen, den blockweisen Zugriff bei einem kleinen Window einer grossen
Datei, ungültige Windows, fehlerhafte Offsets und Grössen, abgeschnittene oder
defekte Streams, nicht unterstützte Formate und Ressourcenschluss. Prüfe die
Ablehnung an Fixtures mit PixelIsPoint und `ModelTransformationTag`.
Dokumentiere den unabhängigen GDAL-Referenzvergleich und erste
JVM-/Native-Messungen.

Führe die [Gradle- und Native-Pflichtprüfungen](../AGENTS.md#korrektheit-build-und-tests)
aus und prüfe das Library-JAR separat mit einem externen Verbraucher auf
einer Java-21-JVM. Halte die verwendete GraalVM-25-Version fest und führe die
verbindliche R0-Native-Abnahme auf macOS ARM64 aus. R0 richtet Standard-CI
für Linux x86_64 ein. Linux x86_64, Linux ARM64 und Windows x86_64 sind
weitere Zielplattformen. Eine Plattformfreigabe setzt dort ausgeführte
Native-Tests voraus.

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
