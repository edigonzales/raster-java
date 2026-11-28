# Etappenprotokoll

Nur tatsächliche Arbeiten und Resultate dokumentieren. Pro Etappe: Revision,
Umfang, Befehle und Resultate, Referenzabnahme, Native Image, relevante
Messwerte, Review/Befunde und Restrisiken. Keine fiktiven Messresultate,
keine Vollständigkeitsbehauptung bei ausgelassenen Prüfungen.

## B0 – Vorbereitung (28.11.2026)

### Vorgeschichte des Ausgangsstands

Die Arbeitsgrundlage mit AGENTS.md, fünf Repository-Skills, Etappenplan und
diesem Protokoll wurde vor der Abnahme als Dateibaum und ZIP vorbereitet.

Vorlagen: `gretl-runtime` (AGENTS.md, simplify-change, review-change),
`hop-raster-type-plugin`, `hop-vector-raster-plugin`,
`hop-geoprocessing-plugin` (AGENTS.md, CI-/Integrationsregeln),
`pointcloud-java` (AGENTS.md und Correctness-/Performance-Skills).
Die Regeln wurden auf die Rasterbibliothek zugeschnitten; projektspezifische
Maven/Hop-/GRETL-Aufgaben wurden nicht übernommen.

Für diese Vorbereitung wurden UTF-8, lokale Links, Skill-Frontmatter und
Skill-Verweise in den neun Markdown-Dateien geprüft. Das ZIP wurde auf
vollständige Einträge inklusive `.agents` und fehlerfreie Extraktion geprüft.
Die Herstellerdokumentation zu Codex und OpenCode diente als Referenz für
die gemeinsame Struktur und den Delegationsablauf.

### Abnahme

Ausgangscommit `bb6dcf5` mit leerem Index-Diff und sauberem Arbeitsbaum.
`git switch -c codex/b0` legte den Etappenbranch an. Der B0-Diff überarbeitet
die neun Markdown-Dateien und hält den Abschlussablauf in AGENTS.md fest.

- `git status --short --branch`, `git ls-files` und `git diff --check HEAD`
  bestätigten den Dokumentationsumfang und einen Diff ohne Whitespace-Fehler.
  Ein einmaliger Python-Aufruf prüfte elf reguläre Dateien, neun
  UTF-8-Markdown-Dateien, 17 lokale Links samt Ankern und fünf Skill-Verweise.
  `ruby -rpsych` bestätigte für alle fünf Skills gültiges YAML-Frontmatter und
  die Übereinstimmung von Namen und Verzeichnissen.
- Die offizielle Dokumentation von Codex und OpenCode bestätigt `AGENTS.md`,
  `.agents/skills/` und unabhängige Subagentenkontexte. Codex CLI `0.160.0`
  erkannte die Projektanweisungen mit `codex debug prompt-input` und alle fünf
  Skill-Pfade über `skills/list` in `codex app-server --stdio`. Die beiden
  unabhängigen Reviews liefen in separaten Codex-Agentenkontexten.
- OpenCode `2.0.28` meldete mit `opencode api --param "location[directory]=$PWD" skill.list`
  alle fünf Repository-Skill-Pfade. `agent.list` mit demselben Parameter und
  `opencode debug agents` zeigten die Subagenten General und Explore. Der
  erste Versuch mit `--standalone` ergab leere Listen. Die Abfragen des
  laufenden lokalen Dienstes waren erfolgreich. Für das Einlesen der
  Projektanweisungen in einen OpenCode-Modellturn und die Kinddelegation
  diente die Herstellerdokumentation als Nachweis.
- Die vier Quellrepositories und die genannten Dateien wurden über die
  GitHub-Repository- und Tree-API verifiziert. Der Etappenplan behält die
  Lizenzprüfung für jede konkrete spätere Übernahme bei.
- Der erste unabhängige Review fand eine mehrdeutige Behandlung von
  `PixelIsPoint`. Das anschliessende Vereinfachungsreview empfahl einen
  eindeutigen Fehlerpfad und weniger doppelte Prozessvorgaben. R0 verlangt
  jetzt die Ablehnung nicht unterstützter Georeferenzierung und prüft
  `PixelIsPoint` und `ModelTransformationTag` mit Negativ-Fixtures. Die
  korrigierte Fassung bestand die wiederholten Pflichtprüfungen. Der zweite
  unabhängige Review und das anschliessende Vereinfachungsreview ergaben am
  selben Stand keine offenen relevanten Befunde.

B0 ist abgenommen. Java-21-Laufzeitprüfung, Produktbuild, GDAL-Referenzabnahme,
Messungen, CI und Native-Image-Abnahme sind Gegenstand von R0.

## R0 – TIFF-/GeoTIFF-Reader (28.11.2026)

Ausgangscommit `ba970a11dd9d4454f60c4f9155799ae97eeae46e` auf `main`,
Index und Arbeitsbaum sauber. `git switch -c codex/r0` legte den
Etappenbranch an. Java 21 blieb Mindestversion. Nach Rücksprache wurde
macOS ARM64 im Etappenplan als Pflichtplattform festgelegt. Linux x86_64
bleibt Zielplattform und erhält einen eigenen GitHub-Actions-Job.

### Umsetzung

- Ein Gradle-Projekt mit Bibliothek und CLI. Ein Reader öffnet den ersten IFD
  eines lokalen Classic TIFF. Die öffentliche API umfasst `open(Path)`,
  `metadata()`, `readFloat(col, row, width, height)` und `close()`.
- Blocktabellen enthalten unsigned Dateipositionen. Der Reader prüft
  Offsets und ByteCounts der betroffenen Blöcke vor der Allokation
  des Ergebnisarrays. Ein Window benötigt daneben nur feste
  Transferpuffer. NONE liest die überlappenden Zeilensegmente direkt.
  DEFLATE 8 und 32946 werden blockweise bis zur erwarteten Länge und bis
  zum Zlib-Streamende geprüft. Rand-Tiles schliessen gespeichertes Padding
  ein, der letzte Strip reicht bis zum Bildende.
- Skalare GeoKeys und EPSG-Code bleiben unabhängig von der Ableitung des
  nordorientierten PixelIsArea-Grids. Der Reader prüft auch versetzte
  Tiepoints. Fehlendes CRS und fehlendes NoData sind explizit erkennbar.
  Die Proben bleiben unverändert. [TIFF 6.0](https://printtechnologies.org/standards/files/tiff-v6.pdf), [OGC GeoTIFF 1.1](https://docs.ogc.org/is/19-008r4/19-008r4.html)
- Referenzen waren `hop-raster-type-plugin` (`da82216`, `CogTiff`,
  TIFF-Prüfcode in `CogWriteTest`, `RasterGrid`, `RasterWindow` und
  `RasterDescriptor`), `hop-vector-raster-plugin` (`4d2a81c`,
  `GeoTiffOutput` und `RasterSource`), `pointcloud-java` (`a257d86`,
  `GeoTiffOutput`, `HagDem` und die GDAL-Referenztools) und `terrainvis`
  (`1869a98`, `RasterMetadata`, `RasterSource` und GeoTIFF-Tests). Aus
  diesen Repositories wurde kein Code übernommen. Der offizielle Gradle
  Wrapper 9.9.3 wurde mit Gradles `wrapper`-Task erzeugt und behält seine
  Apache-2.0-Kennzeichnung in den Skripten und den Lizenztext im Wrapper-JAR.

### Pflichtprüfungen auf macOS ARM64

- Apple M1, 16 GiB RAM, macOS 15.8.1 (24H32), Apple Clang 17.0.0.
  Gradle 9.9.3, Native Build Tools 1.1.20, JUnit 6.1.3. Build und Native Image
  mit GraalVM CE 25.2.4+7.1 (Java 25.0.4+7). Das Java-21-JAR wurde mit
  Eclipse Temurin 21.0.7+6 ausgeführt, die installierte JVM-CLI im
  Vergleich mit Temurin 25.0.3+9.
- `./gradlew clean check`, `./gradlew installDist`,
  `./gradlew nativeCompile` und `./gradlew nativeTest` waren erfolgreich.
  Die JVM- und Native-JUnit-Läufe bestanden jeweils 29 Testfälle. Die
  Sparse-Fixture adressiert einen Block oberhalb von 2 GiB. Ein Fenster
  in diesem Block gelingt trotz defektem DEFLATE-Stream im Nachbar-Tile.
  Ein separater Java-21-Aufruf öffnete mit `ulimit -n 64` 1024-mal eine
  Datei mit gekürztem Header und las danach erfolgreich aus einem gültigen
  TIFF.
- `./gradlew dependencies --configuration runtimeClasspath` meldete keine
  Abhängigkeiten. `jdeps --print-module-deps build/libs/raster-java.jar`
  ergab `java.base`, Java-21-`javap -verbose` Classfile-Version 65.
  JAR 25 983 Bytes, ARM64-Mach-O 6 348 248 Bytes. `otool -L` zeigte nur
  macOS-Systembibliotheken einschliesslich des mit dem Betriebssystem
  ausgelieferten zlib. Die CLI enthält keine projektspezifische
  Reachability-Konfiguration.
- `git diff --check` und das Einlesen des Workflow-YAML mit Ruby/Psych
  waren erfolgreich. Die verwendeten Tags der Checkout-, Setup-Java- und
  Setup-Gradle-Actions wurden im jeweiligen Upstream geprüft. Der
  GitHub-Actions-Workflow für Linux x86_64 wurde lokal eingerichtet.
  Ein emulierter Docker-Aufruf bestätigte nur `uname -m` auf Linux x86_64.
  Der Workflow und die R0-Binaries liefen auf dieser Plattform noch nicht.

### GDAL-Referenz

GDAL 3.13.3 aus QGIS 4.2.3 auf macOS. Das mitgelieferte Python 3.12 wurde
mit `PYTHONHOME` auf `Contents/Frameworks`, `PYTHONPATH` auf
`Contents/Resources/python3.12/site-packages` und `PROJ_DATA` auf
`Contents/Resources/qgis/proj` des QGIS-Bundles gestartet.

```sh
python3 src/test/reference/verify.py \
  --java21 "$JAVA21" --jar build/libs/raster-java.jar \
  --cli build/install/raster/bin/raster --cli build/native/nativeCompile/raster
```

GDAL erzeugte drei 35×37-Float32-Raster. Das Skript setzte die beiden
DEFLATE-Kennungen explizit und versetzte den Tiepoint der ersten Datei auf
(3, 5), bei unveränderter Transformation. GDAL las die resultierenden
Testdateien erneut.

| Fixture | Layout | Horizontales CRS | NoData |
|---|---|---|---|
| Little Endian, NONE | Strips 35×8 | EPSG:2056 | −9999 |
| Big Endian, DEFLATE 8 | Tiles 16×32 | EPSG:2056 | NaN |
| Little Endian, DEFLATE 32946 | Strips 35×8 | fehlt | fehlt |

Die zwei georeferenzierten Dateien ergaben exakt Ursprung
(2600000.25, 1200000.75), Schritt (2.5, −1.25) und Ausdehnung
(West 2600000.25, Süd 1199954.5, Ost 2600087.75, Nord 1200000.75).
Der externe Java-21-Verbraucher las das erzeugte JAR und verglich je
Fixture 1295 Werte vollständig und 114 Werte im grenzüberschreitenden
Window (14, 15, 6, 19), jeweils bitgenau mit GDAL. Die beiden CLIs
lieferten dieselben Metadaten, Stichproben und Statistiken.
Das vollständige Raster ergab Minimum −9999, Maximum 359.5, Mittelwert
59.68238021638331 und ein NaN. Das kleinere Window ergab Minimum −0.0,
Maximum 307.75, Mittelwert 163.80973451327435 und ein NaN.
Beide CLIs wiesen PixelIsPoint, Rotation per Modellmatrix, den gekürzten
Header, ein ausserhalb liegendes Sample, eine fehlerhafte Window-Syntax
und ein TIFF mit fehlenden Blockdaten und grossem Window mit Fehlertext
und Exit-Code 1 zurück. Für die JVM-CLI setzt dieser letzte Aufruf
`JAVA_OPTS=-Xmx16m`.

### Performance-Baseline

Der [README](../README.md#performance-baseline-wiederholen) enthält
Fixture-Erzeugung und Befehle. Die GDAL-Fixture hatte 3072×2048 Float32-Pixel,
256×256-Tiles, DEFLATE, Predictor 1 und 12 681 227 Bytes. Hardware und
Versionen entsprechen den Pflichtprüfungen. HotSpot lief mit Temurin
25.0.3+9 und Standard-Heap. GraalVM Native Image lief mit der Standard-Serial-GC.
Kein weiterer Build oder Test lief während der Messung.

Je Aufgabe und CLI ein ungemessener Aufruf sowie sieben neue Prozesse.
Der Dateicache blieb warm und wurde nicht geleert. Die Wandzeit wurde mit
Python `perf_counter_ns` um `/usr/bin/time -l` erfasst, Peak RSS aus
`time -l`. Die Tabelle nennt Median und Spannweite der Wandzeit sowie den
höchsten gemessenen Peak RSS. Durchsatz beim grossen Window ist die
logische Nutzlast von 12 MiB geteilt durch die Median-Wandzeit.

| Befehl | HotSpot ms [min–max] | Native ms [min–max] | HotSpot / Native Peak RSS |
|---|---:|---:|---:|
| `info` | 47.82 [46.39–50.81] | 6.68 [6.40–7.00] | 38.31 / 5.44 MiB |
| `stats` 32×32 | 52.68 [51.84–64.66] | 10.42 [10.18–11.23] | 38.98 / 5.80 MiB |
| `stats` 2048×1536 | 125.82 [122.91–131.08] | 75.73 [73.26–79.70] | 52.23 / 17.89 MiB |

Der Durchsatz beim grossen Window war 95.38 MiB/s unter HotSpot und
158.45 MiB/s nativ. GDAL `ReadAsArray` mit NumPy `nanmin`, `nanmax`
und `nanmean(dtype=float64)` ergab vor der Messung dieselben Statistiken.
Es erreichte für das kleine Window 119.23 ms [117.47–125.18] und
51.77 MiB Peak RSS, für das grosse Window 170.60 ms [156.21–679.62],
96.33 MiB Peak RSS und 70.34 MiB/s. Die GDAL-Zeiten enthalten den Start
des Python-Prozesses und die Imports. Die JVM- und Native-Werte enthalten
CLI-Start, TIFF-Lesen und Statistik. Die Ergebnisse gelten für frische
CLI-Prozesse auf dem geprüften Mac mit warmem Dateicache.

### Erster Review und Korrekturen

Der unabhängige Review reproduzierte vier Befunde. Ein 138-Byte-TIFF mit
falschem NONE-ByteCount konnte beim Window 8192×8192 mit `-Xmx16m`
den Heap erschöpfen. Konsistente Tiepoints mit Dezimalrundung nahe null
wurden abgelehnt. Ein GeoKey ohne bekanntes Modell konnte fälschlich
EPSG:4978 als horizontales CRS ausgeben. Ein README-Anker für B0 fehlte.

Am selben Stand empfahl das Vereinfachungsreview, den bereits als
Map-Schlüssel vorhandenen Tag aus dem Feld-Record zu entfernen und
die vier CLI-Window-Werte direkt zu parsen. Beides ist umgesetzt.
Für die Vorprüfung und die Übertragung verwenden wir denselben Blocklauf,
um Bereichs- und ByteCount-Prüfungen gemeinsam abzubilden.

Der korrigierte Reader validiert die Blockbereiche vor der Allokation
und berücksichtigt für konsistente Tiepoints die Rundung beider
Ankerwerte und der Ursprungsrechnung. Der geodätische Key 2048 wird nur
bei explizit geografischem Modell als horizontaler EPSG-Code angegeben.
Der B0-Anker ist wieder vorhanden. Die drei Original-Fixtures des Reviews
lieferten auf dem korrigierten Stand unter Java 21 und mit dem Native
Binary die erwarteten Ausgaben. Der Low-Heap-Fall endet mit dem
TIFF-ByteCount-Fehler. GDAL-Referenz, Gradle- und Native-Pflichtprüfungen
wurden nach den Änderungen vollständig wiederholt.

### Zweiter Review und DEFLATE-Grenze

Der unabhängige Wiederholungsreview bestätigte die ersten Korrekturen
und reproduzierte denselben Allokationsfehler bei einem DEFLATE-Strip.
Ein gültiger Zlib-Stream für vier Bytes stand einer erwarteten
Blockgrösse von 268 435 456 Bytes gegenüber. Der Block wäre nach
seinem ByteCount schon vor dem Dekodieren ausgeschlossen gewesen.

Das anschliessende Vereinfachungsreview bestätigte den gemeinsamen
Blocklauf. Er prüft jetzt zusätzlich die aus DEFLATE abgeleitete
Obergrenze von 1032 Ausgabebytes je komprimiertem Byte. Ein Match
liefert maximal 258 Bytes und belegt mindestens zwei Bits für Länge
und Distanz. Die Vorprüfung nutzt diese Eigenschaft des Formats.
[RFC 1951, Abschnitte 3.2.5–3.2.7](https://www.rfc-editor.org/rfc/rfc1951.html#section-3.2.5)

Die 146-Byte-Review-Fixture endet jetzt unter Java 21 und `-Xmx16m`
sowie im tatsächlichen Native Binary mit Exit-Code 1 und einer
DEFLATE-ByteCount-Meldung. Ein JUnit-Test prüft den fehlerhaften und einen
gültigen, stark komprimierten Block. Die vollständigen Pflichtprüfungen
einschliesslich GDAL, JVM-/Native-CLI und Performance-Baseline wurden auf
diesem Stand erneut ausgeführt.

### Abschluss

Der abschliessende unabhängige Review bestätigte die DEFLATE-Grenze,
die Regressionen auf Java 21 und im ARM64-Binary, alle 29 nativen
JUnit-Fälle sowie den GDAL-Vergleich. Er fand keine offenen relevanten
Befunde. Das anschliessende Vereinfachungsreview fand am selben
Arbeitsstand keinen weiteren Änderungsbedarf. IFD-Parser, Reader,
Metadaten und CLI decken je eine direkte Aufgabe ab. Die zwei kurzen
Zugriffe auf die angeforderten Blocktabellen halten die Vorprüfung vor
der Allokation und ersparen eine Blockliste im Speicher.

R0 ist auf macOS ARM64 abgenommen. Die native Plattformfreigabe für
Linux x86_64, Linux ARM64 und Windows x86_64 steht aus.
