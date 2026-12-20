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

Die [Anleitung zur Performance-Baseline](entwicklung.md#performance-baseline-wiederholen)
enthält Fixture-Erzeugung und Befehle. Die GDAL-Fixture hatte 3072×2048 Float32-Pixel,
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

## R1 – Numerischer TIFF- und BigTIFF-Reader (28.11.2026)

`git fetch origin main` bestätigte den gemergten R0
`3bd1a1d4c21d763aa8369a51942043c7ec49db9f`. Der Branch `codex/r1-r5`
startete dort mit sauberem Index und Arbeitsbaum. R1 erweitert den vorhandenen
Reader um BigTIFF, typisierte Band- und Multiband-Windows, LZW, ZSTD und
Predictor 2/3.

### Auswahl des ZSTD-Codecs und genehmigte Ausnahme

- Ein separat gebauter ZSTD-Prototyp dekodierte einen gültigen Frame mit
  Temurin 21.0.7+6 und als ARM64-Binary aus GraalVM CE 25.2.4+7.1 (JDK
  25.0.4+7). `otool -L` zeigte nur macOS-Systembibliotheken.
  `./gradlew dependencies --configuration runtimeClasspath` löste
  Aircompressor 2.0.3 ohne transitive Runtime-Dependencies auf.
  `jdeps --ignore-missing-deps --print-module-deps` meldete für das
  Dependency-JAR `java.base,jdk.unsupported`.
- `javap -c` zeigte bei 0.27 und 2.0 bis 2.0.3 Reflection in
  `zstd.UnsafeUtil`. Ein Java-21-Lauf mit `-Xlog:class+init=info`
  bestätigte die Initialisierung dieser Klasse beim ZSTD-Dekodieren.
  In 2.0.3 erfolgen `getDeclaredField`, `setAccessible` und `Field.get`
  beim Zugriff auf `sun.misc.Unsafe`. Das war unter der ursprünglichen
  Fassung von AGENTS.md ein Pflichtblocker. Releases vor 0.27
  enthalten laut Hersteller einen Fehler bei der Dekompression.
  [Airlift-Quellcode 2.0.3](https://github.com/airlift/aircompressor/blob/2.0.3/src/main/java/io/airlift/compress/zstd/UnsafeUtil.java),
  [Airlift-Hinweis zu älteren Releases](https://github.com/airlift/aircompressor/security/advisories/GHSA-973x-65j7-xcf4)
- `javap -verbose` ergab für den Pure-Java-Decoder der veröffentlichten
  Reihe `aircompressor-v3` Classfile-Version 66 für 3.0–3.5 und 69 für
  3.6–3.16. Java 21 unterstützt maximal 65 und lehnte 3.0 und 3.16 beim
  direkten Laden mit `UnsupportedClassVersionError` ab. Der Pure-Java-Fork
  von Carrot Search, `aircompressor-v3-jdk25:3.8.4`, hat ebenfalls
  Classfile-Version 69. `UnsafeUtil` des offiziellen Pure-Java-Decoders
  verwendet in 3.0–3.16 weiterhin Reflection.
  [Airlift-Releases](https://github.com/airlift/aircompressor/releases),
  [Carrot-Search-Artefakt](https://central.sonatype.com/artifact/com.carrotsearch.thirdparty.airlift/aircompressor-v3-jdk25/3.8.4)

Die ausdrückliche Freigabe erlaubt die interne Reflection beim Initialisieren
des Pure-Java-ZSTD-Codecs aus `io.airlift:aircompressor:2.0.3`. Die Ausnahme
steht in [AGENTS.md](../AGENTS.md#architektur) und ist auf diese Version und
diesen Codec beschränkt. Raster Java bindet Aircompressor (Apache-2.0) als
JAR ein und ruft den Codec direkt auf. Java 21 bleibt Mindestversion.
Die Installation enthält Lizenz und Notices aus Aircompressor 2.0.3.
[Lizenz](https://github.com/airlift/aircompressor/blob/2.0.3/license.txt),
[Notices](https://github.com/airlift/aircompressor/blob/2.0.3/notice.md)

### ZSTD-Streamende

Der Zwischenlauf `./gradlew check installDist` und der anschliessende
GDAL-3.13.3-Vergleich waren mit der installierten JVM-CLI und dem
externen Java-21-Verbraucher erfolgreich. Geprüft wurden die drei
R0-Referenzdateien, elf neue Varianten und ein sparse BigTIFF mit
Strip-Offset 4 294 967 312. Mit den danach ergänzten Negativtests
bestand `./gradlew clean check` 31 von 32 JVM-Tests. Der fehlgeschlagene
ZSTD-Negativtest zeigte, dass der Stream-Decoder ein überschüssiges Byte
hinter einem vollständigen Frame akzeptiert. Ein separater Java-21-Aufruf
bestätigte dieses Verhalten. Die erste Korrektur nutzte die Array-API.
Im Review zeigte sich, dass die Array-API eine zu kleine deklarierte
Framegrösse akzeptiert und vor der Formatprüfung einen Puffer über den
ganzen komprimierten Bereich anfordert. Die korrigierte Fassung liest
einen ZSTD-Frame positionsbasiert mit der Stream-API und prüft dabei
Header, Blockgrenzen, bekannte Framegrösse und das Ende des TIFF-Blocks.
Die Dekodierung und die Ausgabegrenze bleiben bei Aircompressor bzw.
beim Raster-Reader. Der Reader akzeptiert das vom Codec unterstützte
ZSTD-Fenster bis 8 MiB. [RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html),
[libtiff-ZSTD-Implementierung](https://gitlab.com/libtiff/libtiff/-/blob/master/libtiff/tif_zstd.c)

### Befunde der ersten Review-Runde

Der unabhängige Review bestätigte die ZSTD-Framefehler, die fehlende
Dokumentation des ZSTD-Fensterlimits und die Ablehnung von SHORT-TileOffsets.
Er fand einen Float64-Summenüberlauf bei vorhandener negativer
Unendlichkeit und eine fehlende Native-Prüfung für Multiband-Fenster.
Ein weiterer Befund betraf die zeilengrosse Predictor-3-Allokation bei
kleinen Windows. Der vollständige unabhängige Bericht folgte statisch
in einem separaten Kontext, nachdem der automatische Filter den ersten
Bericht unterbrochen hatte.

Der anschliessende Vereinfachungsreview bestätigte den gemeinsamen
Blocklauf. Er empfahl einen begrenzten Eingabepuffer, einen direkten
Band-Stride beim Kopieren und das Entfernen der doppelten Float32-Prüfung
im Referenzverbraucher. Die Empfehlung für eine einzige Statistikschleife
haben wir isoliert gemessen. Zwei Native-Binaries mit identischem Reader
und identischen Resultaten liefen elfmal in wechselnder Reihenfolge mit
warmem Dateicache. Für das 2048×1536-Window brauchte die gemeinsame
Schleife 82.96 ms [81.45–83.81], der direkte Float32-Pfad
71.75 ms [70.66–72.80]. Wegen des gemessenen Unterschieds bleibt der
Float32-Durchlauf erhalten. Beide Durchläufe formatieren ihre Ausgabe
gemeinsam.

Der korrigierte Reader prüft ZSTD-Framing mit kleinen Puffern und baut
bei Predictor 3 die benötigten Samples direkt aus den Byte-Ebenen im
Ergebnisarray zusammen. SHORT-TileOffsets nutzen denselben Pfad wie
andere Blocktabellen. Der native JUnit-Test liest Multiband-Windows mit
beiden Planar-Layouts. Die CLI wertet Unendlichkeiten vor dem Fallback
für übergelaufene endliche Summen aus.

### Produktprüfungen auf macOS ARM64

- Apple M1, 16 GiB RAM, macOS 15.8.1 (24H32). Gradle 9.9.3, GraalVM CE
  25.2.4+7.1 (Java 25.0.4+7) und Temurin 21.0.7+6 für den externen
  Verbraucher. `./gradlew clean check`, `./gradlew installDist`,
  `./gradlew nativeCompile` und `./gradlew nativeTest` waren erfolgreich.
  JVM und Native Image bestanden jeweils 34 JUnit-Fälle. Darunter sind
  abgeschnittene, überlange und defekte Codec-Blöcke sowie Float32-NaN-Bits
  und signed zero nach Predictor 3. Unter Java 21 folgte auf 1024
  ungültige Dateizugriffe mit `ulimit -n 64` ein erfolgreicher Read.
- Der [Referenzlauf](entwicklung.md#referenzabnahme) mit GDAL 3.13.3 lief
  gegen das Java-21-JAR mit der installierten Dependency, die JVM-CLI und
  das tatsächlich erzeugte Native-Binary. Alle drei R0-Fixtures blieben
  erfolgreich. Elf neue GDAL-Fixtures prüfen alle acht Sample-Typen,
  beide Byte-Reihenfolgen und Planar-Layouts, RGB sowie beide Alpha-Arten,
  Predictor 2 und 3 und alle vier Codecs. Die Fenster waren bitgenau, auch
  bei UInt32-Maximum und Float64. Beide CLIs wiesen einen Block mit defektem
  ZSTD-Header zurück. Java 21 und beide CLIs lasen die sparse BigTIFF-Fixture
  am Strip-Offset 4 294 967 312 und ein BigTIFF mit SHORT-TileOffset.
  Ein zusätzlicher Lauf verglich zwei GDAL-erzeugte Strips zu 16 MiB
  dekodierter Länge. Bei ZSTD-Level 9 lieferten die Java-21-CLI und das
  Native-Binary unter `-Xmx32m` denselben Wert wie GDAL. Level 22 wurde mit
  einer Meldung zum unterstützten 8-MiB-Fenster abgelehnt.
- `./gradlew dependencies --configuration runtimeClasspath` ergab
  ausschliesslich Aircompressor 2.0.3. `jdeps` mit dem installierten
  Runtime-Classpath ergab `java.base,jdk.unsupported`. `file` bestätigte
  arm64 Mach-O und `otool -L` zeigte macOS-Systembibliotheken.
  Aircompressor löst unter JDK 25 und im Native-Binary die erwartete
  JDK-Warnung zur künftigen Entfernung von Unsafe-Zugriffsmethoden aus.
- Der lokale Linux-x86_64-Containerlauf wurde auf Anweisung beendet.
  Der bestehende GitHub-Actions-Job erhält den echten Runtime-Classpath
  für die Referenzprüfung und überprüft Module und Native-Linking.
  Die Ausführung des Linux-Workflows steht für diesen Stand aus.

### Performance

Vergleich mit frisch aus `3bd1a1d` gebauten R0-Produkten auf demselben
Apple M1. Die R0-Fixture enthält 3072×2048 Float32-Pixel in 256×256-Tiles
mit DEFLATE und Predictor 1 (12 681 227 Bytes). Für LZW (16 379 188 Bytes)
und ZSTD (11 855 501 Bytes) erzeugte das Referenzskript dieselben Werte und
Tiles als BigTIFF mit `--performance-bigtiff --performance-codec`.
Temurin 25.0.3+9 mit Standard-Heap und GraalVM CE 25.2.4 mit Serial GC.
Je Befehl und Binary ein ungemessener Aufruf und sieben frische Prozesse
mit warmem Dateicache. Reihenfolge im R0/R1-Vergleich abwechselnd vorwärts
und rückwärts, ohne parallelen Build oder Test. Wandzeit mit
`perf_counter_ns`, Peak RSS mit `/usr/bin/time -l`. Die Tabelle nennt die
Median-Wandzeit mit Spannweite und den maximalen RSS.

| Fixture und Befehl | JVM ms [min–max] | Native ms [min–max] | Peak RSS JVM / Native |
|---|---:|---:|---:|
| R0 `info` | 47.70 [44.56–71.02] | 7.05 [6.54–28.06] | 38.39 / 5.53 MiB |
| R1 `info` | 50.63 [46.40–605.64] | 8.62 [6.87–9.48] | 38.45 / 6.19 MiB |
| R0 `stats` 32×32 | 81.27 [62.79–95.66] | 13.01 [10.88–15.34] | 39.14 / 5.83 MiB |
| R1 `stats` 32×32 | 71.38 [59.02–114.63] | 13.84 [10.85–33.47] | 39.53 / 6.56 MiB |
| R0 `stats` 2048×1536 | 183.14 [154.42–264.57] | 91.72 [75.32–111.44] | 52.58 / 18.00 MiB |
| R1 `stats` 2048×1536 | 172.74 [136.82–222.72] | 92.16 [80.96–105.67] | 54.81 / 19.12 MiB |
| LZW BigTIFF `stats` 2048×1536 | 234.92 [207.20–313.64] | 189.85 [170.78–237.13] | 56.77 / 19.97 MiB |
| ZSTD BigTIFF `stats` 2048×1536 | 276.98 [259.74–409.60] | 123.36 [101.35–178.74] | 127.28 / 68.86 MiB |

Der Durchsatz für 12 MiB logische Nutzlast betrug unter JVM / Native
65.52 / 130.83 MiB/s für R0 DEFLATE, 69.47 / 130.21 für R1 DEFLATE,
51.08 / 63.21 für LZW und 43.32 / 97.27 für ZSTD. Der Reader verwendet
Inflater und Eingabepuffer für DEFLATE pro Window wieder. Die grosse
native DEFLATE-Abfrage erreicht mit dem direkten Float32-Statistikpfad
im gepaarten Vergleich wieder R0-Niveau. Die Startzeiten schwankten,
besonders bei `info` unter HotSpot. ZSTD benötigte mehr RSS. Der neue
Stream prüft die Eingabe mit einem kleinen Headerpuffer. Aircompressor
verwendet ein Dekompressionsfenster und verwaltet seine internen Puffer.

### Abschluss

Der unabhängige Nachreview und das anschliessende Vereinfachungsreview
bestätigten denselben korrigierten Arbeitsstand ohne offene Pflichtbefunde.
`git diff --check` und der YAML-Check der CI waren erfolgreich.
Das Library-JAR ist 45 980 Bytes gross, das ARM64-Native-Binary
11 410 040 Bytes und das Aircompressor-JAR 255 256 Bytes.

R1 ist auf macOS ARM64 abgenommen. Eine enge Codec-Grenze ist auch ein
explizites ZSTD-Dictionary-ID-Feld mit Wert 0, das Aircompressor 2.0.3
ablehnt. Im TIFF-Pfad der geprüften libtiff-Version tritt dieses Feld
regulär nicht auf. Die Linux-CI für diesen Stand steht aus.

## R2 – GeoTIFF-Metadaten, Grid und CRS (28.11.2026)

Ausgangscommit `698fd7b3b5f97e0e426e1a7410a9ea3ad844ea8d` auf
`codex/r1-r5`, Index und Arbeitsbaum sauber. Die GeoKeys behalten
Inline-SHORT, referenzierte SHORT- und DOUBLE-Parameter und ASCII-Werte
einschliesslich unbekannter Keys. Rastertyp, Grid und rohe Datentypen
bleiben unabhängig von der optionalen CRS-Auflösung. Interne TIFF-Masken
und GDAL-Tupel-NoData werden erkannt und abgelehnt.

Die Grid-Konvention verwendet die äusseren Pixelecken. PixelIsPoint
verschiebt die bekannte Pixelmitte um einen halben Schritt, auch bei
versetzten Tiepoints und north-up-Modellmatrizen. Das GDAL-NoData-Tag
wird im gespeicherten Sample-Typ interpretiert. Die Bandmetadaten werden
mit dem JDK-StAX-Parser aus dem TIFF-Bereich gelesen. Bandbeschreibungen
berücksichtigen die doppelte XML-Escapierung der GDAL-GTiff-Ausgabe.
[OGC GeoTIFF 1.1](https://docs.ogc.org/is/19-008r4/19-008r4.html),
[GDAL GTiff](https://github.com/OSGeo/gdal/blob/v3.13.3/frmts/gtiff/gtiffdataset_read.cpp)

Der UTF-8-Katalog enthält Daten aus dem EPSG Geodetic Parameter Dataset,
Eigentümer IOGP, Version 12.029 vom 02.10.2025. Die Version stammt aus den
Metadaten der PROJ-9.8.1-Referenzdatenbank von QGIS. Die WKT-Schreibweisen
wurden mit GDAL 3.13.3 und für den zusätzlichen LV95-WKT1-Fall mit
GeoTools 35.1 aus der vorhandenen `pointcloud-java`-Distribution erzeugt.
`HagDem.java`, `GeoTiffOutput.java` und `HagDemTest.java` belegen den
PDAL-WKT1-Fall und getrennte horizontale und vertikale Prüfungen, auch
für LN02 und LHN95. Für die LV95-Projektionswinkel übernimmt das
Vergleichsmodell die belegte Toleranz von acht ULP. Anwender können den
Katalog per UTF-8-Datei ergänzen. [EPSG-Nutzungsbedingungen](https://epsg.org/terms-of-use.html)

### Korrekturen nach der ersten Review-Runde

Der unabhängige Review fand abweichende LV95-Winkelgrenzen, einen fehlenden
belegten PDAL-Datumsshift, zu grosszügige CRS-Gleichheit bei widersprüchlichen
GeoKeys, fehlende Standard-Key-Typprüfungen und Fehler beim Geltungsbereich
von GDAL-Tupel-NoData und Bandrollen. Der Vereinfachungsreview bestätigte
die Befunde und behielt die bestehenden Prüfpfade.

Die LV95-Winkelprüfung verwendet jetzt eine kanonische Referenz für alle
erkannten Schreibweisen. Der belegte WKT1-Datumsshift ist als Option
zugelassen, seine Parameter bleiben geprüft. Der Vergleich berücksichtigt
GeoKey-Slot, CRS-Typ, Basis-CRS und belegte redundante Einheiten bzw.
Datumsshifts. Ungeprüfte Definitionsergänzungen ergeben `UNKNOWN`.
Bekannte GeoKey-Typen und Counts werden beim Lesen geprüft. GDAL-Bandrollen
gelten unabhängig von Gross-/Kleinschreibung. Nur das Dataset-Feld
`NODATA_VALUES` der Standarddomäne wird als Tupelmaske gewertet.

Die zweite Review-Runde deckte eine zu breite Einstufung von WKT2-
Koordinatensystemen und einen fehlenden Negativtest der GDAL-Taglänge auf.
WKT2 verlangt jetzt ein kartesisches 2D-System für projizierte CRS,
ein ellipsoidisches 2D-System für geografische CRS und ein vertikales
1D-System für Höhen-CRS. Der Referenzlauf weist einen falsch einsortierten
EPSG:4978-Katalogeintrag ab. Zwei TIFF-Fixtures prüfen Count null und
fehlende NUL-Terminierung von Tag 42112.
[OGC WKT2](https://docs.ogc.org/is/18-010r7/18-010r7.html)

### Produktprüfungen auf macOS ARM64

- `./gradlew clean check`, `./gradlew installDist`, `./gradlew nativeCompile`
  und `./gradlew nativeTest` bestanden mit GraalVM CE 25.2.4+7.1 auf
  demselben Apple M1 wie R1. JVM und Native Image bestanden jeweils
  39 JUnit-Fälle. Der Java-21-Verbraucher lief mit Temurin 21.0.7+6 gegen
  das erzeugte JAR und den installierten Runtime-Classpath.
- GDAL 3.13.3 bestätigte rohe Werte und Metadaten der bisherigen
  Referenzdateien, PixelIsPoint und north-up-Matrix einschliesslich
  Ecken, Zentren, Rastergrenzen und X-/Y-Schritten. Die rotierte Matrix
  blieb ein Negativfall. Das zweibandige zusammengesetzte LV95/LN02-Raster
  prüfte Bandnamen mit UTF-8 und XML-Escapes, beide Scale-/Offset-Paare,
  den Float32-Sentinel für 0.1 sowie unveränderte Samples.
- Der Java-21-Verbraucher und beide CLIs prüften GDAL-WKT1 und -WKT2,
  ein abweichendes Höhen-CRS, falschen Easting-Offset und falsche
  Einheiten bei gleichbleibender EPSG-ID. Die CLIs lösten LV95 aus
  dem eingebetteten Katalog und EPSG:32632 aus einer expliziten Datei
  auf. Beide CLIs wiesen die GDAL-erzeugte interne Maske ab.
- `jdeps` ergab `java.base,java.xml,jdk.unsupported`, `otool -L` die
  Systembibliotheken von macOS. Aircompressor 2.0.3 blieb die einzige
  externe Runtime-Dependency. Der Katalog war im tatsächlichen ARM64-Binary
  verfügbar. Die Ausführung des Linux-Workflows steht aus.

### Performance

Wie bei R1 sieben frische Prozesse je Befehl und Variante mit warmem
Dateicache und wechselnder Reihenfolge nach je einem ungemessenen Lauf.
Temurin 25.0.3+9 bzw. GraalVM CE 25.2.4, gleicher M1 und Standard-Heap.
Die DEFLATE-R0-Fixture und die drei Aufrufe sind identisch zu R1.
Die neue GDAL-Fixture für `info` enthält 16×16 Pixel, zwei Float32-Bänder
und 2854 Bytes mit zusammengesetztem CRS und GDAL-XML. Die Laufzeiten
sind Median [min–max], RSS ist das Maximum in MiB.

| Aufruf | JVM ms [min–max] | Native ms [min–max] | Peak RSS JVM / Native |
|---|---:|---:|---:|
| R0 DEFLATE `info` | 43.02 [42.50–43.76] | 6.66 [6.41–6.88] | 38.08 / 5.42 |
| R2 DEFLATE `info` | 47.36 [46.54–48.15] | 6.85 [6.45–7.17] | 38.77 / 6.39 |
| R0 DEFLATE `stats` 32×32 | 50.47 [50.02–51.23] | 10.33 [10.23–10.83] | 38.83 / 5.78 |
| R2 DEFLATE `stats` 32×32 | 54.49 [53.88–54.95] | 10.62 [10.36–10.80] | 39.73 / 6.64 |
| R0 DEFLATE `stats` 2048×1536 | 123.81 [121.74–127.08] | 71.89 [71.77–73.41] | 52.28 / 17.89 |
| R2 DEFLATE `stats` 2048×1536 | 127.67 [126.54–130.34] | 72.44 [72.23–77.22] | 54.84 / 19.36 |
| R1 `info` LV95/LN02 | 47.67 [45.11–50.47] | 7.03 [6.98–7.52] | 38.70 / 6.39 |
| R2 `info` LV95/LN02 | 62.62 [60.81–64.16] | 7.40 [6.72–7.65] | 43.09 / 7.98 |
| R2 `crs 2056` | 62.04 [61.08–64.89] | 7.01 [6.35–7.34] | 45.67 / 6.73 |

Für das grosse DEFLATE-Window (12 MiB) ergaben sich 96.92 / 166.93
MiB/s für R0 und 94.00 / 165.67 MiB/s für R2 unter JVM / Native. Das
neue Metadaten-`info` erreichte 15.97 / 135.14 Aufrufe pro Sekunde. Es
verarbeitet in R2 zusätzlich GDAL-XML, GeoKey-Werte und Pixelzentren.
Dateien ohne GDAL-XML öffnen keinen XML-Parser. `crs 2056` mit eigener
Katalogauflösung erreichte 16.12 / 142.65 Aufrufe pro Sekunde.

### Abschluss

Der abschliessende unabhängige Review und das anschliessende
Vereinfachungsreview ergaben am selben Stand keine offenen relevanten
Befunde. `git diff --check` war erfolgreich. Das Library-JAR ist
85 558 Bytes gross, das ARM64-Native-Binary 15 906 392 Bytes. R2 ist
auf macOS ARM64 abgenommen. Unbekannte CRS und ausserhalb der Katalogformen
liegende WKT bleiben als Eingabe erhalten und ergeben `UNKNOWN`.

## R3 – Remote-COG, Overviews und parallele Reads (28.11.2026)

Ausgangscommit `2b5c049` auf `codex/r1-r5` mit sauberem Index und
Arbeitsbaum. FileChannel und JDK-HttpClient speisen dieselbe TIFF-Engine.
Ein Reader erlaubt parallele Fensterzugriffe mit aufrufereigenen Workern.
Direkte Reads verwenden das Hauptbild. Interne kompatible Overviews aus
Next-IFDs und SubIFDs sind explizit auswählbar. Die vererbten Grids erhalten
die äusseren Grenzen und die Pixelkonvention des Hauptbilds.

Primäre Vorlage für Status-, Range- und Validatorprüfung war
[StrictHttpRangeReader](https://github.com/edigonzales/hop-raster-type-plugin/blob/da8221632e41ed33881f8e35e3b87e5a7783379e/hop-raster-geotools/src/main/java/ch/so/agi/hop/raster/geotools/StrictHttpRangeReader.java)
aus Hop Raster. Quelle und dieses Repository stehen unter MIT mit derselben
Copyright-Angabe (2026 Stefan Ziegler). Die Implementierung verwendet direkt
JDK-HTTP-APIs. Range-Antworten sind auf 64 KiB begrenzt und pro Reader
werden höchstens 512 KiB Seiten gespeichert. Starke ETags gehen in
`If-Range` ein. Last-Modified und schwache ETags können Änderungen nur
eingeschränkt erkennen. Die Host-Auswahl bleibt Teil der Vertrauensgrenze
einer Serveranwendung. [HTTP-Semantik, RFC 9110](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.5)

### Abnahme

- Auf macOS 15.8.1 ARM64, Apple M1 mit 16 GiB RAM und GraalVM CE 25.2.4
  (JDK 25.0.4+7), liefen `./gradlew clean check`, `./gradlew installDist`,
  `./gradlew nativeCompile` und `./gradlew nativeTest` erfolgreich. Je 61
  JVM- und Native-Tests. Die Loopback-Tests prüfen Range-Antworten, Quellenwechsel,
  Retry, Timeout, Abbruch, Schliessen, Cache-Eviction und parallele Fenster
  mit bekannten Werten. TIFF-Tests decken SubIFDs, Zyklen und Grid-Grenzen ab.
- `src/test/reference/verify.py` mit dem gebauten JAR unter Temurin
  21.0.7+6, der installierten JVM-CLI und dem ARM64-Binary bestand gegen
  GDAL 3.13.3. Classic TIFF (Little Endian, LZW, Area) und BigTIFF (Big
  Endian, ZSTD, Point) mit 257×199 Pixeln stimmen lokal und über HTTP
  für Hauptbild und die beiden Overviews mit GDAL überein. Der lokale
  HTTPS-Lauf mit OpenSSL und einem temporären JDK-Truststore prüfte
  Rasterdaten, Hostnamen und die Ablehnung einer unbekannten Zertifikatskette.
- Der separate `verify.py --public-cog`-Lauf verglich im öffentlichen
  Solothurner swissALTI3D 2025 (BigTIFF, Float32, DEFLATE/Predictor 3,
  106 000×98 000, acht Overviews, 9 822 557 278 Bytes) ein LV95-Fenster
  von 200×200 Pixeln. JAR und GDAL stimmten für alle 40 000 Werte bitgenau
  überein. JVM- und Native-CLI lieferten dieselben Metadaten und Statistiken
  mit Mittelwert 430.19885746917726. Die Quelle stammt aus
  [RemoteCogTest](https://github.com/edigonzales/hop-raster-type-plugin/blob/da8221632e41ed33881f8e35e3b87e5a7783379e/hop-raster-geotools/src/test/java/ch/so/agi/hop/raster/geotools/RemoteCogTest.java).
- `./gradlew dependencies --configuration runtimeClasspath`, `jdeps`,
  `file`, `otool -L` und Vergleich der mitgelieferten Lizenzdateien liefen
  erfolgreich. Aircompressor 2.0.3 ist die einzige externe Runtime-Dependency.
  JDK-Module sind `java.base,java.net.http,java.xml,jdk.unsupported`.
  Das Native-Binary bindet macOS-Systembibliotheken. Die Linux-x86_64-CI
  enthält die kontrollierte HTTP(S)-Abnahme. Ein Linux-CI-Lauf steht aus.

### Performance

Dieselben R0-Arbeitslasten und dieselbe DEFLATE-Fixture wie in R2. Sieben frische
Prozesse pro Variante nach einem ungemessenen Lauf, warmer Dateicache,
Temurin 25.0.3+9 bzw. GraalVM CE 25.2.4, Standard-Heap. Wandzeiten als
Median [min–max] in ms und maximaler RSS in MiB.

| Lokal | JVM ms [min–max] | Native ms [min–max] | Peak RSS JVM / Native |
|---|---:|---:|---:|
| R0 `info` | 42.82 [41.93–43.39] | 6.49 [6.43–6.90] | 38.11 / 5.36 |
| R3 `info` | 48.83 [48.28–54.78] | 7.08 [6.56–8.16] | 39.08 / 7.34 |
| R0 32×32 | 49.71 [49.23–51.75] | 10.24 [10.20–10.38] | 38.84 / 5.70 |
| R3 32×32 | 54.02 [53.81–54.48] | 10.85 [10.32–11.09] | 39.75 / 7.20 |
| R0 2048×1536 | 120.73 [119.72–121.19] | 71.35 [71.13–74.24] | 52.14 / 17.81 |
| R3 2048×1536 | 126.36 [125.54–151.19] | 72.70 [72.34–75.12] | 54.69 / 19.92 |

Das grosse lokale Fenster (12 MiB) erreichte unter JVM / Native 99.40 /
168.19 MiB/s in R0 und 94.97 / 165.06 MiB/s in R3. Die Mediane von R3
liegen für die lokalen Windows nahe an R2. Das lokale `info` listet
zusätzlich Overviews.

Der Loopback-Lauf verwendete einen GDAL-COG mit 3072×2048 Float32-Pixeln,
128er Tiles, DEFLATE/Predictor 1, zwei Overviews und 17 092 212 Bytes.
Der Server-Dateicache war warm, der HTTP-Cache je CLI-Prozess leer.
Es liefen dieselben drei Kommandos wie lokal mit sieben Wiederholungen.
Für den Java-21-Library-Lauf wärmte ein 32×32-Read bei (250,250) den
Reader-Cache. Gemessen wurden danach abwechselnd 40 identische und 40
um einen Pixel diagonal verschobene Windows oder 16 verstreute
64×64-Windows mit vier Workern. RSS enthält den vollständigen Prozess,
Wandzeit und HTTP-Zähler der Library-Zeilen erfassen den Warmbetrieb.

| HTTP | Median ms [min–max] | Peak RSS MiB | Requests und Antwortbytes |
|---|---:|---:|---:|
| JVM `info` | 191.91 [190.39–193.43] | 78.50 | 1 / 4 096 |
| Native `info` | 9.34 [9.13–9.63] | 13.16 | 1 / 4 096 |
| JVM 32×32 | 201.20 [200.19–206.56] | 79.45 | 5 / 147 456 |
| Native 32×32 | 11.76 [11.62–11.93] | 13.78 | 5 / 147 456 |
| JVM 2048×1536 | 393.09 [389.24–396.18] | 120.31 | 193 / 6 598 656 |
| Native 2048×1536 | 108.65 [105.26–109.43] | 50.52 | 193 / 6 598 656 |
| Java 21 Wiederholungen/Nachbarn | 81.80 [81.60–82.12] | 82.64 | 0 / 0 |
| Java 21 parallel | 22.10 [21.09–22.63] | 83.22 | 30 / 1 077 248–1 081 344 |

Die grossen HTTP-Windows erreichten 30.53 / 110.45 MiB/s (JVM / Native).
Bei warmem Reader erreichten wiederholte Zugriffe 3.82 MiB/s und vier
parallele Worker 11.31 MiB/s. Das kleine Fenster bezog 36 Cache-Seiten in
fünf Anfragen, insgesamt 0.86 % der Datei. Derselbe Reader konnte alle
nachfolgenden benachbarten Fenster aus seinem begrenzten Cache bedienen.

### Abschluss

Der erste unabhängige Review fand HTTP 416 mit geänderter Länge,
Gross-/Kleinschreibung der Range-Einheit, Multipart-Antworten, SubIFD-Vererbung
über inkompatible Eltern und nicht endliche abgeleitete Schritte. Der
Vereinfachungsreview fand doppelte IFD-Lesezugriffe und den duplizierten
Timeout-Default im Referenzverbraucher. Nach den Korrekturen liefen die
Pflichtprüfungen und Messungen erneut. Unabhängiger Nachreview und
anschliessendes Vereinfachungsreview bestanden am selben Arbeitsstand.
`git diff --check HEAD` war erfolgreich. Das Library-JAR ist 106 286 Bytes
gross, das ARM64-Native-Binary 30 561 448 Bytes. Der grössere Native-Umfang
enthält die JDK-HTTP/TLS-Implementierung.

## R4 – TIFF-, BigTIFF- und COG-Writer (28.11.2026)

Ausgangscommit `afaa936` auf `codex/r1-r5` mit sauberem Index und
Arbeitsbaum. `RasterWriter` nimmt ein vorhandenes Raster oder eine
berechnende Tile-Quelle entgegen. Er schreibt pixel-interleaved in Little
Endian. Gemeinsame Sample-, Kompressions- und Tagdefinitionen bedienen
Reader und Writer. Die TIFF-Tile-Tabellen bleiben in der Datei und
werden positionsbasiert geschrieben. Die automatische Containerwahl
verwendet die berechnete obere Schranke pro komprimiertem Tile und die
IFD-Grössen. Explizites Classic TIFF prüft den adressierbaren Bereich
auch beim Anfügen der Daten.

Das Layout und der Overview-Durchlauf greifen auf `CogTiff`,
`CogOutput`, `CogBlockStore` und `OverviewPyramid` zurück. `CogSamples`,
`CogTileCodec`, `CogTileBuffer` und `CogWriteTest` dienten zur Prüfung
der benötigten Grenzen, Codec-Aufrufe und Layouttests. Die Referenz steht
unter MIT mit derselben Copyright-Angabe (2026 Stefan Ziegler). Die
Adaption verwendet komprimierte TIFF-Dateien für temporäre Overview-Stufen
und dieselben Codec-Pfade für alle Produkte. GDAL-Ghost-Area sowie Block
Leaders und Trailers sind optionale Layout-Erweiterungen. Dieses Layout
schreibt IFDs und externe Tag-Werte vor die Daten, dann das kleinste bis
grösste Overview und zuletzt das Hauptbild.
[Hop-Raster-Quelle](https://github.com/edigonzales/hop-raster-type-plugin/tree/da8221632e41ed33881f8e35e3b87e5a7783379e/hop-raster-geotools)
[OGC-COG-Spezifikation](https://docs.ogc.org/is/21-026/21-026.html)
[GDAL-COG-Dokumentation](https://gdal.org/en/stable/drivers/raster/cog.html)

Die Publikation verwendet die physische Ziel-Elternmappe und erst nach
erfolgreichem Schliessen einen Hardlink oder bei ausdrücklichem Ersatz
einen atomaren Move. `translate` prüft die Identität einer lokalen Quelle
mit dem Ziel einschliesslich direkter Pfade, Hardlinks und Symlinks.

### Abnahme

- Auf macOS 15.8.1 ARM64, Apple M1 mit 16 GiB RAM und GraalVM CE 25.2.4
  (JDK 25.0.4+7) bestanden `./gradlew clean check`, `./gradlew installDist`,
  `./gradlew nativeCompile` und `./gradlew nativeTest` mit je 69 Tests.
  Die gezielten Tests decken auch Lieferfehler, fehlende Tiles, Abbruch,
  Ressourcenfreigabe, bestehende Ziele, Aliasprüfung und inkompatible
  Ausgabemetadaten ab.
- `src/test/reference/verify.py` verwendete das gebaute JAR unter Temurin
  21.0.7+6, die installierte JVM-CLI und das gebaute ARM64-Binary. GDAL
  3.13.3 dekodierte sämtliche Pixel und Bänder der erzeugten TIFFs.
  Alle acht Sample-Typen, alle vier Codecs und Predictor 1/2/3 sind
  vertreten. Verglichen wurden Rasterwerte, Bandreihenfolge, Alpha,
  NoData, Bandtexte, Scale/Offset, horizontales und vertikales CRS,
  PixelIsArea/Point und Ausdehnung. Die Z-Affinen und die sortierten
  GeoKeys wurden zusätzlich direkt in den Ausgaben geprüft.
- Der unabhängige GDAL-COG-Validator mit `full_check=True` und
  Tests für IFD-/Blockreihenfolge, Vergleich aller Overview-Werte
  einschliesslich ungerader Kanten, NoData und RGBA sowie Auslesen
  der erzeugten COGs über HTTP waren erfolgreich. Die Strukturprüfung
  orientiert sich an den Prüfungen des Hop-Vector-Raster-Plugins.
  [Vorlage zur COG-Validierung](https://github.com/edigonzales/hop-vector-raster-plugin/blob/57833dc15a47e03b39c0dda007199cc0033668bc/scripts/check-cog-output.py)
- Der Java-21-Konsument schrieb ein berechnetes Raster mit 65 536×65 537
  UInt8-Pixeln, 1024er Tiles und NONE. AUTO erzeugte 4 362 142 992 Bytes
  als BigTIFF. Das letzte Tile begann bei Offset 4 361 094 416. GDAL
  und beide CLIs lasen daraus 231. Classic wurde vor Publikation
  abgelehnt. Der separate öffentliche R3-HTTPS-Vergleich bestand erneut.
- Abhängigkeiten, installierte Lizenztexte, `jdeps`, Dateityp und
  `otool -L` wurden erneut geprüft. Aircompressor 2.0.3 ist die einzige
  externe Runtime-Dependency. JDK-Module sind
  `java.base,java.net.http,java.xml,jdk.unsupported`. Das Binary bindet
  macOS-Systembibliotheken. Die Linux-x86_64-CI kann denselben
  Validator aus dem installierten GDAL-Paket verwenden. Ein Linux-Lauf
  für diesen Stand steht aus.
  [Ubuntu-Paketinhalt](https://packages.ubuntu.com/noble/amd64/python3-gdal/filelist)

### Performance

Lokaler R0-Vergleich mit derselben Fixture, sieben frischen Prozessen
und warmem Dateicache wie in R3. Gemessen mit Temurin 25.0.3+9 und
GraalVM CE 25.2.4. Wandzeit in ms mit Median [min–max], maximaler RSS
in MiB.

| Lokal | JVM ms [min–max] | Native ms [min–max] | Peak RSS JVM / Native |
|---|---:|---:|---:|
| R0 `info` | 42.63 [42.01–43.21] | 6.49 [6.37–6.77] | 38.12 / 5.36 |
| R4 `info` | 49.61 [48.90–49.94] | 7.39 [6.83–7.74] | 39.45 / 7.39 |
| R0 32×32 | 49.41 [49.25–52.64] | 10.36 [10.19–10.97] | 38.86 / 5.70 |
| R4 32×32 | 55.08 [54.72–55.36] | 11.13 [10.65–11.36] | 39.84 / 7.28 |
| R0 2048×1536 | 120.21 [119.41–140.14] | 71.48 [71.21–76.58] | 52.36 / 17.88 |
| R4 2048×1536 | 127.22 [126.25–137.32] | 72.61 [72.30–74.07] | 54.61 / 20.03 |

Das grosse lokale Window (12 MiB) erreichte 99.83 / 167.87 MiB/s
in R0 und 94.33 / 165.26 MiB/s in R4 (JVM / Native). Die Mediane
der lokalen Windows liegen nahe an R3.

Der separate Writer-Lauf übersetzte ein von GDAL erzeugtes
8193×4097-Float32-Raster (134 266 884 Rohbytes, 91 572 613 Bytes als
DEFLATE-COG) via `translate --cog --compression deflate --predictor 3
--tile 256,256 --overview average`. Das Ausgabe-COG mit sechs Overviews
hatte 73 302 069 Bytes. GDAL prüfte die Struktur und mehrere
Originalauflösungsfenster. Mit `-Xmx64m` folgten drei frische,
gemessene Prozesse je Variante nach einem ungemessenen Lauf. Der
Datenträgercache war warm. Für temporäre Dateien wurde der tatsächlich
allozierte Platz alle 10 ms gemessen.

| Writer | Median ms [min–max] | Durchsatz MiB/s | Peak RSS MiB | Temporäre Bytes gesamt | Davon maximal in Overview-Stores |
|---|---:|---:|---:|---:|---:|
| JVM | 8541.32 [8530.45–8553.75] | 14.99 | 108.14 | 84 287 488 | 22 925 312 |
| Native | 9538.32 [9508.63–9581.06] | 13.42 | 25.44 | 84 287 488 | 23 220 224 |

### Abschluss

Der erste unabhängige Review fand einen falsch aufgelösten Zielpfad
hinter einem Verzeichnis-Symlink, den Verlust von Z-Scale/Z-Offset,
Auslöschung beim Float64-Mittel, eine zu enge ZSTD-Rohgrössenprüfung
und unsortierte GeoKeys. Der Vereinfachungsreview bestätigte die
direkten Korrekturen und schlug einen gemeinsam verwendeten Codec-Bound
und eine Nearest-Kopie pro Pixel vor. Nach der Umsetzung liefen
sämtliche Pflichtprüfungen und Messungen erneut. Unabhängiger Nachreview
und anschliessendes Vereinfachungsreview bestanden am selben Stand.
`git diff --check HEAD` war erfolgreich. Das Library-JAR umfasst
147 666 Bytes, das ARM64-Native-Binary 30 926 888 Bytes. Wörtliche
XML-Zeilenenden in externen GDAL-Bandbeschreibungen unterliegen der
Standardnormalisierung von XML 1.0.

## R5 – Sampling, Clip und Grid-Alignment (29.11.2026)

Ausgangscommit `f5ac053` auf `codex/r1-r5` mit sauberem Index und
Arbeitsbaum. `RasterGrid` verwendet die äusseren Kanten aus dem
GeoTIFF-Modell. `sample-world`, `clip` und `align` verwenden dieselben
öffentlichen Operationen wie der Java-21-Verbraucher. Der Clip übersetzt
Ausgabefenster in Quellfenster. Für das Resampling liest die Bibliothek
pro Teilfenster bis zu 256×256 Quellpixel, bei grosser Bandzahl gelten
zusätzlich die Java-Arraygrenzen. Resultate können direkt an den
TIFF-/COG-Writer übergeben werden. Der Aufrufer behält den Reader und
kann unabhängige Fenster parallel lesen.

`HagDem`, `GeoTiffOutput`, `GroundGridTest` und die PDAL-/GDAL-Prüfungen
in pointcloud-java lieferten die halb-offenen Rastergrenzen, die
Rohwertpräzision und den Umgang mit unbekanntem vertikalem CRS.
[pointcloud-java@a257d86](https://github.com/edigonzales/pointcloud-java/tree/a257d86c4a4ef3a8a02f44a04574a67a5598bab8)

In terrainvis waren `RasterMetadata`, `GridAlignment`, `RenderGridAligner`,
`RenderPipeline`, `GeoToolsCogRasterSource` und `TilePlanner` samt
Integrationstests die Referenz für BBOX-Snapping, ausgerichtete
Auflösungen, verschobene Ausschnitte und Fensterzugriff. Max verarbeitet
auch teilweise belegte Randzellen und gibt für vollständig unbelegte
Zellen NoData aus. Die Hop-Semantiktests dienten zur Prüfung einer
eindeutigen Sentinel-Behandlung und der CRS-Grenze.
[terrainvis@1869a98](https://github.com/edigonzales/terrainvis/tree/1869a9892fa5512038cd0e3e4a2706c2f4a09359)
[Hop RasterSemanticsTest](https://github.com/edigonzales/hop-raster-type-plugin/blob/da8221632e41ed33881f8e35e3b87e5a7783379e/hop-raster-geotools/src/test/java/ch/so/agi/hop/raster/geotools/RasterSemanticsTest.java)

### Abnahme

- Auf macOS 15.8.1 ARM64, Apple M1 mit 16 GiB RAM und GraalVM CE 25.2.4
  (JDK 25.0.4+7), bestanden `./gradlew clean check`,
  `./gradlew installDist`, `./gradlew nativeCompile` und
  `./gradlew nativeTest`. Je 78 erfolgreiche JVM- und Native-Tests
  einschliesslich der bisherigen Lese- und Writer-Verträge.
- `src/test/reference/verify.py` bestand mit dem gebauten JAR unter
  Temurin 21.0.7+6, der installierten JVM-CLI und dem tatsächlichen
  ARM64-Native-Binary gegen GDAL 3.13.3. Alle drei Produkte prüften
  HAG-artiges Sampling mit WKT, Randwerte und ungültige Punkte und
  schrieben je acht Resultate aus HTTP-Quellen als validierte COGs.
  Die Resultate deckten Pixel- und BBOX-Clip, Float64-Bilinear,
  NoData-Renormalisierung, UInt32-Nearest, Max mit Teilüberlappung
  sowie RGBA-Clip und -Nearest ab. Verglichen wurden Werte, Datentyp,
  Grid, CRS, PixelIsPoint, Alpha und Bandmetadaten.
- Die GDAL-Warp-Referenz für Max deckte übereinstimmende überlappende
  Zellen ab. Im Referenzfall setzt GDAL am äusseren Rand teilweise
  benachbarte Werte fort. Raster Java aggregiert ausschliesslich
  Feinpixel innerhalb der Zielzelle und verwendet ausserhalb NoData.
  Diese Zellen und Bilinear mit ausgeschlossenen Nachbarn wurden gegen
  analytische Werte geprüft. Pixel-Clips mit sehr grossem Ursprung
  wurden zusätzlich mit GDAL geöffnet. Nicht exakt darstellbare
  PixelIsPoint-Ursprünge und inkompatible CRS lieferten klare Fehler.
- Die R4-Grenzprüfung schrieb erneut ein BigTIFF über 4 GiB.
  Der separate öffentliche Solothurner HTTPS-COG-Vergleich bestand.
  `./gradlew dependencies --configuration runtimeClasspath`, `jdeps`,
  `file`, `otool -L` und die Lizenzvergleiche liefen erfolgreich.
  Aircompressor 2.0.3 bleibt die einzige externe Runtime-Dependency.
  Die Module sind `java.base,java.net.http,java.xml,jdk.unsupported`.
  Das Binary bindet macOS-Systembibliotheken.

### Performance

Der lokale Vergleich verwendet dieselben warmen R0-Arbeitslasten,
Temurin 25.0.3+9, GraalVM CE 25.2.4 und dieselbe M1-Hardware.
Sieben frische Prozesse pro Variante nach einem ungemessenen Lauf.
Wandzeit in ms als Median [min–max], maximaler RSS in MiB.

| Lokal | JVM ms [min–max] | Native ms [min–max] | Peak RSS JVM / Native |
|---|---:|---:|---:|
| R0 `info` | 42.28 [41.44–52.39] | 6.55 [6.37–7.52] | 38.38 / 5.42 |
| R5 `info` | 48.92 [48.59–55.25] | 7.26 [6.84–8.03] | 39.47 / 7.31 |
| R0 32×32 | 49.02 [48.77–52.00] | 10.18 [10.09–10.23] | 38.81 / 5.78 |
| R5 32×32 | 54.60 [54.09–61.07] | 10.94 [10.37–11.07] | 40.34 / 7.28 |
| R0 2048×1536 | 120.03 [118.43–120.97] | 70.14 [69.92–75.77] | 52.16 / 17.88 |
| R5 2048×1536 | 127.95 [125.05–161.09] | 73.59 [71.54–80.71] | 55.22 / 20.02 |

Das grosse Lesefenster erreichte 99.98 / 171.08 MiB/s in R0 und
93.78 / 163.06 MiB/s in R5 (JVM / Native). Die Mediane liegen nahe an
R4. `info` verarbeitet seit R0 zusätzliche GeoTIFF-Metadaten und
interne Overviews.

Die grosse R5-Arbeitslast aggregierte das 8193×4097-Float32-Raster
aus R4 (134 266 884 Rohbytes) mit ganzzahligen 2×2-Faktoren auf
4097×2049 Pixel. Gemessen wurde die vollständige Verarbeitung mit
`align input.tif target.tif aligned.tif max --compression deflate
--predictor 3` und `-Xmx64m`. GDAL bestätigte Zielgrid, NoData und
mehrere Maxima aus Rohpixeln der Quelle einschliesslich der
letzten Teilzelle. Die Ausgaben umfassten je 13 985 807 Bytes.
Drei frische, gemessene Prozesse nach einem ungemessenen Lauf
pro Variante mit warmem Dateicache.

| Max und Ausgabe | Median ms [min–max] | Durchsatz MiB/s | Peak RSS MiB |
|---|---:|---:|---:|
| JVM | 2668.11 [2660.85–2672.00] | 47.99 | 94.08 |
| Native | 2934.11 [2929.48–3020.45] | 43.64 | 24.97 |

### Abschluss

Der erste unabhängige Review fand Rundungsfehler bei kleinen
Bilinear-Gewichten, kompensierten Float64-Produkten, der Max-Ausrichtung
nahe null und der Publikation sehr grosser PixelIsPoint-Koordinaten.
Er fand ausserdem eine unnötige Zentrenprüfung im Pixel-Clip. Die
Korrekturen wurden durch den Vereinfachungsreview bestätigt.
Eine weitere Review-Schleife prüfte unterlaufende positive
Bilinear-Gewichte. Die Operation verwendet pro Achse direkte
Abstände, lässt die Faktoren getrennt und akkumuliert seltene
Unter- und Überläufe mit Dezimalarithmetik. Der schnelle Pfad
kompensiert die gewichteten Produkte und Summen. Die erneute
Pflichtabnahme und Messung bestanden. Der abschliessende
unabhängige Review und das anschliessende Vereinfachungsreview
bestanden am selben Stand.

Der kumulative Diff ab dem gemergten R0 `3bd1a1d` wurde geprüft.
Das Library-JAR umfasst 173 386 Bytes, das macOS-ARM64-Binary
30 993 112 Bytes. Die Java-Mindestversion bleibt 21.

### Linux x86_64 in GitHub Actions

Im [ersten PR-Lauf](https://github.com/edigonzales/raster-java/actions/runs/46226573411)
bestanden Gradle-Build, JVM- und Native-Tests sowie die Link-Prüfung.
Im GDAL-Referenztest lieferten zwei Float64-Maximalwerte der Big-Endian-Fixture
mit Predictor 3 NaN. [GDAL 3.8.4](https://github.com/OSGeo/gdal/blob/v3.8.4/autotest/gcore/tiff_write.py)
verwendet für seinen Predictor-3-Schreibtest ebenfalls die native Byte-Reihenfolge.
Die DEFLATE-Fixture wird jetzt als Little-Endian erzeugt. Der bitgenaue
Wertevergleich, beide Statistikprüfungen und der unabhängige JVM- und
Native-Test für Big-Endian mit Predictor 3 bleiben erhalten.

Im [zweiten PR-Lauf](https://github.com/edigonzales/raster-java/actions/runs/46227234628)
bestanden beide Float64-Fixtures. Der nachfolgende CRS-Vergleich lieferte
mit PROJ 9.4 `UNKNOWN` für EPSG:2056 in WKT2. Die ältere PROJ-Ausgabe
verwendet andere Namen für dieselben EPSG-Parameter 8813 und 8815.
`Wkt` gleicht diese beiden Namen nur bei passender Parameter-ID ab und
prüft weiterhin Projektionswerte, Einheiten und Struktur.
Der neue Regressionstest deckt die ältere Ausgabe und falsche Parameter
ab. Auf macOS ARM64 bestanden `./gradlew clean check`, `./gradlew
installDist`, `./gradlew nativeCompile` und `./gradlew nativeTest`
mit je 79 JVM- und Native-Tests. Der vollständige `verify.py`-Lauf mit
GDAL 3.8.5 / PROJ 9.4.1 und mit GDAL 3.13.3 bestand für den
Java-21-Verbraucher und beide CLIs. Unabhängiger Review und anschliessender
Vereinfachungsreview bestanden am selben Arbeitsstand.

Der [Linux-x86_64-Push-Lauf](https://github.com/edigonzales/raster-java/actions/runs/46228485753)
für `e9759bd` lief auf Ubuntu 24.04. Gradle-Build, JVM- und Native-Tests,
Classpath- und Link-Prüfung sowie der vollständige Vergleich mit GDAL 3.8.4
bestanden. Der Vergleich verwendete Java 21 und die beiden gebauten CLIs.
Der [PR-Lauf](https://github.com/edigonzales/raster-java/actions/runs/46228489523)
wurde nach HTTP 429 von Maven Central mit `gh run rerun --failed` neu gestartet.

## Auditregeln und Planung von R5.1 und R5.2 (17.12.2026)

Ausgangsstand `6f6418d`, Index und Arbeitsbaum sauber. Auf
`codex/audit-roadmap` wurden AGENTS.md, die fünf Skills und der Etappenplan
mit Code, Tests, README, Build und CI abgeglichen. `git diff --check HEAD`,
ein Python-Aufruf für zehn UTF-8-Markdown-Dateien mit 38 lokalen Links
und fünf Skill-Verweisen sowie `ruby -rpsych` für alle Skill-Header bestanden.
GDAL 3.13.3 bestätigte mit `BuildOverviews` auf einer eigenen Int16-Referenz
bei Nearest und Average die geplanten Masken und Extremwerte auf allen drei
Stufen. Die unabhängige Prüfung und der anschliessende Vereinfachungsreview
bestanden am selben Stand. Die Dokumentationsarbeit umfasst keine
Produktabnahme von R5.1 oder R5.2.

## Snapshot-Publikation vorbereiten (17.12.2026)

Ausgangsstand `f7b05ec`, Index und Arbeitsbaum sauber. Gradle bereitet
`ch.so.agi:raster-java:0.1.0-SNAPSHOT` für SOGEO vor. CI und Referenzprüfung
verwenden das versionierte JAR der installierten Distribution. Ein Hinweis
aus dem Dokumentationsreview präzisiert die GeoTIFF-1.1-Referenz für R5.1.

- macOS 27.0.1 ARM64, GraalVM 25.4.4.1.1, Temurin 21.0.10, Gradle 9.9.3.
  `./gradlew clean check`, `./gradlew installDist`, `./gradlew nativeCompile`
  und `./gradlew nativeTest` bestanden mit je 79 JVM- und Native-Tests.
  `src/test/reference/verify.py` bestand gemäss README mit GDAL 3.13.3,
  Java-21-JAR und beiden CLIs einschliesslich lokalem HTTPS und BigTIFF
  über 4 GiB. `./gradlew dependencies --configuration runtimeClasspath`,
  `jdeps` und `otool -L` bestätigten Aircompressor 2.0.3 als einzige externe
  Runtime-Dependency und die bisherigen Module und Systembibliotheken.
- `./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/test-repository"`
  und eine zeitgestempelte Publikation in ein temporäres Datei-Repository
  bestanden. Geprüft wurden POM, Gradle-Metadaten, Java-21-Bytecode, Sources,
  Javadocs, Lizenzen und CRS-Ressourcen. Der Javadoc-Lauf meldete 100
  Warnungen zur API-Dokumentation. Die Ergänzung bleibt in R5.2.
- Externe Projekte mit Maven 3.9.16 (`compiler:compile`,
  `dependency:build-classpath`) und Gradle (`installDist`) lösten den
  Snapshot samt Aircompressor auf. Beide Java-21-Läufe und ein mit
  `native-image` aus dem Maven-Classpath gebauter Verbraucher ohne zusätzliche
  Metadaten bestätigten EPSG:2056, ZSTD und den Überschreibschutz. GDAL
  bestätigte Rohwerte, Grid, CRS und NoData aller drei Dateien. Die bekannte
  Unsafe-Warnung des Codecs bleibt bestehen.
- `./gradlew --offline --dry-run publishMavenJavaPublicationToSogeoSnapshotsRepository`
  verlangte ohne Zugangsdaten die dokumentierten Properties und bestand mit
  Testwerten. Eine lokale Buildkopie mit Release-Version bot kein SOGEO-Ziel.
  Kein externer Upload, keine Serveranmeldung und kein Linux-CI-Lauf.
- `git diff --check HEAD`, CI-YAML, UTF-8, 40 lokale Links samt Ankern,
  Skill-Verweise und Frontmatter bestanden. Unabhängiger Review und
  anschliessendes Vereinfachungsreview bestanden am selben Stand.

## R5.1 – Korrektheit und Regressionstests (17.12.2026)

Ausgangsstand `12d6b59`, sauberer Index und Arbeitsbaum.
`git switch -c codex/r5-1-r5-2`. Die neuen JUnit-Fälle zeigten vor der
Korrektur vier Fehler bei Höhenbezug, EPSG:4326 und Grids. Die gezielten
GDAL-Vergleiche scheiterten unter anderem an fehlendem Overview-NoData,
Bandeinheiten, Farbrollen und der Float32-Auslöschung.

- Die publizierten COG-IFDs tragen deklariertes NoData. GDAL bestätigte am
  Hauptbild und den drei Stufen des 513×511-Rasters die Rohwerte, Masken
  0/255, das gültige Intervall 800 bis 800 und die Fälle NaN bzw. kein
  Sentinel. `ft`, Scale 2, Offset 10 und BGR blieben bei Kopie, Clip und
  Nearest erhalten. Nicht unterstützte Farbrollen scheitern vor Publikation.
- HAG und Alignment verlangen bei zwei deklarierten Höhenbezügen ein
  positives Ergebnis. 5728 ergab 400, 5729 und 5773 führten zum Fehler.
  GDAL-GeoTIFF 1.0 und 1.1 für 4326 bestanden samt Ellipsoid-Gegenproben.
  Die zusätzlichen WKT1-Katalogdaten für 3857 und 25832 stammen aus
  `CRS.decode(..., true).toWKT()` von GeoTools 35.1 im Hop-Geometry-Paket.
  GDAL bestätigte beide mit `IsSame`. Die EPSG-Herkunftsangaben gelten
  weiterhin. 4326 mit Längengrad zuerst und die nicht bestätigte
  21781-Variante bleiben unbekannt. Keine neue Runtime-Dependency.
- Die erste unabhängige Prüfung fand einen gebundenen, deklarierten
  Höhenbezug in WKT2 und eine abweichende Rundungsprüfung beim Schreiben
  ausgerichteter Overview-Grids. `./gradlew test --tests '*RasterOperationsTest*'`
  belegte beide Fehler. Der Vereinfachungsreview führte zur gemeinsamen
  Kantenprüfung und gemeinsamen Aufruflogik der Referenztests. Die Toleranz
  berücksichtigt zwei ULPs der Schrittweite je Pixel neben der bisherigen
  Endwertgenauigkeit und bleibt unter einem halben Pixel. 17×17 und 9×9
  liessen sich ausrichten, schreiben und wieder öffnen. Reader und Operationen
  teilen Window- und Arraygrenzen. Beide Statistikfälle ergaben 1 bzw. 1/3.
- Vollständige Wiederholung auf macOS 27.0.1 ARM64 mit GraalVM 25.4.4.1.1,
  Temurin 21.0.10 und Gradle 9.9.3. `./gradlew clean check`, `installDist`,
  `nativeCompile` und `nativeTest` bestanden mit je 85 JVM- und Native-Tests.
  `src/test/reference/verify.py` gemäss README bestand mit GDAL 3.13.3 und
  PROJ 9.8.1 für JAR und beide CLIs einschliesslich HTTPS und BigTIFF über
  4 GiB. `javac --release 21` und `native-image` für den externen Verbraucher
  bestätigten CRS, gebundene vertikale WKT, Bandeinheit und ZSTD-COG.
  `./gradlew dependencies --configuration runtimeClasspath`, `jdeps` und
  `otool -L` bestätigten Aircompressor 2.0.3 und Systembibliotheken.
- Separat scheiterte `--public-cog` am Solothurner Endpunkt. `curl --range`
  und beide CLIs erhielten HTTP 403. Ersatz über
  [swisstopo](https://data.geo.admin.ch/ch.swisstopo.swissalti3d/swissalti3d_2025_2607-1228/swissalti3d_2025_2607-1228_0.5_2056_5728.tif)
  für dieselbe Lage bei (800, 1000), 200×200. Alle 40 000 Float32-Werte
  stimmten bitgenau mit GDAL überein, beide CLI-Mittelwerte waren
  430.19885746917726. Kein neuer Linux-CI-Lauf.
- `git diff --check HEAD`, lokale Links und Skill-Header bestanden. Erneuter
  unabhängiger Review und anschliessender Vereinfachungsreview bestätigten
  den korrigierten Stand ohne weitere relevante Befunde.

## R5.2 – Bibliotheks-API und Distribution (17.12.2026)

Ausgangsstand `f6a2934` auf `codex/r5-1-r5-2`, sauberer Index und Arbeitsbaum.
`RasterMetadata.numeric` übernimmt Grid oder Pixelmasse und leitet die Bandzahl
aus der Liste ab. `RasterReader.Storage` beschreibt die tatsächlichen TIFFs.
Clip, Alignment und Writer verwenden `RasterSource` für Fenster und Zugriff
auf den ursprünglichen Reader. Die [Migration](getting-started.adoc#migration)
beschreibt die API-Brüche. Verbraucher-Repositories blieben unverändert.

- macOS 27.0.1 ARM64, Oracle GraalVM 25.4.4.1.1, Temurin 21.0.10,
  Gradle 9.9.3. Nach gezielten `./gradlew test --tests` für Operationen,
  Writer und CRS bestanden `./gradlew clean check`, `installDist`,
  `nativeCompile` und `nativeTest` mit je 87 JVM- und Native-Tests.
  `src/test/reference/verify.py` gemäss README bestand für Java-21-JAR
  und beide CLIs mit GDAL 3.13.3 und PROJ 9.8.1 einschliesslich HTTP(S)
  und BigTIFF über 4 GiB. Beide CLIs bestätigten die 9×5-Overview und
  lehnten Index 2 ab. Kein neuer Linux-Lauf. Öffentlicher COG siehe R5.1.
- `./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/test-repository"`
  und `./gradlew --offline -I …/probe.gradle publishMavenJavaPublicationToProbeRepository`
  für ein temporäres lokales Datei-Repository. POM, Modulmetadaten,
  Java-21-Klassen, Sources, Javadocs, CRS-Ressource, MIT-Lizenz und
  CLI-Distribution mit Aircompressor-Lizenz und Notices geprüft.
  `dependencies --configuration runtimeClasspath`, `jdeps` und `otool -L`
  bestätigten Aircompressor 2.0.3 als einzige externe Laufzeitabhängigkeit
  und native Systembibliotheken. Die bekannte Unsafe-Warnung bleibt.
- README-Beispiel mit Java 21 direkt sowie über Maven 3.9.16
  (`mvn … compiler:compile dependency:build-classpath`) und
  `./gradlew --offline -p …/consumer installDist` ausgeführt. Beide
  Verbraucher erhielten dasselbe JAR und Aircompressor transitiv.
  `native-image -cp … HeightRaster -o check-snapshot` ohne CLI-Konfiguration
  und `./check-snapshot` bestanden mit Katalog und ZSTD. GDAL bestätigte
  für alle acht COGs Grid, CRS, Werte, NoData und Overviews. Ohne explizite
  Zähleinheit meldete GDAL zunächst die Höheneinheit. Mit `1` am Zählband
  und `m` am Höhenband stimmten beide. Kein Upload nach SOGEO.
- Externe Proben mit `javac --release 21` und `java`. Bei `java -Xmx48m`
  lieferte ein 4096×4096-Float64-Raster mit 128 MiB Rohdaten über 64×64-Clip
  und Bilinear ein 32×32-COG mit 7680.125 am Rand und in der Overview.
  JUnit prüfte konkurrierende Reads, beide COG-Durchläufe, geschlossene
  Quelle und Alias-Schutz für Datei, Hardlink und Symlink.
- Der unabhängige Review fand einen doppelten Kommentar in `CrsCatalog`.
  Nach Entfernung bestanden `javac --release 21 -Xlint:dangling-doc-comments -Werror`,
  `javadoc -Werror`, die vollständige Wiederholung, `git diff --check`,
  UTF-8, lokale Links und Skill-Header. Erneuter unabhängiger Review und
  anschliessender Vereinfachungsreview ohne offene Befunde. Der gemeinsame
  Quellzugriff bewahrt den Alias-Schutz in der Kette. Die Metadatenanpassung
  für Clip, Alignment und Overviews verwendet dieselbe Methode.

### Externe Beispiele und verbleibende Integration

| Lokaler Referenzstand | Ergebnis | Offene Arbeit beim Verbraucher |
|---|---|---|
| `pointcloud-java` `0c1ee6e` | Eigenständiges Höhen-/Zählbeispiel mit 70×38 Float64-Pixeln, EPSG:2056 und 5728. DEM 606.25, innere Kante 604.25, letzter Wert 743.25. NoData und Ost-/Südrand leer, abweichender Höhenbezug abgelehnt. | R6 mit Punktzuordnung, begrenztem Vorladen, Stützmaske und gemeinsamer Publikation. |
| `terrainvis` `1869a98` | 32 überlappende 16×16-Fenster mit vier Threads. Clip (2, 2, 66, 34) und 561 Maxima exakt wie `snapAndClip` und `GridAlignment.aggregateMax`. 561 geschriebene Bilinearwerte exakt wie die analytische Ebene. | R7 mit Java 21, paralleler Tile-Erzeugung und Zwischenablage für wiederholte Reads. |
| Hop Raster Type `31a1914` im Hop-Workspace, Vector/Raster `c0c4ad5` | `hop-raster-core:0.1.0-SNAPSHOT` mit `RasterGrid`, `RasterWindow`, `RasterTile`. Zentrum/Ecke, Reihenfolge und NoData beider Bänder in einem 3×2-Fenster bei fünf Öffnungen korrekt. | R8 mit Serialisierung, Identität, Operationsketten und bisherigem Backend für nicht unterstützte Formate und Transformationen. |

## Snapshot-Deployment und SOGEO-Mirror (17.12.2026)

Ausgangsstand `46333f7` mit sauberem Index und Arbeitsbaum.
`git switch -c codex/snapshot-deployment`. Der bereits manuell publizierte
Snapshot `0.1.0-20261217.181057-1` diente zur Leseprüfung. Nach dem Hinweis
zum Plugin Portal liegt die gemeinsame Mirror-Konfiguration in
`settings.gradle`. Die [CI](../.github/workflows/ci.yml) verwendet die
bestehende Gradle-Publikation nach erfolgreicher Linux-Abnahme auf `main`.

- Mit frischem Gradle-Cache und leerem Maven-Verzeichnis zeigte
  `./gradlew --info check` 49 Downloads über SOGEO einschliesslich Plugin-
  Marker, GraalVM-Plugin 1.1.20 und Aircompressor 2.0.3. Ohne Properties
  bestand `./gradlew --info clean check` über Plugin Portal und Maven Central.
  Beide einseitigen Konfigurationen scheiterten bei `./gradlew help`.
- macOS ARM64, GraalVM 25.4.4.1.1, Temurin 21.0.10, Gradle 9.9.3.
  `./gradlew clean check`, `installDist`, `nativeCompile` und `nativeTest`
  bestanden mit je 87 JVM- und Native-Tests. `verify.py` gemäss README
  bestand mit GDAL 3.13.3 und PROJ 9.8.1 für JAR und beide CLIs.
  `dependencies --configuration runtimeClasspath`, `jdeps` und `otool -L`
  bestätigten den bisherigen Umfang. Nach isoliertem `publishToMavenLocal`
  erzeugte das README-Beispiel unter Java 21 und als externes Native Image
  identische COGs. Die bekannte Unsafe-Warnung bleibt.
- Upload lokal per `--dry-run`. Der Verifikationsschritt verglich alle fünf
  Dateien mit dem veröffentlichten Snapshot und erkannte manipulierte
  Koordinaten, fehlende Einträge und abweichende Inhalte. 36 Kombinationen
  aus Ereignis, Ref, Repository und Version sowie fehlende Secrets und
  abweichende Commits geprüft. `gh secret list` bestätigte die vier Namen.
- Nach dem ersten Review verhindert die [GitHub-Warteschlange](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#concurrency)
  das Verdrängen wartender Uploads durch verspätete Builds. `actionlint`
  1.7.12 bestand mit gezielter Ausnahme für das noch unbekannte Feld
  `queue`. Gruppe und `queue: max` separat per YAML geprüft. Vollständige
  Wiederholung, UTF-8, Links, Skill-Header, `git diff --check`, unabhängiger
  Review und Vereinfachungsreview ohne offene Befunde. Die gemeinsame
  Repository-Konfiguration erspart doppelte Zugangsdatenlogik.
  Die Live-Prüfung des neuen Snapshots folgt nach dem beauftragten Push.

## Binärdistribution und Markdown-Filter (17.12.2026)

Separater Worktree `codex/publish-bindist` ab `f9ce312`. Die Maven-Publikation
verwendet `distZip` als sechstes Artefakt mit Classifier `bindist`. Reine
Markdown-Änderungen überspringen Push- und PR-Läufe. Manuelle Läufe bleiben
verfügbar.

- macOS ARM64, GraalVM 25, Temurin 21.0.10, Gradle 9.9.3. `./gradlew clean check`,
  `installDist`, `nativeCompile`, `nativeTest` mit je 87 erfolgreichen JVM-
  und Native-Tests. `verify.py` für JAR und beide CLIs gegen GDAL 3.13.3
  bestanden. Das externe README-Beispiel erzeugte auf Java 21 und als
  Native Image identische COGs.
- `publishToMavenLocal` und `publishMavenJavaPublicationToProbeRepository`
  per temporärem Init-Skript in isolierten Repositories. CI-Prüfung aller
  sechs Dateien bestanden. Fehlender ZIP-Eintrag, falsche Bytes und fehlendes
  ZIP wurden erkannt. README-Download mit lokaler Basis-URL und `unzip`
  geprüft. Inhalt einschliesslich Lizenzen und beider Startskripte identisch
  zu `installDist`. Java-21-CLI lieferte EPSG:2056 und Zählwert 4 am Rand.
- YAML und Pfadfälle für Markdown, gemischte Änderungen und manuelle Läufe,
  `actionlint` 1.7.12 mit bekannter Ausnahme für `queue`, lokale Links,
  Skill-Header und `git diff --check` bestanden. Unabhängiger Review und
  Vereinfachungsreview ohne offene Befunde. Keine zusätzliche Buildaufgabe.
  Linux-CI und Live-Download folgen auf den beauftragten Push.

## README und Beispiele der JVM-Distribution (17.12.2026)

Ausgangsstand `f9ce312` mit sauberem Index und Arbeitsbaum.
`git switch -c codex/readme-cli`. Das README erklärt Build, Java-Einstieg
und alle neun CLI-Befehle. Details stehen in [Bibliothek](master.adoc)
und [Entwicklung](entwicklung.md). Ausschliesslich Dokumentation geändert.

- macOS ARM64, Temurin 25.0.5. `./gradlew build` und `./gradlew distZip`
  erfolgreich, Gradle meldete die Tests als aktuell. ZIP mit `unzip` entpackt.
  Unter Temurin 21.0.10 liefen `java -cp "lib/*" HeightRaster.java heights.tif maxima.tif`,
  `java -cp "lib/*" ReadWindow.java`, `./bin/raster --help` und alle 15
  CLI-Beispiele einschliesslich HTTPS. Optionen und Vorgaben mit Code,
  Tests und Hilfe abgeglichen. Windows-Startskript nur statisch geprüft.
- `gdalsrsinfo` lieferte WKT und Katalogeintrag. GDAL 3.13.3 bestätigte
  Werte, Grid und NoData, identische 66 × 34 Pixel grosse Ausschnitte,
  die Maxima auf dem 2-m-Grid und drei gültige COGs samt Overviews.
  Keine erneute Native- oder vollständige Produktabnahme für diesen Auftrag.
- UTF-8, lokale Links und Anker, Skill-Verweise, YAML-Frontmatter und
  `git diff --cached --check` bestanden. Unabhängiger fachlicher Review
  und anschliessender Vereinfachungsreview ohne offene Befunde. Die
  Schreiboptionen sind für alle drei Ausgabebefehle gemeinsam dokumentiert.

Beim Merge von `90639d5` mit `main` (`a6f8dc4`) auf `codex/readme-integration`
beide Protokolleinträge erhalten und die Downloadanleitung für das
`bindist`-ZIP nach `docs/entwicklung.md` übernommen. `./gradlew build`,
`./gradlew distZip`, Download mit lokaler Testquelle und die obigen
Beispiel- und Dokumentationsprüfungen erneut bestanden. Unabhängiger
Review und anschliessender Vereinfachungsreview ohne offene Befunde.

## Publikation des geprüften Commits (17.12.2026)

`codex/publish-tested-commit` ab `2bd03b6`. Nach erfolgreichem Linux-Job
im Lauf 50131463377 verhinderte der Markdown-Merge den Upload. Der
Markdown-Filter griff wie vorgesehen. Den manuellen Ersatzlauf 50133510482
vor Upload abgebrochen. Auf ausdrücklichen Auftrag entfällt der Vergleich
mit der Branchspitze. Beide Jobs verwenden den Commit ihres Ereignisses.
Ein später fertiggestellter älterer Lauf kann damit zuletzt publizieren.
YAML-Abgleich, `actionlint` mit bekannter Ausnahme für `queue`, lokale Links,
Skill-Header, `git diff --check` und beide Reviews bestanden. Produkt und
Gradle gegenüber der geprüften Version `a6f8dc4` unverändert.

## R6.1 – CRS Java als öffentliche Abhängigkeit

Basis 3d3a7bb, CRS Java 5b19648. Das isolierte Maven-Verzeichnis wurde
über `ORG_GRADLE_PROJECT_sogeoSnapshotsUrl` eingebunden. Die vier
Wrapper-Aufrufe `clean check`, `installDist distZip publishToMavenLocal`
(mit isoliertem `-Dmaven.repo.local`), `nativeCompile` und `nativeTest`
bestanden unter GraalVM 25 auf macOS ARM64. Je 82 erfolgreiche Tests.
Die erste Native-Konfiguration erzeugte nach Aktivierung von java-library
eine dylib. Mit `sharedLibrary = false` entstand wieder die ausführbare CLI.

Der erste GDAL-Lauf mit Conda 3.13.3 erzeugte im Big-Endian-ZSTD-COG
für die letzte Zelle 2.980263E-39 statt −243.125. Beide CLIs reproduzierten
die Werte der jeweiligen Datei. Die vollständige Referenzabnahme mit
`src/test/reference/verify.py` und der unter R0 beschriebenen QGIS-Umgebung
(GDAL 3.13.3, Temurin 21, JVM- und Native-CLI) bestand einschliesslich
COG, HTTP(S), CRS, ZSTD und der realen BigTIFF-Ausgabe über 4 GiB.

Alle sechs lokalen Maven-Artefakte bytegleich zum Build. POM, Gradle-Metadaten,
`jdeps`, `otool -L` und entpacktes bindist geprüft. Ein externes Projekt mit
ausschliesslich Raster Java und dem Beispiel HeightRaster erzeugte mit Java
21 und `native-image -Ob --no-fallback` bytegleiche COGs. GDAL bestätigte
2056 + 5728, ZSTD und die Einheiten m und 1. Unabhängiger Review und
Vereinfachungsreview ohne offene Befunde. Die frühere Katalog-Testsuite
liegt in CRS Java. Externe CI und Publikation stehen aus.

## R6.6 – Integration mit Pointcloud Java

Stand vom 19. Dezember 2026 auf macOS ARM64. Die Produktstände CRS Java
`5b19648` und Raster Java `807d65b` lagen als `0.1.0-SNAPSHOT` im isolierten
Maven-Verzeichnis. Der nachfolgende CRS-Commit `bfed8ff` ergänzt nur die
Arbeitsanweisungen, die vier Skills und das Protokoll. Pointcloud Java
`b82b489` enthält R6.2 bis R6.6. Gradle meldete 387 erfolgreiche JVM-Tests.
Die CLI mit neun JARs bestand die PDAL- und GDAL-Vergleiche. Details stehen
dort in `docs/implementation-log.md` und `docs/experiments.md`.

Die entpackte Pointcloud-CLI las beide ZSTD-COGs des externen Java-21-
und Native-Verbrauchers aus R6.1. Fünf Punkte lieferten 94,75 bis
293,75 m Höhe über Grund. Ein anderer Höhenbezug, das Zählband als DEM
und NoData ohne Ersatz wurden abgelehnt.

Der kantonale Server beantwortete Range-Anfragen mit HTTP 403. Für R6.6
wurde auf Wunsch des Benutzers [swissALTI3D 2019](https://data.geo.admin.ch/browser/index.html#/collections/ch.swisstopo.swissalti3d)
von swisstopo verwendet. `raster info` und `raster clip` aus dem Native
Binary lasen den [Riedholzer COG](https://data.geo.admin.ch/ch.swisstopo.swissalti3d/swissalti3d_2019_2610-1232/swissalti3d_2019_2610-1232_0.5_2056_5728.tif)
per HTTPS. `--bounds 2610109,1232539,2610311,1232741 --cog --compression
deflate --tile 128,128` ergab 404 × 404 Float32-Zellen, alle identisch
zum GDAL-Originalfenster. Der Dateiname enthält 5728, die gelesenen
GeoKeys belegen nur EPSG:2056. Es wurde kein Höhen-CRS ergänzt.

Mit den aus Originalzellen gemittelten 1-m-Fenstern stimmten in der Stadt
3’466’291 und im Wald 10’266’547 ausgewählte Records mit PDAL 2.10.2
überein. In Riedholz bestätigte PDAL alle 40’000 Anteilszellen sowohl für
den 0,5-m-COG als auch für das 1-m-DEM. Der Vergleich mit dem kantonalen
DTM und die externe Veröffentlichung der Snapshots wurden nicht durchgeführt.

Für die abschliessende Raster-Abnahme bestanden `./gradlew clean check`,
`./gradlew installDist distZip assemble`, `./gradlew nativeCompile` und
`./gradlew nativeTest` mit GraalVM 25.0.4.1.1 (JVM und Native je 82/82).
Die beiden CLIs lieferten mit `sample-world` 514,6017 für die Nordwestzelle
des Riedholzer Ausschnitts und 606,25 für das ZSTD-Beispiel. Der Codec
meldete die bekannte Unsafe-Warnung. Die vollständige GDAL-Prüfung mit
`src/test/reference/verify.py` in der QGIS-Umgebung aus R6.1 bestand erneut
einschliesslich Java 21, HTTP, COG und der BigTIFF-Datei mit 4’362’142’992
Bytes. `cmp` bestätigte beide Bibliotheks-JARs und das Raster-bindist
bytegleich zu den lokalen Maven-Artefakten.

Unabhängiger Review und anschliessender Vereinfachungsreview ohne offene
Befunde. Die Details zu Messungen und DEM-Aufbereitung verbleiben in
Pointcloud Java. R6 ist mit der vereinbarten swisstopo-Referenz lokal
abgenommen.

## R7 – Mosaik (19.12.2026)

Basis `3cae697`, sauberer Index und Arbeitsbaum auf main, eigener Branch
`codex/r7-mosaic`. Die bisherigen Integrationen R7 und R8 rücken auf R8
und R9. Keine Änderungen in Verbraucherprojekten. Die neue API schreibt
lokale Dateien direkt. Sie hält je Eingabe Lage und Dateiidentität und
prüft die Überschneidung pro Ausgabekachel linear. Jeder Worker öffnet
überlappende Quellen einzeln. Das begrenzt offene Dateien, kostet bei
vielen Kacheln aber wiederholte Metadatenzugriffe. Die Schreibreihenfolge
bleibt auch bei paralleler Kompression fest.

### Produktprüfung

macOS 27.0.1 ARM64, Apple M5, zehn Kerne und 24 GiB RAM. Mit GraalVM
25.0.4.1.1 und dem lokalen Maven-Verzeichnis aus R6 über
`ORG_GRADLE_PROJECT_sogeoSnapshotsUrl` bestätigte
`./gradlew dependencies --configuration runtimeClasspath` CRS Java
0.1.0-SNAPSHOT und Aircompressor 2.0.3. `./gradlew test --tests '*MosaicTest' installDist`,
`./gradlew clean check`, `./gradlew installDist javadoc`,
`./gradlew nativeCompile` und `./gradlew nativeTest` bestanden. Je 84 Tests
auf JVM und Native, bekannte Unsafe-Warnung bei ZSTD.

Externer Verbraucher im temporären Verzeichnis mit den drei installierten
JARs. Das Beispiel HeightRaster erzeugte zusätzlich ein paralleles Mosaik
aus zwei deckungsgleichen Quellen und prüfte darauf EPSG:2056 und 606,25 m.
`javac -cp "lib/*" HeightRaster.java` und `java -cp ".:lib/*" HeightRaster demo.tif max.tif`
mit Temurin 21.0.10 sowie `native-image -cp ".:lib/*" -o demo HeightRaster`
und `./demo native.tif nmax.tif` bestanden ohne zusätzliche Konfiguration.
`cmp` bestätigte identische ZSTD-COGs, `otool -L` bei CLI und Verbraucher
nur Systembibliotheken. Beide CLIs und die Java-21-Beispiele aus README
und Bibliotheksdokumentation setzten die 35 × 38 Hälften des Höhenmodells
wieder zusammen. GDAL bestätigte beide Bänder bytegenau.

Mit einem Dateideskriptorlimit von 48 pro Prozess setzten beide CLIs 256
LZW-Quellen à 17 × 17 UInt16 mit `--threads 4 --tile 32,32 --replace`
korrekt zusammen. Die Laufzeit konnte das Limit erwartungsgemäss nicht
erhöhen. GDAL prüfte alle Pixel. Nach Kürzen der letzten Quelle um drei
Bytes blieben die vorherigen Ausgaben intakt, keine temporären Reste.

### Grössen und Parallelität

GDAL erzeugte zwei dünn belegte, unkomprimierte UInt32-BigTIFFs mit
65’536 bzw. 1’024 Spalten, 102’400 Zeilen und Randmarkierungen.
Die installierte CLI unter Java 21 mit `JAVA_OPTS=-Xmx128m` schrieb mit
`mosaic huge.tif large.tif edge.tif --threads 4 --tile 1024,1024 --compression none --replace`
eine unkomprimierte Datei von 27’263’080’512 Bytes. GDAL bestätigte
EPSG:2056, Grid, Dimensionen, erste und letzte Zelle sowie eine innere
Null pro Teilfläche. Funktionstest ohne Zeitvergleich, Ausgabe gelöscht.

Die vollständige Referenzabnahme gemäss
[Entwicklung](entwicklung.md#referenzabnahme) mit `src/test/reference/verify.py`,
QGIS-Python wie unter R0, GDAL 3.13.3, dem installierten JAR unter Java 21
und beiden CLIs bestand. Für Mosaik verglich GDAL die Float64-Ausgabe mit
einem VRT aus versetzten PixelIsPoint-Rastern. Werte, NoData, Masken und
Extremwerte stimmten auf dem Hauptbild und beiden Overview-Stufen.
COG-Validator, RGBA, HTTP(S) und BigTIFF mit echtem Offset über 4 GiB
bestanden ebenfalls. Linux x86_64 wurde lokal nicht geprüft.

Für den End-to-End-Vergleich dienten zwei benachbarte Float32-BigTIFFs
in EPSG:2056 mit je 3072 × 2048 Pixeln, 1 m, NoData −9999, DEFLATE,
Predictor 1 und 256 × 256 Tiles. Lokale Spalte x, Zeile y und Datei i
ab null ergaben `((x*x + 13*y + x*y) % 4093 - 2046) / 8 + i`.
Die installierte CLI lief je Aufruf in einer neuen Java-21-JVM mit
`-Xmx128m` und GC-Log. Gemessen mit `/usr/bin/time -l` einschliesslich
Start, Kompression, temporärer Dateien, Overviews und Publikation.
`mosaic cog.tif bench0.tif bench1.tif --threads N --compression deflate --cog --overview average --replace`
abwechselnd mit N = 1 und 4, je ein Vorlauf, Dateicache nicht geleert.
GDAL verglich vor der Messreihe das gesamte Hauptbild mit den Quellen.
`cmp` bestätigte bytegleiche COGs über alle Läufe.

| Worker | Wandzeit in s | Median in Mio. Pixel/s | Max. RSS in MiB | Max. Heap vor GC in MiB |
|---|---|---|---|---|
| 1 | 9,30 / 8,47 / 9,86 | 1,35 | 141,4 | 76 |
| 4 | 2,93 / 2,87 / 2,57 | 4,38 | 150,3 | 82 |

Für diesen lokalen Fall verkürzten vier Worker die mediane Laufzeit um
rund 69 % bei knapp 9 MiB zusätzlichem maximalem RSS. Daher standardmässig
bis zu vier Worker, für grössere Tiles oder viele Bänder einzeln regelbar.
UTF-8, lokale Markdown-Links und Anker, Skill-Verweise, Frontmatter,
CLI-Hilfe und `git diff --check` geprüft.

### Abschluss

Unabhängiger Review von `b97ce980` ohne relevante Befunde. Fünf versetzte
Big-Endian-BigTIFFs mit zwei Float64-Bändern ergaben unter Java 21 mit
32 MiB Heap und Native mit je einem und vier Workern bytegleiche ZSTD-COGs.
GDAL bestätigte Werte, Masken und Extremwerte aller Stufen. Bei einer
NoData-Kollision blieb das Ziel unverändert. Anschliessender
Vereinfachungsreview am selben Baum ohne offene Befunde. Gemeinsamer
Writer für serielle und parallele Kacheln, ein wiederverwendbarer Encoder
je gleichzeitig bearbeiteter Kachel, kein zusätzlicher Reader-Cache.
R7 ist lokal abgenommen.

## swissALTI3D – Vergleich mit GDAL (19.12.2026)

Eigenständiger Messauftrag zu R7 auf `codex/swissalti3d-benchmark`.
Ausgangsstand `fa17241`, Index und Arbeitsbaum sauber. Verwendet wurden
die installierte JVM-CLI und das Native Binary aus der R7-Abnahme.
Kein Produkt- oder Buildwechsel. Fragestellung war, wie viel Zeit und
Arbeitsspeicher das Zusammenfügen lokaler Höhenmodelle kostet und wie
sich ein bzw. vier Worker auswirken.

### Daten und Methode

Quelle ist das Bundesamt für Landestopografie swisstopo,
[swissALTI3D](https://www.swisstopo.admin.ch/de/hoehenmodell-swissalti3d)
2025 im Raum Solothurn. Über die [STAC-Abfrage](https://data.geo.admin.ch/api/stac/v1/collections/ch.swisstopo.swissalti3d/items?bbox=7.52,47.193,7.568,47.223&limit=100)
mit `curl -fsSL` die 16 TIFF-Assets
`swissalti3d_2025_X-Y_0.5_2056_5728.tif` mit X = 2606…2609 und
Y = 1227…1230 geladen und nach Dateinamen sortiert. Zusammen 254’686’007
Bytes. LZW-COGs mit 128 × 128 Tiles, je 2000 × 2000 Float32-Höhen in
Metern, PixelIsArea, 0,5 m, NoData −9999. Die GeoKeys deklarieren
EPSG:2056 und keinen vertikalen EPSG-Code. Ziel war jeweils ein lokales
GeoTIFF ohne Overviews, 8000 × 8000 Pixel, Nordwestecke 2606000/1231000.
Keine Reprojektion und kein Resampling.

Apple M5, zehn Kerne, 24 GiB RAM, macOS 27.0.1 ARM64. Temurin 21.0.10
mit `JAVA_OPTS=-Xmx128m`, GraalVM 25.0.4.1.1 Native mit `-Xmx128m`,
GDAL 3.13.3 aus QGIS mit `GDAL_CACHEMAX=128`. Heap und GDAL-Blockcache
begrenzen unterschiedliche Speicherbereiche. Für den Vergleich zählt
deshalb der maximale residente Prozessspeicher (RSS).

- Raster lief mit `mosaic output.tif swiss*.tif --threads N --tile 256,256 --compression zstd --predictor 3`.
- GDAL lief mit `gdalbuildvrt -q -resolution same temp.vrt swiss*.tif`,
  danach `gdal_translate -q -of GTiff -oo NUM_THREADS=N -co TILED=YES -co BLOCKXSIZE=256 -co BLOCKYSIZE=256 -co NUM_THREADS=N -co COMPRESS=ZSTD -co PREDICTOR=3 -co ZSTD_LEVEL=3 temp.vrt output.tif`.
  Da im erzeugten VRT die Bandeinheit fehlte, wurde vor dem Export
  `UnitType` mit `metre` aus den Quellen per Python ElementTree ergänzt.
  Der GDAL-Wert N gilt für VRT-Lesen und Ausgabekompression getrennt.
  Die ZSTD-Encoder der beiden Produkte unterscheiden sich.
- Unkomprimiert jeweils `none` bzw. `NONE` ohne Predictor und ZSTD-Stufe.
  Python mass die Wandzeit mit `time.perf_counter()` und den Spitzen-RSS
  mit `os.wait4` (macOS, Bytes). Für GDAL zählt die Gesamtzeit einschliesslich
  VRT-Aufbau, Ergänzung und Löschen sowie der höhere RSS der zwei aufeinander
  folgenden Prozesse. Start, Lesen, Dekodierung und Schreiben bis Dateischluss
  sind enthalten. Kein erzwungenes Leeren des Schreibcaches, kein Download
  oder Ergebnisvergleich in der Messzeit.

### Ergebnisse

Pro Variante ein geprüfter Vorlauf, anschliessend sechs Einzelmessungen
mit neuem Prozess und warmem Dateicache. Reihenfolge der Produkte rotiert
und Threadreihenfolge abgewechselt. Nach den ersten drei Messungen wegen
der Streuung drei weitere durchgeführt. Keine parallelen Builds, Tests
oder weiteren Benchmarks. Der Durchsatz bezieht sich auf die mediane
Wandzeit, der RSS auf die höchste Spitze aller Messungen pro Variante.

| Ausgabe | N | CLI | Median s | Min.–Max. s | Mio. Pixel/s | Max. RSS MiB |
|---|---|---|---|---|---|---|
| NONE | 1 | GDAL | 0,760 | 0,723–0,797 | 84,2 | 180,2 |
| NONE | 1 | JVM | 2,585 | 2,537–3,291 | 24,8 | 147,9 |
| NONE | 1 | Native | 2,860 | 2,820–5,284 | 22,4 | 48,6 |
| NONE | 4 | GDAL | 0,366 | 0,361–0,561 | 174,8 | 191,8 |
| NONE | 4 | JVM | 1,113 | 0,990–1,748 | 57,5 | 158,1 |
| NONE | 4 | Native | 0,939 | 0,881–1,064 | 68,1 | 56,1 |
| ZSTD | 1 | GDAL | 1,257 | 1,239–1,312 | 50,9 | 182,0 |
| ZSTD | 1 | JVM | 3,903 | 3,815–3,999 | 16,4 | 154,7 |
| ZSTD | 1 | Native | 5,230 | 5,036–5,325 | 12,2 | 43,0 |
| ZSTD | 4 | GDAL | 0,477 | 0,463–0,569 | 134,1 | 204,2 |
| ZSTD | 4 | JVM | 1,528 | 1,442–1,874 | 41,9 | 153,6 |
| ZSTD | 4 | Native | 1,716 | 1,632–1,794 | 37,3 | 54,2 |

Zusatzvergleich mit vier Workern und ZSTD. Beide Raster-CLIs mit
`-Xmx32m`, GDAL mit `GDAL_CACHEMAX=16`. Ein geprüfter Vorlauf und drei
Messungen pro Variante bei wechselnder Reihenfolge.

| Ausgabe | N | CLI | Median s | Min.–Max. s | Mio. Pixel/s | Max. RSS MiB |
|---|---|---|---|---|---|---|
| ZSTD | 4 | GDAL | 0,722 | 0,708–0,738 | 88,6 | 86,8 |
| ZSTD | 4 | JVM | 1,706 | 1,566–1,719 | 37,5 | 103,7 |
| ZSTD | 4 | Native | 1,795 | 1,746–1,884 | 35,6 | 40,5 |

Alle 96 Dateien einschliesslich Vorläufen wurden nach der jeweiligen
Serie mit GDAL-Python geprüft. Die 16 Quellfenster je Datei stimmten
bitgenau in sämtlichen Float32-Rohwerten und effektiven Masken überein.
Grid, EPSG:2056, Pixelkonvention, NoData, Einheit, Beschreibung, Skalierung,
Offset, Farbrolle, Blockgrösse und Kompression geprüft. Keine ungültigen
Pixel in diesem Ausschnitt. Unkomprimiert rund 256 MiB einschliesslich
Randblöcken, ZSTD bei Raster 105,22 MiB und GDAL 104,65 MiB. Bekannte
Unsafe-Warnung des Raster-ZSTD-Codecs.

GDAL war im gesamten Vergleich am schnellsten. Bei ZSTD verkürzten vier
Worker gegenüber einem die Raster-Laufzeit um den Faktor 2,55 auf der JVM
und 3,05 bei Native. Der niedrigste Spitzen-RSS kam jeweils von Native.
Der kleinere GDAL-Cache senkte den Spitzen-RSS von 204,2 auf 86,8 MiB und
erhöhte die mediane Zeit von 0,477 auf 0,722 s. Der Vergleich gilt für
diese lokalen Dateien und Einstellungen. Er trennt die Kosten der
LZW-Dekodierung, der Dateizugriffe und der Kompression nicht auf.
Keine Aussage über kalte Datenträger, HTTP, COG-Ausgabe oder andere
Plattformen. Keine Änderungen an Bibliothek, CLI oder Standardwerten.

Der unabhängige Review rechnete alle 15 Tabellenzeilen nach und prüfte
je eine ZSTD-Ausgabe pro Produkt erneut gegen die Quellen. Anschliessender
Vereinfachungsreview am selben Stand ohne offene Befunde. UTF-8, lokale
Links, Anker, Skill-Verweise, Frontmatter und `git diff --check` bestanden.

## R7.1 – Mosaik-Performance (19.12.2026)

Basis `78762c9`, sauberer Index und Arbeitsbaum. Für die Messung auf
`codex/r71-mosaic-performance` wurden die installierte R7-CLI und ihr
Native Binary vor dem Neubau separat gesichert. Ziel war weniger Zeit
für lokale Mosaike bei weiterhin niedrigem Speicherbedarf. Öffentliche
Methoden, Eingabereihenfolge, NoData-Regeln und Ausgabeformate bleiben
gleich. Keine neue Abhängigkeit und keine Migration der Aufrufer.

### Untersuchung

- Dieselben 16 swissALTI3D-TIFFs über die gespeicherten STAC-URLs erneut
  mit `curl` geladen. Alle SHA-256-Prüfsummen stimmen mit den ursprünglichen
  STAC-Angaben überein. Die 256er-Ausgabekacheln schneiden die 128er-
  Quellblöcke wegen der 2000er-Bildbreiten und -höhen versetzt. R7
  öffnete dafür 1225 Quellfenster und dekodierte 7744 Blöcke bei 4096
  verschiedenen Blöcken.
- `-XX:StartFlightRecording=filename=base.jfr,settings=profile` und
  `jfr view hot-methods` bzw. `allocation-by-site` für einen seriellen
  ZSTD-Lauf der R7-CLI. Von 269 Java-Methodensamples entfielen 142 auf
  LZW. Ein erster Decoder-Versuch brach wegen eines fehlenden Updates
  des Vorgängercodes ab. Nach Korrektur stimmten die ZSTD-Ausgaben mit
  R7 per `cmp` überein. Der Decoder liest Codes aus gepufferten Wörtern,
  speichert kurze Zeichenfolgen direkt und verwendet seine Tabellen
  innerhalb eines Fensters erneut. Längere Wörter bleiben begrenzt.
- Offene Reader werden unter den Workern weitergereicht, vor Publikation
  geschlossen und bei einem Wechsel der Dateiidentität abgelehnt.
  Vollständig aus einer Quelle gelesene Kacheln verwenden den gelieferten
  Sample-Puffer. Für Mischkacheln bleibt die Belegung pro Sample erhalten.
- Ein Versuch mit 96 gepufferten Blöcken brachte gegenüber 16 keinen
  klaren Zeitgewinn und führte bei 32 MiB Heap zu mehr GC-Aufwand.
  Für horizontal geteilte Blöcke verwendet die Endfassung 17 Plätze
  (Primzahl gegen Kollisionen bei Zweierpotenzen als Zeilenbreite) mit
  höchstens 1088 KiB Nutzdaten insgesamt. Ein Platz wird erst nach
  erfolgreicher vollständiger Dekodierung gültig. Verdrängte oder grössere
  Blöcke werden bei Bedarf erneut dekodiert.
- Predictor 3 bildet bei einem Band die Differenzen direkt beim Sortieren
  der Bytes. Isolierter JVM-Versuch mit 32 Fenstern aus 2607-1228, 320
  ZSTD-Kodierungen je Runde, je zwei Prozessstarts, ein Vorlauf und
  sechs Runden pro Start. Rund 0,38 s vorher und 0,37 s danach bei
  gleicher Ausgabelänge. Der Pure-Java-ZSTD-Codec bleibt unverändert.

### Produktprüfung

macOS 27.0.1 ARM64, Apple M5, zehn Kerne, 24 GiB RAM, GraalVM
25.0.4.1.1 und lokales Maven-Verzeichnis aus R6. `./gradlew dependencies
--configuration runtimeClasspath` bestätigte CRS Java 0.1.0-SNAPSHOT und
Aircompressor 2.0.3. `./gradlew test --tests '*MosaicTest' --tests '*RasterReaderTest'`,
`./gradlew clean check`, `./gradlew installDist javadoc`,
`./gradlew nativeCompile` und `./gradlew nativeTest` bestanden mit je 86
Tests in den vollständigen Läufen. Neue Fälle prüfen insbesondere
LZW-Wörter über Puffergrenzen, einen abgeschnittenen Folgestrip und
geteilte Float32-Blöcke mit Sentinelwechsel und Kollision.

Der externe HeightRaster-Verbraucher aus R7 bestand mit den neu
installierten JARs unter Temurin 21.0.10 und als separates Native Image
(`javac -cp "lib/*" HeightRaster.java`, `java -cp ".:lib/*" HeightRaster demo.tif max.tif`,
`native-image -cp ".:lib/*" -o demo HeightRaster`, `./demo native.tif nmax.tif`).
EPSG:2056 und 606,25 m korrekt, ZSTD-COGs nach `cmp` identisch,
`otool -L` bei beiden Binaries nur Systembibliotheken. Bekannte Unsafe-Warnung
bei ZSTD. Mosaikbeispiele aus README und Bibliotheksdokumentation bestanden.

Mit den Befehlen und Fixtures aus R7 erneut erfolgreich geprüft:

- JVM-CLI unter Java 21 mit 128 MiB Heap und vier Workern, dünn belegte
  Eingabe über RAM-Grösse und unkomprimierte BigTIFF-Ausgabe mit
  27’263’080’512 Bytes. GDAL bestätigte Grid und sechs Stichproben.
- Beide CLIs mit 256 LZW-Dateien, 48 Dateideskriptoren und anschliessend
  abgeschnittener letzter Quelle. Alle Pixel korrekt, im Fehlerfall
  bestehendes Ziel erhalten, keine temporären Reste.
- Zusätzlich je drei BigTIFFs mit 275 × 163 Pixeln in UInt32 bzw. Float64,
  je zwei Bänder, beide Byte-Reihenfolgen, getrennte und verschachtelte
  Bänder, LZW, DEFLATE und ZSTD. Bei 128 × 32 Quellblöcken und
  `--tile 32,32 --threads 4 --cog --compression lzw` mit Predictor 2 bzw. 3
  prüfte GDAL alle Hauptbildwerte und der externe Validator die COGs.
  Die Ausgaben von JVM und Native waren bytegleich.

Die vollständige [Referenzabnahme](entwicklung.md#referenzabnahme) mit
`src/test/reference/verify.py`, Temurin 21, beiden CLIs und GDAL 3.13.3
aus der QGIS-Umgebung bestand einschliesslich HTTP(S), COG-Validierung,
Overview-Werten und -Masken sowie BigTIFF-Offset über 4 GiB. Linux
x86_64 bleibt der CI vorbehalten.

### Direkter Vergleich

Die Befehle, Kacheln, Messgrössen und GDAL-Optionen entsprechen dem
[swissALTI3D-Vergleich](#swissalti3d--vergleich-mit-gdal-19122026).
R7 und R7.1 auf JVM und Native sowie GDAL wurden diesmal im selben
Versuch abwechselnd gestartet. VRT-Aufbau und explizite Bandeinheit
bei GDAL eingeschlossen. Neue Prozesse, lokaler warmer Dateicache,
keine parallelen Builds, Tests oder Messungen. Je ein geprüftes
Aufwärmen pro Variante. Hauptreihe mit sechs Messungen pro Variante,
128 MiB Heap bei Raster und 128 MiB Blockcache bei GDAL. Das sind
verschiedene Speichergrenzen. Angegeben ist der höchste gemessene
Prozess-RSS. Die Ausgabe ist ein GeoTIFF ohne Overviews.

| Ausgabe | N | CLI | Median s | Min.–Max. s | Mio. Pixel/s | Max. RSS MiB |
|---|---|---|---|---|---|---|
| NONE | 1 | GDAL | 0,733 | 0,719–0,852 | 87,3 | 180,3 |
| NONE | 1 | R7.1 JVM | 1,320 | 1,271–1,334 | 48,5 | 145,6 |
| NONE | 1 | R7.1 Native | 1,741 | 1,683–1,876 | 36,8 | 51,4 |
| NONE | 1 | R7 JVM | 2,662 | 2,634–2,726 | 24,0 | 148,2 |
| NONE | 1 | R7 Native | 3,005 | 2,850–3,092 | 21,3 | 48,6 |
| NONE | 4 | GDAL | 0,379 | 0,367–0,397 | 169,1 | 191,9 |
| NONE | 4 | R7.1 JVM | 0,654 | 0,622–0,664 | 97,9 | 148,6 |
| NONE | 4 | R7.1 Native | 0,660 | 0,631–0,720 | 97,0 | 56,3 |
| NONE | 4 | R7 JVM | 1,082 | 1,031–1,212 | 59,1 | 156,7 |
| NONE | 4 | R7 Native | 1,024 | 1,001–1,063 | 62,5 | 56,7 |
| ZSTD | 1 | GDAL | 1,254 | 1,243–1,270 | 51,0 | 182,0 |
| ZSTD | 1 | R7.1 JVM | 2,612 | 2,551–2,680 | 24,5 | 148,7 |
| ZSTD | 1 | R7.1 Native | 3,865 | 3,765–3,927 | 16,6 | 44,3 |
| ZSTD | 1 | R7 JVM | 3,985 | 3,941–4,046 | 16,1 | 151,6 |
| ZSTD | 1 | R7 Native | 5,222 | 5,191–5,327 | 12,3 | 43,1 |
| ZSTD | 4 | GDAL | 0,502 | 0,472–0,523 | 127,4 | 202,9 |
| ZSTD | 4 | R7.1 JVM | 1,177 | 1,100–1,195 | 54,4 | 161,2 |
| ZSTD | 4 | R7.1 Native | 1,357 | 1,289–1,437 | 47,2 | 55,1 |
| ZSTD | 4 | R7 JVM | 1,588 | 1,544–1,726 | 40,3 | 161,7 |
| ZSTD | 4 | R7 Native | 1,775 | 1,671–1,813 | 36,1 | 57,5 |

Zusatzvergleich bei 32 MiB Heap bzw. 16 MiB GDAL-Cache mit vier Workern und drei Messungen je Variante.

| Ausgabe | N | CLI | Median s | Min.–Max. s | Mio. Pixel/s | Max. RSS MiB |
|---|---|---|---|---|---|---|
| ZSTD | 4 | GDAL | 0,744 | 0,711–0,753 | 86,0 | 87,8 |
| ZSTD | 4 | R7.1 JVM | 1,255 | 1,235–1,340 | 51,0 | 100,2 |
| ZSTD | 4 | R7.1 Native | 1,371 | 1,314–1,383 | 46,7 | 38,4 |
| ZSTD | 4 | R7 JVM | 1,654 | 1,622–1,748 | 38,7 | 107,4 |
| ZSTD | 4 | R7 Native | 1,830 | 1,810–1,876 | 35,0 | 41,1 |

GDAL-Python verglich alle 25 Vorläufe vor der Messreihe und alle 135
Messausgaben danach mit sämtlichen Quellfenstern. Die 64 Millionen
Float32-Rohwerte und Masken pro Datei stimmten bitgenau überein, ebenso
Grid, EPSG:2056, Pixelkonvention, NoData und Bandsemantik. Keine Lücken
in den Originaldaten. Die Speichergrenzen der Reader und des Writers
gelten weiterhin unabhängig von der Gesamtausdehnung des Mosaiks.

Für diese Last verkürzte R7.1 die mediane Wandzeit gegenüber R7 mit vier
Workern um 40 % auf der JVM und 36 % bei Native ohne Kompression,
mit ZSTD um 26 % bzw. 24 %. Dabei blieb der maximale RSS in allen
Vier-Worker-Vergleichen unter dem jeweiligen R7-Wert. Seriell stieg
er bei Native um bis zu 2,8 MiB. Die Änderungen werden wegen der
kürzeren Laufzeiten und des weiterhin geringen Speicherbedarfs
übernommen. GDAL blieb schneller. Der kleinste Spitzen-RSS im
Zusatzvergleich lag bei 38,4 MiB für R7.1 Native. Keine Übertragung
der Messwerte auf HTTP, kalten Dateicache oder COG-Ausgaben.

### Abschluss

Unabhängiger Review des Baums `ef5b4b4b` ohne relevante Befunde.
Zusätzliche GDAL-Prüfung mit überlappenden UInt16-Quellen, LZW,
Predictor 2 und NoData-Lücken in beiden CLIs bei einem und vier
Workern bestanden. STAC-Prüfsummen und 25 Tabellenzeilen unabhängig
nachgerechnet. Anschliessender Vereinfachungsreview am selben Stand
ohne offene Befunde. Die Reader und geteilten Puffer sind auf den
Mosaikaufruf begrenzt, die bestehende Writer-API bleibt unverändert.
UTF-8, Links mit Ankern, Skill-Verweise, Frontmatter und
`git diff --check` bestanden. R7.1 ist lokal abgenommen.

## Codec-Versuch nach R7.1 (19.12.2026)

Auf `codex/codec-experiment` ab `6bd1197`, Index und Arbeitsbaum anfangs
sauber. Untersucht wurde, ob weniger Verzweigungen beim LZW-Lesen und
weniger Kopien vor ZSTD die Mosaiklaufzeit bei gleichem oder kleinerem
Spitzen-RSS verkürzen. Alle Versuche ausserhalb des Repositories mit
den R7.1-Artefakten, keine Übernahme in Java-API, CLI oder Build.

### Versuchsaufbau

Daten, Maschine, Versionen, GDAL- und Mosaikbefehle wie im
[R7-Vergleich](#swissalti3d--vergleich-mit-gdal-19122026).
Alle 16 swissALTI3D-Dateien erneut mit `xargs -P4 -n1 curl -fsSL --retry 2 -O <urls`
geladen und gegen die STAC-Prüfsummen geprüft. Zwei temporäre Varianten
ohne zusätzliche Puffer, zusammen der «Versuch» in der Tabelle.

- `TiffLzwInputStream` (Verzeichnis `back`) wählt beim Erweitern des
  Wörterbuchs den gepackten Eintrag für Präfixlänge 1 oder 2 per Bitmaske.
  Bei Platz für alle n Bytes eines kurzen Eintrags (1 bis 3) schreibt
  er Byte 2, 1 und 0 in dieser Reihenfolge an die relativen Positionen
  n−1, n/2 (abgerundet) und 0. Dadurch bleibt jeder Zugriff innerhalb
  des Ergebnisses. Die Maske allein brachte keinen Gewinn. Einen schnelleren
  Vorversuch mit Schreiben über die gelieferte Länge hinaus und geänderter
  Behandlung kurzer Reads verworfen.
- `TiffBlockEncoder` (`direct`) berechnet für einbandige Float32-Zeilen
  voller Tile-Breite Predictor 3 direkt aus den Rohbits in den bestehenden
  Bytepuffer. Die Differenzen laufen über die Grenzen der vier Byteebenen
  weiter. Startwert pro Zeile sind die Rohbits der letzten Höhe logisch
  um acht Bit nach rechts verschoben. Für schmale Randblöcke gilt R7.1.

Mit `lib` als absolutem Pfad zu `build/install/raster/lib` je Variante
`javac -cp "$lib/*" -d "$v" "$v"/*.java` (Temurin 21).
JVM-Aufruf mit `java -Xmx128m -cp "back:direct:$lib/*" ch.so.agi.raster.RasterCli`,
für R7.1 nur `$lib/*`. GraalVM 25 auf macOS ARM64 mit
`native-image -cp "back:direct:$lib/*" -o proto ch.so.agi.raster.RasterCli`
und R7.1 aus `build/native/nativeCompile/raster`. Unveränderte Abhängigkeiten
crs-java 0.1.0-SNAPSHOT und Aircompressor 2.0.3.

### Isolierte Codec-Zeiten

Temporärer Java-Test mit `/usr/bin/time -l java -Xmx128m -cp "$v:.:$lib/*" ch.so.agi.raster.Micro "$v" swiss*2607-1228*.tif`
(`v=.`, `back` oder `direct`). Ein Thread, zwei Aufwärmrunden und sechs
Messungen à 64 MiB Rohdaten in derselben JVM, ohne Datei-I/O in der Schleife.
LZW dekodierte alle 256 Blöcke einschliesslich Padding viermal aus dem
Speicher. Der Encoder verarbeitete achtmal dieselben 32 vollständigen
256 × 256 Windows, ab links oben mit sechs Fenstern je Zeile. Packen
mit Predictor 3 wurde intern vor der Kompression gemessen, ZSTD
separat auf vorbereiteten Bytes.

| Verarbeitung | R7.1 Median (Min.–Max.) ms | Versuch Median (Min.–Max.) ms | MiB/s R7.1 → Versuch |
|---|---|---|---|
| LZW lesen | 152,80 (151,54–174,86) | 129,06 (128,93–129,23) | 419 → 496 |
| Packen und Predictor 3 | 38,96 (38,77–39,27) | 10,29 (10,23–10,39) | 1643 → 6222 |
| ZSTD allein | 258,47 (258,15–258,77) | unverändert, einmal vermessen | 248 |
| Packen, Predictor 3 und ZSTD | 297,53 (297,00–300,09) | 268,01 (267,73–268,71) | 215 → 239 |

`ThreadMXBean.getCurrentThreadAllocatedBytes()` ergab im Median rund
56 Bytes je LZW-Block in beiden Varianten. ZSTD allein allokierte pro
256 KiB Eingabe rund 1’173’575 Bytes. Mit Packen und Predictor waren es
1’173’591 bzw. 1’173’631 Bytes. Hochgerechnet auf 1024 Ausgabetiles
ergibt das rund 1,12 GiB über den Lauf verteilt. Der gleichzeitig
belegte Speicher ist deutlich kleiner. Für den RSS zählen die folgenden
vollständigen Läufe, da die isolierten JVMs unterschiedliche Daten halten.

### Mosaik mit vier Workern

`zsh bench` führte per `python3 run.py` die fünf Varianten in rotierender
Reihenfolge aus. Je ein geprüfter Vorlauf und sechs Messungen mit neuen
Prozessen, warmer lokaler Dateicache, keine konkurrierenden Tests, Builds
oder Messungen. 64 Millionen Pixel, GeoTIFF ohne Overviews, 256 × 256,
NONE oder ZSTD mit Predictor 3. Zeit einschliesslich Start und Abschluss
bzw. VRT-Aufbau wie bei R7. Angegeben sind die mediane Wandzeit, ihre
Spannweite, der daraus berechnete Durchsatz sowie Median und Maximum
der Prozessspitzen (RSS). Raster mit `-Xmx128m` bzw. `-Xmx32m`, GDAL
mit `GDAL_CACHEMAX=128` bzw. `16`. Heap und Blockcache sind verschiedene
Grenzen. GDAL setzt die Threadzahl für Lesen und Schreiben separat.

| Heap/Cache MiB | Ausgabe | Produkt | Median s | Min.–Max. s | MPixel/s | RSS Median/Max. MiB |
|---|---|---|---|---|---|---|
| 128 | NONE | GDAL | 0,392 | 0,374–0,481 | 163,3 | 191,5/192,1 |
| 128 | NONE | JVM | 0,652 | 0,603–0,658 | 98,1 | 147,9/165,2 |
| 128 | NONE | Native | 0,731 | 0,660–0,736 | 87,6 | 54,8/55,8 |
| 128 | NONE | JVM Versuch | 0,602 | 0,590–0,629 | 106,3 | 148,0/149,3 |
| 128 | NONE | Native Versuch | 0,612 | 0,551–0,660 | 104,5 | 54,4/55,7 |
| 128 | ZSTD | GDAL | 0,520 | 0,502–0,530 | 123,1 | 202,8/203,1 |
| 128 | ZSTD | JVM | 1,225 | 1,171–1,252 | 52,2 | 159,1/160,9 |
| 128 | ZSTD | Native | 1,365 | 1,314–1,424 | 46,9 | 52,1/52,6 |
| 128 | ZSTD | JVM Versuch | 1,134 | 1,087–1,162 | 56,5 | 158,2/160,1 |
| 128 | ZSTD | Native Versuch | 1,260 | 1,183–1,294 | 50,8 | 53,2/56,7 |
| 16 | ZSTD | GDAL | 0,750 | 0,735–0,789 | 85,3 | 86,3/87,8 |
| 32 | ZSTD | JVM | 1,328 | 1,261–1,381 | 48,2 | 98,9/103,1 |
| 32 | ZSTD | Native | 1,421 | 1,399–1,513 | 45,0 | 38,2/40,0 |
| 32 | ZSTD | JVM Versuch | 1,203 | 1,166–1,230 | 53,2 | 98,4/99,4 |
| 32 | ZSTD | Native Versuch | 1,308 | 1,291–1,487 | 48,9 | 38,0/39,1 |

Zur Kontrolle der Native-Spitzen bei 128 MiB und zur Trennung der
JVM-Effekte bei 32 MiB je eine weitere ZSTD-Serie mit `zsh extra`
und `python3 extra.py`. Gleiche Methode mit je einem neuen Vorlauf.

| Heap MiB | Variante | Läufe | Median s | Min.–Max. s | MPixel/s | RSS Median/Max. MiB |
|---|---|---|---|---|---|---|
| 128 | Native | 10 | 1,384 | 1,268–1,460 | 46,2 | 51,9/58,5 |
| 128 | Native Versuch | 10 | 1,289 | 1,204–1,337 | 49,7 | 52,4/54,0 |
| 32 | JVM | 6 | 1,307 | 1,284–1,377 | 49,0 | 97,8/103,2 |
| 32 | JVM nur LZW geändert | 6 | 1,273 | 1,222–1,358 | 50,3 | 97,8/99,2 |
| 32 | JVM nur Predictor geändert | 6 | 1,281 | 1,229–1,318 | 49,9 | 98,4/99,0 |
| 32 | JVM Versuch | 6 | 1,262 | 1,233–1,315 | 50,7 | 98,0/103,8 |

`gdalpython verify.py` verglich die 21 Vorläufe vor den jeweiligen
Messungen und die 134 Messausgaben danach mit allen 16 Quellfenstern.
Sämtliche Float32-Rohwerte und Masken stimmten bitgenau, ebenso Grid,
EPSG:2056, Pixelkonvention, Bandsemantik und NoData. Keine ungültigen
Pixel in den Quellen. `cmp` bestätigte zusätzlich für alle 74
Versuchsausgaben Bytegleichheit mit der jeweiligen R7.1-Datei.

### Einordnung

- Ohne Ausgabekompression verkürzte sich die mediane Laufzeit auf der
  JVM um 7,7 % und bei Native um 16,2 %. Mit ZSTD und 128 MiB Heap
  sank sie um 7,5 bzw. 7,7 %. Das entspricht noch dem 2,18- bzw.
  2,42-Fachen der GDAL-Zeit gegenüber 2,36 bzw. 2,63 zuvor.
- Mit 32 MiB Heap betrug die Einsparung bei ZSTD 9,4 % auf der JVM und
  7,9 % bei Native. Die separate JVM-Serie ergab nur 3,5 % für beide
  Änderungen zusammen, die Zeitspannen der Einzelvarianten überlappen.
  Bei Native mit 128 MiB Heap bestätigte die zweite Serie 6,9 %.
- Die Speicherspitzen sind ähnlich, eine feste Zusicherung wäre zu
  weitgehend. Bei Native mit ZSTD und 128 MiB Heap lag das Maximum zuerst
  4,1 MiB höher, bei der Wiederholung 4,6 MiB tiefer. Der Median der
  Spitzen stieg in beiden Serien leicht. Auf der JVM mit 32 MiB Heap
  lag das Maximum in der zweiten Serie 0,5 MiB höher. Die Differenzen
  sind aus den ungerundeten Messwerten berechnet.
- LZW und direktes Packen sind Kandidaten für gezielte Regressionstests
  mit kurzen Reads, defekten Streams, Randtiles und Float32-Sonderwerten.
  Der grösste verbleibende Zeitanteil im isolierten Encoder ist ZSTD.
  `javap -c -p` zeigt bei Aircompressor 2.0.3 für `ZstdCompressor.compress`
  mit Byte-Arrays fest Stufe 3 und im `ZstdFrameCompressor` einen neuen
  `CompressionContext` je Aufruf. Die öffentliche Methode bietet keinen
  wiederverwendbaren Kontext. Dessen Wiederverwendung pro Worker wäre
  erst mit passender Codec-Unterstützung zu prüfen. Zeitgewinn und
  zusätzlicher dauerhaft belegter Speicher sind offen.

Reines Experiment auf macOS ARM64. Keine Aussage zu kaltem Cache,
anderen Codecs, HTTP, COG-Ausgabe oder Linux. Keine Produktübernahme,
daher keine erneute vollständige Etappenabnahme.

### Abschluss

Fensterfolge präzisiert und RSS-Differenzen aus den Rohwerten gerundet.
Erneuter unabhängiger Review auf Baum `b930f42b` und anschliessender
Vereinfachungsreview am selben Stand ohne offene Befunde. UTF-8, lokale
Links und Anker, Skill-Verweise, Frontmatter und `git diff --check`
bestanden. Temporäre Raster und Versuchscode entfernt.

## R7.2 – Codec-Performance (19.12.2026)

Start auf `codex/r72-codecs` ab `c01fd5d` mit sauberem Index und
Arbeitsbaum. Die installierten R7.1-Artefakte vor `clean` als Vergleich
gesichert. Seit `6bd1197` war nur das Protokoll ergänzt worden.

- `TiffLzwInputStream` wählt den gepackten Wörterbucheintrag oder
  Präfixverweis per Maske. Die drei rückwärts ausgeführten Schreibzugriffe
  für kurze Wörter bleiben innerhalb der zurückgegebenen Bytes. Es gilt
  der im [Codec-Versuch](#codec-versuch-nach-r71-19122026) gemessene
  Algorithmus mit unverändertem Pfad für lange und geteilte Wörter.
- `TiffBlockEncoder` schreibt bei Predictor 3 für einbandiges Float32
  in voller Kachelbreite die Differenzen der vier Byteebenen direkt aus
  den Rohbits. Für schmale Randkacheln bleibt die allgemeine Umordnung.
  Die unteren Füllzeilen werden direkt genullt. Kein zusätzlicher Puffer,
  keine Änderung an öffentlicher API, CLI-Optionen oder Dateiformat.

### Produktprüfung

Apple M5, zehn Kerne, 24 GiB RAM, macOS 27.0.1 ARM64. GraalVM 25.0.4.1.1,
lokales Maven-Verzeichnis aus R6. `./gradlew dependencies --configuration runtimeClasspath`
bestätigte CRS Java 0.1.0-SNAPSHOT und Aircompressor 2.0.3.
`./gradlew test --tests '*RasterReaderTest' --tests '*RasterWriterTest' --tests '*MosaicTest'`,
`./gradlew clean check`, `./gradlew installDist`, `./gradlew nativeCompile`
und `./gradlew nativeTest` bestanden. Je 88 JVM- und Native-Tests,
darunter neue Fälle für kurze LZW-Wörter mit Teilreads, Puffergrenzen
und Float32-Rohbits auf vollen und angeschnittenen Kacheln.

- Externer HeightRaster-Verbraucher und Mosaikbeispiele wie bei R7.1
  mit Temurin 21.0.10 und separatem Native Image erfolgreich. ZSTD-COGs
  bytegleich, `otool -L` bei beiden Binaries nur Systembibliotheken.
  Bekannte Unsafe-Warnung des Codecs.
- `gdalpython float.py` mit zwei 131 × 83 grossen Float32-BigTIFFs
  unterschiedlicher Byte-Reihenfolge, LZW und Predictor 3. Die erste
  Erwartung für nicht endliche Werte im Mosaik war falsch. Getrennt
  nach Vertrag geprüft. Beide CLIs erhielten mit `translate` auch die
  NaN-Bitmuster und Unendlichkeiten. `mosaic --nodata -9999` ersetzte
  nicht endliche Werte und erhielt alle endlichen Rohbits. LZW, DEFLATE
  und ZSTD mit Predictor 3, 32 × 32, je ein und vier Worker. Alle Werte
  gegen GDAL und je Codec bytegleiche Ausgaben. Bei zerstörtem LZW-Startcode
  im letzten Block blieb die Zieldatei unverändert, keine temporären Reste.
- `gdalpython edgecheck.py` und `gdalpython many.py` aus R7.1 bestanden
  mit beiden CLIs. Gemischte UInt32- bzw. Float64-BigTIFFs als COG und
  256 LZW-Quellen bei 48 Dateideskriptoren einschliesslich abgeschnittener
  letzter Datei. Die Warnung beim Versuch, das Deskriptorlimit zu erhöhen,
  blieb ohne Einfluss auf die Ausgabe.
- Vollständige [Referenzabnahme](entwicklung.md#referenzabnahme) mit
  `gdalpython src/test/reference/verify.py`, gebautem JAR auf Temurin 21,
  installierter JVM-CLI, Native Binary und GDAL 3.13.3 aus QGIS bestanden.
  Einschliesslich HTTP(S), COG-Validator, Werten und Masken der Overviews
  und echtem BigTIFF-Offset über 4 GiB. Linux x86_64 bleibt der CI vorbehalten.
- `gdalpython fixtures.py` und `zsh big` aus R7.1 für Float32 angepasst.
  Dünn belegte BigTIFFs, erste Eingabe 26’843’622’912 Bytes logisch
  (25 GiB, nur 12 MiB auf Platte). Installierte Java-21-CLI mit
  `-Xmx128m -Xlog:gc:file=heap.log` und
  `mosaic huge.tif large.tif edge.tif --threads 4 --tile 512,512 --compression zstd --predictor 3 --replace`.
  66’560 × 102’400 Pixel, stark komprimierbar, 3’276’588 Bytes Ausgabe.
  GDAL bestätigte Grid, EPSG:2056 und sechs Stichproben.
  `/usr/bin/time -l` meldete 138,5 MiB maximalen RSS.

### ZSTD-Arbeitspuffer

Raster verwendet bereits pro gleichzeitig bearbeiteter Kachel einen
eigenen Encoder mit wiederverwendeten Ein- und Ausgabepuffern. Über die
öffentliche API von Aircompressor 2.0.3 lassen sich die internen Tabellen
zwischen unabhängigen Frames nicht weiterreichen. Ein fortlaufender
Stream über Kachelgrenzen würde den Einzelzugriff verhindern.

Separater Versuch ausserhalb des Produktbaums mit dem Quellen-JAR
`io.airlift:aircompressor:2.0.3:sources` aus Maven Central (Airlift,
Tag 2.0.3, Apache-2.0, Lizenzköpfe beibehalten). `javap -c -p` und
Quelltext verglichen. Für den Versuch teilte ein einzelner
`ZstdCompressor` über `ZstdFrameCompressor` den Speicher für
`SequenceStore` und `BlockCompressionState` zwischen seinen seriellen
Aufrufen. Hash- und Verkettungstabellen, Fensterposition und
Sequenzzähler zurückgesetzt. Offsets und Entropiezustand blieben je
Frame getrennt. Keine globale Ablage. Die vier temporär angepassten
Klassen mit `javac -cp "$lib/*" -d reuse scratch/*.java` kompiliert,
`lib` wie im Codec-Versuch. Diese Variante ist nur für exklusiv genutzte
Encoder ausgelegt.

`/usr/bin/time -l java -Xmx128m -cp "$v:.:$lib/*" ch.so.agi.raster.Cost swiss*2607-1228*.tif`
mit und ohne vorangestellte Versuchsklassen. Gleiche 32 vorbereitete
Windows wie im Codec-Versuch, ZSTD-Roundtrip vorab geprüft. Ein Thread,
zwei Aufwärmrunden und sechs Messungen à 64 MiB. Median 258,69 ms
(258,33–270,78) gegenüber 252,79 ms (252,41–253,34), 247,4 gegenüber
253,2 MiB/s. Spitzen-RSS der Testprozesse 153,6 bzw. 124,8 MiB.
Laut `ThreadMXBean` sank die pro 256-KiB-Tile allokierte Menge von
1’173’575 auf 26’463 Bytes (−97,7 %), die Zeit um 2,3 %.

Separater Vergleich mit dem vollständigen swissALTI3D-Mosaik und
vier Workern wie unten, ausschliesslich ZSTD. `zsh trial` startete
`java -cp` mit dem RasterCli-Haupteinstieg, `zsh bintrial` das Produkt
bzw. den Versuch aus `native-image -cp "reuse:$lib/*" -o prototype ch.so.agi.raster.RasterCli`.
Die beiden Serien liefen unabhängig vom Produktvergleich. Je ein
geprüfter Vorlauf und sechs neue Prozesse pro Variante bei abwechselnder
Reihenfolge. GDAL prüfte alle 56 Ausgaben gegen die Quellen. In allen
28 Paaren waren die Dateien laut `cmp` bytegleich.

| Heap MiB | CLI | ZSTD | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB |
|---|---|---|---|---|---|---|
| 128 | JVM | 2.0.3 | 1,076 | 0,981–1,085 | 59,5 | 159,8/170,0 |
| 128 | JVM | Versuch | 1,072 | 0,994–1,114 | 59,7 | 156,0/167,1 |
| 128 | Native | 2.0.3 | 1,289 | 1,240–1,320 | 49,7 | 52,4/55,1 |
| 128 | Native | Versuch | 1,263 | 1,254–1,272 | 50,7 | 50,9/51,4 |
| 32 | JVM | 2.0.3 | 1,170 | 1,156–1,202 | 54,7 | 97,9/102,6 |
| 32 | JVM | Versuch | 1,133 | 1,062–1,163 | 56,5 | 96,4/97,2 |
| 32 | Native | 2.0.3 | 1,357 | 1,320–1,422 | 47,2 | 38,1/39,1 |
| 32 | Native | Versuch | 1,307 | 1,268–1,336 | 49,0 | 32,7/34,6 |

Im separaten Profil des unveränderten Codecs mit
`-XX:StartFlightRecording=filename=cost.jfr,settings=profile`,
`jfr view hot-methods` und `jfr view allocation-by-site` unterschieden
sich die Schwerpunkte. Die Konstruktoren von `SequenceStore` und
`BlockCompressionState` dominierten die Allokationen. Auf
`DoubleFastBlockCompressor.compressBlock` entfielen 147 von 204
Java-Methodenstichproben im isolierten JVM-Test. Diese Stichproben
betreffen den Testprozess inklusive Vorbereitung, kein ganzes Mosaik.

Die Zeitersparnis von 0,35 bis 3,65 % liegt teils innerhalb der
Streuung. Bei 32 MiB Heap ist auch der geringere Speicherbedarf
interessant. Der Versuch rechtfertigt eine wiederverwendbare,
explizit einem Encoder zugeordnete Arbeitsfläche im Codec. Eine
solche öffentliche Schnittstelle müsste Aircompressor erst anbieten.
Die Versuchsänderungen werden wegen der Bindung an interne Klassen und
der abweichenden Thread-Sicherheit nicht ausgeliefert. Ein eigener
ZSTD-Encoder würde zusätzlich die Suche nach Übereinstimmungen,
Entropiekodierung, Frame-Grenzen und Kompatibilität in unsere Wartung
ziehen. Die Messungen belegen keinen entsprechenden Gewinn. R7.2
behält die unveränderte Pure-Java-Abhängigkeit.

### swissALTI3D gegen R7.1 und GDAL

Die 16 [R7-Quellen](#swissalti3d--vergleich-mit-gdal-19122026) mit
`xargs -P4 -n1 curl -fsSL --retry 2 -O <urls` neu geladen. Beim ersten
Prüfsummenvergleich war die Grossschreibung der STAC-Hexwerte übersehen
worden. Nach Vereinheitlichung mit `python3 sha.py` alle 16 SHA-256-Werte
bestätigt. Gleiche Befehle und Messmethode wie bei R7, inklusive VRT-Aufbau,
Bandeinheit und Publikation. 64 Millionen Float32-Pixel, warme lokale Dateien,
neue Prozesse, rotierende Reihenfolge, keine konkurrierenden Builds, Tests
oder Benchmarks. Ausgabe als GeoTIFF mit 256 × 256 Tiles ohne Overviews.
ZSTD jeweils mit Predictor 3 und Stufe 3. N ist die Workerzahl, bei GDAL
jeweils separat für Lesen und Schreiben. Die installierten JVM-CLIs liefen
auf Temurin 21. Raster mit `-Xmx128m`, GDAL mit `GDAL_CACHEMAX=128`.
Heap und Blockcache sind unterschiedliche Grenzen.

`zsh bench` mit `python3 run.py`, `gdalpython verify.py` und anschliessend
`python3 stats.py` und `python3 compare.py`. Je Variante ein geprüfter
Vorlauf und sechs Messungen. RSS als Median und Maximum der Prozessspitzen,
Durchsatz aus der medianen Wandzeit. Prozentangaben aus den Rohdaten.

| Ausgabe | N | CLI | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB |
|---|---|---|---|---|---|---|
| NONE | 1 | GDAL | 0,754 | 0,724–0,855 | 84,9 | 180,2/180,4 |
| NONE | 1 | R7.2 JVM | 1,220 | 1,138–1,366 | 52,4 | 142,8/143,6 |
| NONE | 1 | R7.2 Native | 1,631 | 1,529–1,727 | 39,2 | 51,3/51,3 |
| NONE | 1 | R7.1 JVM | 1,362 | 1,269–1,405 | 47,0 | 143,0/143,4 |
| NONE | 1 | R7.1 Native | 1,808 | 1,712–1,922 | 35,4 | 51,4/51,5 |
| NONE | 4 | GDAL | 0,391 | 0,361–0,410 | 163,7 | 191,8/192,0 |
| NONE | 4 | R7.2 JVM | 0,604 | 0,572–0,738 | 106,0 | 148,0/148,9 |
| NONE | 4 | R7.2 Native | 0,629 | 0,534–0,720 | 101,7 | 54,0/54,2 |
| NONE | 4 | R7.1 JVM | 0,673 | 0,649–0,736 | 95,1 | 147,7/153,7 |
| NONE | 4 | R7.1 Native | 0,673 | 0,615–0,788 | 95,0 | 54,2/55,0 |
| ZSTD | 1 | GDAL | 1,291 | 1,247–1,334 | 49,6 | 182,1/182,2 |
| ZSTD | 1 | R7.2 JVM | 2,455 | 2,371–2,559 | 26,1 | 148,8/148,9 |
| ZSTD | 1 | R7.2 Native | 3,683 | 3,589–3,760 | 17,4 | 44,4/44,8 |
| ZSTD | 1 | R7.1 JVM | 2,638 | 2,549–2,730 | 24,3 | 148,2/148,4 |
| ZSTD | 1 | R7.1 Native | 3,968 | 3,820–4,101 | 16,1 | 44,4/44,5 |
| ZSTD | 4 | GDAL | 0,511 | 0,470–0,528 | 125,1 | 203,1/203,6 |
| ZSTD | 4 | R7.2 JVM | 1,106 | 1,053–1,195 | 57,9 | 158,0/163,0 |
| ZSTD | 4 | R7.2 Native | 1,275 | 1,129–1,356 | 50,2 | 53,3/56,0 |
| ZSTD | 4 | R7.1 JVM | 1,200 | 1,125–1,250 | 53,3 | 158,5/162,6 |
| ZSTD | 4 | R7.1 Native | 1,374 | 1,320–1,444 | 46,6 | 51,2/56,7 |

Zusatzvergleich bei 32 MiB Heap bzw. 16 MiB GDAL-Cache mit vier Workern.

| Ausgabe | N | CLI | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB |
|---|---|---|---|---|---|---|
| ZSTD | 4 | GDAL | 0,773 | 0,719–0,849 | 82,8 | 86,2/87,9 |
| ZSTD | 4 | R7.2 JVM | 1,287 | 1,198–1,365 | 49,7 | 98,5/102,3 |
| ZSTD | 4 | R7.2 Native | 1,320 | 1,221–1,496 | 48,5 | 37,8/39,9 |
| ZSTD | 4 | R7.1 JVM | 1,260 | 1,219–1,486 | 50,8 | 99,6/104,4 |
| ZSTD | 4 | R7.1 Native | 1,480 | 1,395–1,513 | 43,2 | 37,7/38,5 |

Ohne Ausgabekompression sank die mediane Wandzeit mit vier Workern
gegenüber R7.1 um 10,3 % auf der JVM und 6,5 % bei Native. Mit ZSTD
und 128 MiB Heap waren es 7,9 bzw. 7,2 %. Das entspricht noch der
2,16- bzw. 2,49-fachen Zeit von GDAL. Der maximale RSS bei ZSTD
änderte sich dabei um +0,4 bzw. −0,8 MiB. Mit 32 MiB Heap benötigte
Native 10,8 % weniger Zeit bei 1,4 MiB höherem Maximum. Auf der JVM
stieg die mediane Zeit in dieser Serie um 2,1 % bei 2,1 MiB geringerem
Maximum.

Wegen der abweichenden JVM-Zeit bei 32 MiB Heap folgte mit
`zsh repeat-series` ein direkter Vergleich der beiden JVM-Versionen
unter denselben Einstellungen. Je ein neuer Vorlauf, dann zwölf
Messungen pro Version, abwechselnd ohne weitere Produkte. Bei R7.1
ergaben sich 1,306 s (1,268–1,356), 49,0 Mio. Pixel/s und 98,4/102,2 MiB
RSS (Median/Maximum), bei R7.2 1,222 s (1,167–1,273), 52,4 Mio. Pixel/s
und 98,6/104,2 MiB. Über alle 18 Messungen je Version sank die mediane
Zeit von 1,295 auf 1,229 s (−5,2 %), das RSS-Maximum von 104,4 auf
104,2 MiB. Keine Garantie für eine unveränderte Spitze in jedem Lauf.

GDAL-Python prüfte alle 27 Vorläufe und 174 Messausgaben dieses
Produktvergleichs gegen sämtliche Quellfenster. Float32-Rohwerte und
Masken stimmten bitgenau, ebenso Grid, EPSG:2056, Pixelkonvention,
Bandsemantik und NoData. Die Originale enthalten keine ungültigen Pixel.
`cmp` bestätigte alle 83 R7.2-Dateien als bytegleich mit R7.1.
Die beiden Optimierungen werden wegen der insgesamt kürzeren Laufzeiten
und des weiterhin begrenzten Speicherbedarfs übernommen. GDAL blieb in
allen direkten Vergleichen schneller. Keine Übertragung der Ergebnisse
auf andere Plattformen, kalten Cache, HTTP oder COG-Ausgabe.

### Abschluss

Unabhängiger Review des Baums `a884e440` ohne offene Befunde. Alle 33
Tabellenzeilen nachgerechnet, zusätzlich vier vollständige Mosaike und
LZW-BigTIFFs beider Byte-Reihenfolgen mit zufälligen Float32-Rohbits
gegen GDAL geprüft. Anschliessender Vereinfachungsreview am selben Stand
ohne Befunde. Die Optimierungen bleiben lokal in Decoder und Encoder,
ohne neue Abstraktionen oder Anforderungen an Aufrufer. Temporäre Raster
und Versuchscode entfernt. UTF-8, lokale Links und Anker, Skill-Verweise,
Frontmatter und `git diff --check` bestanden. R7.2 ist auf macOS ARM64
lokal abgenommen.

## R7.3 – ZSTD-Performance auf der JVM (19.12.2026)

Start auf `codex/r73-zstd` ab `15278c5` mit sauberem Index und
Arbeitsbaum. Die installierte JVM-CLI von R7.2 vor `clean` gesichert.
Auf ausdrücklichen Auftrag nur JVM, daher kein Native-Build, Native-Test
oder Native-Vergleich und keine neue Native-Abnahme.

### Entscheidung und Umsetzung

- Die [R7.2-Messung](#r72--codec-performance-19122026) zeigte die
  Suchkosten und den geringen Zeitgewinn durch isolierte Pufferänderungen.
  Erneute Prüfung des Quellen-JARs von Airlift Aircompressor 2.0.3
  (Maven Central, Apache-2.0, Tag 2.0.3). Der öffentliche Kompressor
  setzt Stufe 3 fest. Die interne Strategie FAST ist nicht implementiert.
  Keine Übernahme oder Änderung von Airlift-Quelltext, kein Zugriff auf
  paketinterne Klassen und keine zusätzliche Abhängigkeit.
- Deshalb zwei optionale Schreibprofile in einem eigenen begrenzten
  Encoder nach [RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html),
  insbesondere Abschnitte 3.1.1 und 4.1.1. Ein Hashzugriff pro geprüfter
  Position, längere Übereinstimmungen per `Arrays.mismatch`. Nach einer
  erfolglosen Suche wächst die Schrittweite je 8 bzw. 64 übersprungene
  oder geprüfte Bytes seit dem letzten Treffer. Kleine Vorversuche mit
  unterschiedlichen Schrittweiten und Tabellengrössen per `zsh variants`
  und GDAL. Wiederholungscodes für den vorigen Abstand sparten dort nur
  rund 18 kB pro Mosaik und wurden weggelassen.
- Pro Tile ein Frame mit Inhaltsgrösse, 64 KiB Fenster und ohne optionale
  Prüfsumme. Konstante Blöcke per Lauflänge, sonst unkomprimierte Literale
  und vordefinierte FSE-Tabellen für Sequenzen. Bei fehlendem Platz oder
  ohne Treffer wird der Block roh gespeichert. Die obere Schranke ist
  die Rohgrösse plus zehn Bytes und drei Bytes je angefangene 64 KiB.
  Such- und Sequenzpuffer bleiben pro Encoder auf maximal 128 KiB
  (Stufe 1) bzw. 160 KiB (Stufe 2) Nutzdaten begrenzt. Tabellen für
  Längencodes und Zustandsübergänge werden einmal pro Klasse angelegt.
- `RasterWriter.Options` erhält als neuntes Argument `zstdLevel`.
  Der bisherige Konstruktor bleibt aufrufbar. Record-Patterns im
  Quellcode benötigen das neue Feld. Die CLI nimmt `--zstd-level 1|2|3`
  nur mit ZSTD an. Aircompressor bleibt Reader für alle Profile und
  unveränderter Standard-Encoder (3). Frühere Aufrufer brauchen keine
  Angaben zur internen Blockaufteilung.

### Produktprüfung

Apple M5 mit zehn Kernen und 24 GiB RAM, macOS 27.0.1 ARM64, Build-JDK
25.0.4.1.1, Temurin 21.0.10 für Bibliothek und installierte JVM-CLI,
GDAL 3.13.3 aus QGIS, lokales Maven-Verzeichnis aus R6.
`./gradlew dependencies --configuration runtimeClasspath` bestätigte
CRS Java 0.1.0-SNAPSHOT und Aircompressor 2.0.3.
`./gradlew test --tests '*RasterWriterTest' --tests '*MosaicTest'`,
`./gradlew clean check` (90 Tests) und `./gradlew installDist javadoc`
bestanden. Fehlende Parameterdokumentation aus dem ersten Javadoc-Lauf
ergänzt. Bekannte Unsafe-Warnung der Abhängigkeit beim Testen.

- [JVM-Referenzabnahme](entwicklung.md#referenzabnahme) mit
  `gdalpython -u src/test/reference/verify.py`, JAR und einem `--cli`
  für die installierte JVM-CLI bestanden. Einschliesslich beider neuer
  Profile mit COG-Validator, Werten sämtlicher Overviews und HTTP-Lesen,
  widersprüchlicher Optionen, HTTPS sowie BigTIFF-Offset über 4 GiB.
- `javac` und `java` ausserhalb des Projekts mit den installierten JARs
  für HeightRaster, das neue Mosaikbeispiel und die README-Befehle.
  GDAL bestätigte alle Hauptbildwerte. Zusätzlich `java -Xmx96m` mit
  temporärem Testprogramm `Stress`, 5’212 Roundtrips mit dem separaten
  Aircompressor-Decoder, 256 Bytes bis 9 MiB, Konstanten, Zufallsdaten,
  wiederholte Bereiche und wechselnde Blockarten.
- `gdalpython edge.py` für fünf zusätzliche Big-Endian-BigTIFFs aus
  GDAL mit UInt8, UInt32, Float32 oder Float64, einem bis drei Bändern,
  Predictor 1 bis 3, Randkacheln und bis zu 9 MiB je Ausgabetile.
  Alle 15 Übersetzungen mit der JVM-CLI per GDAL bitgleich gelesen.
  Die zehn schnellen Ausgaben auch über die CLI wieder unkomprimiert
  ausgegeben und die Werte erneut mit GDAL verglichen.

### Mosaik mit swissALTI3D

Dieselben 16 swissALTI3D-Kacheln von 2025 bei Solothurn wie im
[R7-Vergleich](#swissalti3d--vergleich-mit-gdal-19122026).
`xargs -P4 -n1 curl -fsSL --retry 2 -O <urls` und `python3 sha.py`
für den Abgleich der 16 SHA-256-Werte mit STAC. 254’686’007 Bytes,
LZW, 0,5 m, Float32, EPSG:2056. Ziel jeweils 8000 × 8000 Pixel,
Tiles 256 × 256, ZSTD und Predictor 3 ohne Overviews.

Befehle und Messgrenzen wie bei R7, diesmal nur die installierten
JVM-CLIs und GDAL. Bei R7.2 den Standard belassen. Bei R7.3 pro
Lauf `--zstd-level L` und bei GDAL `-co ZSTD_LEVEL=L` mit L von 1 bis 3.
Die Nummern stehen für produktspezifische Strategien. Bei GDAL gilt
`NUM_THREADS` separat für VRT-Lesen und Schreiben. `zsh bench` mit
`python3 run.py` mass die vollständige Wandzeit inklusive Prozessstart
und bei GDAL auch VRT-Aufbau, Ergänzung der Einheit und Löschen des VRT.
Pro Kombination ein vorab geprüfter Vorlauf und sechs Messungen mit
je einem neuen Prozess bei warmem Dateicache in rotierender Reihenfolge.
Keine konkurrierenden Tests, Builds oder Benchmarks. `python3 stats.py`
für Median, Spanne und Durchsatz. RSS zeigt Median und Maximum der
Prozessspitzen aus `os.wait4`, für GDAL die höhere der beiden Spitzen.
Heap und GDAL-Blockcache sind verschiedene Teile des Prozessspeichers.

128 MiB Heap bzw. GDAL-Cache, ein Worker.

| Produkt | Stufe | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|---|
| R7.2 | 3 | 2,342 | 2,325–2,424 | 27,3 | 148,4/151,0 | 105,22 |
| R7.3 | 1 | 1,526 | 1,452–1,567 | 42,0 | 144,7/151,3 | 123,07 |
| R7.3 | 2 | 1,756 | 1,647–1,894 | 36,4 | 144,4/152,0 | 118,19 |
| R7.3 | 3 | 2,378 | 2,321–2,412 | 26,9 | 148,8/152,1 | 105,22 |
| GDAL | 1 | 1,167 | 1,135–1,190 | 54,8 | 181,1/181,2 | 104,41 |
| GDAL | 2 | 1,278 | 1,262–1,294 | 50,1 | 181,4/181,6 | 104,67 |
| GDAL | 3 | 1,252 | 1,228–1,295 | 51,1 | 181,9/182,0 | 104,65 |

128 MiB Heap bzw. GDAL-Cache, vier Worker.

| Produkt | Stufe | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|---|
| R7.2 | 3 | 1,093 | 1,042–1,118 | 58,6 | 157,1/163,3 | 105,22 |
| R7.3 | 1 | 0,777 | 0,748–0,838 | 82,4 | 151,2/151,8 | 123,07 |
| R7.3 | 2 | 0,874 | 0,853–0,940 | 73,2 | 151,2/151,4 | 118,19 |
| R7.3 | 3 | 1,072 | 1,052–1,135 | 59,7 | 156,9/162,3 | 105,22 |
| GDAL | 1 | 0,461 | 0,449–0,472 | 138,8 | 208,1/210,1 | 104,41 |
| GDAL | 2 | 0,504 | 0,491–0,534 | 127,0 | 211,1/214,6 | 104,67 |
| GDAL | 3 | 0,499 | 0,481–0,532 | 128,2 | 202,3/203,4 | 104,65 |

32 MiB Heap bzw. 16 MiB GDAL-Cache, vier Worker.

| Produkt | Stufe | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|---|
| R7.2 | 3 | 1,180 | 1,114–1,223 | 54,2 | 98,8/103,9 | 105,22 |
| R7.3 | 1 | 0,764 | 0,718–0,804 | 83,8 | 93,3/94,7 | 123,07 |
| R7.3 | 2 | 0,922 | 0,871–0,971 | 69,4 | 94,7/96,5 | 118,19 |
| R7.3 | 3 | 1,175 | 1,162–1,230 | 54,5 | 98,2/104,2 | 105,22 |
| GDAL | 1 | 0,701 | 0,689–0,719 | 91,2 | 88,6/92,6 | 104,41 |
| GDAL | 2 | 0,737 | 0,706–0,754 | 86,8 | 94,6/95,4 | 104,67 |
| GDAL | 3 | 0,734 | 0,718–0,760 | 87,2 | 86,4/87,3 | 104,65 |

Mit vier Workern und `-Xmx128m` spart Stufe 1 gegenüber R7.2 im Median
28,9 % Wandzeit und erzeugt 17,0 % grössere Dateien. Für Stufe 2 sind
es 20,0 % und 12,3 %. Beide senken den Spitzen-RSS um rund 11 MiB.
Mit einem Worker sinkt die Zeit um 34,9 bzw. 25,0 %, der höchste RSS
liegt bis 1 MiB über R7.2. Die Dateigrösse ist je Profil konstant.

Bei vier Workern braucht Stufe 1 mit 128 MiB Heap 68 % länger als
GDAL Stufe 1 mit 128 MiB Cache. Mit `-Xmx32m` und `GDAL_CACHEMAX=16`
sind es 9 % bei 2,1 MiB höherem Spitzen-RSS. Der kleinere Abstand
entsteht vor allem durch den Zeitbedarf von GDAL bei kleinem Cache.
Die Ergebnisse gelten für diese Höhenwerte und lokale CLI-Aufrufe.
Für hohen Durchsatz bietet sich Stufe 1 an, für kleine Dateien bleibt
Stufe 3 der Standard.

`gdalpython verify.py results.jsonl …` im Messverzeichnis prüfte
21 Vorläufe und 126 Messausgaben. Alle Float32-Rohwerte und Masken
stimmen mit den 16 Eingaben überein. Keine NoData-Pixel in diesen
Eingaben. Rastergrösse, Affintransformation, PixelIsArea, EPSG:2056,
Bandattribute, Einheit Meter, NoData −9999, Tiles, Kompression und
Predictor stimmen. `cmp` bestätigte für jede JVM-Stufe identische
Dateien der Vorläufe mit einem und vier Workern bei 128 MiB Heap.
Alle 21 Dateien auf Stufe 3 sind bytegleich mit R7.2.

### Mosaik grösser als der Arbeitsspeicher

`gdalpython fixtures.py` erzeugte zwei dünn belegte, unkomprimierte
BigTIFFs mit 65’536 bzw. 1024 Spalten und 102’400 Zeilen. Für die
JVM-CLI mit `-Xmx32m` und GC-Log mass `/usr/bin/time -l` den Aufruf
`mosaic huge.tif large.tif edge.tif --threads 4 --tile 256,256 --compression zstd --zstd-level 1 --predictor 3 --replace`.
Die 25,39 GiB Float32-Rohdaten bei 24 GiB RAM ergaben in 20,30 s
mit 89,6 MiB Spitzen-RSS eine Datei mit 4’368’646 Bytes. GDAL
bestätigte Grid, EPSG:2056 und sechs Stichproben in beiden Teilflächen.
Wegen der vielen Nullen belegt dieser Fall die begrenzte Verarbeitung,
die Kompressionsrate ist nicht auf reale Geländedaten übertragbar.

### Abschluss

`gdalpython fastcog.py` prüfte ausserdem acht COGs aus `clip` und
`align` mit beiden schnellen Stufen, Nearest und Average. GDAL bestätigte
das Layout, sämtliche Werte, NoData, Masken und gültigen Extremwerte
auf dem Hauptbild und jeweils drei Overviews.

Unabhängiger Review des Baums `9535ae40` ohne offene Befunde. Alle
21 Tabellenzeilen und 147 Dateigrössen nachgerechnet. Zusätzlich 181
verschiedene Blöcke pro schneller Stufe und vier COGs gegen GDAL
geprüft. Ein gegen R7.2 kompilierter Java-21-Aufrufer lief mit dem
R7.3-JAR. Anschliessender Vereinfachungsreview am selben Stand ohne
Befunde. Beide Stufen teilen sich einen paketinternen Encoder und
verwenden die vorhandene Kachelverarbeitung. Bestehende Mosaikaufrufe
benötigen keine weiteren Parameter oder Zwischendateien.

Temporäre Raster und Versuchscode entfernt. UTF-8, lokale Links und
Anker, Skill-Verweise und Frontmatter mit `python3 /tmp/r7-mosaic/docs.py`
sowie `git diff --check` und `git diff --cached --check` bestanden.
R7.3 ist lokal auf der JVM unter macOS ARM64 abgenommen. Die letzte
Native-Abnahme bleibt R7.2. Linux wurde lokal nicht geprüft.

## ZSTD-Versuch nach R7.3 auf der JVM (19.12.2026)

Performance-Untersuchung auf `codex/zstd-experiment` ab `597569e` mit
sauberem Index und Arbeitsbaum. Gefragt waren kürzere Laufzeit und
kleinere Dateien ohne höheren Speicherverbrauch sowie ein Kalt-Warm-Test.
Nur JVM. Produktcode, API, CLI und Roadmap bleiben unverändert.
Die Varianten sind temporäre Prototypen ausserhalb des Repositorys.

### Was GDAL anders macht

Der [GTiff-Treiber](https://gdal.org/en/stable/drivers/raster/gtiff.html)
bietet Einstellungen für Threads, Predictor und ZSTD-Stufe. Die in
[GDAL 3.13.3 enthaltene libtiff](https://github.com/OSGeo/gdal/blob/v3.13.3/frmts/gtiff/libtiff/tif_zstd.c)
verwendet dafür einen wiederverwendbaren Stream von libzstd.
[Zstandard 1.5.7](https://github.com/facebook/zstd/blob/v1.5.7/lib/compress/zstd_fast.c)
verschachtelt bei der schnellen Suche die voneinander abhängigen
Tabellenzugriffe für mehrere Positionen. Die
[Kompression der Literale](https://github.com/facebook/zstd/blob/v1.5.7/lib/compress/zstd_compress_literals.c)
kann vorherige Huffman-Tabellen nutzen. Das sind Referenzquellen,
die genaue libzstd-Version des getesteten QGIS-Builds blieb offen.

`gdalpython info.py` las über die GDAL-Tile-Offsets
die ZSTD-Blockköpfe der Mosaike auf Stufe 1 gemäss
[RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html#section-3.1.1.3).
Angegeben sind MiB. Die Sequenzspalte umfasst auch Anzahl und
Codiermodus, die Literalspalte gegebenenfalls Huffman-Baum und
Sprungtabelle. Frame-, Block-, Literal- und TIFF-Köpfe sind ausgeklammert.

| Encoder | Sequenzen | Literale vor Kodierung | Literale in Datei | Sequenzen in Datei |
|---|---|---|---|---|
| R7.3 | 4’693’916 | 108,68 | 108,68 | 14,34 |
| GDAL | 2’053’074 | 114,85 | 100,05 | 4,32 |
| 8-Byte-Suche | 1’704’492 | 116,17 | 102,11 | 5,48 |
| Nullfolgen mit Auswahl | 1’439’610 | 120,91 | 105,59 | 3,21 |

GDAL speichert mehr Einzelbytes vor der Entropiekodierung und spart
mit Huffman rund 14,8 MiB daran. Weitere 10 MiB Unterschied zu R7.3
entfallen auf die Sequenzen. Die Analyse fand bei GDAL 2489 Blöcke
mit Huffman-Baum und 452 mit Wiederverwendung. Die 4000 komprimierten
Blöcke von R7.3 enthielten ausschliesslich rohe Literale. Die Kodierung der
Einzelbytes und die Kosten der Verweise sind beide entscheidend.

### Varianten

Die [1BRC-Lösung von Thomas Würthinger](https://github.com/gunnarmorling/1brc/blob/main/src/main/java/dev/morling/onebrc/CalculateAverage_thomaswue.java)
bearbeitet mehrere unabhängige Wörter im selben Thread. Auch der
[Huffman-Encoder von Zstandard](https://github.com/facebook/zstd/blob/v1.5.7/lib/compress/huf_compress.c)
verbindet mehrere Zwischenergebnisse. Der Versuch erprobt dieses Prinzip
mit JDK-Arrays und einem Little-Endian-`VarHandle`. Kein fremder
Quelltext übernommen, keine neuen Abhängigkeiten.

- **Bitpakete** bündeln die drei FSE-Zustandswechsel und, falls sie in
  24 Bits passen, die Zusatzbits pro Sequenz. Ein 32-Bit-Schreibzugriff
  legt auch die Restbits ab. Die Schreibposition rückt nur um ganze
  Bytes vor. Ein Rest von weniger als zwölf freien Bytes vor der
  Sequenz löst einen Rückfall auf den Rohblock aus.
- **8-Byte-Suche** geht bei Fehltreffern zwei Bytes weiter. Sechs Bytes ergeben den
  Hash für 4096 Plätze, acht gleiche Bytes einen Treffer. Die Suche
  verlängert diesen in beide Richtungen. Dazu kommen Bitpakete und
  Huffman für die Literale.
- **Nullfolgen mit Auswahl** nutzt die vielen Nullen in den oberen
  Byteebenen nach Predictor 3. Ab 4096 Bytes prüft die Variante jedes
  509. Byte ab Blockanfang. Wenn die Stichprobe mindestens 20 % Nullen,
  1/24 kleine Differenzen ohne null (−16 bis 16) und 1/8 grössere
  Differenzen enthält, sucht sie in Viererschritten nach vier Nullbytes mit
  vorangehender Null, verlängert die Folge und verwendet Abstand eins.
  Der Offset-Code 2 wird einmal für den ganzen Block angegeben.
  Sonst nutzt sie die Vier-Byte-Suche von Stufe 1 mit Bitpaketen und
  rohen Literalen. Die Schwellen sind experimentell.

Für Huffman standen drei vorab berechnete Tabellen für kleine
vorzeichenbehaftete Differenzen mit gleichverteiltem Rauschanteil zur
Wahl. Die Modellsymbole 0 bis 255 haben ein Gewicht proportional zu
`exp(-min(i,256-i)/s)`, normiert auf Summe eins und mit Anteil p
Gleichverteilung gemischt. Für s = 2, 5 und 9 war p
jeweils 54 %, 56 % und 60 %. Bei s = 5 kamen 0,01 für null hinzu.
Bei gleichen Gewichten entschied die lexikografische Folge der
Symbolnummern. Ab dem ersten Literal bestimmt jedes 113. den geschätzten
Bitbedarf mit. Ab 512 Literalen kodiert der Encoder vier Teilströme
mit der günstigsten Tabelle. Er kombiniert je sechs Codes in drei
unabhängigen Paaren und schreibt sie gemeinsam. Reicht der Platz samt
Reserve nicht aus, bleiben die Literale unkomprimiert.

Alle Varianten bleiben bei 64 KiB Blockgrösse und einem Frame pro
Tile. `python3 gen.py`, `python3 tune.py` und `python3 guard.py`
erzeugten aus `FastZstdEncoder.java` die Varianten. `zsh compile`
kompilierte sie einzeln mit `javac -cp "$LIB/*"`, `LIB` war
`build/install/raster/lib`. Für die CLI-Vergleiche ersetzte `zsh prepare`
per `jar --update` nur diese Klasse in separaten Kopien der installierten
Distribution. Die isolierten Tests nutzten einen vorangestellten Klassenpfad.

### Grenzen und Gegenproben

- Die ausschliessliche Suche nach Nullfolgen machte aus 256 KiB
  periodischer Testdaten mit Periode 251 einen 262’166 Byte langen Frame
  gegenüber 1070 Bytes bei R7.3. Die Blockauswahl erreichte wieder
  1070 Bytes. Die Stichprobe kann andere Muster falsch einordnen.
- Ein erster Prototyp übernahm beim Wechsel der Suchart den letzten
  Abstand des vorigen Blocks. GDAL deckte abweichende Werte auf.
  Nach Korrektur mit explizitem Abstand eins (Offset-Wert 4) gemäss
  [RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html#section-3.1.1.5)
  bestanden die Vergleiche. Die fehlerhafte Fassung ging in keine
  Ergebnistabelle ein.
- `java -Xmx96m … ch.so.agi.raster.Stress` prüfte pro Variante und
  R7.3 Stufe 1 je 1055 Frames mit Aircompressor bitgenau. 256 Bytes
  bis 9 MiB, auch wechselnde Muster im selben Frame. Die Stichproben
  ersetzen vor einer Übernahme keine Tests für weitere Rasterarten.

### Vom Encoder zum Mosaik

Apple M5, zehn Kerne, 24 GiB, macOS 27.0.1 ARM64. Installierte
R7.3-Distribution aus dem Build mit JDK 25.0.4.1.1. Alle Messungen
mit Temurin 21.0.10 und GDAL 3.13.3 aus QGIS. Dieselben 16
[swissALTI3D-Quellen](#swissalti3d--vergleich-mit-gdal-19122026)
von 2025 bei Solothurn. `xargs -P4 -n1 curl -fsSL --retry 2 -O <urls`,
`python3 sha.py` bestätigte die 16 SHA-256-Werte aus STAC,
254’686’007 Bytes. LZW, Float32, 0,5 m, EPSG:2056.

`gdalpython data.py` entnahm einem validierten Mosaik aus rohen
ZSTD-Blöcken 64 bereits mit Predictor 3 aufbereitete Tiles von
256 × 256 Pixeln. Nullbasierte Tile-Indizes auf beiden Achsen von 1
bis 29 in Viererschritten. `zsh cost` mit
`java -Xmx96m -cp "$v:.:$LIB/*" ch.so.agi.raster.Cost` prüfte
diese mit Aircompressor und wiederholte sie viermal je Messung
(64 MiB, ein Thread, wiederverwendete Puffer). Fünf Aufwärmrunden,
dann sieben Messungen mit `System.nanoTime` und dem Allokationszähler
des ausführenden Threads aus `ThreadMXBean`. Nur die Frame-Kodierung,
ohne I/O, Predictor und JVM-Start.

| Encoder | Median ms | Min.–Max. ms | MiB/s | Max. allokierte Bytes je Messung |
|---|---|---|---|---|
| R7.3 Stufe 1 | 65,13 | 64,80–66,13 | 983 | 0 |
| Bitpakete | 59,71 | 59,41–60,05 | 1072 | 0 |
| 8-Byte-Suche | 41,18 | 40,91–41,89 | 1554 | 0 |
| Nullfolgen mit Auswahl | 27,48 | 27,44–27,77 | 2329 | 0 |

Bei der Blockauswahl sank die reine Kodierzeit um 57,8 %.
`zsh more` verglich separat die Huffman-Implementierung mit derselben
Variante bei Ausgabe einzelner Codes. Drei Prozesse pro Variante
mit je fünf Aufwärm- und sieben Messrunden wie oben. Bei bytegleichem
Mosaik sank der Median von 43,90 ms (43,09–45,45) auf 28,99 ms
(27,36–31,56) durch das Bündeln von je sechs Codes. R7.3 benötigte
in dieser zweiten Serie 65,19 ms (64,36–68,81), die 8-Byte-Suche
42,66 ms (41,00–52,24). Keine zusätzlichen Allokationen im Messabschnitt.
Der Vorteil bezieht sich auf die gesamte isolierte Kodierung.

Ein weiterer Versuch (`zsh trial sw8`) prüfte acht Differenzen mit
einer Addition und einer Bitmaske, bevor er nach Wiederholungen suchte.
Bei grossen Abweichungen übersprang er acht Positionen. Das verkürzte
die isolierte Zeit gegenüber der 8-Byte-Suche auf 37,85 ms
(37,66–38,68), vergrösserte die Datei aber um 1,35 MiB. Eine auf
kurze Literalfolgen ausgerichtete FSE-Tabelle (`zsh trial runll`)
sparte gegenüber der reinen Nullfolgensuche nur 0,34 MiB. Beide
Ansätze wurden nach dem GDAL-Gegencheck zurückgestellt.

Die Such- und Sequenzpuffer von Stufe 1 enthalten bis zu 128 KiB
je gleichzeitigem Encoder. Die Auswahl verwendet davon 64 KiB für
Literale, 16 KiB für 16-Bit-Positionen und 48 KiB für die drei
Sequenzarrays. Nach 8192 Sequenzen bleibt der Rest des vollen Blocks
als Literale erhalten. Bei der 8-Byte-Suche genügen insgesamt 120 KiB.
Beide Varianten kürzen die klassenweit geteilten Tabellen der Längencodes von je
65’536 auf 256 Einträge und berechnen grössere Codes über die höchste
gesetzte Bitposition. Die drei kleinen Huffman-Tabellen und Baumköpfe
sind ebenfalls geteilt. Kein grösserer Tile- oder Ausgabepuffer.

Für die kompletten CLI-Läufe nutzte `zsh bench` dieselben
[Befehle und Messgrenzen wie R7.3](#r73--zstd-performance-auf-der-jvm-19122026).
`python3 run.py 0` für einen mit GDAL geprüften Vorlauf je Kombination,
dann `python3 run.py 1 2 3 4 5 6` für sechs rotierende Messrunden
mit warmem Dateicache und jeweils frischem Prozess. Keine konkurrierenden
Tests, Builds oder Benchmarks. Lokales TIFF ohne Overviews mit
8000 × 8000 Pixeln, 256 × 256 Tiles, ZSTD und Predictor 3. Stufe 1
ausser bei der Referenz R7.3 Stufe 3. Bei GDAL einschliesslich
VRT-Aufbau, Einheit Meter und VRT-Löschung, Threadzahl für Lesen
und Schreiben separat. Wandzeit mit `time.perf_counter()`, RSS per
`os.wait4` als Median und Maximum der Prozessspitzen, bei GDAL je
Lauf der höhere Wert beider Prozesse. Heap und GDAL-Cache begrenzen
unterschiedliche Speicherbereiche.

Heap 128 MiB, GDAL-Cache 128 MiB, vier Worker.

| Variante | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|
| R7.3 Stufe 1 | 0,775 | 0,738–0,883 | 82,6 | 150,8/151,4 | 123,07 |
| Bitpakete | 0,732 | 0,715–0,754 | 87,4 | 150,5/151,0 | 123,07 |
| 8-Byte-Suche | 0,790 | 0,776–0,837 | 81,0 | 151,0/151,8 | 107,64 |
| Nullfolgen mit Auswahl | 0,716 | 0,705–0,743 | 89,3 | 150,8/152,2 | 108,85 |
| R7.3 Stufe 3 | 1,084 | 1,042–1,134 | 59,1 | 157,7/163,0 | 105,22 |
| GDAL Stufe 1 | 0,470 | 0,458–0,475 | 136,1 | 207,7/208,9 | 104,41 |

Heap 32 MiB, GDAL-Cache 16 MiB, vier Worker.

| Variante | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|
| R7.3 Stufe 1 | 0,741 | 0,721–0,820 | 86,4 | 93,2/94,4 | 123,07 |
| Bitpakete | 0,726 | 0,689–0,753 | 88,2 | 93,2/93,8 | 123,07 |
| 8-Byte-Suche | 0,796 | 0,749–0,903 | 80,4 | 93,1/94,8 | 107,64 |
| Nullfolgen mit Auswahl | 0,723 | 0,685–0,768 | 88,5 | 93,5/95,3 | 108,85 |
| R7.3 Stufe 3 | 1,144 | 1,100–1,181 | 56,0 | 98,4/100,0 | 105,22 |
| GDAL Stufe 1 | 0,700 | 0,682–0,719 | 91,5 | 89,7/96,4 | 104,41 |

Heap 128 MiB, GDAL-Cache 128 MiB, ein Worker.

| Variante | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|
| R7.3 Stufe 1 | 1,494 | 1,489–1,567 | 42,8 | 144,8/144,9 | 123,07 |
| Bitpakete | 1,450 | 1,413–1,514 | 44,1 | 144,4/145,0 | 123,07 |
| 8-Byte-Suche | 1,452 | 1,444–1,507 | 44,1 | 144,4/145,0 | 107,64 |
| Nullfolgen mit Auswahl | 1,348 | 1,305–1,450 | 47,5 | 144,1/144,5 | 108,85 |
| R7.3 Stufe 3 | 2,318 | 2,263–2,401 | 27,6 | 148,5/149,1 | 105,22 |
| GDAL Stufe 1 | 1,177 | 1,146–1,233 | 54,4 | 181,2/181,4 | 104,41 |

Mit vier Workern und 128 MiB Heap sparte die Blockauswahl gegenüber
R7.3 Stufe 1 im Median 7,6 % Zeit und 11,6 % Dateigrösse. Der Abstand
zu GDAL Stufe 1 sank damit bei der Zeit von 64,9 auf 52,4 % und bei
der Grösse von 17,9 auf 4,3 %. Mit einem Worker dauerte das Mosaik
noch 14,5 % länger als bei GDAL. Die 8-Byte-Suche kam bei der Grösse
auf 3,1 % Abstand, war mit vier Workern langsamer als Stufe 1.

Die Blockauswahl erreichte bei vier Workern mit 128 MiB Heap denselben
medianen RSS wie R7.3 Stufe 1. Die gemessenen Maxima lagen um 0,8 MiB
(128 MiB Heap) bzw. 0,9 MiB (32 MiB Heap) höher. Im kleinen Profil
überlappen die Laufzeitspannen deutlich. Die Zeitersparnis von 2,4 %
ist hier unsicher. Ein unveränderter Spitzen-RSS ist nicht belegt.

### Kalt und warm im selben Prozess

`zsh repeat` startete für jede Variante drei neue Prozesse mit
`java -Xmx128m -cp ".:$lib/*" Warm … swiss*.tif` und je sieben
vollständigen Aufrufen von `RasterOperations.mosaic` mit vier Workern.
`System.nanoTime` direkt um die Operation, inklusive erneutem Öffnen
der Eingaben und Publikation unter jeweils neuem Namen. Kalt ist der
erste Aufruf im Prozess nach dem Start der JVM. Aufruf zwei und drei
dienen dem Aufwärmen. Warm umfasst Aufruf vier bis sieben, also zwölf
Werte je Variante. Der Dateicache ist durchgehend warm. Der Unterschied
umfasst u. a. Klasseninitialisierung und JIT, keine isolierte JIT-Messung.

| Variante | Kalt Median s | Min.–Max. s | Warm Median s | Min.–Max. s | Zeitersparnis |
|---|---|---|---|---|---|
| R7.3 Stufe 1 | 0,757 | 0,706–0,775 | 0,459 | 0,443–0,475 | 39,4 % |
| Nullfolgen mit Auswahl | 0,685 | 0,682–0,705 | 0,416 | 0,409–0,437 | 39,2 % |
| 8-Byte-Suche | 0,752 | 0,751–0,811 | 0,453 | 0,431–0,468 | 39,8 % |

`/usr/bin/time -l` erfasste für die sieben Aufrufe zusammen maximal
180,9 MiB RSS bei Stufe 1, 178,0 MiB mit Blockauswahl und 175,3 MiB
mit 8-Byte-Suche. Die längere Lebensdauer des Prozesses kann den RSS
gegenüber einem Einzelaufruf erhöhen. Bei wiederholten Mosaiken lässt
sich der grössere Zeitgewinn bereits mit der bestehenden Java-API nutzen.

`zsh gds` rief GDAL über die Python-Bindings dreimal in einem neuen
Prozess mit je sieben Mosaiken auf. `gdal.BuildVRT`, Einheit,
erneutes Öffnen mit vier Threads, `gdal.Translate`, Schliessen
und Löschen des VRT wie bei der CLI. 128 MiB GDAL-Cache.
Der Median betrug kalt 0,399 s (0,387–0,424), warm 0,373 s
(0,367–0,381). Der Abstand zur warmen Blockauswahl betrug 11,5 %.
Beim separaten Nachmessen des RSS mit `zsh gdmem` und `/usr/bin/time -l`
lagen drei weitere GDAL-Prozesse bei maximal 272,9 MiB einschliesslich
Python. Der Median der zwölf warmen Läufe sank dabei auf 0,339 s.
Wegen dieser Schwankung folgte ein direkter Vergleich in rotierender
Reihenfolge mit `zsh paired`. Gleiche Operation, gleicher Heap bzw.
Cache, wieder drei Prozesse pro Variante und sieben Aufrufe je Prozess.

| Variante | Erster Aufruf Median s | Min.–Max. s | Warm Median s | Min.–Max. s | RSS Median/Max. MiB |
|---|---|---|---|---|---|
| R7.3 Stufe 1 | 0,727 | 0,698–0,728 | 0,449 | 0,424–0,471 | 171,3/180,5 |
| Nullfolgen mit Auswahl | 0,669 | 0,629–0,693 | 0,408 | 0,365–0,431 | 178,2/178,7 |
| GDAL Stufe 1 | 0,368 | 0,366–0,377 | 0,360 | 0,343–0,387 | 255,8/275,4 |

Warm dauerte die Blockauswahl 9,2 % weniger lang als R7.3 und 13,2 %
länger als GDAL. Die Zeitdifferenz zur GDAL-CLI lässt sich also nicht
allein dem Codec zuschreiben. In dieser Serie lag der mediane Spitzen-RSS
der Blockauswahl 6,9 MiB über Stufe 1, das Maximum 1,8 MiB darunter.
Drei Prozesse erlauben keine verlässliche Aussage über kleine Unterschiede.
Der GDAL-RSS hier enthält die Python-Laufzeit. Die Zeiten schliessen den
Prozessstart auf beiden Seiten aus.

### Zusatzversuch mit kleinerem Heap

`zsh smallbench` mit `python3 small.py`, dieselbe CLI-Aufgabe mit vier
Workern. Je Profil ein geprüfter Vorlauf und sechs neue Messungen mit
rotierenden Heap-Grössen und wechselnder Reihenfolge. `-Xmx` wie in der
Tabelle, standardmässig G1 (`java -Xmx32m -Xlog:gc -version`), für die
letzten beiden Zeilen zusätzlich `-XX:+UseSerialGC`.

| Variante | Heap MiB | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB |
|---|---|---|---|---|---|
| R7.3 Stufe 1 | 64 | 0,814 | 0,791–0,874 | 78,6 | 112,3/112,9 |
| Nullfolgen mit Auswahl | 64 | 0,757 | 0,753–0,817 | 84,5 | 112,2/113,7 |
| R7.3 Stufe 1 | 32 | 0,852 | 0,701–0,878 | 75,1 | 93,4/104,4 |
| Nullfolgen mit Auswahl | 32 | 0,775 | 0,718–0,908 | 82,5 | 93,9/94,2 |
| R7.3 Stufe 1 | 28 | 0,843 | 0,793–0,981 | 75,9 | 93,4/94,3 |
| Nullfolgen mit Auswahl | 28 | 0,775 | 0,748–0,787 | 82,6 | 92,7/93,7 |
| R7.3 Stufe 1 | 32 Serial GC | 0,775 | 0,754–0,795 | 82,6 | 83,5/84,8 |
| Nullfolgen mit Auswahl | 32 Serial GC | 0,778 | 0,735–0,899 | 82,2 | 85,0/85,9 |

Mit 28 MiB Heap sank die Zeit bei der Blockauswahl in dieser Serie um
8,1 %, das RSS-Maximum um 0,6 MiB. Die Varianten mit Serial GC brauchten
am wenigsten Prozessspeicher und waren untereinander etwa gleich schnell.
Der Ausreisser von 104,4 MiB bei 32 MiB Heap mit G1 und die langsameren
Zeiten als in der Hauptserie zeigen die Streuung. Für die Bewertung
des Encoders nur innerhalb derselben Serie und desselben Profils
vergleichen. Die kleinen Heaps reichen für diese Eingaben, Tile-Grösse
und Workerzahl. Sie sind keine allgemeine Empfehlung für andere Mosaike.

### Auswertung

`gdalpython verify.py` im Messverzeichnis verglich die 18 Vorläufe,
108 CLI-Messungen, 63 Java- und 21 GDAL-API-Ausgaben sowie die acht
Vorlaufdateien des Heap-Versuchs mit allen 16 Quellfenstern. Identische
Float32-Rohwerte und Masken, passendes Grid, EPSG:2056, PixelIsArea,
Bandattribute, Meter, NoData −9999, Tile-Grösse, Kompression und
Predictor 3. Keine ungültigen Pixel in den Eingaben. `cmp` bestätigte die
bytegleiche Ausgabe je Encoder über alle Workerzahlen, Heap-Grössen
und Wiederholungen einschliesslich der 48 weiteren Heap-Messungen.
Die Variante mit Bitpaketen allein blieb hier bytegleich mit Stufe 1.
Auch die 21 Dateien des GDAL-RSS-Tests und die 63 der rotierenden
API-Serie wurden per `cmp` geprüft. Für letztere musste im temporären
Vergleichsskript der Aufrufindex im Java-Dateinamen ergänzt werden.

Für eine nächste Etappe empfiehlt sich zuerst das Bündeln der Bits.
Es wirkt ohne neue Puffer und ist separat prüfbar. Den grösseren
gemeinsamen Gewinn bei Laufzeit und Dateigrösse bietet die Kombination
mit Huffman und der Auswahl der Nullfolgensuche. Die 8-Byte-Suche
lohnt sich bei diesen Daten nur, wenn die letzten 1,21 MiB wichtiger
sind als die Zeit mit vier Workern. Vor einer Übernahme die Auswahl auf
unabhängigen Geländedaten, Rauschen, periodischen Werten und NoData-Flächen
prüfen, insbesondere beim Wechsel der Suchart und am Sequenzlimit.
Die Ergebnisse gelten für diese Kacheln auf diesem Rechner. Kein
Native-Build, Native-Test oder Native-Vergleich gemäss Auftrag.

### Abschluss

Unabhängiger Review des Baums `8b923919` ohne offene Befunde. Alle 40
Tabellenzeilen nachgerechnet, fünf Mosaike vollständig mit GDAL geprüft
und die drei abweichenden Encoder-Klassen in den Versuchskopien bestätigt.
Anschliessender Vereinfachungsreview am selben Stand ohne Befunde.
Die Versuche erfordern weder zusätzliche öffentliche Optionen noch
Buildaufgaben. UTF-8, Links und Anker, Skill-Verweise und Frontmatter
mit `python3 /tmp/r7-mosaic/docs.py` sowie beide Diff-Prüfungen bestanden.
Temporäre Raster, Versuchsbinaries und verworfene Prototypen entfernt.
Die drei gemessenen Varianten der CLI-Hauptserie und die Messprotokolle
liegen nur temporär ausserhalb des Repositorys. Keine Produktübernahme.

## R7.4 – Adaptive ZSTD-Kompression (19.12.2026)

Start auf `codex/r74-zstd` ab `28f5122` mit sauberem Index und
Arbeitsbaum. Die installierte R7.3-CLI vor dem Build nach
`/tmp/r74/old` kopiert. Nur JVM gemäss Auftrag. Keine Native-Builds,
Native-Tests oder Native-Vergleiche.

### Umsetzung und Auswahl

- Die [Versuche nach R7.3](#zstd-versuch-nach-r73-auf-der-jvm-19122026)
  in den gemeinsamen Writer für API und CLI übertragen. Eigene Umsetzung
  nach RFC 8878, Abschnitte 3.1.1, 4.1 und 4.2. Kein fremder Quelltext,
  keine neue Abhängigkeit oder Option. Standardstufe 3 bleibt bei
  Aircompressor. Die aufwendigere 8-Byte-Suche blieb im Versuch.
- Stufen 1 und 2 bündeln jeweils drei FSE-Zustandsfelder bzw. Zusatzwerte
  in einem Little-Endian-Schreibzugriff. Die zwei Längentabellen haben
  je 256 statt 65’536 Einträge. Für längere Treffer und Literalfolgen
  genügt die höchste gesetzte Bitposition. Drei feste Huffman-Modelle
  für Literale teilen sich alle Encoder. Eine Stichprobe je 113 Bytes
  schätzt den Bitbedarf. Bei zu geringem Platzgewinn bleiben Literale
  oder der ganze Block unkomprimiert.
- `zsh patterns old first stride2`, `zsh patterns guarded` und
  `zsh patterns product` im temporären Messverzeichnis. Beim ersten
  Versuch wuchs auf Stufe 1 eine Float32-Datei mit wiederholten
  Zeilen von 3066 auf 172’274 Bytes, eine UInt8-Stufe von 414 auf
  27’949 Bytes. Daher je Block ab 4096 Bytes in 64-Byte-Abschnitten
  nach Nullfolgen, kleinen und grossen Differenzen und wiederholten
  8-Byte-Werten suchen. Bei vielen Wiederholungen bleibt die allgemeine
  Suche aktiv. Alle elf synthetischen Dateien erreichen damit auf beiden
  Stufen wieder die jeweiligen Grössen von R7.3.
- Im ersten unabhängigen Review und anschliessenden Vereinfachungsreview
  des Baums `a78b57bc` fiel ein weiteres Muster auf. In 256 fast
  identischen UInt8-Zeilen mit Zufallswerten in Spalten 224…231 traf die
  feste Stichprobe genau den variablen Teil. `gdalpython sample.py`
  ergab 27’741 statt 3661 bzw. 3641 Bytes. Ein Abstand von 67 Bytes
  behob den Fall, verschlechterte aber die Float32-Zeilen wieder.
  `zsh try` verschob die Stichprobe nach je acht Abschnitten um acht
  Bytes. Damit bleiben auch die gestörten Zeilen so klein wie bei R7.3.
  Als JUnit-Regression übernommen. `zsh /tmp/r74/again` wiederholte
  die JVM-Prüfungen und alle Messreihen mit dieser Auswahl. Unten stehen
  die Ergebnisse der letzten Fassung.
- Bei Nullfolgen ist der Abstand eins explizit codiert, unabhängig von
  vorangehenden Blöcken. 16-Bit-Positionen und ein gemeinsamer Puffer
  für Literale von vorne und Sequenzen von hinten. Sechs Bytes je
  Treffer ab vier Eingabebytes begrenzen diesen Puffer auf 96 KiB.
  Mit den Suchpositionen bis 112/128 KiB je gleichzeitigem Encoder
  statt 128/160 KiB auf Stufe 1/2, unveränderte Tile- und Ausgabepuffer.
  Kein Abschneiden nach 8192 Treffern wie beim Prototyp.

### JVM-Prüfungen

Apple M5, zehn Kerne, 24 GiB RAM, macOS 27.0.1 ARM64. Build mit
GraalVM JDK 25.0.4.1.1 und lokalem Maven-Snapshot. Produkte und
Vergleiche auf Temurin 21.0.10, GDAL 3.13.3 aus QGIS.
`./gradlew dependencies --configuration runtimeClasspath` bestätigte
CRS Java 0.1.0-SNAPSHOT und Aircompressor 2.0.3.
`./gradlew test --tests '*RasterWriterTest' --tests '*MosaicTest'`,
`./gradlew clean check` (91 Tests, keine ausgelassen) und
`./gradlew installDist javadoc` bestanden. Bekannte Unsafe-Warnung
der Abhängigkeit.

- [Referenzabnahme](entwicklung.md#referenzabnahme) mit
  `gdalpython -u src/test/reference/verify.py` mit `--java21`, `--jar`,
  `--runtime-lib-dir` und `--cli` aus der JVM-Installation bestanden.
  GDAL liest auch die neuen gemischten ZSTD-Blöcke im selben Frame
  bei beiden Stufen. HTTP(S), COG samt Overviews, TIFF-Offsets über
  4 GiB und Fehlerfälle geprüft.
- `zsh more` mit `java -Xmx96m` und temporärem Programm `Stress`.
  Je Stufe 1055 bitgenaue Roundtrips über den Aircompressor-Decoder
  von 256 Bytes bis 9 MiB. Für den ergänzten JUnit-Fall mit vier Nullen
  und einem wechselnden Byte zählte `java -Xmx32m` mit `Dense` je
  13’056 Sequenzen im 64-KiB-Block.
- `gdalpython extra.py` verglich auf beiden Stufen die elf Big-Endian-
  BigTIFF-Quellen mit den CLI-Ausgaben, auch nach erneutem Lesen per
  JVM-CLI. Rauschen, periodische Werte, Gefälle sowie teilweise und
  vollständig ungültige Flächen. Vier weitere swissALTI3D-Kacheln
  (X = 2606…2609, Y = 1226, 67’458’083 Bytes) als COG mit vier Workern.
  COG-Validator, Grid, NoData, Werte, Masken und Extrema des Hauptbilds
  und aller fünf Nearest-Overviews geprüft. Das 16-Kachel-Mosaik auf
  Stufe 3 war mit R7.3 bytegleich (`cmp`) und in GDAL korrekt.
- `zsh big` mit `gdalpython huge.py` und
  `JAVA_OPTS="-Xmx32m -Xlog:gc:file=heap.log" /usr/bin/time -l` vor
  `raster mosaic huge.tif large.tif edge.tif --threads 4 --tile 256,256 --compression zstd --zstd-level 1 --predictor 3 --replace`.
  Zwei fast ausschliesslich mit Nullen belegte BigTIFFs, zusammen
  66’560 × 102’400 Float32-Werte bzw. 25,39 GiB Rohdaten. 19,08 s,
  88,4 MiB Spitzen-RSS, 4’368’646 Bytes Ausgabe. Grid, EPSG:2056 und
  sechs Stichproben mit GDAL geprüft. Dieser Test belegt die Verarbeitung
  über RAM-Grösse, die Daten sind aussergewöhnlich gut komprimierbar.

### swissALTI3D auf der JVM und mit GDAL

Dieselben 16 [swissALTI3D-Kacheln bei Solothurn](#swissalti3d--vergleich-mit-gdal-19122026)
von 2025. `xargs -P4 -n1 curl -fsSL --retry 2 -O <urls` und
`python3 sha.py` für den SHA-256-Abgleich mit STAC, auch bei den vier
zusätzlichen Eingaben. Für die Messungen X = 2606…2609, Y = 1227…1230,
254’686’007 Bytes, LZW, Float32, EPSG:2056, 0,5 m. Immer 8000 × 8000
Pixel als GeoTIFF ohne Overviews, Tiles 256 × 256, ZSTD und Predictor 3.

`zsh bench` mit `python3 run.py 0`, GDAL-Prüfung aller 18 Vorläufe und
`python3 run.py 1 2 3 4 5 6`. Sechs neue Prozesse je Kombination in
rotierender Reihenfolge, jeweils mit warmem Dateicache. Befehle wie im
R7-Vergleich, dazu `--zstd-level L` bzw. `-co ZSTD_LEVEL=L` für L = 1
und 2. Die Stufennummern bezeichnen unterschiedliche Encoderstrategien.
Wandzeit mit `perf_counter` einschliesslich Prozessstart und Dateischluss.
Bei GDAL inklusive `gdalbuildvrt`, Ergänzung der Einheit Meter, Export
mit `gdal_translate` und Entfernen des VRT. Die Threadzahl gilt bei GDAL
separat für VRT und Ausgabe. RSS aus `os.wait4`, bei GDAL das Maximum
der beiden aufeinanderfolgenden Kindprozesse. JVM-Heap (`-Xmx`) und
GDAL-Blockcache (`GDAL_CACHEMAX`) begrenzen verschiedene Speicherbereiche.

128 MiB JVM-Heap, 128 MiB GDAL-Cache, vier Worker.

| CLI | Stufe | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|---|
| R7.3 | 1 | 0,769 | 0,720–0,801 | 83,3 | 150,8/157,5 | 123,07 |
| R7.4 | 1 | 0,859 | 0,820–0,948 | 74,5 | 150,5/151,4 | 108,60 |
| GDAL | 1 | 0,490 | 0,465–0,657 | 130,7 | 208,0/211,1 | 104,41 |
| R7.3 | 2 | 0,940 | 0,877–0,960 | 68,1 | 151,2/151,9 | 118,19 |
| R7.4 | 2 | 0,849 | 0,804–0,911 | 75,4 | 151,4/165,8 | 108,54 |
| GDAL | 2 | 0,519 | 0,475–0,589 | 123,3 | 212,7/213,7 | 104,67 |

32 MiB JVM-Heap, 16 MiB GDAL-Cache, vier Worker.

| CLI | Stufe | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|---|
| R7.3 | 1 | 0,776 | 0,739–0,843 | 82,4 | 93,5/95,1 | 123,07 |
| R7.4 | 1 | 0,835 | 0,814–0,991 | 76,7 | 93,8/94,4 | 108,60 |
| GDAL | 1 | 0,703 | 0,685–0,739 | 91,1 | 90,9/94,9 | 104,41 |
| R7.3 | 2 | 0,891 | 0,856–1,088 | 71,8 | 93,7/94,7 | 118,19 |
| R7.4 | 2 | 0,869 | 0,837–0,903 | 73,7 | 93,7/94,2 | 108,54 |
| GDAL | 2 | 0,734 | 0,730–0,764 | 87,2 | 95,8/97,6 | 104,67 |

128 MiB JVM-Heap, 128 MiB GDAL-Cache, ein Worker.

| CLI | Stufe | Median s | Min.–Max. s | Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|---|
| R7.3 | 1 | 1,531 | 1,527–1,554 | 41,8 | 144,4/144,7 | 123,07 |
| R7.4 | 1 | 1,427 | 1,396–1,455 | 44,8 | 144,4/145,8 | 108,60 |
| GDAL | 1 | 1,144 | 1,141–1,217 | 55,9 | 181,2/181,4 | 104,41 |
| R7.3 | 2 | 1,825 | 1,739–1,855 | 35,1 | 144,4/144,7 | 118,19 |
| R7.4 | 2 | 1,499 | 1,485–1,694 | 42,7 | 144,9/145,2 | 108,54 |
| GDAL | 2 | 1,296 | 1,281–1,328 | 49,4 | 181,4/181,5 | 104,67 |

`zsh paired` mit `java -Xmx128m -cp ".:$lib/*" Warm … swiss*.tif`
und `gdalpython warmgd.py` mit 128 MiB GDAL-Cache. Vier Worker, neue
Datei pro Aufruf von `RasterOperations.mosaic` bzw. GDAL über Python
mit demselben VRT-Ablauf wie bei der CLI. Je Variante drei Prozesse mit
je sieben Aufrufen, rotierende Reihenfolge. Kalt ist der erste Aufruf
ohne Prozessstart, Aufrufe zwei und drei zum Aufwärmen, vier bis sieben
als zwölf warme Messwerte. `System.nanoTime` bzw. `perf_counter` bis
zum Schliessen. RSS mit `/usr/bin/time -l` über alle sieben Aufrufe
pro Prozess, bei GDAL einschliesslich Python.

| API | Stufe | Kalt Median s | Min.–Max. s | Warm Median s | Min.–Max. s | Warm Mio. Pixel/s | RSS Median/Max. MiB | Datei MiB |
|---|---|---|---|---|---|---|---|---|
| R7.3 | 1 | 0,783 | 0,767–0,813 | 0,491 | 0,462–0,516 | 130,4 | 174,4/185,7 | 123,07 |
| R7.4 | 1 | 0,842 | 0,770–0,920 | 0,441 | 0,413–0,472 | 145,2 | 169,5/176,9 | 108,60 |
| GDAL | 1 | 0,401 | 0,399–0,408 | 0,386 | 0,374–0,409 | 166,0 | 251,6/265,5 | 104,41 |
| R7.3 | 2 | 0,892 | 0,883–0,899 | 0,548 | 0,531–0,603 | 116,8 | 174,8/176,9 | 118,19 |
| R7.4 | 2 | 0,873 | 0,837–0,928 | 0,447 | 0,427–0,465 | 143,3 | 172,7/172,9 | 108,54 |
| GDAL | 2 | 0,434 | 0,426–0,441 | 0,416 | 0,413–0,435 | 153,8 | 245,8/247,9 | 104,67 |

### Einordnung

- Die Dateien sind gegenüber R7.3 auf Stufe 1 um 11,8 % und auf
  Stufe 2 um 8,2 % kleiner. Gegenüber GDAL verbleiben 4,0 % bzw.
  3,7 % Mehrgrösse. Stufe 2 spart hier 61’247 Bytes gegenüber Stufe 1.
- Die warme Java-API benötigt 10,2 % bzw. 18,5 % weniger Zeit als
  R7.3. Gegenüber GDAL benötigt sie noch 14,3 % bzw. 7,3 % mehr
  Zeit. Kalt ist das Bild gemischt. Beim ersten API-Aufruf steigt
  die Zeit auf Stufe 1 um 7,6 %, auf Stufe 2 sinkt sie um 2,1 %.
- Mit vier Workern und 128 MiB Heap dauert die CLI auf Stufe 1
  11,7 % länger als bei R7.3, auf Stufe 2 sinkt die Zeit um 9,7 %.
  Bei 32 MiB sind es 7,5 % mehr bzw. 2,5 % weniger Zeit. Mit einem
  Worker sinkt die Zeit um 6,7 % bzw. 17,9 %. Alle Ausreisser sind
  enthalten.
- Die kleineren Arbeitspuffer garantieren keinen geringeren Prozess-RSS.
  Bei vier Workern liegen die CLI-Mediane der Prozessspitzen nahe an
  R7.3, das Maximum auf Stufe 2 mit 128 MiB Heap liegt 13,9 MiB höher.
  Bei 32 MiB Heap bleiben beide Stufen unter 95 MiB RSS.
  In der API-Serie liegen die Spitzen 8,7 bzw. 4,1 MiB unter R7.3.

`gdalpython verify.py` verglich alle 252 Dateien (18 Vorläufe, 108
CLI- und 126 API-Ausgaben) mit allen 16 Quellfenstern. Bitgleiche
Float32-Werte und Masken, passendes Grid, EPSG:2056, PixelIsArea,
Bandattribute, Einheit, NoData −9999, Tile-Grösse, ZSTD und Predictor 3.
Keine ungültigen Eingabepixel. `python3 same.py` bestätigte Bytegleichheit
je Encoder und Stufe über alle Profile und Wiederholungen. Auswertung
mit `python3 stats.py main warm final` und `python3 stats.py main warm diff`.
Nach Schärfen der JUnit-Daten für kurze Treffer und erneut nach dem
ersten Review `zsh /tmp/r74/build` einschliesslich Referenzabnahme
wiederholt. Nach einer Präzisierung im Testkommentar nochmals
`./gradlew check`. Mess-JAR und installiertes JAR per `cmp` abgeglichen.

### Kodierkosten und erneutes Lesen

`zsh cost` mit `java -Xmx96m`, einem Thread und denselben 64 Tile-Positionen
wie im [Vorversuch](#zstd-versuch-nach-r73-auf-der-jvm-19122026).
Aus dem geprüften Mosaik mit GDAL entnommen, Predictor 3 vorab mit
NumPy angewendet. Jede Messung umfasst vier Durchgänge (64 MiB),
fünf Aufwärmrunden, sieben Messungen per `System.nanoTime`. In allen
Messrunden meldete `ThreadMXBean` für den kodierenden Thread null
allokierte Bytes.

| Encoder | Median ms | Min.–Max. ms | MiB/s | Spitzen-RSS mit Vorprüfung MiB | Spitzen-RSS ohne Vorprüfung MiB |
|---|---|---|---|---|---|
| R7.3 Stufe 1 | 67,47 | 67,26–67,73 | 949 | 93,0 | 90,8 |
| R7.4 Stufe 1 | 35,06 | 34,10–35,49 | 1826 | 113,6 | 87,9 |
| R7.3 Stufe 2 | 126,37 | 126,01–129,25 | 506 | 94,9 | 91,6 |
| R7.4 Stufe 2 | 38,07 | 37,83–38,75 | 1681 | 113,5 | 87,5 |

Die Vorprüfung dekodierte jeden Frame vor dem Aufwärmen einmal
mit Aircompressor und verglich die Rohdaten. Der auffällige RSS
des Gesamtprozesses führte zu `zsh mem` (GC-Log, JVM-Speicherstatistik)
und `zsh cw` mit separaten Allokationszählern und Gegenprobe ohne
Vorprüfung. Für die ersten 64 Tiles allokierte der Prüfteil bei R7.4
kumuliert 80,5/81,1 MiB gegenüber 13,6/17,3 MiB bei R7.3. Dieser
Speicher wird während der Verarbeitung wieder freigegeben. Die letzte
Tabellenspalte misst den Prozess beim Schreiben ohne Dekodierung.

Auch in der Praxis kostet das Lesen der stärker komprimierten Dateien
auf der JVM mehr. `zsh read` mit der installierten R7.4-CLI,
`JAVA_OPTS=-Xmx32m`, `/usr/bin/time -l` und
`translate in.tif out.tif --tile 256,256 --compression none --predictor 1`.
Je ein mit GDAL geprüfter Vorlauf und drei neue Prozesse in rotierender
Reihenfolge. Bytegleiche unkomprimierte Ergebnisse per `cmp`.

| Eingabe | Median s | Min.–Max. s | Mio. Pixel/s | Max. RSS MiB |
|---|---|---|---|---|
| R7.3 Stufe 1 | 0,66 | 0,66–0,67 | 97,0 | 75,6 |
| R7.4 Stufe 1 | 0,81 | 0,81–0,83 | 79,0 | 81,6 |
| R7.3 Stufe 2 | 0,69 | 0,67–0,69 | 92,8 | 79,4 |
| R7.4 Stufe 2 | 0,84 | 0,81–0,88 | 76,2 | 80,5 |

Die Übernahme verbessert Dateigrösse und warmes Schreiben. Für häufiges
erneutes Lesen ist der Aufwand des bestehenden Decoders ein offener
Optimierungspunkt. Die Stichprobe für die Suchart kann weitere Muster
falsch einordnen. Ergebnisse gelten für diese Daten und diesen Rechner.

### Abschluss

Zweiter unabhängiger Review des Baums `81a8d0ff` ohne offene Befunde.
Je Stufe alle 249 Streifenpositionen und insgesamt 7168 weitere Frames
mit Aircompressor und libzstd 1.5.7 geprüft. Acht Mosaike gegen ein
unabhängiges GDAL-VRT verglichen. Alle 32 Tabellenzeilen und 252
Dateigrössen bestätigt. Anschliessender Vereinfachungsreview am selben
Stand ohne Befunde. Ein gemeinsamer Encoder für API und CLI genügt,
die Huffman-Tabellen bleiben intern. Keine Migration erforderlich.

`python3 /tmp/r7-mosaic/docs.py` für UTF-8, lokale Links und Anker,
Skill-Verweise und Frontmatter sowie `git diff --check` und
`git diff --cached --check` bestanden. Temporäre Raster, Versuchscode
und Messbinaries entfernt. R7.4 auf der JVM unter macOS ARM64 mit
lokalem Maven-Snapshot abgenommen. Linux und Native bleiben ungeprüft.

## ZSTD-Decoder nach R7.4 auf der JVM (20.12.2026)

Performance-Untersuchung auf `codex/zstd-decoder-experiment` ab
`a9e2049` mit sauberem Index und Arbeitsbaum. Ziel war die Zuordnung
der [höheren Lesekosten in R7.4](#kodierkosten-und-erneutes-lesen)
zu ZSTD, Predictor 3 oder Dateiausgabe und die Beurteilung eines
eigenen Decoders. Die Prototypen blieben ausserhalb des Repositorys.
Produkt, Roadmap und öffentliche API unverändert. Nur JVM gemäss Auftrag.

### Daten und Vergleich

- Apple M5, zehn Kerne, 24 GiB RAM, macOS 27.0.1 ARM64, Temurin
  21.0.10, GDAL 3.13.3 aus QGIS. Installiertes R7.4 mit
  Aircompressor 2.0.3 und CRS Java 0.1.0-SNAPSHOT. Messverzeichnis
  `/tmp/zdec`, `-Xmx32m`, `GDAL_CACHEMAX=16` wie beim kleinen
  R7.4-Profil. Die Grenzen betreffen verschiedene Speicherbereiche.
  Warmer lokaler Dateicache, keine konkurrierenden Tests oder Builds.
- Dieselben 16 [swissALTI3D-Kacheln bei Solothurn](#swissalti3d--vergleich-mit-gdal-19122026),
  X = 2606…2609 und Y = 1227…1230 von 2025. `xargs -P4 -n1 curl -fsSL --retry 2 -O </tmp/r74/urls`
  und `python3 sha.py` bestätigten 254’686’007 Bytes und sämtliche
  SHA-256-Werte aus STAC. Die Quellen sind LZW-komprimiert. Um ZSTD
  zu messen, zuerst die drei Mosaike J1, J2 und J3 mit der installierten
  CLI und `mosaic jL.tif swiss*.tif --threads 4 --tile 256,256 --compression zstd --zstd-level L --predictor 3` schreiben.
  G1 und G3 mit `gdal_translate -q -of GTiff -co TILED=YES -co NUM_THREADS=4 -co ZSTD_LEVEL=L -co COMPRESS=ZSTD -co PREDICTOR=3 j1.tif gL.tif` erzeugen.
  L bezeichnet die jeweilige Stufe. Die Erstellung gehört zur Vorbereitung.
- `gdalpython check.py` prüfte alle fünf Dateien gegen sämtliche
  Quellfenster. 8000 × 8000 Pixel, Float32-Rohwerte und Masken bitgleich,
  Grid, EPSG:2056, PixelIsArea, Meter, Bandattribute und NoData −9999
  erhalten. 256 × 256 Tiles ohne Overviews. Pro Vergleichszeile lesen
  Java und GDAL dieselbe Datei. G1 und G3 dienen auch als Gegenprobe
  mit fremden ZSTD-Frames.

### Ursachen und Versuche

`RasterReader.BlockDecoder` verwendet je TIFF-Block einen neuen
`ZstdInputStream` hinter `ZstdFrameInput`. Der Stream benötigt neben
Eingabe und Literalen ein gleitendes Ausgabefenster. Ein Diagnoseaufruf
mit `-XX:StartFlightRecording=filename=j1.jfr,settings=profile` und
`jfr print --events jdk.ObjectAllocationSample --stack-depth 5 j1.jfr`
zeigte auch temporäre `BitInputStream.Loader` in der Huffman-Schleife.
34 von 43 Loader-Stichproben gingen über `Huffman.decode4Streams`.
Die absoluten Allokationswerte unten stammen aus `ThreadMXBean`.
Die Zeitmessungen liefen ohne Flight Recorder.

Mit `curl -fsSL --retry 2` das [Quellen-JAR von Aircompressor 2.0.3](https://repo.maven.apache.org/maven2/io/airlift/aircompressor/2.0.3/aircompressor-2.0.3-sources.jar)
geladen und mit `jar xf` entpackt. Maven-POM und Quellenköpfe geprüft,
Tag 2.0.3, Apache-2.0. Nur der Loader-Versuch änderte zwei Klassen
in einer temporären Kopie mit Lizenz und NOTICE. Die übrigen Varianten
verwenden die ausgelieferte Abhängigkeit unverändert.

- **Stream** ist der aktuelle Lesepfad. **Direkt** nutzt pro kleinem
  TIFF-Block einen frischen öffentlichen `ZstdDecompressor`. In der
  Reader-Variante bleiben die Frame-Prüfungen von `ZstdFrameInput`
  und die exakte Ausgabelänge erhalten. Komprimierte und rohe Daten
  müssen jeweils in 256 KiB passen, passend zu den gemessenen Tiles.
  Grössere Blöcke gehen durch den bisherigen Stream. Ein freies
  Pufferpaar pro Reader, bei parallelen Zugriffen getrennte Puffer
  pro aktivem Aufruf. Das bindet bis zu 512 KiB je offenem, so
  verwendetem Reader zusätzlich. Die Grenze ist ein Versuchsparameter.
- **Wiederverwendung** behält auch die Decoderinstanz. Der
  [Frame-Reset](https://github.com/airlift/aircompressor/blob/2.0.3/src/main/java/io/airlift/compress/zstd/ZstdFrameDecompressor.java#L213-L222)
  setzt Abstände und Sequenztafeln zurück. Ein entsprechender Reset
  des [Huffman-Zustands](https://github.com/airlift/aircompressor/blob/2.0.3/src/main/java/io/airlift/compress/zstd/Huffman.java#L40-L51)
  ist dort nicht erkennbar. Vor einem Einsatz für unabhängige
  TIFF-Blöcke muss deren Isolation auch nach Fehlern belegt sein.
  Die Messung gültiger Frames beantwortet diese Frage nicht.
- **Loader** setzt ein Objekt im Huffman-Decoder zurück, statt es
  in der Schleife neu anzulegen (`python3 air.py`, `javac`). Nur bei
  der isolierten Messung. **Eigen** ist ein eigener Pure-Java-Versuch
  nach [RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html) für die
  tatsächlich geschriebenen R7.4-Profile 1 und 2. Er nutzt die
  invertierten Sequenztafeln und die drei Huffman-Bäume des eigenen
  Encoders, 64 KiB Literalspeicher, vier Bitströme und sechs Symbole
  je 64-Bit-Lesezugriff und Strom. Die erste Fassung **Einzeln**
  liest pro Symbol nach. `python3 speed.py` erzeugte die entrollte
  Schleife. Der Versuch deckt weder freie Huffman- und FSE-Tabellen noch
  alle Wiederholungscodes, Fenster und Prüfsummen fremder Frames ab.
  Eine Vorauswahl nach zwei Headerbytes reicht nur für die bekannten
  Versuchsdateien. Ein Produkt müsste jeden unterstützten Fall sicher
  erkennen, alle anderen an den allgemeinen Decoder geben und defekte
  Eingaben weiterhin verwerfen.
- **Float** ersetzt nur die Rückrechnung von Predictor 3 in
  `Transfer.copyFloating` für vollständige Zeilen mit einem Float32-Band.
  Erst die Anfangswerte der vier Byte-Ebenen durch Summieren der
  vorherigen Ebenen bestimmen, dann vier Summen parallel fortschreiben
  und die Rohbits pro Sample einmal zusammensetzen. Bisher wird pro Byte
  die Zielposition berechnet und der Zwischenstand ins Ziel geschrieben.
  Der Versuch benötigt keine weiteren Zeilenpuffer und verändert keine
  geteilten Eingabedaten. Bei anderen Fällen bleibt der bisherige Weg.
  `zsh compile` kompilierte die Reader-Kopien mit Java 21 und den
  installierten JARs. Auswahl über vorangestellten Klassenpfad.

### Isolierte ZSTD-Dekodierung

`gdalpython extract.py` entnahm jeder Datei 64 Frames an den
[R7.4-Positionen](#kodierkosten-und-erneutes-lesen), auf beiden Achsen
Tile-Index 1 bis 29 in Viererschritten. Vergleich der dekodierten Bytes
mit GDAL-Rohwerten nach erneuter Differenzbildung in NumPy.
`zsh mic j1 g1 j3 j2 g3` bzw. für den eigenen Decoder direkt
`/usr/bin/time -l java -Xmx32m -cp "…:$LIB/*" ch.so.agi.raster.Micro …`.
Ein Thread, zweimal die 64 Frames je Runde (32 MiB), drei Aufwärm-
und sieben Messrunden. `System.nanoTime` ohne I/O, Predictor und Writer.
Stream enthält die Frame-Prüfung. Direkt und Wiederverwendung messen
hier den Array-Aufruf auf den validierten Daten ohne die zusätzliche
TIFF-Prüfung. Die Allokation ist der Median der kumulierten Bytes
je Runde im ausführenden Thread. RSS ist das Maximum des gesamten
Prozesses einschliesslich Einlesen und Vorprüfung.

| Quelle | Decoder | Median ms | Min.–Max. ms | MiB/s | Allokation MiB | RSS MiB |
|---|---|---|---|---|---|---|
| J1 | Stream | 20,97 | 20,69–21,24 | 1526 | 58,387 | 95,8 |
| J1 | Direkt | 20,59 | 20,51–20,66 | 1554 | 18,361 | 96,8 |
| J1 | Wiederverwendung | 19,35 | 19,21–19,48 | 1654 | 0,006 | 96,1 |
| J1 | Loader | 22,06 | 21,97–22,27 | 1451 | 18,368 | 105,2 |
| J1 | Einzeln | 28,36 | 27,95–33,11 | 1128 | 0,000 | 72,8 |
| J1 | Eigen | 16,84 | 16,61–16,92 | 1901 | 0,000 | 73,4 |
| J2 | Stream | 21,88 | 21,72–22,54 | 1462 | 58,354 | 96,0 |
| J2 | Direkt | 20,19 | 20,15–20,26 | 1585 | 18,361 | 96,9 |
| J2 | Eigen | 16,61 | 16,45–16,73 | 1927 | 0,000 | 74,6 |
| J3 | Stream | 26,45 | 26,20–26,61 | 1210 | 61,632 | 87,6 |
| J3 | Direkt | 23,44 | 23,33–23,63 | 1365 | 18,439 | 89,3 |
| G1 | Stream | 28,38 | 28,14–28,58 | 1127 | 143,566 | 87,2 |
| G1 | Direkt | 21,95 | 21,88–22,17 | 1458 | 18,516 | 85,9 |
| G1 | Wiederverwendung | 21,83 | 21,78–22,14 | 1466 | 0,160 | 87,9 |
| G3 | Stream | 23,43 | 23,26–23,66 | 1366 | 61,473 | 94,2 |
| G3 | Direkt | 21,76 | 21,65–22,13 | 1470 | 18,467 | 93,2 |

Beim J1-Test mit wiederverwendeter Instanz fielen warm genau 6144
allokierte Bytes je 32 MiB an, bei Eigen null. Die Loader-Änderung
senkte im ersten Durchgang nach der Vorprüfung die Allokation bei J1
von 157’769’520 auf 24’054’352 Bytes. Die warme Zeit stieg von
20,59 auf 22,06 ms. Die gemessenen Allokationen der unveränderten
Variante sanken bereits beim Aufwärmen deutlich. Daher kein Anlass
für eine eigene Kopie von Aircompressor mit dieser Änderung.

### Lesen und unkomprimiertes Schreiben

Ein Worker. `zsh test` prüfte die Prototypen vorab. Danach
`zsh run` mit `python3 measure.py pre`, `gdalpython check.py out/*.tif`
und `python3 measure.py bench`. 20 API-Vorläufe. Alle nachfolgenden
Dateien direkt nach dem Prozess ausserhalb der Zeitmessung per
`cmp -s` mit der jeweils geprüften unkomprimierten Ausgabe von Java
oder GDAL verglichen. Je Datei 268’444’140 Bytes inklusive Randpadding.
Keine Messung von Datenträgersynchronisation per `fsync`.

API mit `java -Xmx32m -cp "$v:.:$LIB/*" Warm …` und
`gdalpython gd.py …`. Je Aufruf Quelle öffnen, vollständiges
GeoTIFF mit `RasterWriter.write` bzw. `gdal.Translate` auf einen
neuen Pfad schreiben und schliessen. 256 × 256 Tiles, keine Overviews.
Pro Kombination drei Prozesse in gemischter Reihenfolge, je sechs
Aufrufe. Kalt ist der erste Aufruf ohne Prozessstart. Zwei weitere
Aufrufe zum Aufwärmen. Warm sind die letzten drei je Prozess, neun
Messungen insgesamt. `System.nanoTime` bzw. `perf_counter_ns`. Zeiten
in Sekunden, Median und Spannweite, keine Ausreisser entfernt.
RSS als Median/Maximum der Prozessspitzen über alle Aufrufe je Prozess
(`os.wait4`), bei GDAL einschliesslich Python. Allokation als Median
der kumulierten warmen Java-Bytes im Hauptthread je Mosaik.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB | Allokation MiB |
|---|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,784 | 0,741–0,806 | 0,606 | 0,601–0,654 | 105,7 | 84,8/84,9 | 780,1 |
| J1 | Direkt | 0,753 | 0,737–0,764 | 0,596 | 0,593–0,607 | 107,5 | 88,6/89,3 | 458,6 |
| J1 | Eigen | 0,708 | 0,682–1,099 | 0,593 | 0,570–0,846 | 107,9 | 95,7/95,9 | 310,3 |
| J1 | Float | 0,428 | 0,428–0,432 | 0,298 | 0,297–0,311 | 214,8 | 89,0/94,0 | 780,1 |
| J1 | Direkt + Float | 0,429 | 0,428–0,448 | 0,291 | 0,287–0,300 | 220,0 | 97,2/97,3 | 458,7 |
| J1 | Eigen + Float | 0,377 | 0,375–0,411 | 0,264 | 0,263–0,290 | 242,0 | 87,2/89,3 | 310,3 |
| J1 | GDAL | 0,304 | 0,297–0,328 | 0,299 | 0,284–0,462 | 213,7 | 84,1/85,6 | – |
| J2 | R7.4 | 0,765 | 0,758–0,795 | 0,633 | 0,611–0,708 | 101,1 | 85,3/85,8 | 780,1 |
| J2 | Direkt + Float | 0,446 | 0,440–0,482 | 0,298 | 0,293–0,315 | 214,9 | 93,5/99,5 | 458,6 |
| J2 | Eigen + Float | 0,389 | 0,385–0,392 | 0,275 | 0,271–0,294 | 232,6 | 96,1/96,5 | 310,3 |
| J2 | GDAL | 0,305 | 0,294–0,324 | 0,297 | 0,285–0,323 | 215,2 | 84,1/84,1 | – |
| J3 | R7.4 | 0,817 | 0,813–0,848 | 0,649 | 0,647–0,868 | 98,5 | 92,1/92,2 | 798,8 |
| J3 | Direkt + Float | 0,518 | 0,496–0,528 | 0,317 | 0,315–0,333 | 201,7 | 94,9/96,6 | 457,5 |
| J3 | GDAL | 0,338 | 0,333–0,360 | 0,326 | 0,323–0,348 | 196,4 | 83,9/84,2 | – |
| G1 | R7.4 | 0,799 | 0,786–0,840 | 0,645 | 0,634–0,706 | 99,2 | 98,2/98,8 | 1400,7 |
| G1 | Direkt + Float | 0,457 | 0,441–0,472 | 0,313 | 0,307–0,324 | 204,2 | 89,2/90,1 | 458,3 |
| G1 | GDAL | 0,303 | 0,300–0,332 | 0,292 | 0,289–0,296 | 219,6 | 83,5/84,0 | – |
| G3 | R7.4 | 0,796 | 0,776–0,800 | 0,626 | 0,619–0,643 | 102,3 | 95,7/96,0 | 798,9 |
| G3 | Direkt + Float | 0,455 | 0,452–0,462 | 0,308 | 0,305–0,314 | 208,1 | 96,8/97,3 | 457,7 |
| G3 | GDAL | 0,320 | 0,315–0,329 | 0,306 | 0,302–0,318 | 209,0 | 84,4/84,5 | – |

CLI mit J1, fünf rotierende Runden in neuen Prozessen. `perf_counter_ns`
über den gesamten Prozess, Ausgabeprüfung ausserhalb der gemessenen
Zeit. Installierte JVM-CLI bzw. `java -cp … ch.so.agi.raster.RasterCli`
mit `translate j1.tif out.tif --tile 256,256 --predictor 1 --compression none`.
Bei GDAL `gdal_translate -q -of GTiff -oo NUM_THREADS=1 -co NUM_THREADS=1 -co TILED=YES -co BLOCKXSIZE=256 -co BLOCKYSIZE=256 -co COMPRESS=NONE j1.tif out.tif`.

| CLI | Kalt s | Min.–Max. s | Mio. Pixel/s | RSS MiB |
|---|---|---|---|---|
| R7.4 | 0,805 | 0,798–0,893 | 79,5 | 81,9/82,4 |
| Direkt | 0,791 | 0,789–0,799 | 80,9 | 82,3/83,2 |
| Direkt + Float | 0,476 | 0,466–0,492 | 134,6 | 85,2/87,3 |
| Eigen + Float | 0,418 | 0,411–0,484 | 153,0 | 79,7/79,9 |
| GDAL | 0,336 | 0,332–0,355 | 190,5 | 58,2/58,3 |

Bei J1 verkürzte allein der andere Decoder den warmen Export im Median
um 1,7 % (Direkt) bzw. 2,1 % (Eigen). Die Messbereiche überlappen.
Allein die spezialisierte Float32-Rückrechnung sparte 50,8 % Zeit.
Mit ihr zusammen benötigte Eigen 9,1 % weniger Zeit als Direkt und
11,7 % weniger als GDAL. Beim ersten API-Aufruf brauchte diese
Kombination 23,9 % mehr Zeit als GDAL. Die RSS-Spitze lag bei J1 mit
Eigen + Float in der API 4,3 MiB über R7.4, in der CLI 2,4 MiB darunter.
Bei G1 sparte Direkt + Float über 900 MiB kumulierte Allokationen pro
Mosaik. Der RSS-Rückgang betrug dort rund 9 MiB.

### Reader ohne Writer

`zsh read` verglich die Java-21-Anwendung `Read` mit `gdalpython readgd.py`.
J1 in 1024 an den Tiles ausgerichteten Windows mit beschnittenen Rändern
auslesen (`readBands` bzw. `ReadRaster`). Ein Worker oder vier parallele
Zeilenbereiche mit je eigenem Reader, GDAL-intern je ein Thread.
Zeit inklusive Öffnen und Schliessen und bei vier Workern Erstellen
und Beenden des Threadpools. Zehn Vorläufe verglichen sämtliche
ausgegebenen Sample-Bytes mit der unkomprimierten Referenz. In den
Zeitmessungen floss das erste Sample jedes Windows in eine Kontrollsumme
ein. Auswertung wie beim API-Export, ohne Ausgabedatei.

Ein Worker.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB |
|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,751 | 0,730–0,754 | 0,585 | 0,551–0,622 | 109,3 | 81,1/81,3 |
| J1 | Float | 0,392 | 0,389–0,415 | 0,259 | 0,248–0,265 | 246,9 | 88,4/89,4 |
| J1 | Direkt + Float | 0,425 | 0,400–0,481 | 0,248 | 0,243–0,278 | 257,9 | 95,3/96,5 |
| J1 | Eigen + Float | 0,337 | 0,331–0,337 | 0,220 | 0,214–0,227 | 290,6 | 77,6/85,7 |
| J1 | GDAL | 0,249 | 0,243–0,251 | 0,241 | 0,241–0,242 | 265,2 | 72,9/72,9 |

Vier Worker.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB |
|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,440 | 0,361–0,510 | 0,206 | 0,195–0,222 | 310,7 | 107,1/107,3 |
| J1 | Float | 0,269 | 0,255–0,348 | 0,099 | 0,095–0,110 | 649,3 | 104,4/107,4 |
| J1 | Direkt + Float | 0,333 | 0,314–0,338 | 0,090 | 0,087–0,102 | 708,8 | 106,8/109,3 |
| J1 | Eigen + Float | 0,197 | 0,189–0,201 | 0,079 | 0,076–0,084 | 814,0 | 100,2/103,6 |
| J1 | GDAL | 0,077 | 0,074–0,084 | 0,077 | 0,074–0,085 | 826,1 | 78,5/84,6 |

Mit einem Worker lag Eigen + Float warm 8,7 % unter der GDAL-Zeit,
kalt 35,6 % darüber. Mit vier Workern waren es warm 1,5 % mehr Zeit,
bei überlappenden Messbereichen. Der maximale RSS lag mit einem und
vier Workern über GDAL. Die absoluten Zahlen umfassen jeweils die
gesamte JVM bzw. den GDAL-Prozess mit Python.

### Gegenproben für Arbeitsspeicher und Laufzeit

`python3 extend.py` verglich in einer weiteren Serie Direkt, die
Wiederverwendung der Decoderinstanz und bei J1 den eigenen Decoder.
Alle mit derselben Float32-Rückrechnung. Wieder ein Worker, Export
wie oben, rotierende Reihenfolge, drei Prozesse je Zeile, je sechs
Mosaike nach einem separaten Vorlauf. `cmp` für jede Datei.
Die Ergebnisse nur innerhalb der Serie vergleichen.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB | Allokation MiB |
|---|---|---|---|---|---|---|---|---|
| J1 | Direkt + Float | 0,456 | 0,441–0,482 | 0,317 | 0,290–0,556 | 201,8 | 91,2/98,5 | 458,7 |
| J1 | Wiederverwendung + Float | 0,451 | 0,442–0,620 | 0,308 | 0,290–0,404 | 208,0 | 100,5/105,6 | 312,0 |
| J1 | Eigen + Float | 0,391 | 0,388–0,419 | 0,280 | 0,267–0,439 | 228,2 | 85,0/95,7 | 310,3 |
| G1 | Direkt + Float | 0,465 | 0,461–0,582 | 0,314 | 0,310–0,671 | 203,5 | 90,5/91,3 | 458,3 |
| G1 | Wiederverwendung + Float | 0,472 | 0,458–0,676 | 0,326 | 0,317–0,411 | 196,3 | 89,6/93,3 | 311,6 |

Wiederverwendung spart nochmals rund 147 MiB kumulierte Allokationen
pro Mosaik. Die Zeitvorteile sind bei der beobachteten Streuung klein
und bei G1 ist der Median sogar höher. Kein belastbarer Vorteil beim
Spitzen-RSS. Auch mit weniger Allokationen wachsen bzw. schrumpfen
residenter Heap und weitere Prozessspeicher unabhängig davon.

`zsh low` mit `python3 low.py` wiederholte den Export mit denselben
32 MiB Heap und `-XX:+UseSerialGC`, sonst dieselbe Messung. Die
GC-Option diente der Diagnose und wird im Produkt nicht gesetzt.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB | Allokation MiB |
|---|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,786 | 0,774–0,837 | 0,642 | 0,622–0,676 | 99,6 | 77,1/78,7 | 780,1 |
| J1 | Direkt + Float | 0,502 | 0,483–0,508 | 0,329 | 0,318–0,333 | 194,6 | 84,0/85,9 | 458,7 |
| J1 | Eigen + Float | 0,427 | 0,420–0,437 | 0,309 | 0,304–0,535 | 206,9 | 85,4/85,4 | 310,3 |

Die gemessenen Maxima lagen mit Serial GC in dieser Einzelworker-Serie
niedriger, die Mediane der warmen Laufzeit höher als in der Hauptserie.
Kein isolierter Nachweis für den GC als Ursache. Auch die Messungen
mit derselben Konfiguration schwankten zwischen den Serien.

### Prüfung und Empfehlung

- `python3 stats.py` für `micro`, `api`, `cli`, `read1` und `read4`,
  `python3 extra_stats.py` für `altrows` und `lowrows`. Insgesamt
  557 Exporte einschliesslich Vorläufen per `cmp` geprüft. Von den
  190 vollständigen Auslesevorgängen ohne Writer zehn vorab
  byteweise und die übrigen mit der beschriebenen Stichprobe geprüft.
- `zsh verify` mit `gdalpython f.py` und den temporären Java-Programmen
  `Fixtures` und `Frames`, je 32 MiB Heap. Acht von GDAL geschriebene
  ZSTD-BigTIFFs mit Float32, beiden Byte-Reihenfolgen, Tile-Kanten
  16, 192, 256 und 512 und beschnittenen Rändern. Je 64 Windows
  mit vier Threads auf demselben Reader pro Datei und Variante
  (R7.4, Float, Direkt, Direkt + Float und Wiederverwendung + Float).
  Rohbits einschliesslich NaNs, vorzeichenbehafteter Null und
  Unendlichkeiten korrekt. Der eigene Profildecoder und Aircompressor
  dekodierten zusätzlich 1536 Frames der Stufen 1 und 2 von 256 Bytes
  bis 256 KiB bitgenau. Zufallsdaten, Konstanten, Perioden,
  häufige kurze Treffer und Mischformen.
- `./gradlew test --tests '*RasterReaderTest' --tests '*RasterWriterTest' --tests '*MosaicTest'`
  mit GraalVM JDK 25.0.4.1.1 am unveränderten Produkt. Der erste
  Gradle-Start scheiterte am aus den CLI-Versuchen übernommenen
  32-MiB-Heap. Nach `unset JAVA_OPTS` alle 58 Tests bestanden.
  Diese Tests einschliesslich defekter Frames gelten für R7.4.
  Die experimentellen Reader haben keine Produktabnahme durchlaufen.
  Kein Native-Build, Native-Test oder Native-Vergleich.

**Empfehlung** für eine mögliche nächste Performance-Etappe ist zuerst
die Float32-Rückrechnung im bestehenden Reader. Sie brachte hier den
grössten Zeitgewinn ohne zusätzlichen Rasterpuffer. Danach den
begrenzten Array-Pfad von Aircompressor prüfen, insbesondere bei
fremden Frames und vielen gleichzeitig geöffneten Dateien. Dabei
das Pufferpaar nach Möglichkeit nur während der Operation halten.
Der bisherige Stream bleibt für grosse Strips und Tiles erforderlich.

Ein vollständiger eigener ZSTD-Decoder ist mit diesen Daten nicht
gerechtfertigt. Ein zusätzlicher Spezialpfad für Stufen 1 und 2 kann
sich bei häufigem Wiederlesen eigener Dateien lohnen. Er spart nach
der Predictor-Optimierung bei J1 rund 27 ms je warmem Export gegenüber
Direkt, unterstützt aber nur einen Teil des Formats. Vor einer
Übernahme wären die robuste Erkennung, die Ablehnung beschädigter
Frames, Rückfall auf den allgemeinen Decoder und Speichergrenzen
auch unter Parallelität zu prüfen. Die Zahlen gelten für die
gemessenen Float32-Daten und die lokale JVM.

### Abschluss

Unabhängiger Review am Baum `960a6f24` ohne offene Befunde. Alle 59
Tabellenzeilen nachgerechnet, 16 Eingabeprüfsummen und die Header von
5120 Tiles geprüft. Fünf ZSTD-Mosaike und alle 28 aufbewahrten
Vorlaufergebnisse mit einem unabhängigen GDAL-VRT verglichen.
Anschliessender Vereinfachungsreview am selben Stand ohne Befunde.
Die priorisierte Float32-Optimierung benötigt keine zusätzliche
öffentliche Option und keine neue Abhängigkeit.

UTF-8, lokale Links und Anker, Skill-Verweise und Frontmatter mit
`python3 /tmp/r7-mosaic/docs.py` sowie beide Diff-Prüfungen bestanden.
Temporäre Raster, fremde Quellen, Binaries und verworfene Varianten
entfernt. Messprotokolle und ausgewählte Skizzen verbleiben temporär
ausserhalb des Repositorys. Keine Produktübernahme.

## R7.5 – Float32 und ZSTD lesen (20.12.2026)

Start auf `codex/r75-reader` ab `fa42288` mit sauberem Index und
Arbeitsbaum. Das Produkt entspricht R7.4, die installierte JVM-CLI vor
dem Build nach `/tmp/r75/old` kopiert. Nur JVM gemäss Auftrag. Kein
Native-Build, Native-Test oder Native-Vergleich.

### Umsetzung

- Die ersten drei Optimierungen aus der [Decoder-Untersuchung](#zstd-decoder-nach-r74-auf-der-jvm-20122026)
  im gemeinsamen Reader implementiert. Für vollständige Zeilen mit
  einem Float32-Band summiert `Transfer.copyFloatRows` die Differenzen
  der ersten drei Byte-Ebenen als Startwerte der weiteren Ebenen.
  Vier laufende Summen ergeben pro Zielpixel einen Float32-Rohwert.
  Ein Fenster kann links und rechts beschnitten sein. Die Eingabebytes
  bleiben für weitere Fenster unverändert. Bei geteilten Zeilen, anderen
  Bandlayouts und Float64 bleibt die allgemeine Rückrechnung aktiv.
- Kleine ZSTD-Blöcke über die öffentliche Array-API von Aircompressor
  lesen, wenn Ein- und Ausgabe in die Puffer passen und das ZSTD-Fenster
  den ganzen dekodierten Block umfasst. Obergrenze je Array 256 KiB
  für ein Tile mit 256 × 256 Float32-Samples. `ZstdFrameInput` prüft
  weiterhin Header, Blockgrenzen und das exakte Frame-Ende. Der Reader
  prüft die Ausgabelänge, der Codec die vorhandene Prüfsumme.
- Gegenüber dem Versuch die Array-API bei kleinerem ZSTD-Fenster
  ausgeschlossen. In Aircompressor 2.0.3 kann der Array-Aufruf bis an
  den Anfang der Ausgabe zurückgreifen. Der Stream schiebt die Grenze
  für Rückverweise zwischen Blöcken nach. Mit `curl` und `jar xf` das
  [Quellen-JAR](https://repo.maven.apache.org/maven2/io/airlift/aircompressor/2.0.3/aircompressor-2.0.3-sources.jar)
  für den Abgleich von `ZstdFrameDecompressor` und
  `ZstdIncrementalFrameDecompressor` geprüft. Keine Codeübernahme.
  Der Stream bleibt auch für grosse Strips und Tiles verfügbar.
  Kein eigener ZSTD-Decoder.
- Die gleichzeitig laufenden Leseaufrufe verwenden getrennte Puffer.
  Pro Reader wird höchstens ein unbenutztes Paar bis `close()` gehalten.
  Der ZSTD-Ausgabepuffer dient auch beim Stream als Transferpuffer.
  Bei den übrigen Codecs bleibt der bisherige 64-KiB-Puffer. Ein
  Decoder je Frame vermeidet Zustandsübernahme auch nach Fehlern.
  Keine Änderungen am öffentlichen Aufruf, CLI-Befehlen oder Writer.

### JVM-Abnahme

Apple M5, zehn Kerne, 24 GiB RAM, macOS 27.0.1 ARM64. GraalVM JDK
25.0.4.1.1 für den Build, Temurin 21.0.10 für JAR und installierte
CLI. GDAL 3.13.3 aus QGIS. `./gradlew dependencies --configuration runtimeClasspath`
mit lokalem Maven-Snapshot bestätigte CRS Java 0.1.0-SNAPSHOT und
Aircompressor 2.0.3. Keine neuen dynamischen Zugriffe.

- `./gradlew test --tests '*RasterReaderTest'` und Testauswahl mit
  zusätzlich `--tests '*RasterWriterTest' --tests '*MosaicTest'`,
  `./gradlew clean check` (93 JVM-Tests, keine ausgelassen) sowie
  `./gradlew installDist javadoc` bestanden. Bekannte Unsafe-Warnung
  der Abhängigkeit. Neue Fälle für parallele Fenster, Prüfsummenfehler,
  falsche dekodierte Längen ohne deklarierte Grösse und anschliessende
  erfolgreiche Reads mit demselben Reader.
- [Referenzabnahme](entwicklung.md#referenzabnahme) per
  `gdalpython -u src/test/reference/verify.py` mit `--java21`, `--jar`,
  `--runtime-lib-dir` und `--cli` der JVM-Installation bestanden.
  Einschliesslich COG-Validierung und Overviews, HTTP(S), BigTIFF
  über 4 GiB, gemischter ZSTD-Blöcke und Fehlerpfaden.
- `gdalpython f.py`, externer Java-21-Aufruf `java -Xmx32m` mit
  `Fixtures`. Acht ZSTD-BigTIFFs mit Predictor 3 aus GDAL, beide
  Byte-Reihenfolgen, Tile-Kanten 16, 192, 256 und 512. Je 64 Windows
  mit vier Threads am gleichen Reader, bitgenau einschliesslich NaNs,
  Unendlichkeiten und negativer Null. Drei Durchgänge mit je 20
  gleichzeitig offenen Readern für G1 und J3 mit demselben Heap,
  abgeschlossene Reader weiter referenziert.

### Vergleich mit R7.4 und GDAL

Dieselben 16 [swissALTI3D-Quellen bei Solothurn](#swissalti3d--vergleich-mit-gdal-19122026)
von 2025. `xargs -P4 -n1 curl -fsSL --retry 2 -O </tmp/r74/urls` und
`python3 sha.py`, alle STAC-Prüfsummen bestätigt, 254’686’007 Bytes.
Die Originale sind LZW-komprimiert. Wie im [Decoder-Versuch](#daten-und-vergleich)
fünf ZSTD-Mosaike mit der R7.4-CLI (J1, J2, J3) und mit
`gdal_translate` (G1, G3) erzeugt. 8000 × 8000 Pixel, Float32,
0,5 m, Tiles 256 × 256, Predictor 3. `gdalpython check.py` bestätigte
Rohwerte, Masken, Grid, PixelIsArea, EPSG:2056, NoData −9999, Meter
und Bandattribute gegen alle 16 Eingaben. Alle Reader erhielten pro
Quelle dieselbe Datei. Die Herstellung gehört zur Vorbereitung.

Warmer Dateicache, `-Xmx32m`, `GDAL_CACHEMAX=16`. JVM-Heap und
GDAL-Cache betreffen verschiedene Speicherbereiche. RSS aus
`os.wait4` als Median/Maximum der Prozessspitzen in MiB.
API pro Variante in drei neuen Prozessen mit je sechs Aufrufen,
gemischte Reihenfolge. Kalt der erste Aufruf ohne Prozessstart, zwei
weitere zum Aufwärmen, dann je drei warme Messungen. Insgesamt drei
kalte und neun warme Werte mit `System.nanoTime` bzw. `perf_counter_ns`.
Median und Min.–Max. inklusive Öffnen und Schliessen. Bei GDAL enthält
der API-RSS auch Python. Keine konkurrierenden Builds oder Tests.

### Vollständiges Lesen ohne Ausgabe

`python3 read.py` mit Java-21-Programm `Read` bzw. `gdalpython readgd.py`.
1024 auf die Tile-Grenzen ausgerichtete Windows mit beschnittenen
Rändern. `readBands` gegen `ReadRaster`, bei vier Workern vier
Zeilenbereiche mit eigenen Readern und Threadpool im Messumfang,
GDAL intern je ein Thread. Nach einer Namenskollision beim Protokollieren
des ersten Vorlaufs im temporären Python-Skript den Lesetest von vorn
gestartet. 18 Vorläufe vollständig byteweise gegen die unabhängig
geprüfte unkomprimierte Ausgabe verglichen, in den Messungen die
Summe der ersten Rohwerte aller Windows kontrolliert.

Ein Worker.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB |
|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,705 | 0,696–0,740 | 0,574 | 0,548–0,672 | 111,5 | 81,0/82,0 |
| J1 | R7.5 | 0,422 | 0,416–0,436 | 0,247 | 0,244–0,258 | 259,0 | 88,4/89,1 |
| J1 | GDAL | 0,243 | 0,243–0,245 | 0,242 | 0,241–0,243 | 264,0 | 72,8/72,9 |
| J3 | R7.4 | 0,818 | 0,793–0,826 | 0,617 | 0,581–0,666 | 103,8 | 86,0/86,0 |
| J3 | R7.5 | 0,499 | 0,451–0,526 | 0,264 | 0,259–0,280 | 242,3 | 94,7/95,2 |
| J3 | GDAL | 0,282 | 0,281–0,297 | 0,279 | 0,279–0,281 | 229,0 | 72,9/73,0 |
| G1 | R7.4 | 0,748 | 0,718–0,766 | 0,599 | 0,592–0,611 | 106,8 | 88,3/88,6 |
| G1 | R7.5 | 0,394 | 0,385–0,406 | 0,252 | 0,250–0,261 | 254,3 | 83,5/93,7 |
| G1 | GDAL | 0,261 | 0,254–0,272 | 0,250 | 0,247–0,254 | 256,0 | 72,1/73,9 |

Vier Worker.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB |
|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,429 | 0,366–0,456 | 0,198 | 0,191–0,210 | 323,3 | 100,4/100,5 |
| J1 | R7.5 | 0,317 | 0,257–0,344 | 0,096 | 0,093–0,101 | 668,2 | 100,8/105,7 |
| J1 | GDAL | 0,076 | 0,074–0,078 | 0,077 | 0,072–0,152 | 830,3 | 79,1/96,2 |
| J3 | R7.4 | 0,576 | 0,476–0,618 | 0,223 | 0,211–0,247 | 286,4 | 100,9/101,0 |
| J3 | R7.5 | 0,389 | 0,331–0,450 | 0,094 | 0,088–0,097 | 678,4 | 100,3/101,6 |
| J3 | GDAL | 0,087 | 0,086–0,088 | 0,088 | 0,086–0,092 | 731,3 | 79,2/80,7 |
| G1 | R7.4 | 0,440 | 0,438–0,514 | 0,271 | 0,266–0,282 | 236,3 | 96,5/100,4 |
| G1 | R7.5 | 0,258 | 0,245–0,281 | 0,090 | 0,085–0,095 | 708,3 | 93,1/97,9 |
| G1 | GDAL | 0,079 | 0,078–0,084 | 0,077 | 0,074–0,080 | 830,1 | 82,3/86,4 |

Mit einem Worker sparte R7.5 beim warmen Lesen gegenüber R7.4
57,0 % (J1), 57,2 % (J3) und 58,0 % (G1) Zeit. Gegenüber GDAL
brauchte der Reader bei J1 und G1 2,0 % bzw. 0,7 % länger, bei J3
5,5 % weniger Zeit. Mit vier Workern betrug der Rückstand auf GDAL
warm 7,8 bis 24,2 %. Kalt blieb GDAL in allen sechs Fällen schneller.

Der Prozessspeicher folgte den Laufzeiten nicht einheitlich.
Das RSS-Maximum mit einem Worker lag bei J1 und J3 um rund 7 bzw.
9 MiB über R7.4, mit vier Workern bei G1 rund 2,5 MiB darunter.
Jeder offene Reader hält höchstens ein freies Pufferpaar. Bei vielen
gleichzeitig offenen Readern kann sich dieser Speicher summieren.

### Lesen und Export als unkomprimiertes GeoTIFF

`python3 measure.py pre` und `gdalpython check.py out/*.tif` verglichen
alle 15 Vorläufe mit den Quellen. `python3 measure.py bench` mass
die API mit dem externen Aufrufer `Warm` und `gdalpython gd.py`.
Ein Worker, `RasterWriter.write` bzw. `gdal.Translate` auf einen
neuen Pfad mit 256 × 256 Tiles ohne Overviews. Die Zeit umfasst
das Öffnen, Lesen, Schreiben und Schliessen ohne explizites `fsync`.
Allokation ist der Median der kumulierten warmen Java-Bytes je
Mosaik im Hauptthread laut `ThreadMXBean`, unabhängig vom Spitzen-RSS.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB | Allokation MiB |
|---|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,766 | 0,761–0,838 | 0,614 | 0,603–0,617 | 104,3 | 84,8/84,8 | 780,1 |
| J1 | R7.5 | 0,441 | 0,436–0,445 | 0,299 | 0,295–0,326 | 214,2 | 93,5/93,6 | 716,3 |
| J1 | GDAL | 0,295 | 0,295–0,297 | 0,287 | 0,284–0,299 | 223,0 | 84,1/84,2 | – |
| J2 | R7.4 | 0,748 | 0,743–0,762 | 0,608 | 0,601–0,645 | 105,3 | 84,8/85,3 | 780,1 |
| J2 | R7.5 | 0,448 | 0,430–0,449 | 0,300 | 0,296–0,344 | 213,5 | 91,7/93,5 | 716,3 |
| J2 | GDAL | 0,302 | 0,296–0,339 | 0,291 | 0,287–0,299 | 220,2 | 84,7/89,3 | – |
| J3 | R7.4 | 0,845 | 0,838–0,853 | 0,658 | 0,650–0,673 | 97,3 | 94,6/96,0 | 798,8 |
| J3 | R7.5 | 0,507 | 0,503–0,516 | 0,317 | 0,311–0,321 | 202,2 | 97,9/98,6 | 393,5 |
| J3 | GDAL | 0,334 | 0,333–0,348 | 0,328 | 0,323–0,385 | 195,0 | 84,1/84,3 | – |
| G1 | R7.4 | 0,804 | 0,796–0,807 | 0,659 | 0,644–0,671 | 97,1 | 98,2/98,5 | 1400,7 |
| G1 | R7.5 | 0,442 | 0,438–0,444 | 0,305 | 0,302–0,308 | 210,0 | 89,5/90,7 | 394,2 |
| G1 | GDAL | 0,305 | 0,299–0,317 | 0,307 | 0,296–0,339 | 208,4 | 83,2/83,4 | – |
| G3 | R7.4 | 0,796 | 0,793–0,804 | 0,643 | 0,619–0,700 | 99,5 | 93,5/94,7 | 798,9 |
| G3 | R7.5 | 0,466 | 0,462–0,466 | 0,303 | 0,298–0,331 | 211,4 | 96,7/97,4 | 393,7 |
| G3 | GDAL | 0,312 | 0,312–0,312 | 0,308 | 0,306–0,323 | 207,5 | 84,2/84,4 | – |

Mit `gdalpython details.py` alle 5120 Tile-Header und Blockgrössen
geprüft. Die komprimierten Tiles sind höchstens 148’052 Bytes gross.
J1 und J2 haben ein ZSTD-Fenster von 64 KiB für 256 KiB Ausgabedaten.
Beide verwenden den Stream und sparen warm beim Export rund die
Hälfte der bisherigen Zeit. J3, G1 und G3 mit Fenstern von 256,
512 bzw. 2048 KiB nutzen den direkten Weg. Hier sinken die kumulierten
Allokationen um 51 bis 72 %. Der Spitzen-RSS sinkt bei G1 um 7,8 MiB,
steigt bei J3 und G3 um rund 3 MiB. Über alle fünf Dateien dauert der
warme Export zwischen 3,6 % weniger und 4,1 % mehr als bei GDAL.
Die Streubereiche überschneiden sich zum Teil.

**CLI** mit sechs neuen Prozessen je Variante in rotierender Reihenfolge.
`raster translate` mit `--tile 256,256 --predictor 1 --compression none`
und `gdal_translate` wie im [Vorversuch](#lesen-und-unkomprimiertes-schreiben).
Zeit einschliesslich Prozessstart und -ende per `perf_counter_ns`.
Alle 321 Ergebnisse der API- und CLI-Serie einschliesslich der
Vorläufe ausserhalb der Messung mit `cmp -s` byteweise gegen die
jeweilige geprüfte Referenz von Java oder GDAL verglichen.

| Quelle | CLI | Kalt s | Min.–Max. s | Mio. Pixel/s | RSS MiB |
|---|---|---|---|---|---|
| J1 | R7.4 | 0,807 | 0,790–0,838 | 79,3 | 82,4/84,5 |
| J1 | R7.5 | 0,481 | 0,473–0,568 | 133,2 | 84,9/93,0 |
| J1 | GDAL | 0,332 | 0,325–0,434 | 192,7 | 58,2/58,4 |
| J3 | R7.4 | 0,921 | 0,896–0,947 | 69,5 | 90,6/91,0 |
| J3 | R7.5 | 0,573 | 0,561–0,585 | 111,7 | 86,6/87,3 |
| J3 | GDAL | 0,374 | 0,367–0,383 | 171,0 | 58,1/58,2 |

Die CLI spart bei J1 rund 40 % und bei J3 rund 38 % der bisherigen
Laufzeit. GDAL bleibt schneller und benötigt weniger Prozessspeicher.

### Speicher bei kleinen Heaps und grossen Rastern

`python3 serial.py` wiederholte den vollständigen Lesetest für J1
und J3 mit einem Worker und denselben Prüfungen, einschliesslich
sechs byteweise verglichener Vorläufe. Beide JVM-Versionen mit
`-XX:+UseSerialGC` zusätzlich zu `-Xmx32m`, GDAL unverändert.

| Quelle | Reader | Kalt s | Min.–Max. s | Warm s | Min.–Max. s | Warm Mio. Pixel/s | RSS MiB |
|---|---|---|---|---|---|---|---|
| J1 | R7.4 | 0,698 | 0,695–0,702 | 0,568 | 0,558–0,574 | 112,7 | 75,6/75,7 |
| J1 | R7.5 | 0,408 | 0,403–0,408 | 0,243 | 0,239–0,253 | 263,8 | 81,7/82,0 |
| J1 | GDAL | 0,244 | 0,243–0,249 | 0,241 | 0,241–0,241 | 265,5 | 72,8/73,2 |
| J3 | R7.4 | 0,774 | 0,772–0,777 | 0,619 | 0,598–0,630 | 103,4 | 77,4/78,0 |
| J3 | R7.5 | 0,433 | 0,426–0,444 | 0,268 | 0,260–0,274 | 239,1 | 81,4/81,5 |
| J3 | GDAL | 0,280 | 0,280–0,318 | 0,280 | 0,279–0,283 | 228,9 | 72,9/83,9 |

Mit Serial GC sank die höchste R7.5-Prozessspitze gegenüber dem
Standardlauf bei J1 von 89,1 auf 82,0 MiB und bei J3 von 95,2 auf
81,5 MiB. Die warmen Zeiten blieben ähnlich. Auch in diesem
Vergleich benötigt R7.5 mehr RSS als R7.4 mit demselben Collector.
Diese Messung gilt für einen Worker und 32 MiB Heap. Die
Startoptionen der CLI bleiben unverändert.

`zsh large` erzeugte mit `gdalpython details.py` zwei zusätzliche
BigTIFFs, Float32, 66’560 × 102’400 Pixel, ZSTD und Predictor 3.
Je 25,39 GiB unkomprimiert, grösser als der physische RAM. Die
fast konstanten Testdaten belegen komprimiert nur 3’848’321 bzw.
1’586’321 Bytes. `/usr/bin/time -l java -Xmx32m -cp ".:$LIB/*" Large …`
prüfte je 512 verteilte Windows von 37 × 19 Pixeln und drei einzelne
Kontrollpunkte einschliesslich des letzten Pixels. Alle Werte korrekt.
RSS bei Tiles von 256 × 256 und 512 × 512 jeweils 70,4 und 94,7 MiB.
Das prüft den begrenzten Zugriff auf Ausschnitte. Den vollständigen
Durchsatz messen die swissALTI3D-Läufe.

`python3 stats.py read1 read4 api cli final` und
`python3 serial_stats.py read1 final` für die Auswertung im temporären
Messverzeichnis `/tmp/r75`. `./gradlew check` nach Sortieren der
Testimports erneut bestanden. `cmp` bestätigte die Übereinstimmung
des installierten JARs mit dem vermessenen Stand.

### Abschluss

Unabhängiger Review am Baum `7e4b55e2` ohne offene Befunde. Alle
45 Tabellenzeilen nachgerechnet, 456 vollständige Lesevorgänge und
321 Exporte einschliesslich Vorläufen bestätigt. Vergleich mit
einem GDAL-VRT aus den Originalen, 405 zusätzliche parallele
Leseaufträge auf neun GDAL-Dateien sowie CLI-Tests für `translate`,
Fehler ohne Zieldatei und paralleles ZSTD-Mosaik bestanden.

Anschliessender Vereinfachungsreview am selben Baum ohne Befunde.
Direkte Dekodierung und Stream nutzen dieselbe Frame-Prüfung und
dieselbe Übertragung ins Zielfenster. Der private Pufferhalter
vermeidet zusätzliche Optionen für `readBands`, Writer und CLI.
Kein globaler Pool oder zusätzlicher Decoder nötig.

UTF-8, lokale Links und Anker, Skill-Verweise und Frontmatter mit
`python3 /tmp/r7-mosaic/docs.py` und beide Diff-Prüfungen bestanden.
Temporäre Raster, fremde Quellen, Binaries und Versuchscode entfernt.
R7.5 auf der JVM unter macOS ARM64 abgenommen. Linux und Native
sind für diesen Stand ungeprüft.

## R8 – Rasterrechner (20.12.2026)

Eigener Branch `codex/r8-r9` ab `dd1026e`, anfangs Index und Baum sauber.
Die Integrationen wechseln auf R10 und R11. Keine Änderung an Verbrauchern.
`calc` parst einmal und liest pro Fenster jede benutzte Sicht einmal mit
allen Bändern. Der Speicherbedarf wächst mit Fensterfläche und Bandzahl.
Die Tiefe und Anzahl der Ausdrucksknoten begrenzen die Rekursion.
Höhen-GeoKeys und Z-Abbildung entfallen, da etwa eine Differenz keine
absolute Höhe ergibt.

macOS ARM64, GraalVM 25.0.4.1.1, Temurin 21.0.10 und GDAL 3.13.3 aus
QGIS wie unter R0. Lokales Maven-Repository wie R7. Mit
`./gradlew dependencies --configuration runtimeClasspath` unverändert
CRS Java 0.1.0-SNAPSHOT und Aircompressor 2.0.3. Erste Testkompilierung
wegen falschem Zugriff auf den vertikalen EPSG-Code korrigiert.
`./gradlew clean check`, `./gradlew installDist javadoc` und
`./gradlew nativeCompile` bestanden. Bekannte Unsafe-Warnung bei ZSTD.

Externer HeightRaster-Verbraucher in einem temporären Verzeichnis mit
den installierten JARs. `javac -cp "lib/*" HeightRaster.java` und
`java -cp ".:lib/*" HeightRaster demo.tif max.tif` (Java 21), danach
`native-image -Ob --no-fallback -cp ".:lib/*" -o demo HeightRaster`
und `./demo native.tif nmax.tif` ohne Zusatzkonfiguration. EPSG:2056,
ZSTD-COG, 606,25 und berechnete 603,25 bestätigt, Max-Ausgaben mit
`cmp` gleich. `jdeps` ohne java.desktop, `otool -L` nur Systembibliotheken.

Beide gebauten CLIs mit den README-Formeln und Beispieldaten geprüft.
60625 cm, Differenz 0 und NaN. GDAL bestätigte COG-Struktur, Extremwerte
und Masken aller Stufen. Fünf zusätzliche BigTIFF-Formeln mit
`gdalpython algebra.py` gegen analytische Werte geprüft, darunter
Unendlichkeit, NaN, numerisches NoData, Potenzen, Rundung und Logik.

`./gradlew nativeTest` bestanden, JVM und Native je 95 Tests. Vollständiger
Lauf von `src/test/reference/verify.py` gemäss Entwicklung mit dem
Java-21-JAR und beiden CLIs bestanden, einschliesslich lokalem DOM
minus HTTP-DTM, NoData und Overview, HTTPS und BigTIFF über 4 GiB.
`python3 /tmp/r7-mosaic/docs.py`, `git diff --check` und
`git diff --cached --check` bestanden. Linux-CI hier nicht ausgeführt.

Unabhängiger Review von `7e0b67b5` mit eigenen GDAL-Prüfungen beider
CLIs ohne relevante Beanstandungen. Optionaler Hinweis zur Annahme
einzelner weiterer Buchstaben in Namen, ASCII als portable Schreibweise
dokumentiert. Anschliessender Vereinfachungsreview am selben Baum
ohne offene Befunde. Ein Parser, bestehende Result- und Writer-Pfade,
keine zusätzliche öffentliche Abstraktion. R8 lokal abgenommen.

## R9 – JPEG und YCbCr (20.12.2026)

Basis `31fb0cb`, sauberer Baum und Index auf `codex/r8-r9`. Eigene
Java-Implementierung nach [ITU-T T.81, September 1992](https://www.w3.org/Graphics/JPEG/itu-t81.pdf)
(Transformation, Entropiekodierung und numerische Beispieltabellen
aus Anhang K) und [TIFF Technical Note 2](https://libtiff.gitlab.io/libtiff/specification/technote2.html).
Keine fremde Codec-Implementierung übernommen. Das Hop-Plugin diente
als Verhaltensreferenz für die verlustfreie Zwischenpyramide.
`AGENTS.md` grenzt die Ausnahme auf ausdrücklich gewählten JPEG-Export ein.
Die beiden alten Options-Konstruktoren bleiben erhalten. Keine passenden
Record-Patterns in den lokal geprüften Java-Quellen von Pointcloud,
Terrainvis und Hop Raster Type, keine Änderungen in anderen Projekten.

### Produktprüfung

Umgebung und Runtime-Abhängigkeiten wie R8, erneut mit
`./gradlew dependencies --configuration runtimeClasspath` geprüft.
Beim ersten Build den Rückgabewert für die nächste COG-Schreibposition
korrigiert. `./gradlew test --tests '*JpegTest'`, `./gradlew clean check`,
`./gradlew installDist javadoc` und `./gradlew nativeCompile` bestanden.
`jdeps` weiterhin java.base, java.net.http, java.xml, jdk.unsupported.
`otool -L` für CLI und externen Verbraucher nur Systembibliotheken.
Externer HeightRaster-Test mit den Befehlen aus R8 zusätzlich mit
JPEG-COG, drei Overviews und Farbwertprüfung. Im temporären Beispiel
den falschen Sollwert für Rot bei (10,10) von 30 auf 40 korrigiert
(Quellformel x + 3y). Ausgaben von Java 21 und Native laut `cmp`
bytegleich. Das Java-Beispiel der Bibliotheksdokumentation und der
README-Aufruf lieferten dieselbe Datei. `mosaic --threads 4` mit beiden
CLIs ergab das gleiche JPEG-COG wie `translate` mit denselben Optionen.
`calc` las daraus im Rotband 41.

Mit `gdalpython photo.py` und `gdalpython tiny.py` im temporären
Prüfverzeichnis GDAL- und cjpeg-Fälle mit RGB, allen drei
YCbCr-Unterabtastungen, Restart-Intervallen und ungeraden Strips
verglichen. Bei drei und vier Spalten wich die Farbinterpolation
zunächst bis zu 52 Stufen ab. Bei weniger als drei Chromaspalten
nun wie GDAL Farbwerte wiederholt. In allen 18 cjpeg-Fällen
anschliessend höchstens drei Stufen Abweichung.

### SWISSIMAGE

[swisstopo SWISSIMAGE 2024, 2607-1228, 10 cm](https://data.geo.admin.ch/ch.swisstopo.swissimage-dop10/swissimage-dop10_2024_2607-1228/swissimage-dop10_2024_2607-1228_0.1_2056.tif),
10’000 × 10’000, EPSG:2056. Mit dem externen Java-21-Programm
`ReadRaster.java` jeweils Fenster 248,248,16,16 gegen GDAL über
HTTPS Range gelesen. Grösste Abweichung je RGB-Kanalwert im Hauptbild
und den fünf Overviews der Reihe nach 2, 2, 2, 1, 1, 2. Beide CLIs
bestätigten mit `sample --col 255 --row 255 --band 1` in allen sechs
Auflösungen die Bibliothekswerte.

`clip --window 3500,4200,513,511 --compression none` mit dem Native
Binary. Anschliessend beide CLIs mit `translate --cog --compression jpeg --jpeg-quality N`
bzw. `--compression zstd --predictor 2`, Standardtiles, zwei Overviews.
GDAL-Validator ohne Befund. Dateigrösse und absolute Kanalabweichung
zum dekodierten Ausschnitt im Hauptbild bei beiden CLIs gleich.
Der Ausschnitt stammt selbst aus JPEG. Dies ist ein Einzelbeispiel.

| Kompression | Bytes | Mittlere Abweichung | Maximum |
|---|---:|---:|---:|
| ZSTD | 744937 | 0 | 0 |
| JPEG 65 | 89331 | 5,09 | 55 |
| JPEG 85 | 146267 | 3,86 | 49 |
| JPEG 95 | 251266 | 2,10 | 33 |

`./gradlew nativeTest` bestanden. Je 98 Tests auf JVM und Native.
`src/test/reference/verify.py` vollständig gemäss Entwicklung bestanden.
Die drei Produkte lasen GDAL-JPEGs mit Tabellenmodi 0 bis 3 per HTTP
und schrieben validierte COGs. Toleranzen gemäss Referenzabnahme,
einschliesslich aller Overview-Stufen. `python3 /tmp/r7-mosaic/docs.py`,
`git diff --check` und `git diff --cached --check` bestanden.
Linux-CI und Publikation nicht ausgeführt.

### Review und Korrektur

Der unabhängige Review von `1727a3c7` bestätigte mit GDAL unter
anderem die direkte Kodierung der drei Overview-Stufen ohne kumulierte
JPEG-Verluste. Befund P2 bei abgeschnittenen JPEG-Daten. Für einen
um ein Byte verkürzten Tag 347 und entsprechend gekürzten ersten
Tile-ByteCount meldeten beide CLIs bei `info` bzw. `sample` nur
`null` als Ursache. `./gradlew test --tests '*JpegTest.identifiesTruncated*'`
reproduzierte den Fehler. Der Decoder benennt jetzt Tabelle oder
Blocknummer und bewahrt die EOFException als Ursache. Die gezielten
JPEG-Tests und die direkte Wiederholung mit beiden CLIs bestätigten
`Truncated JPEGTables` und `Truncated JPEG TIFF block 0`.

Alle vier Gradle-Schritte einschliesslich Javadoc wiederholt,
99 JVM- und 99 Native-Tests bestanden. Unveränderte Dependencies
und Systembibliotheken. Externer Java-21- und Native-Verbraucher,
Dokumentationsbeispiel, GDAL-/cjpeg-Fälle, Mosaik und SWISSIMAGE
erneut bestanden. Gleiche Farbabweichungen und Grössen wie oben.
Vollständige GDAL-Referenzabnahme gemäss Entwicklung, Dokumentations-
und Diff-Prüfungen auch nach der Korrektur bestanden.

Erneuter unabhängiger Review von `d81ffb24` ohne offene Befunde.
Beide CLIs meldeten auch die richtige Nummer eines späteren defekten
Blocks. Das bestehende Ziel blieb unverändert. Anschliessender
Vereinfachungsreview desselben Baums ohne Beanstandungen. Encoder und
Decoder teilen Transformation und Huffman-Tabellenaufbau. Der Writer
verwendet für die verlustfreien Zwischenstufen denselben Kachelpfad.
R9 lokal auf macOS ARM64 abgenommen.

## JPEG mit GDAL auf SWISSIMAGE vergleichen (20.12.2026)

Messung auf `codex/jpeg-swissimage-gdal` ab `ec76374`, anfangs sauberer
Index und Arbeitsbaum. Wie viel Zeit und Speicher kostet der Export
derselben RGB-Werte bei vergleichbarer Grösse und Bildqualität?
Die R9-Produkte blieben unverändert. Apple M5, zehn Kerne, 24 GiB RAM,
macOS 27.0.1 ARM64, Temurin 21.0.10, GraalVM Native Image 25.0.4.1.1
und GDAL 3.13.3 aus QGIS.

### Eingabe und Messverfahren

Vollständige [SWISSIMAGE-Kachel aus R9](#swissimage) mit
`curl --retry 2 -fsSL "$url" -o swiss.tif` geladen. 63’480’193 Bytes,
SHA-256 laut `shasum -a 256 swiss.tif`
`b9fe018a8d5b581859cac8b206ca3382674e2ad4e5cd8eeaa9e179b39cdac2b8`.
Laut `gdalinfo swiss.tif` bereits JPEG 95. Vorab einmal dekodiert,
damit weder Eingangsdecoder noch Kopieren vorhandener JPEG-Blöcke den
Vergleich bestimmen. 10’000 × 10’000 Pixel, UInt8 RGB, 10 cm, EPSG:2056,
PixelIsArea, ohne NoData oder Alpha. Alle Befehle im temporären
Messverzeichnis. `RASTER` bezeichnet das installierte JVM-Skript oder
das Native Binary aus R9. Jeweils neuer Zielpfad bzw. vorher gelöscht.

```sh
export GDAL_NUM_THREADS=1 GDAL_PAM_ENABLED=NO
gdal_translate -q -co COMPRESS=NONE -co TILED=YES -co BLOCKXSIZE=256 \
  -co BLOCKYSIZE=256 -co INTERLEAVE=PIXEL swiss.tif rgb.tif
"$RASTER" translate rgb.tif out.tif --compression jpeg --jpeg-quality 85 --tile 256,256
gdal_translate -q -of GTiff rgb.tif out.tif -co COMPRESS=JPEG -co TILED=YES \
  -co BLOCKXSIZE=256 -co BLOCKYSIZE=256 -co INTERLEAVE=PIXEL \
  -co PHOTOMETRIC=YCBCR -co JPEG_QUALITY=85
"$RASTER" translate rgb.tif out.tif --compression jpeg --jpeg-quality 85 \
  --tile 256,256 --cog --overview nearest
gdal_translate -q -of COG rgb.tif out.tif -co COMPRESS=JPEG -co BLOCKSIZE=256 \
  -co OVERVIEW_COUNT=6 -co RESAMPLING=NEAREST -co QUALITY=85 -co OVERVIEW_QUALITY=85
```

Ein Writer-Worker, YCbCr 4:2:0, lokaler warmer Dateicache. Ein Vorlauf
pro Fall, dann sieben frische Prozesse in rotierender Reihenfolge ohne
parallele Tests oder Builds. `/usr/bin/python3 run.py prep` und
`/usr/bin/python3 run.py timed` erfassten mit `monotonic_ns` um
`/usr/bin/time -l` den gesamten Export vom Prozessstart bis zum Ende,
inklusive Lesen, Kodieren, temporärer Dateien und fertiger Ausgabe.
Kein isolierter Codec-Test. COG umfasst sechs Nearest-Stufen. Raster
Java liest die Quelle dafür zweimal und speichert Zwischenstufen mit
DEFLATE. Die letzten beiden Stufen messen bei Raster Java 313 und 157,
bei GDAL 312 und 156 Pixel je Seite.

`gdalpython check.py` prüfte die unkomprimierte Eingabe pixelgenau
gegen die Quelle. Für die Exporte vor und nach der Zeitmessung Grid,
CRS, Bandreihenfolge, Sample-Typ, NoData, Maskenflags, Blockgrösse
und JPEG-Sampling im ersten Block jeder Stufe geprüft. COG-Validator
mit `full_check=True` ohne Befund. Alle Overviews mit GDAL gelesen,
Masken vollständig gültig. Bei Q85 waren die JVM- und Native-Dateien
je Format bytegleich. Die dekodierten COG-Hauptbilder entsprachen
jeweils dem normalen GeoTIFF desselben Encoders.

### Export mit Qualität 85

Median und Spannweite der Wandzeit, Durchsatz bezogen auf das Hauptbild,
Median und Maximum der Prozessspitzen im residenten Speicher (RSS).
Standardwerte für Heap und Cache, ausser bei «klein». Dort
`JAVA_OPTS=-Xmx32m` bzw. Native-Option `-Xmx32m` und `GDAL_CACHEMAX=16`.
Heap und GDAL-Blockcache begrenzen unterschiedliche Speicherbereiche.

| Format und CLI | Median s | Min.–Max. s | MPixel/s | RSS MiB | Bytes |
|---|---:|---:|---:|---:|---:|
| TIFF GDAL | 0,773 | 0,764–0,783 | 129,4 | 346,7/346,8 | 27’457’948 |
| TIFF JVM | 2,347 | 2,332–2,383 | 42,6 | 304,0/306,6 | 27’801’235 |
| TIFF Native | 2,700 | 2,693–2,722 | 37,0 | 59,9/59,9 | 27’801’235 |
| TIFF GDAL klein | 0,756 | 0,742–0,785 | 132,3 | 58,5/58,9 | 27’457’948 |
| TIFF JVM klein | 2,341 | 2,325–2,354 | 42,7 | 92,6/99,4 | 27’801’235 |
| TIFF Native klein | 2,701 | 2,685–2,714 | 37,0 | 17,3/17,3 | 27’801’235 |
| TIFF GDAL Modus 3 | 0,433 | 0,427–0,445 | 231,0 | 346,5/346,6 | 27’860’310 |
| COG GDAL | 1,646 | 1,608–1,679 | 60,7 | 472,0/472,5 | 39’622’878 |
| COG JVM | 6,027 | 6,007–6,170 | 16,6 | 309,4/312,8 | 40’109’288 |
| COG Native | 6,565 | 6,512–6,657 | 15,2 | 61,5/61,5 | 40’109’288 |

Für GeoTIFF braucht die JVM das 3,04-Fache der GDAL-Zeit, Native
das 3,49-Fache. Bei COG sind es 3,66 und 3,99. Der Speichervergleich
hängt stark von den Einstellungen ab. Mit 16 MiB Blockcache sinkt
GDAL beim GeoTIFF auf das RSS-Niveau von Native mit Standardheap.
Mit 32 MiB Heap fällt Native nochmals deutlich darunter.

GDAL verwendet bei diesem GeoTIFF standardmässig Tabellenmodus 1.
Mit zusätzlichem `-co JPEGTABLESMODE=3` teilt es wie Raster Java
auch die Huffman-Tabellen zwischen Tiles. Die GDAL-Pixel bleiben
identisch. Die GDAL-Datei wächst um 402’362 Bytes, die Zeit sinkt
von 0,773 auf 0,433 s. Raster Java ist gegenüber GDAL im Standardmodus
1,25 % grösser, gegenüber Modus 3 um 0,21 % kleiner.

### Wiederholter Export im selben Prozess

Dasselbe normale GeoTIFF mit kleinem Speicherprofil je achtmal in
einem Prozess geschrieben. Drei Vorläufe, fünf Messwerte. Pro Export
Quelle neu öffnen, schreiben und schliessen. Externes Java-Programm
mit `javac -cp "$LIB/*" Warm.java`, `LIB` ist das installierte
lib-Verzeichnis. `/usr/bin/time -l java -Xmx32m -Xlog:gc+heap=debug:file=gc.log -cp ".:$LIB/*" Warm`
verwendete `RasterReader.open` und `RasterWriter.write`.
`GDAL_CACHEMAX=16 /usr/bin/time -l python3.12 warm.py` verwendete
`gdal.Open` und `gdal.Translate` aus QGIS mit denselben Erstellungsoptionen.
`cmp` bestätigte beide letzten Exporte gegen die jeweilige CLI-Datei.

| API | Median s | Min.–Max. s | MPixel/s | Peak RSS gesamter Prozess MiB |
|---|---:|---:|---:|---:|
| GDAL inkl. Python | 0,723 | 0,716–0,737 | 138,3 | 85,3 |
| Java 21 | 2,217 | 2,213–2,225 | 45,1 | 102,6 |

Grösster im GC-Log beobachteter belegter Heap 27,1 MiB.
Auch im warmen Prozess bleibt der Zeitfaktor bei rund drei.

### Zusätzlicher Verlust gegenüber dem dekodierten Orthofoto

Für Qualität 65 und 95 die beiden normalen TIFF-Befehle einmal
mit entsprechendem Qualitätswert ausgeführt (Native und GDAL).
`gdalpython quality.py` dekodierte alle Hauptbilder mit GDAL.
Mittlerer absoluter Fehler (MAE), 99. Perzentil und Maximum über
300 Millionen absolute RGB-Kanalfehler von 0 bis 255. PSNR aus
dem gemeinsamen mittleren Quadratfehler mit Spitzenwert 255.
SSIM hier als Mittel über 1’562’500 nicht überlappende 8 × 8-Blöcke
der Helligkeit (0,299 R + 0,587 G + 0,114 B), Populationsvarianzen,
C1 = 2,55² und C2 = 7,65². Höher ist besser bei PSNR und SSIM.

| Qualität | Encoder | Bytes | MAE | P99 | Max. | PSNR dB | SSIM |
|---|---|---:|---:|---:|---:|---:|---:|
| 65 | GDAL | 15’619’333 | 5,102 | 19 | 91 | 31,692 | 0,87155 |
| 65 | Raster Java | 15’929’235 | 5,103 | 19 | 93 | 31,689 | 0,87135 |
| 85 | GDAL | 27’457’948 | 3,778 | 13 | 62 | 34,370 | 0,92910 |
| 85 | Raster Java | 27’801’235 | 3,776 | 13 | 68 | 34,373 | 0,92907 |
| 95 | GDAL | 52’463’515 | 0,678 | 4 | 33 | 46,361 | 0,99966 |
| 95 | Raster Java | 53’770’369 | 0,723 | 4 | 34 | 46,131 | 0,99947 |

Bei Q85 liegt die mittlere absolute Differenz **zwischen** den beiden
Exporten bei 0,508 Kanalstufen. 99 % der Kanalwerte weichen um höchstens
drei Stufen voneinander ab, im Maximum um 26. Die Bildqualität ist
nach diesen Massen nahezu gleich. Bei Q95 hat GDAL einen kleinen
Vorsprung. Die hohen Werte bei Q95 gelten für die erneute Kompression
einer bereits in dieser Qualität gelieferten Kachel.

Beim ersten Abgleich fehlte GDALs abgeleitete Angabe `JPEG_QUALITY`
in der Raster-Java-Ausgabe für Q65. Der direkte Vergleich beider
Quantisierungstabellen zeigte für Q85 und Q95 identische Einträge.
Bei Q65 weicht einer von 128 Werten ab (Helligkeit, Index 35 in
Zeilenfolge ab null, 41 statt 39). Deshalb vergleicht die Tabelle
nominal gleiche Stufen. Keine Produktkorrektur im Messauftrag.

Für diese eine Kachel ist die Laufzeit der grösste Abstand zu
GDAL. Vor einer Optimierung die Farbtransformation, DCT und
Entropiekodierung getrennt profilieren. Die COG-Zusatzzeit umfasst
auch den Pyramidenaufbau. Keine Aussage über andere Motive, Plattformen,
parallele Exporte oder das Lesen komprimierter Quellen.

Unabhängiger Review von `e6305823` ohne Befunde. CLI- und API-Reihen
nachgerechnet und die Q85-Kanalfehler unabhängig mit GDAL bestätigt.
Anschliessender Vereinfachungsreview desselben Stands ohne Befund.
Messprogramme ausserhalb des Projekts, temporäre Raster entfernt.
`python3 /tmp/r7-mosaic/docs.py`, `git diff --check` und
`git diff --cached --check` bestanden. Reines Performance-Experiment
mit den bestehenden R9-Binaries, kein Neubau oder Produktänderung.

## R9.1 – JPEG-Export auf der JVM (20.12.2026)

`codex/r91-jpeg-jvm` ab `a393aeb` mit sauberem Index und Arbeitsbaum.
Installierte R9-Distribution vor dem Build in ein temporäres
Messverzeichnis kopiert. Nur JVM gemäss Auftrag, keine Native-Abnahme
oder Änderungen an Verbraucherprojekten.

### Profil und Quellen

- R9 mit `java -Xmx32m -XX:StartFlightRecording=filename=tif.jfr,settings=profile -cp 'old/lib/*' ch.so.agi.raster.RasterCli translate rgb.tif old-tif.tif --compression jpeg`
  und entsprechend mit `--cog`. Bei `jfr print --events jdk.ExecutionSample --stack-depth 1`
  entfielen im ersten Lauf 113 Stichproben auf `JpegEncoder.put` und
  48 auf die Matrixmultiplikation `Jpeg.pass`. Stichproben liefern
  Hinweise auf häufig ausgeführten Code, keine exakten Zeitanteile.
- `otool -arch arm64 -L` auf GDAL und libtiff aus QGIS zeigt die Bindung
  an libjpeg. `strings` identifiziert libjpeg-turbo 3.2.0.
  [ARM64-Neon](https://libjpeg-turbo.org/About/SIMDCoverage) beschleunigt
  u. a. Farbkonvertierung, Unterabtastung, ganzzahlige DCT und
  Quantisierung. Den Effekt mit
  [JSIMD_FORCENONE=1](https://github.com/libjpeg-turbo/libjpeg-turbo/blob/main/simd/README.md)
  separat gemessen.
- [GDAL GTiff](https://gdal.org/en/stable/drivers/raster/gtiff.html)
  und [libtiff](https://github.com/OSGeo/gdal/blob/master/frmts/gtiff/libtiff/tif_jpeg.c)
  unterscheiden optimierte Huffman-Tabellen pro Tile (Modus 1) und
  gemeinsame Standardtabellen (Modus 3). Der
  [Vergleich der Helligkeitstabelle](https://github.com/libjpeg-turbo/libjpeg-turbo/blob/main/src/jcparam.c)
  erklärt den R9-Befund bei Q65. Basiswert bei Index 35 von 58 auf 56
  korrigiert.
- Aus der [1BRC-Lösung von Würthinger und Mitautoren](https://github.com/gunnarmorling/1brc/blob/main/src/main/java/dev/morling/onebrc/CalculateAverage_thomaswue.java)
  sind unabhängige Arbeitspakete und die Suche per Bitmaske nützlich.
  Im JPEG-Encoder repräsentiert ein `long` die Positionen der nach
  Quantisierung verbleibenden AC-Koeffizienten. `numberOfTrailingZeros`
  überspringt ganze Nullfolgen. Kein fremder Quellcode übernommen,
  keine neuen Bibliotheken, kein zusätzlicher Unsafe-Zugriff.

### Umsetzung

- RGB-Differenzen zum Grünkanal in Festkomma umrechnen. Beim Mitteln
  von 2×2-Farbgruppen die Rundung bei Gleichstand abwechseln. DCT-II
  aus symmetrischen Summen und Differenzen der acht Eingaben berechnen.
  Gewichte aus der Kosinusdefinition mit 13 Nachkommabits. Nach den
  Zeilen bleiben zwei Nachkommabits, nach den Spalten übernimmt die
  Quantisierung den Faktor acht. Der Decoder behält seine bisherige
  inverse Transformation.
- Huffman-Code und Zusatzbits gemeinsam anhängen, in Gruppen von
  32 Bit ausgeben und nach jedem 0xff ein Nullbyte einfügen.
  Vorversuche mit `javac` gegen die installierten R9-JARs und
  `java -Xmx32m … Warm` auf der ganzen Kachel. Die Variante mit
  direktem Maskenaufbau in Array-Reihenfolge und RGB-Differenzen
  erreichte rund 0,82 s warm. Ein zusätzlicher Worttest auf 0xff
  entfiel. Alle drei Varianten produzierten bytegleiche Q85-Dateien.
- Der bestehende Writer für Mosaike begrenzt die gleichzeitig aktiven
  Tiles und schreibt ihre Daten in Reihenfolge. Er steht nun auch
  `RasterWriter.write(target, source, options, workers)` und
  `translate --threads N` zur Verfügung. Standard bleibt ein Worker.
  Der gemeinsame CLI-Parser verarbeitet Worker und Mosaik-NoData
  zusammen mit den Schreiboptionen. Callbacks bleiben seriell.
- JPEG-COGs legen die verlustfreien Zwischenstufen unkomprimiert an.
  Das vermeidet DEFLATE und zweimaliges Dekomprimieren der meisten
  Stufen. Die fertige Datei enthält weiterhin nur JPEG-Bilder.

### Vergleich auf SWISSIMAGE

Gleiche [Kachel, Hardware, JVM, GDAL und Befehle wie beim R9-Vergleich](#eingabe-und-messverfahren).
Download und SHA-256 erneut bestätigt. Identische unkomprimierte Eingabe,
256×256, YCbCr 4:2:0, Q85. `python3 bench.py prep`, `gdalpython check91.py`,
`python3 bench.py timed`, erneuter GDAL-Abgleich. Warmer Dateicache,
ein Vorlauf je Fall und sieben neue CLI-Prozesse je Variante in
rotierender Reihenfolge ohne parallele Builds, Tests oder Benchmarks.
Median und Spannweite der Wandzeit, Durchsatz im Hauptbild, Median
und Maximum des Spitzen-RSS laut `/usr/bin/time -l`. «Klein» setzt
`-Xmx32m` bzw. `GDAL_CACHEMAX=16`, sonst Standardheap und -cache.
M3 verwendet `-co JPEGTABLESMODE=3`.

| Export | Median s | Min.–Max. s | MPixel/s | RSS MiB | Datei MiB |
|---|---:|---:|---:|---:|---:|
| TIFF R9 | 2,338 | 2,328–2,377 | 42,8 | 306,6/308,1 | 26,51 |
| TIFF R9.1 ×1 | 1,027 | 1,010–1,049 | 97,4 | 309,1/311,0 | 26,57 |
| TIFF R9.1 ×4 | 0,514 | 0,499–0,522 | 194,6 | 307,6/311,0 | 26,57 |
| TIFF GDAL | 0,779 | 0,770–0,790 | 128,3 | 346,7/346,9 | 26,19 |
| TIFF GDAL ×4 | 0,277 | 0,262–0,287 | 360,7 | 352,5/352,9 | 26,19 |
| TIFF R9 klein | 2,334 | 2,321–2,372 | 42,8 | 96,8/98,8 | 26,51 |
| TIFF R9.1 ×1 klein | 0,974 | 0,962–0,997 | 102,6 | 100,9/103,7 | 26,57 |
| TIFF R9.1 ×4 klein | 0,504 | 0,490–0,666 | 198,4 | 100,1/104,0 | 26,57 |
| TIFF GDAL klein | 0,755 | 0,751–0,776 | 132,5 | 58,6/58,8 | 26,19 |
| TIFF GDAL M3 | 0,430 | 0,429–0,467 | 232,5 | 346,5/346,7 | 26,57 |
| TIFF GDAL M3 ohne SIMD | 0,669 | 0,666–0,712 | 149,4 | 346,7/346,8 | 26,57 |
| COG R9 | 6,024 | 5,998–6,143 | 16,6 | 311,5/312,4 | 38,25 |
| COG R9.1 ×1 | 1,697 | 1,688–1,707 | 58,9 | 299,1/299,8 | 38,34 |
| COG R9.1 ×4 | 0,988 | 0,974–0,997 | 101,2 | 303,3/304,3 | 38,34 |
| COG GDAL | 1,630 | 1,624–1,704 | 61,3 | 471,9/485,5 | 37,79 |
| COG GDAL ×4 | 0,679 | 0,646–0,702 | 147,2 | 535,5/543,8 | 37,79 |

Ein Worker beschleunigt den Export gegenüber R9 um den Faktor 2,28
beim GeoTIFF und 3,55 beim COG. Gegenüber GDAL im Standardmodus
braucht R9.1 seriell 32 % bzw. 4 % mehr Zeit. Für den Vergleich mit
gleichen Tabellen ist GDAL M3 massgeblich. Hier braucht die JVM mit
einem Worker noch das 2,39-Fache der Zeit. Mit deaktiviertem SIMD
steigt die GDAL-Zeit von 0,430 auf 0,669 s bei bytegleicher Ausgabe.
Vier Java-Worker sind schneller als GDAL mit einem Thread im Standardmodus, bleiben beim GeoTIFF
aber hinter dem schnelleren M3 zurück. Der Speicherbedarf der JVM
sinkt bei begrenztem Heap deutlich, liegt dann aber über dem von
GDAL mit kleinem Blockcache. Die beiden Grenzen betreffen
unterschiedliche Speicherbereiche.

Die beiden GDAL-×4-Zeilen stammen aus einer ergänzenden Reihe mit
`python3 four.py` und `GDAL_NUM_THREADS=4` (ein Vorlauf, sieben
Messungen je Format, abwechselnd). `CPL_DEBUG=GTiff` meldet hier
bis zu vier Threads und das Warten auf Kompressionsjobs, passend zum
[GDAL-Writer](https://github.com/OSGeo/gdal/blob/master/frmts/gtiff/gtiffdataset_write.cpp).
Bei vier angeforderten Threads benötigt R9.1 das 1,85-Fache der
GDAL-Zeit beim GeoTIFF und das 1,45-Fache beim COG. Die GDAL-Dateien
im Vorlauf waren mit denen des Ein-Thread-Laufs bytegleich.
`gdalpython compare.py` bestätigte die Pixel aller Stufen auch nach
der Messung.

In einem separaten Lauf erfasste `python3 space.py` alle 5 ms die
Summe der logischen Längen der temporären Overview-Dateien im
Zielverzeichnis. Maximum 79,2 MiB für R9, 101,1 MiB für R9.1 mit
einem und vier Workern, jeweils zusätzlich zur entstehenden Ausgabe.
Nach Abschluss blieben keine temporären TIFFs zurück. Die beiden
kleinsten COG-Stufen sind wie bei R9 pro Achse ein Pixel grösser
als bei GDAL.

### Warme API

[API-Messung aus R9](#wiederholter-export-im-selben-prozess)
mit denselben Befehlen und Grenzen wiederholt. Drei Vorläufe,
danach fünf GeoTIFF-Exporte je Prozess. `Parallel.java` verwendet
die neue Überladung mit vier Workern. RSS umfasst den gesamten
Prozess, bei GDAL inklusive Python. Heap ist der grösste im GC-Log
beobachtete belegte Wert. `cmp` bestätigte die jeweils letzte Ausgabe
gegen die zugehörige CLI.

| API | Median s | Min.–Max. s | MPixel/s | Peak RSS MiB | Heap MiB |
|---|---:|---:|---:|---:|---:|
| R9 | 2,220 | 2,212–2,235 | 45,0 | 99,4 | 26,9 |
| R9.1 ×1 | 0,824 | 0,822–0,825 | 121,4 | 108,7 | 27,1 |
| R9.1 ×4 | 0,363 | 0,353–0,395 | 275,8 | 105,7 | 27,3 |
| GDAL | 0,717 | 0,711–0,735 | 139,6 | 85,6 | – |

### Qualität und Dateigrösse

`gdalpython quality91.py` verwendete dieselben
[Fehlermasse und dieselbe dekodierte JPEG-95-Referenz](#zusätzlicher-verlust-gegenüber-dem-dekodierten-orthofoto)
wie beim R9-Vergleich. Hauptbild, 300 Millionen RGB-Kanalwerte.
Q65 und Q95 einmalig für Grösse und Qualität gemessen. Mittlere
Abweichung und PSNR beziehen sich auf die Eingabe, die letzten
beiden Spalten auf den direkten Vergleich der Exporte.

| Q | Bytes R9.1 / GDAL | MAE R9.1 / GDAL | PSNR dB R9.1 / GDAL | MAE direkt | Max. direkt |
|---|---:|---:|---:|---:|---:|
| 65 | 15’970’784 / 15’619’333 | 5,102 / 5,102 | 31,692 / 31,692 | 0,00466 | 11 |
| 85 | 27’860’499 / 27’457’948 | 3,778 / 3,778 | 34,370 / 34,370 | 0,00302 | 12 |
| 95 | 53’882’806 / 52’463’515 | 0,678 / 0,678 | 46,361 / 46,361 | 0,00119 | 6 |

Quantisierungstabellen für alle drei Stufen identisch. Bei Q85
SSIM 0,92910 bei beiden, P99 je 13, Maximum je 62 gegenüber der
Eingabe. Raster Java schreibt 1,47 % mehr Bytes als GDAL im
Standardmodus und 189 Bytes mehr als im Modus 3. R9.1 erzeugt
etwas grössere Dateien als R9, nähert sich aber bei Q95 dem besseren
PSNR von GDAL an. Die Werte gelten für diese Kachel und Plattform.

### Prüfung

- `./gradlew test --tests '*JpegTest' --tests '*Mosaic*' installDist`,
  danach `./gradlew clean check` und
  `./gradlew installDist javadoc dependencies --configuration runtimeClasspath`
  mit GraalVM JDK 25.0.4.1.1, lokalem CRS-Java-Snapshot und
  Aircompressor 2.0.3. Bestehender Unsafe-Hinweis von Aircompressor.
  100 JVM-Tests bestanden, darunter starke Helligkeitssprünge,
  Schachbrett, Rand-Tiles, parallele COGs, ungültige Workerzahl,
  Eingabeschutz und Erhalt der Zieldatei bei Lesefehlern.
- Nach Vereinfachung des CLI-Parsers Build und vollständige
  [GDAL-Referenzabnahme](entwicklung.md#referenzabnahme) mit
  `gdalpython src/test/reference/verify.py`, Java-21-JAR und installierter
  JVM-CLI wiederholt. JPEG-Fälle mit HTTP, Classic TIFF, BigTIFF, COG,
  Tabellenmodi, Farbtoleranzen und jedem Overview. GDAL erkennt die
  angeforderten Stufen 35, 65 und 95. Kein Linux-CI-Lauf.
- Auf SWISSIMAGE vor und nach den Messungen Grid, CRS, RGB,
  Sample-Typ, NoData, Masken, Tile-Grösse, Sampling und COG-Struktur
  geprüft. Alle Overviews gelesen. Ausgaben mit einem und vier Workern
  bytegleich, identische dekodierte Hauptbilder bei TIFF und COG
  je Encoder. `javac` und `java` mit dem installierten Klassenpfad auf
  Java 21 sowie der README-Befehl mit `--threads 4` lieferten dieselbe
  COG-Datei.
- `gdalpython edges.py` prüfte parallele COGs mit 1×65, 65×1 und
  319×257 Pixeln einschliesslich Zufallsfarben und harter Kontraste.
  Gegen GDAL-Exporte der direkt reduzierten Stufen bei Q65 höchstens
  20 und bei Q100 höchstens drei Kanalstufen Unterschied. Q1 ist
  ein Sonderfall. GDAL warnte beim Schreiben und erzeugte SOF1 mit
  16-Bit-Quantisierungstabellen, Raster Java bleibt bei SOF0 mit
  8-Bit-Tabellen. Daher bis zu 210 Stufen Abweichung. Für denselben
  Baseline-Modus bestätigte `gdalpython base.py` mit
  `cjpeg -quality 1 -baseline` und gleicher Randauffüllung alle
  245’949 Kanalwerte des 319×257-Hauptbilds exakt.

### Abschluss

Unabhängiger Review von `b19a05a8` ohne relevante Befunde. Zusätzlich
BigTIFF-COGs aus getrennten LZW-Bändern mit vier Ausgabecodecs
geprüft. Anschliessender Vereinfachungsreview des gleichen Prüfbaums
ohne Beanstandungen. Die Writer-Überladung benutzt die vorhandenen
Encoder und den geordneten Schreibpfad, der CLI-Parser vermeidet eine
zweite Optionsliste. Beim Abschluss die Rundung des GeoTIFF-Zeitfaktors
bei vier Workern auf Basis der ungerundeten Mediane berichtigt.
UTF-8, lokale Links, Anker, Skill-Verweise und Frontmatter mit
`python3 /tmp/r7-mosaic/docs.py` sowie beide Diff-Prüfungen bestanden.
R9.1 auf der JVM unter macOS ARM64 abgenommen.

## Parallelität und Speicher nach R9.1 auf der JVM (20.12.2026)

Performance-Experiment ab `1d8a751` mit sauberem Index und Arbeitsbaum,
Branch `codex/parallel-memory-jvm`. Keine Produktänderung. Hypothesen
waren ungleiche Arbeit pro Worker, Allokationen pro Window und Wartezeit
beim Schreiben in Tile-Reihenfolge. Nur JVM, kein AOT oder Native.

### Aufbau und Daten

- Apple M5, 4 + 6 Kerne, 24 GiB, macOS 27.0.1 ARM64. GraalVM 25
  und lokaler Maven-Snapshot für `./gradlew test --tests '*RasterReaderTest' --tests '*MosaicTest' --tests '*RasterWriterTest' installDist`.
  60 Tests bestanden. Externe Aufrufer mit `javac -cp "$LIB/*"` gegen die
  installierten JARs, Temurin 21.0.10. GDAL 3.13.3 aus QGIS mit Python.
- In `/tmp/parmem.fHUAD2py` mit `xargs -P4 -n1 curl -fsSL --retry 2 -O </tmp/r74/urls`
  und `python3 sha.py` dieselben 16 [swissALTI3D-Kacheln](#swissalti3d--vergleich-mit-gdal-19122026)
  wie bei R7.5 geladen. Alle STAC-Prüfsummen bestätigt, 254’686’007 Bytes.
  `zsh prep` erzeugte aus den LZW-Originalen die ZSTD-Mosaike wie im
  [Decoder-Versuch](#daten-und-vergleich). J1 und J3 aus der Java-CLI
  mit Stufe 1 und 3, G1 aus GDAL mit Stufe 1. Float32, 8000 × 8000,
  0,5 m, Predictor 3, 256 × 256 Tiles ohne Overviews. J1 nutzt den
  Stream, J3 und G1 den direkten Array-Decoder.
- `gdalpython verify.py j1.tif j3.tif g1.tif base.tif gd.tif` bestätigte
  alle Rohwerte und Masken über ein VRT gegen die Originale, ebenso
  Grid, EPSG:2056, PixelIsArea, NoData −9999, Meter und Bandattribute.
  Die beiden letzten Dateien dienen als unkomprimierte Referenzen.
- Warmer Dateicache. Pro Zeitreihe und Variante ein geprüfter Vorlauf, dann
  drei neue Prozesse mit je sechs Aufrufen in gemischter Reihenfolge.
  Erster Aufruf kalt, zwei weitere zum Aufwärmen, letzte drei warm.
  Median und Min.–Max. aus drei kalten und neun warmen Zeiten in ms
  mit `System.nanoTime` bzw. `perf_counter_ns` von Öffnen bis Schliessen,
  einschliesslich Start und Ende der Worker, ohne Prozessstart. MPixel/s
  warm. RSS aus `os.wait4` als Median/Maximum der Prozessspitzen in MiB
  über alle sechs Aufrufe, bei GDAL inklusive Python. `-Xmx32m` und
  `GDAL_CACHEMAX=16` begrenzen unterschiedliche Speicherbereiche.
  Keine gleichzeitigen Builds, Tests oder Benchmarks.

### Skalierung beim Lesen

`python3 bench.py scale` mit `Run` und `gd.py`. Wie bei R7.5 pro Worker
ein Reader, zusammen 32 Tile-Zeilen, Grenze vor Worker j bei
`floor(32*j/Workerzahl)`. Je 1024 Aufrufe `readBands` bzw. `ReadRaster`
mit beschnittenem Rand, GDAL intern je ein Thread. Vorläufe für jedes
Window per Positionsschreiben und `cmp -s` vollständig mit den Rohbits
aus dem VRT verglichen. In jedem Zeitlauf die Summe der ersten
Rohwerte aller Windows geprüft. Für die Zeittabellen `python3 stats.py table`
mit der jeweiligen Messreihe verwendet, für die Allokationen
`python3 summary.py alloc`.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| G1 | 4 | GDAL | 76 | 76–76 | 75 | 73–77 | 851 | 82,1/82,2 |
| G1 | 4 | JVM | 319 | 255–322 | 84 | 81–91 | 758 | 99,5/100,2 |
| J1 | 1 | GDAL | 244 | 243–244 | 241 | 241–243 | 265 | 72,9/72,9 |
| J1 | 1 | JVM | 422 | 399–431 | 241 | 240–248 | 265 | 88,6/89,8 |
| J1 | 4 | GDAL | 75 | 74–75 | 73 | 71–75 | 878 | 79,3/79,6 |
| J1 | 4 | JVM | 325 | 275–329 | 95 | 87–107 | 672 | 101,3/103,6 |
| J1 | 8 | GDAL | 50 | 49–51 | 48 | 46–51 | 1335 | 83,5/83,9 |
| J1 | 8 | JVM | 376 | 345–399 | 121 | 117–128 | 529 | 103,4/103,8 |
| J3 | 1 | GDAL | 282 | 281–291 | 280 | 279–287 | 229 | 72,5/73,1 |
| J3 | 1 | JVM | 492 | 467–494 | 270 | 256–276 | 237 | 95,2/96,4 |
| J3 | 2 | GDAL | 156 | 152–159 | 150 | 148–151 | 426 | 74,0/74,0 |
| J3 | 2 | JVM | 438 | 426–483 | 141 | 138–145 | 455 | 129,5/129,8 |
| J3 | 4 | GDAL | 86 | 85–86 | 84 | 82–94 | 758 | 78,0/82,1 |
| J3 | 4 | JVM | 431 | 414–443 | 87 | 85–98 | 733 | 101,7/102,6 |
| J3 | 6 | GDAL | 71 | 70–72 | 68 | 65–73 | 936 | 80,8/80,9 |
| J3 | 6 | JVM | 379 | 353–385 | 80 | 75–87 | 800 | 100,6/101,1 |
| J3 | 8 | GDAL | 57 | 56–59 | 56 | 54–64 | 1144 | 85,3/85,7 |
| J3 | 8 | JVM | 409 | 405–442 | 74 | 71–80 | 868 | 102,6/102,8 |
| J3 | 10 | GDAL | 57 | 54–59 | 52 | 50–64 | 1236 | 89,7/90,1 |
| J3 | 10 | JVM | 405 | 383–445 | 88 | 82–93 | 724 | 103,6/104,3 |

Bei J3 fiel die warme JVM-Zeit von 270 auf 74 ms mit acht Workern,
stieg mit zehn aber auf 88 ms. Bei J1 waren acht Worker bereits
langsamer als vier. GDAL skalierte in beiden Fällen weiter. Die
J3-Prozessspitze mit zwei Java-Workern schwankte zwischen 100,8 und
129,8 MiB. Die Ursache dieser Streuung ist offen.

### Aufgabenverteilung und Puffer

`zsh compile` und `python3 more.py tune`. D verteilt über einen gemeinsamen
Zähler je acht aufeinanderfolgende Tiles an den nächsten freien Worker.
P verwendet in einer temporären Reader-Kopie für alle vollen Tiles
desselben Workers einen einzigen `RasterSamples`-Puffer wieder. Die 63
Randfenster behalten frische Arrays. S ergänzt `-XX:+UseSerialGC`.
«Gemeinsam» teilt einen Reader zwischen den vier Java-Workern.
Das öffentliche `readBands` liefert weiterhin ein frisches Ergebnis.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| J1 | 4 | D | 328 | 251–334 | 100 | 93–104 | 643 | 100,9/101,3 |
| J1 | 4 | D+P | 342 | 298–364 | 95 | 90–101 | 671 | 101,4/108,6 |
| J1 | 4 | D+P+S | 341 | 242–348 | 89 | 84–91 | 715 | 97,7/98,4 |
| J1 | 4 | S | 341 | 256–351 | 102 | 97–107 | 626 | 96,1/102,9 |
| J1 | 4 | P | 345 | 305–400 | 96 | 86–102 | 669 | 108,9/115,8 |
| J1 | 8 | D | 341 | 320–402 | 129 | 119–132 | 494 | 100,9/106,8 |
| J1 | 8 | D+P | 339 | 287–351 | 83 | 75–88 | 773 | 106,0/106,5 |
| J1 | 8 | D+P+S | 343 | 318–349 | 82 | 75–87 | 778 | 100,0/101,9 |
| J1 | 8 | S | 342 | 338–372 | 102 | 101–106 | 626 | 98,1/98,6 |
| J1 | 8 | P | 342 | 324–368 | 83 | 75–94 | 773 | 104,2/105,6 |
| J3 | 4 | D | 366 | 339–396 | 96 | 93–99 | 670 | 93,8/96,3 |
| J3 | 4 | D+P | 349 | 344–417 | 91 | 88–94 | 705 | 101,2/101,9 |
| J3 | 4 | D+P+S | 388 | 321–399 | 88 | 81–95 | 725 | 92,1/98,8 |
| J3 | 4 | GDAL D | 91 | 88–91 | 93 | 89–94 | 691 | 79,8/81,4 |
| J3 | 4 | S | 377 | 334–390 | 96 | 95–98 | 670 | 90,8/95,6 |
| J3 | 4 | P | 410 | 330–470 | 95 | 92–102 | 675 | 97,2/102,7 |
| J3 | 4 | Gemeinsam | 483 | 372–508 | 103 | 99–116 | 622 | 102,0/108,3 |
| J3 | 8 | D | 402 | 355–477 | 77 | 76–82 | 828 | 100,4/101,7 |
| J3 | 8 | D+P | 424 | 390–456 | 63 | 61–65 | 1023 | 102,4/103,2 |
| J3 | 8 | D+P+S | 361 | 345–462 | 59 | 57–61 | 1085 | 95,5/99,1 |
| J3 | 8 | GDAL D | 56 | 56–57 | 56 | 55–57 | 1142 | 82,7/83,0 |
| J3 | 8 | S | 364 | 336–497 | 73 | 70–75 | 878 | 94,8/98,4 |
| J3 | 8 | P | 362 | 341–377 | 66 | 63–83 | 964 | 98,4/98,4 |

Acht Worker bei J1 profitierten vor allem vom Zielpuffer. D alleine
brauchte warm 129 ms, P 83 ms, D+P ebenfalls 83 ms. Bei J3 erreichte
D+P+S mit acht Workern 59 ms statt 74 ms im Produkt und 56 ms bei
GDAL. Mit vier Workern waren die Abstände zwischen den Java-Varianten
vielfach innerhalb der Streuung. Beim Teilen eines Readers ist nur
ein freies ZSTD-Pufferpaar für die nächste Ausleihe verfügbar.

### Paralleler Export

`python3 more.py out` verglich `RasterWriter.write` mit
`gdal.Translate` für ein unkomprimiertes GeoTIFF, 256 × 256,
keine Overviews, neuer Pfad pro Ausgabe. Eingabe jeweils dasselbe
ZSTD-Mosaik. Enthalten sind Lesen, Dekodieren, Schreiben und
Dateischluss, bei Java auch die atomare Publikation, ohne explizites
`fsync`. GDAL mit `NUM_THREADS=N` für Öffnen und Schreiben. Alle
Dateien einschliesslich Vorläufen per `cmp -s` nach Prozessende mit
der geprüften Referenz des jeweiligen Writers verglichen.

- L erprobt je Worker ein eigenes ZSTD-Pufferpaar und einen
  wiederverwendbaren Zielpuffer für volle Tiles. Nur im isolierten
  Versuch mit kurzlebigen Writer-Threads per `ThreadLocal`. Der Encoder
  verbraucht die Werte synchron vor dem nächsten Auftrag. Eine derartige
  Wiederverwendung hinter dem öffentlichen `readBands` würde dessen
  Eigentumsvertrag verletzen.
- V lässt bis zu 2N ausstehende Tiles bei N Workern zu. Der Writer
  wartet weiterhin in Ausgabereihenfolge. Der Versuch hält dafür
  doppelt so viele Encoder mit eigenen Ausgabepuffern. Beim
  unkomprimierten Export kostet der zusätzliche Tile-Speicher
  256 KiB pro Worker. Andere Codecs benötigen zusätzlich ihren
  eigenen Zustand. L+V kombiniert beide Versuche.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| J1 | 1 | GDAL | 299 | 295–304 | 286 | 284–288 | 224 | 84,9/84,9 |
| J1 | 1 | JVM | 440 | 437–444 | 296 | 294–355 | 216 | 92,5/92,9 |
| J1 | 4 | L+V | 337 | 334–346 | 114 | 111–129 | 564 | 108,2/109,8 |
| J1 | 4 | GDAL | 137 | 135–138 | 132 | 129–161 | 484 | 86,7/87,0 |
| J1 | 4 | JVM | 324 | 318–351 | 143 | 134–156 | 447 | 113,9/118,3 |
| J1 | 4 | L | 299 | 295–347 | 125 | 118–140 | 511 | 111,8/115,8 |
| J1 | 4 | V | 331 | 317–366 | 137 | 129–151 | 466 | 109,0/127,7 |
| J1 | 8 | L+V | 370 | 355–429 | 131 | 127–142 | 490 | 113,6/117,5 |
| J1 | 8 | GDAL | 115 | 114–118 | 108 | 107–173 | 592 | 93,6/93,8 |
| J1 | 8 | JVM | 409 | 380–423 | 183 | 175–203 | 350 | 121,2/132,1 |
| J3 | 1 | GDAL | 332 | 332–337 | 328 | 323–378 | 195 | 84,8/84,9 |
| J3 | 1 | JVM | 524 | 507–531 | 324 | 315–337 | 198 | 99,1/100,4 |
| J3 | 4 | L+V | 336 | 333–355 | 111 | 109–114 | 578 | 101,4/102,4 |
| J3 | 4 | GDAL | 149 | 148–151 | 141 | 140–171 | 453 | 87,1/87,5 |
| J3 | 4 | JVM | 379 | 364–389 | 146 | 133–161 | 439 | 101,9/112,6 |
| J3 | 4 | L | 346 | 342–355 | 128 | 119–145 | 498 | 103,3/111,9 |
| J3 | 4 | V | 365 | 353–424 | 132 | 123–148 | 484 | 103,0/114,0 |
| J3 | 8 | L+V | 382 | 350–385 | 91 | 85–96 | 706 | 105,0/126,8 |
| J3 | 8 | GDAL | 123 | 122–147 | 116 | 115–118 | 553 | 93,7/93,9 |
| J3 | 8 | JVM | 427 | 408–440 | 175 | 165–185 | 367 | 104,0/105,6 |

Mit vier Workern sparte L+V warm 20,7 % (J1) und 24,0 % (J3)
gegenüber der JVM und 14,1 % bzw. 21,6 % gegenüber GDAL. Gegenüber
dem JVM-Produkt sank das RSS-Maximum um 8,5 bzw. 10,3 MiB, blieb
aber über GDAL. Bei J3 mit acht Workern sank die warme Zeit sogar von
175 auf 91 ms. Dabei stieg das RSS-Maximum von 105,6 auf 126,8 MiB
und der Median von 104,0 auf 105,0 MiB. J1 war mit vier Workern
schneller als mit acht.

### Weniger Heap

`python3 memory.py runs` wiederholte das Lesen mit acht Workern. S16
steht für Serial GC mit 16 MiB Heap. Zusätzlich GDAL mit dynamischer
Verteilung und `ReadRaster` mit `buf_obj` für volle Tiles. Produkt
und D+P+S mit 32 MiB sowie GDAL erneut in derselben Reihe gemessen.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| J1 | 8 | D+P+S16 | 484 | 478–515 | 196 | 192–200 | 327 | 84,6/85,1 |
| J1 | 8 | D+P+S | 354 | 353–371 | 80 | 77–84 | 805 | 98,6/104,6 |
| J1 | 8 | GDAL | 53 | 51–58 | 52 | 50–53 | 1242 | 85,2/85,8 |
| J1 | 8 | GDAL D+P | 52 | 52–53 | 50 | 49–51 | 1271 | 81,9/81,9 |
| J1 | 8 | JVM | 398 | 394–428 | 129 | 121–198 | 495 | 102,9/103,1 |
| J1 | 8 | S16 | 530 | 524–562 | 261 | 249–294 | 245 | 83,5/84,5 |
| J3 | 8 | D+P+S16 | 487 | 328–509 | 73 | 69–76 | 881 | 82,2/83,4 |
| J3 | 8 | D+P+S | 457 | 381–506 | 62 | 57–65 | 1030 | 99,4/99,9 |
| J3 | 8 | GDAL | 64 | 62–65 | 59 | 57–60 | 1085 | 84,2/84,4 |
| J3 | 8 | GDAL D+P | 59 | 58–60 | 58 | 57–60 | 1095 | 82,0/85,5 |
| J3 | 8 | JVM | 415 | 365–497 | 82 | 78–88 | 783 | 102,1/117,6 |
| J3 | 8 | S16 | 484 | 465–551 | 174 | 173–181 | 368 | 78,1/81,9 |

In der Wiederholung lagen J3 mit D+P+S und GDAL mit Zielpuffer bei
62 und 58 ms warm. Mit 16 MiB Heap sank das RSS-Maximum des
Prototyps für J3 von 99,9 auf 83,4 MiB bei 73 ms. Für J1 kosteten
die eingesparten 19,5 MiB RSS dagegen 116 ms pro Durchlauf.

`python3 lowwrite.py` prüfte den unkomprimierten Export mit Serial GC
und 24 MiB Heap (S24) nach demselben Verfahren.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| J1 | 4 | L+V+S24 | 304 | 300–347 | 119 | 118–128 | 536 | 98,0/110,3 |
| J1 | 4 | S24 | 346 | 345–396 | 172 | 166–208 | 371 | 97,1/117,0 |
| J1 | 8 | L+V+S24 | 437 | 427–448 | 198 | 193–208 | 323 | 98,9/100,8 |
| J3 | 4 | L+V+S24 | 332 | 322–338 | 112 | 110–124 | 569 | 91,5/101,4 |
| J3 | 4 | S24 | 382 | 379–410 | 157 | 149–173 | 409 | 89,9/91,0 |
| J3 | 8 | L+V+S24 | 358 | 336–378 | 86 | 82–87 | 746 | 93,7/98,7 |

Bei J3 mit acht Workern benötigte L+V+S24 warm 86 ms statt 175 ms im
Produkt mit 32 MiB und 116 ms bei GDAL. Der maximale RSS lag 7 MiB
unter dem Produkt und rund 5 MiB über GDAL. Bei J1 mit acht Workern
benötigte derselbe Versuch 198 ms statt 131 ms mit L+V bei 32 MiB.
Die Änderung kombiniert Heap-Grösse und Collector.

### Allokationen und Garbage Collection

Separate Diagnoseprozesse mit `python3 more.py diag` und
`python3 memory.py diag`, ohne Einfluss auf die obigen Messreihen.
Je ein Prozess mit sechs Durchläufen, Allokation über alle Threads
laut `ThreadMXBean.getTotalThreadAllocatedBytes`. MiB bezeichnen
den Median der letzten drei Aufrufe pro Raster. GC zählt
Pausenzeilen aus `-Xlog:gc` über alle sechs Aufrufe. Die Anzahl
allein sagt nichts über die Gesamtdauer der Pausen aus.

| Aufgabe | Worker | Variante | J1 MiB | J3 MiB | J1 GC | J3 GC |
|---|---:|---|---:|---:|---:|---:|
| Lesen | 4 | D | 716,9 | 394,8 | 346 | 174 |
| Lesen | 4 | D+P | 476,0 | 155,3 | 200 | 74 |
| Lesen | 4 | D+P+S | 476,0 | 155,4 | 366 | 127 |
| Lesen | 4 | JVM | 715,3 | 394,7 | 348 | 173 |
| Lesen | 4 | S | 716,9 | 394,9 | 565 | 303 |
| Lesen | 4 | P | 476,0 | 155,4 | 206 | 74 |
| Lesen | 4 | Gemeinsam | 729,4 | 421,6 | 506 | 269 |
| Lesen | 8 | D+P+S16 | 478,3 | 158,2 | 1428 | 375 |
| Lesen | 8 | D+P+S | 478,3 | 158,8 | 421 | 138 |
| Lesen | 8 | JVM | 716,6 | 396,4 | 980 | 413 |
| Lesen | 8 | S16 | 716,5 | 396,9 | 2093 | 1178 |
| Export | 4 | L+V | 479,6 | 157,4 | 234 | 102 |
| Export | 4 | JVM | 815,2 | 556,9 | 666 | 539 |
| Export | 4 | L | 477,0 | 156,4 | 215 | 86 |
| Export | 4 | V | 758,1 | 465,7 | 719 | 485 |


Bei vier Workern vermeidet P rund 240 MiB Allokationen pro Lesevorgang.
Je Worker bleibt ein Zielpuffer von 256 KiB für die Bearbeitung
der insgesamt 961 vollen Tiles bestehen. Beim Export sparen L+V rund 41 % (J1) bzw. 72 % (J3).
Die Summe der GC-Pausen über sechs Exporte sank dabei von 166 auf
69 ms und von 138 auf 32 ms. Speicherumsatz und maximaler RSS
reagieren entsprechend den obigen Messungen unterschiedlich.

J1 mit acht Workern und D+P+S zeigte bei der Halbierung des Heaps
von 32 auf 16 MiB fast denselben Speicherumsatz. Die Summe der
GC-Pausen stieg jedoch von 157 auf 935 ms, darunter 707 statt 57
vollständige GC-Pausen. Schon im Produkt mit 32 MiB gab es bei J1
mit acht Workern 127 vollständige GC-Pausen.

### Mosaik aus den Originalkacheln

`zsh mseries` führte `javac` und `python3 mosaic.py pre` aus.
Dann fehlte die Shell-Funktion `gdalpython` im temporären Skript.
In der initialisierten Shell mit `gdalpython verify.py mref.tif` und
`python3 mosaic.py` ab der Referenzprüfung fortgesetzt. Dieselben
16 LZW-Originale zu ZSTD Stufe 1 mit Predictor 3 und 256 × 256 Tiles
ohne Overviews zusammengefügt. `RasterOperations.mosaic` bzw. wie
[bei R7](#swissalti3d--vergleich-mit-gdal-19122026) je Durchlauf
VRT anlegen, Einheit Meter setzen, mit `gdal.Translate` exportieren
und VRT löschen. GDAL-Threadzahl für Lesen des VRT und Schreiben
getrennt. Ausgaben byteweise mit J1 bzw. der eigens gegen Originale
geprüften GDAL-Referenz verglichen. Stufe 1 bezeichnet zwei
verschiedene Encoderstrategien.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| LZW | 4 | GDAL | 605 | 594–617 | 599 | 587–622 | 107 | 124,5/124,7 |
| LZW | 4 | JVM | 732 | 714–734 | 446 | 423–525 | 144 | 135,3/170,0 |
| LZW | 4 | V | 655 | 653–746 | 429 | 400–446 | 149 | 168,2/177,5 |
| LZW | 8 | GDAL | 577 | 556–589 | 546 | 536–570 | 117 | 134,4/137,9 |
| LZW | 8 | JVM | 721 | 676–773 | 390 | 368–426 | 164 | 184,3/207,8 |
| LZW | 8 | V | 736 | 690–736 | 376 | 356–426 | 170 | 181,9/183,6 |

Die unveränderte JVM benötigte warm mit vier und acht Workern rund
26 % bzw. 29 % weniger Zeit als GDAL, kalt war GDAL schneller. Diese
Zeiten gelten für den kleinen GDAL-Cache. V brachte warm nur rund
4 % Zeitersparnis bei überlappenden Streubereichen. Die Ergebnisse des unkomprimierten
Exports lassen sich hier nicht direkt übertragen.

In einer weiteren Reihe mit `python3 memmos.py pre` und
`python3 memmos.py` blieb der Produktcode gleich. S verwendet
Serial GC, JIT2 begrenzt die Compiler-Threads mit
`-XX:CICompilerCount=2`. Beide bei 32 MiB Heap.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| LZW | 4 | JIT2 | 831 | 770–935 | 458 | 448–489 | 140 | 108,1/108,9 |
| LZW | 4 | S+JIT2 | 808 | 759–819 | 456 | 430–491 | 140 | 105,9/110,8 |
| LZW | 4 | S | 714 | 703–720 | 446 | 441–493 | 143 | 175,9/179,1 |
| LZW | 8 | JIT2 | 870 | 849–909 | 384 | 376–391 | 167 | 110,6/114,4 |
| LZW | 8 | S+JIT2 | 886 | 855–907 | 389 | 377–403 | 165 | 103,5/104,3 |
| LZW | 8 | S | 716 | 705–758 | 385 | 374–496 | 166 | 180,5/183,6 |

`java -Xmx32m -XX:+PrintFlagsFinal -version` meldete vier Compiler-Threads
und G1. Die Begrenzung auf zwei Compiler-Threads hatte hier den grösseren
Einfluss auf den RSS als der Wechsel des Collectors. Mit beiden Optionen
bei acht Workern sank die maximale Prozessspitze von 207,8 auf 104,3 MiB,
die mittlere Spitze (Median) von 184,3 auf 103,5 MiB. Warm blieb die
Laufzeit mit 389 statt 390 ms praktisch gleich. Der erste Aufruf
dauerte 886 statt 721 ms.

`zsh nmt` für drei separate HotSpot-Diagnosen. Nach einer Kollision mit
der zsh-Variablen `options` die lokale Argumentliste umbenannt und neu
gestartet. `-XX:NativeMemoryTracking=summary -XX:+UnlockDiagnosticVMOptions -XX:+PrintNMTStatistics`,
je sechs Mosaike mit acht Workern, alle mit J1 verglichen. Die von
HotSpot gemeldete Spitze der Speicherbereiche des Compilers
(`Compiler`, `arena`) betrug beim Standard 50,0 MiB, mit JIT2 19,0 MiB
und mit S allein 79,0 MiB. Das stützt einen Einfluss gleichzeitiger
Kompilierungen. Die Werte lassen sich wegen unterschiedlicher Zeitpunkte
und Speicherdefinitionen nicht direkt mit dem RSS verrechnen.

`python3 cache.py pre` und `python3 cache.py` prüften zusätzlich grössere
Speichergrenzen für acht Worker. Die Zahl hinter GDAL bezeichnet den
Blockcache, die Zahl hinter JVM den maximalen Heap, jeweils in MiB.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| LZW | 8 | GDAL 32 | 346 | 344–372 | 320 | 304–333 | 200 | 164,8/166,5 |
| LZW | 8 | GDAL 64 | 354 | 339–383 | 321 | 317–326 | 199 | 200,7/204,9 |
| LZW | 8 | JVM 64 | 693 | 675–761 | 361 | 357–446 | 177 | 191,2/209,3 |

Mit 32 statt 16 MiB GDAL-Cache sank die warme Mosaikzeit von
546 auf 320 ms. GDAL war damit schneller als alle gemessenen
Java-Varianten. Bei 64 MiB ergab sich für GDAL kein weiterer
Zeitgewinn. Die JVM mit 64 MiB Heap benötigte warm 361 ms bei
einer Spitze von 209,3 MiB. Der Vergleich hängt also auch von der
verfügbaren Cache-Grösse ab.

### Folgerungen für eine mögliche nächste Etappe

1. Für den parallelen Export zuerst die Ziel- und ZSTD-Arbeitspuffer
   an die Lebensdauer des Workers im Schreibvorgang binden. Den
   Frame-Zustand weiterhin isolieren. Keine versteckte Wiederverwendung
   öffentlich ausgegebener Arrays und keine dauerhaft an fremde Threads
   gebundenen Puffer.
2. Beim geordneten Writer einen kleinen Vorlauf für fertige Tiles
   prüfen. Möglichst nur die Ausgabepuffer entkoppeln. Der gemessene
   Prototyp verdoppelt auch die Encoder. Für ein ZSTD-Mosaik rechtfertigt
   der kleine Zeitunterschied allein diese Mehrbelegung nicht.
3. Das Profil mit zwei Compiler-Threads und Serial GC ist für wiederholte
   Mosaike mit kleinem Prozessspeicher interessant. Es verlängert den
   ersten Aufruf. Keinen pauschalen Wechsel der JVM-Optionen oder der
   Worker-Zahl aus diesen lokalen Float32-Messungen ableiten.

Die Versuche betreffen lokale Dateien auf diesem Mac. Es gab keine
Produktübernahme, keine Messung mit kaltem Dateicache oder auf Linux
und keine Untersuchung von AOT.

### Abschluss

Unabhängiger Review am Baum `1ac3245f` ohne fachliche Beanstandungen.
Alle 96 Zeit- und 15 Diagnosezeilen nachgerechnet. Die JSONL-Reihen
enthalten 1177 Lesevorgänge und 827 Exporte oder Mosaike einschliesslich
Vorläufen und GC-Diagnosen. Zusätzlich die Originale und sechs
Referenzdateien geprüft. Eigenes Mosaik mit S+JIT2 und eigener Export
mit L+V+S24 bei acht Workern bytegleich mit der jeweiligen Referenz.

Anschliessender Vereinfachungsreview am selben Stand ohne offene
Befunde. Die bestehenden öffentlichen Aufrufe genügen für den Export.
Die Puffer optimiert man am einfachsten innerhalb des Schreibvorgangs.
Beim Abschluss die Auswertungsbefehle redaktionell präzisiert.
UTF-8, lokale Links und Anker, Skill-Verweise und Frontmatter mit
`python3 /tmp/r7-mosaic/docs.py` und beide Diff-Prüfungen bestanden.
Temporäre Raster, Versuchscode und Binaries entfernt.

## R9.2 – Paralleler Export und Speicher (20.12.2026)

`git switch -c codex/r92-parallel` ab `240b2d2` mit sauberem Index und
Arbeitsbaum. Umsetzung der [Vorschläge nach R9.1](#folgerungen-für-eine-mögliche-nächste-etappe)
für Java-API und CLI. Ausschliesslich JVM gemäss Auftrag.

### Umsetzung und Prüfung

- Der Writer vergibt pro gleichzeitig bearbeitetem Tile exklusiv einen
  Encoder und Lesepuffer. Direkte Reader und Mosaike verwenden intern das
  Sample-Array für gleich grosse Fenster und die Puffer für Transfer,
  LZW, DEFLATE und ZSTD wieder. Öffentliche Reads liefern eigene Arrays.
  Kein geteiltes Wörterbuch zwischen ZSTD-Frames, keine ThreadLocals.
- Encoder nach dem Kodieren freigeben, Ausgabepuffer erst nach geordnetem
  Schreiben. Bei N parallelen Workern bis zu 2N ausstehende Tiles für
  NONE, N + 1 für komprimierte Ausgaben. Das kostet beim Test mit acht
  Workern bis zu 2 MiB zusätzliche rohe oder einen weiteren komprimierten
  Ausgabepuffer. Kein zweiter Satz Encoder für den Vorlauf. Seriell
  weiter ein Tile. Keine Änderung öffentlicher Signaturen oder Vorgaben.
- R9.1 vor den Änderungen mit `./gradlew installDist` gesichert. Für R9.2
  GraalVM 25 und lokaler Maven-Snapshot. `zsh "$D/build" "$D"` im
  Repository mit `D=/tmp/r92.snUTUm5c`. `./gradlew dependencies --configuration runtimeClasspath`
  bestätigte CRS Java 0.1.0-SNAPSHOT und Aircompressor 2.0.3.
  `./gradlew test --tests '*RasterWriterTest' --tests '*RasterReaderTest' --tests '*MosaicTest' --tests '*JpegTest'`
  mit 67 Tests bestanden. Die neue COG-Fixture brauchte zunächst noch
  ein Grid und den Modell-GeoKey. Geprüft sind u.a. ein blockiertes
  erstes Tile bei bereits freiem Encoder, Randwerte, Array-Eigentum
  sowie bytegleiche serielle und parallele COGs.
- `./gradlew clean check` mit 102 Tests ohne Auslassung und
  `./gradlew installDist javadoc` bestanden. Bekannte Unsafe-Warnung
  von Aircompressor. `gdalpython -u src/test/reference/verify.py --java21 "$JAVA21" --jar build/install/raster/lib/raster-java-*.jar --runtime-lib-dir build/install/raster/lib --cli build/install/raster/bin/raster`
  bestand mit JAR und installierter JVM-CLI einschliesslich HTTP, COG,
  JPEG, BigTIFF über 4 GiB, Mosaik und Rasterrechner.

### Daten und Messung

- Apple M5 (4 + 6 Kerne), 24 GiB, macOS 27.0.1 ARM64. Temurin 21.0.10,
  GDAL 3.13.3 aus QGIS über Python 3.12. In `$D` mit
  `xargs -P4 -n1 curl -fsSL --retry 2 -O </tmp/r74/urls` dieselben
  16 [swissALTI3D-Kacheln](#swissalti3d--vergleich-mit-gdal-19122026)
  geladen. `python3 inputs.py` bestätigte die STAC-Prüfsummen aller
  254’686’007 Bytes. LZW, 2025, 2606–2609 und 1227–1230, 0,5 m.
- Wie im [Vorversuch](#parallelität-und-speicher-nach-r91-auf-der-jvm-20122026)
  mit R9.1 und GDAL die ZSTD-Quellen J1, J3 und G1 erzeugt. J1 und J3
  aus der Java-CLI mit Stufe 1 und 3, G1 mit GDAL Stufe 1.
  J1 nutzt den Stream, J3 und G1 den direkten Decoder. Ein Float32-Band,
  8000 × 8000, Predictor 3, Tiles 256 × 256, keine Overviews.
- `zsh prepare` mit `javac -cp "$LIB/*" Bench.java` gegen die
  installierten JARs. Die JVM-CLI erzeugte mit acht Workern das Mosaik
  (S+JIT2) und den unkomprimierten Export von J3 (S24) bytegleich zu
  R9.1. `gdalpython verify.py j1.tif j3.tif g1.tif base.tif gd.tif mref.tif cli-export.tif cli-mos.tif`
  bestätigte gegen die Originale alle Rohbits, Masken, Grid, EPSG:2056,
  PixelIsArea, NoData −9999, Meter und Bandattribute.
- `zsh series` mit `python3 measure.py` jeweils für `read`, `export`, `mos`
  und separat `diag`. Externer Java-Aufrufer `Bench` bzw. `gdalpython gd.py`.
  Warmer Dateicache, keine konkurrierenden Tests, Builds oder Benchmarks.
  Je Zeitreihe ein geprüfter Vorlauf, dann in gemischter Reihenfolge
  drei neue Prozesse zu je sechs Aufrufen. Kalt ist der erste Aufruf
  ohne Prozessstart, warm sind die letzten drei. Öffnen, Worker-Start,
  Verarbeitung und Schliessen mit `System.nanoTime` bzw. `perf_counter_ns`.
  Median und Spannweite von drei kalten und neun warmen Zeiten, Durchsatz
  warm. RSS aus `os.wait4` als Median/Maximum der drei Prozessspitzen
  über je sechs Aufrufe, bei GDAL einschliesslich Python.
- R9.1 und R9.2 mit `-Xmx32m`, H64 mit `-Xmx64m`. JIT2 begrenzt
  Compiler-Threads mit `-XX:CICompilerCount=2`, S+JIT2 ergänzt
  `-XX:+UseSerialGC`. S24 verwendet `-Xmx24m -XX:+UseSerialGC`.
  GDAL 16 und 32 setzen `GDAL_CACHEMAX` in MiB. Java-Heap und
  GDAL-Blockcache begrenzen verschiedene Teile des Prozessspeichers.

### Öffentliche Leseaufrufe

`python3 stats.py read`. Pro Worker ein Reader, zusammen 32 Tile-Zeilen
und 1024 beschnittene Windows mit `readBands` bzw. `ReadRaster`.
GDAL intern ein Thread. Vorläufe per Positionsschreiben und `cmp -s`
gegen die Rohbits aus dem VRT geprüft. Im Zeitlauf die Summe der
ersten Rohwerte aller Windows verglichen.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| J1 | 1 | R9.1 | 427,1 | 396,6–441,3 | 248,5 | 242,6–250,1 | 257,5 | 94,9/95,2 |
| J1 | 1 | R9.2 | 409,1 | 401,2–435,6 | 244,0 | 242,9–255,5 | 262,3 | 95,2/95,3 |
| J1 | 1 | GDAL 16 | 254,9 | 253,0–264,1 | 242,3 | 241,8–242,7 | 264,2 | 72,7/73,1 |
| J1 | 4 | R9.1 | 311,5 | 290,4–314,0 | 95,7 | 91,4–100,4 | 668,9 | 108,0/108,1 |
| J1 | 4 | R9.2 | 334,4 | 287,1–335,5 | 97,5 | 88,6–113,1 | 656,2 | 106,4/137,7 |
| J1 | 4 | GDAL 16 | 78,9 | 74,6–79,1 | 77,4 | 72,0–81,0 | 826,9 | 79,8/81,3 |
| J1 | 8 | R9.1 | 344,8 | 337,2–364,0 | 120,6 | 116,4–201,2 | 530,6 | 108,8/111,7 |
| J1 | 8 | R9.2 | 358,1 | 324,6–373,4 | 121,9 | 116,8–134,8 | 524,8 | 107,4/107,7 |
| J1 | 8 | GDAL 16 | 52,4 | 50,1–55,5 | 49,6 | 47,8–50,5 | 1289,9 | 85,0/85,8 |
| J3 | 1 | R9.1 | 457,7 | 437,8–468,9 | 271,2 | 268,8–279,2 | 236,0 | 94,9/95,8 |
| J3 | 1 | R9.2 | 465,4 | 442,4–469,5 | 276,3 | 269,3–284,8 | 231,6 | 95,5/95,6 |
| J3 | 1 | GDAL 16 | 292,7 | 282,5–310,6 | 280,1 | 279,4–283,0 | 228,5 | 72,8/73,0 |
| J3 | 4 | R9.1 | 334,6 | 318,3–347,6 | 93,1 | 89,0–102,8 | 687,4 | 99,5/99,6 |
| J3 | 4 | R9.2 | 313,3 | 307,6–317,2 | 92,3 | 87,9–97,0 | 693,4 | 101,8/114,0 |
| J3 | 4 | GDAL 16 | 89,0 | 85,7–89,6 | 87,2 | 83,6–92,9 | 734,1 | 78,6/78,7 |
| J3 | 8 | R9.1 | 347,7 | 300,4–444,6 | 77,3 | 73,4–82,6 | 828,4 | 100,6/104,9 |
| J3 | 8 | R9.2 | 334,0 | 332,1–349,3 | 76,6 | 72,2–83,2 | 836,0 | 102,1/102,6 |
| J3 | 8 | GDAL 16 | 58,5 | 57,4–62,8 | 56,4 | 55,0–59,1 | 1133,8 | 86,0/86,6 |
| G1 | 4 | R9.1 | 271,6 | 239,2–288,8 | 91,8 | 84,9–99,5 | 697,1 | 106,8/106,9 |
| G1 | 4 | R9.2 | 237,6 | 234,5–244,2 | 88,7 | 81,0–97,6 | 721,9 | 98,0/104,0 |
| G1 | 4 | GDAL 16 | 77,3 | 76,6–79,4 | 76,2 | 74,4–81,2 | 839,5 | 82,0/82,5 |

Ohne Export bleiben die warmen Zeiten nahe bei R9.1. Beim Lesen von
J1 benötigt die JVM mit acht Workern mehr Zeit als mit vier.
Für J3 bringt die Verdoppelung einen Gewinn von rund 17 %.

### Export nach unkomprimiertem GeoTIFF

`python3 stats.py export`. Gleiche Quellen, 256 × 256 Tiles ohne
Overviews. `RasterWriter.write` bzw. `gdal.Translate` mit
`NUM_THREADS=N` beim Öffnen und Schreiben. Neuer Zielpfad je Aufruf,
einschliesslich atomarer Veröffentlichung bei Java, ohne explizites
`fsync`. Jedes Ergebnis nach Prozessende mit `cmp -s` byteweise mit
der geprüften Referenz des jeweiligen Writers verglichen.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| J1 | 1 | R9.1 | 456,9 | 450,0–469,4 | 307,5 | 298,7–334,9 | 208,1 | 94,5/94,9 |
| J1 | 1 | R9.2 | 445,2 | 443,6–463,0 | 304,7 | 295,9–314,5 | 210,0 | 94,8/94,8 |
| J1 | 1 | GDAL 16 | 302,1 | 296,5–317,4 | 290,2 | 285,3–293,0 | 220,5 | 84,9/84,9 |
| J1 | 4 | R9.1 | 368,0 | 322,2–382,8 | 143,2 | 134,4–154,1 | 446,8 | 116,1/128,0 |
| J1 | 4 | R9.2 | 339,5 | 336,5–341,7 | 116,6 | 111,6–135,8 | 548,9 | 115,4/130,7 |
| J1 | 4 | R9.2 S+JIT2 | 354,1 | 349,3–387,4 | 111,8 | 107,2–119,7 | 572,4 | 99,8/99,9 |
| J1 | 4 | R9.2 S24 | 334,6 | 306,0–349,0 | 124,2 | 119,4–129,8 | 515,4 | 97,5/100,2 |
| J1 | 4 | GDAL 16 | 139,2 | 136,0–164,1 | 132,8 | 129,6–152,5 | 481,8 | 87,3/96,8 |
| J1 | 8 | R9.1 | 411,1 | 380,3–432,1 | 191,2 | 178,9–204,5 | 334,8 | 130,0/134,5 |
| J1 | 8 | R9.2 | 366,5 | 333,9–385,7 | 128,2 | 122,7–134,6 | 499,2 | 110,9/117,4 |
| J1 | 8 | R9.2 S+JIT2 | 393,1 | 330,7–452,1 | 112,9 | 109,1–119,7 | 566,7 | 101,8/103,4 |
| J1 | 8 | R9.2 S24 | 450,9 | 435,4–479,6 | 202,7 | 194,8–219,6 | 315,7 | 100,7/102,3 |
| J1 | 8 | GDAL 16 | 115,0 | 114,6–116,7 | 114,0 | 107,1–200,9 | 561,2 | 90,7/94,0 |
| J3 | 1 | R9.1 | 522,8 | 520,9–532,6 | 324,4 | 314,5–340,3 | 197,3 | 92,2/100,4 |
| J3 | 1 | R9.2 | 516,3 | 514,0–529,8 | 325,3 | 319,0–329,7 | 196,7 | 95,8/96,2 |
| J3 | 1 | GDAL 16 | 334,1 | 334,0–356,0 | 325,0 | 321,9–341,1 | 196,9 | 84,8/84,9 |
| J3 | 4 | R9.1 | 377,6 | 373,3–390,3 | 142,7 | 134,5–155,0 | 448,6 | 102,9/103,0 |
| J3 | 4 | R9.2 | 341,6 | 324,5–379,2 | 114,0 | 109,8–129,5 | 561,3 | 109,9/113,9 |
| J3 | 4 | R9.2 S+JIT2 | 399,0 | 378,7–445,8 | 109,6 | 105,5–122,2 | 583,9 | 99,3/100,2 |
| J3 | 4 | R9.2 S24 | 314,5 | 309,4–318,9 | 109,3 | 107,4–113,3 | 585,7 | 90,0/100,0 |
| J3 | 4 | GDAL 16 | 148,1 | 148,1–191,8 | 142,7 | 139,5–146,4 | 448,5 | 87,5/91,0 |
| J3 | 8 | R9.1 | 404,2 | 395,0–410,5 | 179,0 | 159,3–186,1 | 357,5 | 106,2/139,0 |
| J3 | 8 | R9.2 | 365,4 | 348,9–465,7 | 95,9 | 90,3–105,2 | 667,3 | 112,5/128,4 |
| J3 | 8 | R9.2 S+JIT2 | 434,6 | 405,7–486,1 | 83,7 | 81,4–88,1 | 764,4 | 93,2/93,5 |
| J3 | 8 | R9.2 S24 | 359,7 | 355,1–361,2 | 90,0 | 85,3–114,8 | 710,8 | 91,6/107,2 |
| J3 | 8 | GDAL 16 | 128,1 | 125,7–145,7 | 114,0 | 113,1–128,4 | 561,4 | 93,9/93,9 |
| G1 | 4 | R9.1 | 345,7 | 340,6–349,3 | 134,2 | 132,2–144,0 | 476,8 | 106,5/110,9 |
| G1 | 4 | R9.2 | 305,0 | 287,4–307,4 | 110,4 | 105,2–116,7 | 579,9 | 111,4/111,7 |
| G1 | 4 | GDAL 16 | 170,5 | 143,0–345,3 | 132,3 | 129,5–135,8 | 483,7 | 92,2/92,4 |

Vier Worker sparen warm je nach Quelle 18–20 % Zeit gegenüber R9.1.
Mit acht Workern sinkt die Zeit bei J3 um 46 % auf 95,9 ms. GDAL
braucht 114,0 ms. S+JIT2 erreicht 83,7 ms bei ähnlichem Spitzen-RSS
wie GDAL. Der erste Aufruf dauert selbst ohne das Profil deutlich
länger als bei GDAL. Die JVM mit 32 MiB Heap und Standard-GC liegt
beim RSS nicht durchgehend unter R9.1. Bei J3 mit vier Workern steigt
die maximale Spitze von 103,0 auf 113,9 MiB.

Bei J1 sind vier Worker ohne weitere Optionen günstiger als acht.
S24 läuft zwar mit beiden Quellen, kostet bei J1 mit acht Workern
aber rund 58 % mehr Zeit als R9.2 mit 32 MiB Heap und Standard-GC.

### Mosaik aus 16 LZW-Originalen

`python3 stats.py mos`. Je Aufruf `RasterOperations.mosaic` bzw. wie
[bei R7](#swissalti3d--vergleich-mit-gdal-19122026) ein VRT mit Einheit
Meter anlegen, `gdal.Translate` ausführen und VRT löschen. Threadzahl
bei GDAL für VRT und GTiff separat gesetzt. ZSTD Stufe 1, Predictor 3,
256 × 256, keine Overviews. Die Encoderstrategien bei Stufe 1
unterscheiden sich. Nach jedem Prozess alle Ausgaben byteweise
gegen J1 (113’871’030 Bytes) bzw. die eigens geprüfte GDAL-Referenz
(109’478’390 Bytes) verglichen.

| Quelle | Worker | Variante | Kalt ms | Min.–Max. | Warm ms | Min.–Max. | MPixel/s | RSS MiB |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| LZW | 4 | R9.1 | 710,2 | 705,1–751,7 | 449,5 | 439,4–480,1 | 142,4 | 171,9/184,3 |
| LZW | 4 | R9.2 | 705,2 | 699,8–724,0 | 435,2 | 429,1–461,4 | 147,1 | 185,3/192,3 |
| LZW | 4 | R9.2 S+JIT2 | 782,0 | 747,7–797,7 | 435,9 | 414,6–510,7 | 146,8 | 103,5/111,0 |
| LZW | 4 | GDAL 16 | 626,9 | 614,2–642,0 | 606,7 | 601,6–616,0 | 105,5 | 123,9/125,5 |
| LZW | 4 | GDAL 32 | 396,0 | 380,2–396,9 | 382,2 | 371,8–397,0 | 167,5 | 139,7/144,4 |
| LZW | 8 | R9.1 | 721,7 | 695,0–726,8 | 385,5 | 368,6–470,3 | 166,0 | 179,8/184,7 |
| LZW | 8 | R9.2 | 699,4 | 696,2–781,8 | 367,5 | 350,6–380,0 | 174,2 | 176,2/188,2 |
| LZW | 8 | R9.2 S+JIT2 | 865,9 | 803,7–871,4 | 355,3 | 346,2–392,3 | 180,2 | 105,4/106,1 |
| LZW | 8 | R9.1 S+JIT2 | 876,7 | 854,9–892,7 | 387,7 | 369,4–414,4 | 165,1 | 104,1/105,9 |
| LZW | 8 | R9.2 JIT2 | 888,5 | 799,1–923,3 | 362,9 | 349,0–377,1 | 176,3 | 108,3/111,5 |
| LZW | 8 | R9.2 H64 | 701,0 | 664,9–703,3 | 361,3 | 337,6–391,8 | 177,2 | 215,3/224,5 |
| LZW | 8 | GDAL 16 | 592,8 | 574,7–593,6 | 564,8 | 550,7–610,2 | 113,3 | 142,2/143,8 |
| LZW | 8 | GDAL 32 | 352,2 | 348,7–352,4 | 318,1 | 308,0–326,0 | 201,2 | 164,1/165,0 |

Beim Mosaik ist der Zeitgewinn kleiner als beim Export. Mit acht
Workern sinkt der warme Median gegenüber R9.1 um knapp 5 %, mit
S+JIT2 auf beiden Ständen um gut 8 %. Die Zeitspannen überlappen
sich. Der maximale RSS steigt mit den normalen JVM-Optionen leicht.
S+JIT2 senkt ihn bei R9.2 von 188,2 auf 106,1 MiB, kostet aber beim
ersten Aufruf rund 167 ms. Schon JIT2 allein erreicht 111,5 MiB.
64 MiB Heap bringen hier wenig zusätzliche Geschwindigkeit.

GDAL mit 32 MiB Cache ist bei acht Workern kalt und warm am schnellsten.
R9.2 mit S+JIT2 braucht warm 12 % mehr Zeit bei 36 % weniger maximalem
RSS. Mit 16 MiB Cache benötigt GDAL warm 564,8 ms und damit deutlich
länger als beide Java-Stände. Für wiederholte Aufrufe bei begrenztem
Prozessspeicher ist S+JIT2 eine Option. Für einzelne CLI-Aufrufe
spricht die längere Kaltzeit gegen eine generelle Umstellung.

### Allokationen und Garbage Collection

`python3 stats.py diag`. Separat je ein Prozess mit sechs Aufrufen.
`-Dalloc=true -Xlog:gc:file=gc.log`, Differenz von
`ThreadMXBean.getTotalThreadAllocatedBytes()` über alle Threads,
Median der letzten drei Aufrufe in MiB je Raster. Anzahl GC-Pausen, Full GC,
Pausensumme und höchster protokollierter Heap vor einer GC über
den ganzen Prozess. J1 und J3 stehen für Export, LZW für Mosaik.

| Aufgabe | Worker | Variante | MiB warm | GC | Full GC | Pausen ms | Heap vor GC MiB |
|---|---:|---|---:|---:|---:|---:|---:|
| J1 | 4 | R9.1 | 808,0 | 613 | 1 | 155,0 | 31 |
| J1 | 4 | R9.2 | 479,5 | 240 | 2 | 75,7 | 31 |
| J1 | 8 | R9.1 | 853,4 | 1194 | 163 | 539,9 | 31 |
| J1 | 8 | R9.2 | 481,6 | 758 | 59 | 283,2 | 31 |
| J3 | 4 | R9.1 | 609,4 | 622 | 2 | 158,5 | 31 |
| J3 | 4 | R9.2 | 157,5 | 92 | 0 | 28,4 | 28 |
| J3 | 8 | R9.1 | 680,8 | 1055 | 126 | 450,9 | 31 |
| J3 | 8 | R9.2 | 162,5 | 172 | 5 | 57,3 | 31 |
| LZW | 4 | R9.1 | 441,8 | 183 | 0 | 60,1 | 28 |
| LZW | 4 | R9.2 | 136,6 | 82 | 0 | 29,7 | 28 |
| LZW | 4 | R9.2 S+JIT2 | 137,6 | 104 | 2 | 33,4 | 28 |
| LZW | 8 | R9.1 | 464,7 | 340 | 5 | 117,9 | 31 |
| LZW | 8 | R9.2 | 162,1 | 146 | 3 | 57,8 | 31 |
| LZW | 8 | R9.2 S+JIT2 | 162,3 | 126 | 5 | 54,8 | 30 |

Bei acht Workern fallen pro warmem Mosaik rund 65 % weniger neu
allokierte Bytes an. Beim J3-Export sind es 76 %, bei J1 44 %.
Auch die Summe der GC-Pausen fällt jeweils kleiner aus.
Speicher für lebende Daten, JVM und Compiler fällt weiterhin an.
Der Vorlauf kostet zusätzliche Ausgabepuffer. Die Messwerte belegen
keine allgemeine Senkung des RSS allein durch weniger Allokationen.

`zsh report` je Messreihe formatierte die Zahlen mit Dezimalkomma.
Insgesamt 399 Lesevorgänge und 882 Schreibvorgänge einschliesslich
Vorläufen und Diagnosen. `zsh supp` prüfte das gemessene JAR per
`cmp` und die installierte JVM-CLI mit 32 MiB Heap. Vier benachbarte
Kacheln der Reihe 1227 mit GDAL als ZSTD, DEFLATE, NONE und LZW
gespeichert. Serielle und parallele ZSTD-COGs mit einem und vier
Workern bytegleich. Alle Rohbits und Masken im Hauptbild und auf
fünf Nearest-Stufen sowie Georeferenz und Bandangaben gegen GDAL
und die erwartete Auswahl links oben geprüft. Bei absichtlich
beschädigtem ZSTD-Block 4 scheiterte `translate --threads 4 --replace`
mit eindeutiger Meldung, unverändertem Ziel und ohne temporäre Reste.

### Abschluss

Unabhängiger Review am Baum `a63e16f8` ohne relevante Befunde.
Im separaten Indexexport alle 67 gezielten Tests bestanden und das
JAR bytegleich neu gebaut. Alle 77 Tabellenzeilen nachgerechnet,
STAC-Prüfsummen und das README-Mosaik gegen die Originale geprüft.
Weitere acht COGs aus zweibandigen UInt32-Quellen mit wechselnder
Byte-Reihenfolge und Bandanordnung gegen GDAL geprüft. Bei beschädigtem
LZW-Block blieb das Ziel unverändert.

Anschliessender Vereinfachungsreview am selben Baum ohne offene
Befunde. `RasterOperations.mosaic` und `RasterWriter.write` genügen
auch der CLI. Der interne `TileReader` reicht die Puffer an Reader,
Mosaik und Overview-Berechnung weiter, ohne sie im öffentlichen
Callback vorauszusetzen. Keine neue API, Dependency oder Migration.
Temporäre Raster, Versuchscode und Binaries entfernt.

`python3 /tmp/r7-mosaic/docs.py` für UTF-8, Links, Anker, Skill-Verweise
und Frontmatter sowie `git diff --check` und `git diff --cached --check`
bestanden. JVM-Abnahme auf macOS ARM64 mit lokalem Snapshot.
Kein Native-Build oder Native-Vergleich gemäss Auftrag. Linux, AOT
und ein kalter Dateicache wurden nicht untersucht.

## R9.3 – Virtuelle Mosaike (20.12.2026)

`git switch -c codex/r93-mosaic-index` ab `b33806c` auf sauberem
`main`. Die Roadmap enthält die beauftragten Schritte bis R9.8.5.
Physische und virtuelle Mosaike teilen sich Überlagerung, Reader-Pool
und räumliche Suche. Der Index speichert die Reihenfolge der Blätter
des gepackten R-Baums und die ursprüngliche Quellenpriorität.
Quelldateien und Index sind auch über verkettete Sichten geschützt.
`RasterSource` ist schliessbar. Bei den verallgemeinerten `sample`-Aufrufen
sind Neukompilierung und bei Typ-Switches die neue Variante zu beachten.

### Prüfungen und Messverfahren

Arbeitsverzeichnis für temporäre Aufrufer und Messdaten war
`D=/tmp/r93-raster-b33806c`. Apple M5, macOS 27.0.1 ARM64, 24 GiB,
GraalVM 25.0.4.1.1, Temurin 21.0.10 und GDAL 3.13.3 aus QGIS.
`source /tmp/r7-mosaic/env` setzte den lokalen Maven-Spiegel.
`./gradlew installDist` vor dem Umbau sicherte den Vorgänger.
`./gradlew test installDist javadoc` und erster JVM- und Native-Build
bestanden. Der Referenzlauf meldete die Grossschreibung in der
CLI-Fehlermeldung für null Worker. Nach Korrektur `./gradlew installDist`
und `verify_mosaic` mit der JVM-CLI bestanden.

- `xargs -P4 -n1 curl -fsSL --retry 2 -O </tmp/r74/urls` und
  `gdalpython prep.py` für dieselben 16 swissALTI3D-Originale wie R9.2.
  Nach Normalisierung der Hex-Schreibweise alle STAC-Prüfsummen bestätigt.
  Synthetisch 100, 1’000 und 10’000 einzelne 16 × 16 UInt16-Dateien
  auf einem gemeinsamen Raster, Werte gleich der jeweiligen Dateinummer.
- `zsh "$D/examples"` mit beiden CLIs prüfte Indexaufbau und Ersatz,
  Info, Sample, Statistik, Clip, Alignment und Berechnung. Der Ausschnitt
  mit 64 Millionen Werten stimmte mit dem GDAL-VRT überein.
- `zsh "$D/start93"` startete `Scale` und `python3 compare.py full93 R92 R93 R93-64 R93-prof gd16 gd32`.
  Je ein Indexaufbau inkl. Schreiben pro Worker-Variante mit 32 MiB
  Heap. Bei 100, 1’000 und 10’000 Dateien lagen die Indexgrössen bei
  5’330, 52’230 und 530’230 Bytes, die Aufbauzeiten einschliesslich
  erster API-Initialisierung bei 49–57, 107–162 und 414–926 ms.
  Der parallele Export aus dem wieder geöffneten Index stimmte mit
  dem VRT bei 1, 4 und 8 Workern für alle Höhenwerte überein.

### Physisches Mosaik mit räumlicher Suche

`python3 stats.py full93.jsonl`. Messung wie bei R9.2 mit ZSTD 1,
Predictor 3, 256² ohne Overviews, GDAL mit Aufbau und Entfernen des VRT.
R92 und R93 mit 32 MiB Heap, -64 mit 64 MiB und -prof mit 32 MiB,
Serial GC und zwei Compiler-Threads. gd16 und gd32 mit entsprechendem
GDAL-Cache in MiB. Kein paralleler Test oder Build. Warmer Dateicache.
Je ein geprüfter Vorlauf, dann drei Prozesse mit je sechs Aufrufen.
Erster Aufruf kalt und letzte drei warm, Median und Spannweite in ms
ohne Prozessstart. RSS aus wait4 als Median/Maximum in MiB einschliesslich
JVM bzw. Python. Allokationen in MiB pro Durchlauf als Median der letzten
drei Aufrufe eines separaten Prozesses mit ThreadMXBean und GC-Log.
`zsh validate` für alle Rohwerte, Masken, CRS, Grid, NoData und Einheit
je Variante, alle weiteren Dateien per `cmp` verglichen. R92 und R93
bytegleich.

| Variante | Worker | Kalt | Warm | MPixel/s | RSS | Allokationen | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R92 | 1 | 1357.4 (1337–1387) | 1093.3 (1068–1115) | 58.5 | 123.2/202.0 | 118.6 | 113871030 |
| R93 | 1 | 1319.3 (1314–1332) | 1061.0 (1046–1108) | 60.3 | 202.7/203.4 | 118.9 | 113871030 |
| R93-64 | 1 | 1353.7 (1320–1370) | 1087.0 (1064–1110) | 58.9 | 180.6/181.7 | 118.9 | 113871030 |
| R93-prof | 1 | 1379.6 (1344–1440) | 1102.0 (1059–1115) | 58.1 | 121.4/121.6 | 118.8 | 113871030 |
| gd16 | 1 | 1073.7 (1069–1103) | 1054.8 (1031–1199) | 60.7 | 90.3/90.5 | – | 109478390 |
| gd32 | 1 | 1064.6 (1063–1095) | 1065.6 (1044–1081) | 60.1 | 110.3/110.6 | – | 109478390 |
| R92 | 4 | 678.4 (667–699) | 400.8 (390–435) | 159.7 | 181.9/187.5 | 136.7 | 113871030 |
| R93 | 4 | 653.6 (642–690) | 397.7 (388–433) | 160.9 | 138.0/182.5 | 137.4 | 113871030 |
| R93-64 | 4 | 700.2 (679–713) | 409.9 (385–433) | 156.1 | 208.9/209.9 | 136.7 | 113871030 |
| R93-prof | 4 | 757.7 (749–761) | 402.5 (391–428) | 159.0 | 103.5/104.2 | 137.5 | 113871030 |
| gd16 | 4 | 590.5 (576–605) | 578.1 (560–610) | 110.7 | 124.2/124.4 | – | 109478390 |
| gd32 | 4 | 365.0 (360–399) | 357.7 (356–398) | 178.9 | 139.9/151.0 | – | 109478390 |
| R92 | 8 | 686.1 (675–708) | 342.4 (336–371) | 186.9 | 175.4/177.5 | 161.6 | 113871030 |
| R93 | 8 | 691.2 (691–700) | 334.2 (326–359) | 191.5 | 138.6/172.0 | 162.0 | 113871030 |
| R93-64 | 8 | 698.0 (683–2190) | 425.4 (340–1132) | 150.4 | 217.7/220.9 | 161.4 | 113871030 |
| R93-prof | 8 | 863.6 (780–943) | 344.4 (325–370) | 185.8 | 107.7/110.0 | 162.0 | 113871030 |
| gd16 | 8 | 564.6 (554–622) | 542.1 (521–557) | 118.1 | 136.7/139.3 | – | 109478390 |
| gd32 | 8 | 313.5 (310–315) | 289.0 (284–299) | 221.5 | 163.1/164.9 | – | 109478390 |

Bei 16 Quellen überlappen die Zeiten von R9.2 und R9.3.
Der 64-MiB-Lauf mit acht Workern streute stark. Für grosse Bestände
ist die gezielte räumliche Suche entscheidend. Der Index vermeidet
das Öffnen aller TIFFs bei wiederholten Ausschnittabfragen.

### Wiederholte Fensterzugriffe

`zsh "$D/query"` mit `Queries` und `many.py`. Je drei JVMs à sechs
Aufrufe wie oben, 32 MiB Heap. Öffnen des Index und erste 1×1-Abfrage
jeweils warm in ms separat. Anschliessend 1’000 verteilte 16×16-Fenster
inklusive Worker-Start, Prüfung jedes Wertes und Pool-Schluss. Maximaler
Prozess-RSS in MiB. Separates JFR mit `jdk.FileRead#threshold=0ms`
bei 10’000 Quellen und acht Workern bestätigte Leseereignisse für
genau die 1’000 abgefragten TIFF-Dateien.

| Quellen | Worker | Öffnen | Pixel | Kalt ms | Warm ms | Fenster/s | RSS |
|---|---:|---:|---:|---:|---:|---:|---:|
| 100 | 1 | 0.41 | 0.03 | 66.0 (65.5–67.5) | 28.3 (27.1–30.7) | 35361 | 89.5 |
| 100 | 4 | 0.45 | 0.04 | 49.7 (44.2–52.4) | 24.7 (20.1–31.8) | 40445 | 95.3 |
| 100 | 8 | 0.58 | 0.05 | 48.4 (47.7–48.7) | 36.1 (34.5–40.1) | 27736 | 102.9 |
| 1000 | 1 | 1.13 | 0.04 | 81.2 (77.8–83.3) | 35.6 (34.6–39.1) | 28094 | 89.8 |
| 1000 | 4 | 1.30 | 0.04 | 54.2 (49.6–55.0) | 26.6 (25.1–32.5) | 37614 | 98.5 |
| 1000 | 8 | 1.38 | 0.06 | 50.0 (47.6–50.7) | 34.0 (32.4–36.7) | 29394 | 92.5 |
| 10000 | 1 | 8.29 | 0.06 | 72.1 (70.2–76.9) | 34.5 (32.7–38.0) | 28984 | 100.2 |
| 10000 | 4 | 10.04 | 0.06 | 54.3 (51.6–54.3) | 27.3 (22.7–30.6) | 36686 | 105.7 |
| 10000 | 8 | 11.35 | 0.14 | 52.5 (50.3–56.9) | 37.1 (28.4–42.2) | 26976 | 105.9 |

`zsh "$D/build" 93b` mit `./gradlew dependencies --configuration runtimeClasspath`
(CRS Java 0.1.0-SNAPSHOT und Aircompressor 2.0.3), `./gradlew clean check`,
`./gradlew installDist javadoc`, `./gradlew nativeCompile` und
`./gradlew nativeTest` bestanden. 103 Tests je Produkt, bekannte Unsafe-Warnung.
Referenzabnahme mit `gdalpython -u src/test/reference/verify.py` und
den Argumenten aus der Entwicklungsanleitung für Java 21, JAR und beide
CLIs bestanden. Externer `HeightRaster` mit `javac --release 21` und
`native-image --no-fallback -cp ".:lib/*" HeightRaster demo` bestätigte
EPSG:2056, ZSTD, Index und verkettete Sichten, Ausgaben bytegleich.
Installiertes JAR bytegleich zum vermessenen Stand.

### Korrekturen nach unabhängigem Review

Am Baum `db8dd7fc` fand der Reviewer zwei reproduzierbare Fehler.
Ein Symlink im Indexverzeichnis konnte die relative Pfadauflösung auf
eine gleich grosse und gleich datierte andere Datei umlenken und damit
den Quellschutz umgehen. Vor dem Relativieren werden nun echte Pfade
ermittelt, beim Öffnen wird ein Indexsymlink aufgelöst. Ausserdem
konnte ein Interrupt einen geschlossenen Kanal im Pool hinterlassen.
Nur erfolgreich gelesene Reader gehen zurück in den Pool.
`./gradlew test --tests '*MosaicTest'` mit beiden Regressionen bestand
nach Angleichung der unterschiedlich komprimierten Fixture-Längen durch
angehängte Füllbytes.

`zsh "$D/build" 93c` wiederholte alle Produktprüfungen einschliesslich
Referenzlauf und externem Native-Verbraucher erfolgreich. 105 Tests
auf JVM und Native. `zsh examples`, `zsh scale`, `python3 many2.py`
sowie `python3 compare.py final93 R93c R93c-64 R93c-prof` mit dem
korrigierten JAR bestanden. Die Ausgaben bleiben bytegleich mit R9.2.
10’000 Dateien und vier Worker erreichten warm 34’651 geprüfte Fenster/s
mit maximal 98,2 MiB RSS. Mosaik nochmals mit derselben Methodik
gemessen. Wegen der veränderten parallelen Zeiten zusätzlich
`python3 control.py control93 R92 R93 R93c gd32` mit acht Workern
und gemischter Reihenfolge. R93 ist hier der erste Reviewstand,
R93c der korrigierte Stand.

| Variante | Worker | Kalt | Warm | MPixel/s | RSS | Allokationen | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R93c | 1 | 1361.8 (1352–1384) | 1098.8 (1055–1114) | 58.2 | 165.1/165.5 | 118.9 | 113871030 |
| R93c-64 | 1 | 1342.6 (1309–1399) | 1102.2 (1086–1117) | 58.1 | 137.9/180.8 | 118.9 | 113871030 |
| R93c-prof | 1 | 1366.4 (1340–1445) | 1091.4 (1085–1205) | 58.6 | 113.6/118.4 | 117.1 | 113871030 |
| R93c | 4 | 813.5 (745–895) | 546.9 (530–658) | 117.0 | 134.9/143.8 | 137.3 | 113871030 |
| R93c-64 | 4 | 768.9 (741–770) | 536.3 (527–556) | 119.3 | 167.2/214.5 | 137.0 | 113871030 |
| R93c-prof | 4 | 814.4 (804–859) | 540.4 (515–572) | 118.4 | 101.1/103.2 | 138.0 | 113871030 |
| R93c | 8 | 727.4 (691–748) | 464.6 (427–501) | 137.8 | 195.6/207.2 | 164.1 | 113871030 |
| R93c-64 | 8 | 759.4 (730–894) | 464.8 (439–524) | 137.7 | 215.6/222.8 | 165.1 | 113871030 |
| R93c-prof | 8 | 864.9 (843–906) | 489.0 (455–504) | 130.9 | 105.4/108.6 | 165.6 | 113871030 |
| R92 | 8 | 759.1 (749–775) | 474.9 (440–507) | 134.8 | 131.7/195.5 | 165.2 | 113871030 |
| R93 | 8 | 787.9 (745–895) | 483.8 (460–512) | 132.3 | 194.4/198.2 | 164.3 | 113871030 |
| R93c | 8 | 743.1 (729–783) | 463.6 (388–523) | 138.0 | 118.9/183.1 | 164.4 | 113871030 |
| gd32 | 8 | 344.2 (320–347) | 415.3 (391–425) | 154.1 | 160.9/173.6 | – | 109478390 |

Alle Varianten liefen beim zweiten Vergleich langsamer als in der
ersten Serie. Aus den überlappenden Zeitspannen lässt sich keine
eindeutige Änderung beim vollständigen Export ableiten.

### Abschluss

Erneuter unabhängiger Review am Baum `877bcb55` ohne offene Befunde.
Beide Reproduktionen behoben. Zusätzlich 278 überlappende UInt32-Dateien
gegen GDAL-VRT und den 10’000-Dateien-Index mit beiden CLIs geprüft.
Anschliessender Vereinfachungsreview am selben Stand ohne Befund.
Die bestehende Rasterquelle genügt für die verkettete Verarbeitung,
nur der konkrete Index braucht eine eigene Persistenz. UTF-8, Links und
Anker, Skills, Frontmatter und beide Diff-Prüfungen bestanden.
Lokal auf macOS ARM64 abgenommen.

## R9.4 – Masken und Sparse TIFF (20.12.2026)

`git switch -c codex/r94-masks` ab `c23f787`, Arbeitsbaum und Index
anfangs sauber. Masken und Rohwerte bleiben getrennt. RIDX Version 2
erfordert einen Neuaufbau alter Indizes. Die bisherigen Konstruktoren
von `RasterWriter.Options` schreiben weiterhin dicht. Beim Zerlegen
des Records muss der neue Parameter berücksichtigt werden.

### Prüfungen und Messverfahren

Umgebung und temporäres Verzeichnis wie R9.3. `./gradlew test installDist javadoc`
und `gdalpython "$D/check94"` für die gezielte JVM-Prüfung. Das Lesen
über HTTP und die Ausgabe als paralleles Sparse BigTIFF mit COG-Layout
lieferten die erwarteten Pixel, Masken und NoData in allen vier Stufen.
Zwei Javadoc-Warnungen korrigiert. `zsh "$D/cases94"` prüfte mit beiden
CLIs die Beispiele für `--mask` und `--valid-only`, fehlerhafte Blockpaare
mit nur einer Null sowie das letzte Fenster eines logisch 64 GiB grossen
Float32-Rasters. Mit 16 MiB JVM-Heap und zwei Workern wurden 8192 × 8192
Float32-Werte ohne Kompression auf 270’724 Bytes geschrieben und alle
Werte blockweise mit GDAL verglichen.

`zsh "$D/build" 94` bestand mit `./gradlew dependencies --configuration runtimeClasspath`
(CRS Java 0.1.0-SNAPSHOT und Aircompressor 2.0.3), `./gradlew clean check`,
`./gradlew installDist javadoc`, `./gradlew nativeCompile`, `./gradlew nativeTest`
(107 Tests je Lauf) und `gdalpython -u src/test/reference/verify.py` mit
Temurin 21, ausgeliefertem JAR, JVM- und Native-CLI. Externes
`HeightRaster` mit `javac --release 21` und `native-image --no-fallback`
prüfte CRS, ZSTD, Masken-Callback, Sparse-Ausgabe und RIDX. `cmp` bestätigte
identische Ergebnisse. Bekannte Unsafe-Warnung von Aircompressor.

`zsh "$D/perf94"` mit `python3 compare94.py trial94 R93c R94 R94sp gd16`.
Lokales dichtes Float32-Raster 4096² mit nur einem gültigen Pixel,
NoData −9999, DEFLATE, Predictor 1, Tiles 256², zwei Worker. Kompletter
Export inkl. Öffnen und Schliessen. JVM-Heap bzw. GDAL-Cache 16 MiB.
R93c und R94 dicht, R94sp und GDAL mit Sparse. Erst GDAL-Vollvergleich
inklusive Grid und CRS, dann je drei Prozesse in wechselnder Reihenfolge
mit sechs Exporten bei warmem Dateicache. Median und Spannweite des
ersten Aufrufs und der letzten drei je Prozess. RSS je Prozess,
Allokationen separat mit ThreadMXBean, jede Ausgabe byteweise mit dem
jeweiligen Vorlauf verglichen.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R93c | 2 | 165.1 (163–169) | 130.2 (129–133) | 128.8 | 70.2/72.5 | 2.2 | 74888 |
| R94 | 2 | 163.6 (163–169) | 131.2 (130–181) | 127.9 | 67.3/67.8 | 2.3 | 74888 |
| R94sp | 2 | 76.7 (77–77) | 35.9 (35–38) | 467.2 | 73.4/76.1 | 2.3 | 2723 |
| gd16 | 2 | 29.7 (28–30) | 20.3 (20–22) | 825.3 | 84.3/84.3 | – | 2733 |

Der Vorteil gilt für diese extreme Verteilung. Bei dichter Ausgabe
überlappen sich die Laufzeiten. Bei Sparse sinken Zeit und Dateigrösse,
der gemessene RSS liegt etwas höher. GDAL bleibt schneller.

### Korrekturen nach Review

Unabhängiger Review und anschliessender Vereinfachungsreview auf
`cf9f270e`. Mehrbandige Average-Overviews ohne Sentinel behalten NaN,
teilweise fehlende Ganzzahlbänder ohne Sentinel scheitern beim Mosaik
auch über RIDX. Das reine Tiles-Callback nutzt Rohwerte und teilt
das Array ohne Kopie. Bei Summenüberlauf verwendet `stats` dieselbe
Fensterschleife erneut mit exakter Summe. Maskenanzeige für Overviews
und Dokumentation korrigiert.

`zsh "$D/build" 94b` wiederholte alle Produktprüfungen erfolgreich
mit je 108 Tests. `gdalpython "$D/check94"` und `zsh "$D/recheck94"`
bestätigten auch die Reproduktionen aus dem Review mit den gebauten
Produkten. `zsh "$D/perf94b"` wiederholte die Messung unverändert.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R93c | 2 | 162.6 (162–165) | 130.6 (130–132) | 128.5 | 65.6/68.0 | 2.2 | 74888 |
| R94b | 2 | 165.5 (163–169) | 131.0 (130–133) | 128.0 | 69.7/71.7 | 2.3 | 74888 |
| R94bsp | 2 | 77.3 (77–78) | 35.9 (35–40) | 467.5 | 78.8/79.0 | 2.3 | 2723 |
| gd16 | 2 | 28.7 (28–29) | 20.5 (20–21) | 818.2 | 84.2/84.4 | – | 2733 |

### Abschluss

Erneuter unabhängiger Review und Vereinfachungsreview von `8a91d9df`
ohne offenen fachlichen Befund. Die Maske nutzt die bestehende
Fensterdekodierung und die vorhandene Tile-Pipeline. Das zusätzliche
Callback ist nur bei selbst berechneten Masken erforderlich. Redaktionellen
Hinweis zur Integer-Ausnahme auch in der kurzen align-Javadoc nachgezogen,
`./gradlew javadoc` und `zsh "$D/docs"` für UTF-8, Links, Anker,
Skill-Verweise, Frontmatter und Whitespace bestanden. macOS ARM64
lokal abgenommen.

## R9.6 – Nachbarschaftsoperationen (20.12.2026)

`git switch -c codex/r96-focal` ab `edf7ae9` bei sauberem Stand.
Der bestehende Rasterrechner verarbeitet pro Quelle ein gemeinsames
erweitertes Fenster und verwirft Zwischenergebnisse nach der Nutzung.
Maximal eine zusätzliche 256er Arbeitsfläche pro Richtung begrenzt
den kumulierten Rand. Kein TIFF-spezifischer Aufruf für Filter.
`RasterOperations.calc` hat eine weitere Überladung für benannte Kerne.
Bestehende Verbraucher benötigen keine Migration.

### Abnahme und Vergleich

Umgebung wie R9.3. `./gradlew test installDist javadoc`,
`./gradlew test --tests '*RasterFormulaTest'`, `gdalpython "$D/check96"`
und `zsh "$D/build" 96` bestanden. Wie R9.4 alle Gradle-Aufrufe für
Dependencies, clean check, installDist, javadoc, nativeCompile und
nativeTest. Keine neuen Dependencies, je 110 erfolgreiche Tests.
`gdalpython -u src/test/reference/verify.py` mit Java-21-JAR und beiden
CLIs bestand. Für den parallelen ZSTD-COG aus der HTTP-Quelle mit Maske,
NoData, IDW, Mittelwert und Faltung wichen alle 8’943 Pixel um weniger
als 1e−12 von der unabhängigen Berechnung ab. Externes `HeightRaster`
mit `javac --release 21` und `native-image --no-fallback` inklusive
CRS, ZSTD und paralleler Filterkette lieferte laut `cmp` identische
Ausgaben. `zsh "$D/example96"` prüfte README-Beispiele und mit beiden
CLIs einen 2048²-Ausschnitt bei vier Workern, auf der JVM mit 32 MiB.

`gdal.Translate` erzeugte aus dem mit allen 16 swissALTI3D-Kacheln
abgeglichenen R9.3-Mosaik das Float32-Fenster ab (2048,2048) mit
2048² gültigen Werten, DEFLATE, Predictor 3, Tiles 256².
Für den Vergleich fiel die Wahl auf das Minimum. Beim Mittelwert
zeigte GDAL abweichende Randwerte. GDAL 3.13.3 `raster neighbors`
mit `kernel=equal`, `size=3`, `method=min` und Float64 mit NaN
ergab dieselben Werte einschliesslich Rändern. Auf R9.4 dient ein
spezialisierter externer serieller Tiles-Aufrufer als Vergleich,
der für diese lückenlosen Daten direkt das Float32-Minimum bildet.
R9.6 wertet die allgemeine Formel `focalMin(A,1)` aus.

`zsh "$D/perf96"` startete `python3 compare96.py trial96 R94b R96 gd16`.
Datei öffnen, berechnen und Ausgabe schliessen bzw. publizieren,
Float64, Tiles 256² unkomprimiert, JVM-Heap 32 MiB, GDAL-Cache 16 MiB
mit einem Python-Aufruf je Export und ohne explizite Parallelisierung.
Wie R9.4 je Vorlauf mit GDAL-Vollvergleich, drei Prozesse mit je
sechs Läufen, kalter erster API-Aufruf und letzte drei warme Aufrufe,
warmer Dateicache, separate Allokationsmessung und Bytevergleich.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R94b | 1 | 362.1 (358–373) | 299.0 (298–303) | 14.0 | 76.3/76.4 | 57.7 | 33555324 |
| R96 | 1 | 391.3 (386–400) | 318.9 (317–323) | 13.2 | 77.1/77.6 | 122.1 | 33555324 |
| gd16 | 1 | 123.5 (122–134) | 114.5 (114–117) | 36.6 | 92.3/92.4 | – | 33555322 |
| R96 | 4 | 202.0 (197–217) | 121.8 (120–153) | 34.4 | 97.9/99.2 | 126.3 | 33555324 |

Mit vier Workern liegt das warme Minimum knapp hinter GDAL.
Die seriell ausgewertete Formel braucht rund 7 % länger als der
spezialisierte Aufrufer. Die zusätzlichen Arrays erhöhen das
Allokationsvolumen. Der grosse Unterschied zum maximalen RSS
erklärt sich durch die begrenzte Lebensdauer je Fenster.

### Korrektur nach Review

Unabhängiger Review von `6b802e60` mit reproduziertem Verlust des
Restwerts bei mehrstufiger Auslöschung in Summe, Mittel und Faltung.
Vereinfachungsreview am gleichen Stand. Die drei Fälle verwenden jetzt
die gleiche kompensierte Summe und bei starker Auslöschung eine exakte
Berechnung. Der separate Summenpfad und das Array mit Einsen entfallen.
`zsh "$D/build" 96b` wiederholte die Produktprüfung erfolgreich mit
je 111 Tests. `zsh "$D/recheck96"` bestätigte die Beispiele, die
externen Filterausgaben und die Korrektur auch mit beiden CLIs.
Drei Zeilen mit Restwert je 1 ergaben im mittleren 5 × 3-Fenster
Summe 3 und Mittel 0,2 sowie mit horizontalem Kern je 1.
`zsh "$D/perf96b"` wiederholte die Messreihe.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R94b | 1 | 358.9 (356–412) | 301.5 (299–303) | 13.9 | 76.5/76.6 | 57.7 | 33555324 |
| R96b | 1 | 394.7 (386–419) | 320.2 (317–325) | 13.1 | 76.7/77.5 | 122.6 | 33555324 |
| gd16 | 1 | 124.0 (122–126) | 113.7 (112–115) | 36.9 | 92.3/92.4 | – | 33555322 |
| R96b | 4 | 197.7 (198–198) | 123.5 (121–131) | 34.0 | 94.1/98.2 | 126.2 | 33555324 |

### Abschluss

Erneuter unabhängiger Review von `d981b2fd` ohne offene Befunde.
Auslöschung, Gewichtung, Alignment und gemittelte Overviews mit
beiden CLIs bestätigt. Anschliessender Vereinfachungsreview auf
demselben Stand bestanden. Ein Rechenweg deckt einfache, gewichtete
und separierbare Summen ab. `zsh "$D/docs"` prüfte UTF-8, Links und
Anker, Skill-Verweise, Frontmatter und Whitespace. Abnahme lokal
auf macOS ARM64.

## R9.8.1 – ZSTD und Export profilieren (20.12.2026)

`git switch -c codex/r981-zstd-profile` ab `fcde356` mit sauberem
Arbeitsbaum. Reine Messetappe. Das mit `zsh "$D/build" 981`
erzeugte Produkt-JAR war laut `cmp` bytegleich mit R9.6. Umgebung,
Runtime-Abhängigkeiten und Gradle-Befehle wie R9.4. Je 111 Tests,
Javadoc, GDAL-Referenz mit Java 21 und beiden CLIs sowie externes
`HeightRaster` als Java- und Native-Verbraucher bestanden. Für den
externen COG verwendete der Aufrufer diesmal ZSTD-Stufe 1.

### Datensätze und Messung

`gdalpython data98.py` erzeugte sechs 1024²-Raster. `alti` ist der
linke obere 1024²-Ausschnitt des R9.6-DEM. Weitere Fälle in
Zeilenfolge ab x=y=0 mit Python 3.12 und `rng = random.Random(981)` für
die beiden Zufallsfälle in der angegebenen Reihenfolge.

- `zones` UInt16 mit (⌊x/31⌋ + 3⌊y/67⌋) modulo 71.
- `noise` UInt8 mit `rng.randbytes(1024)` pro Zeile.
- `ramp` Float64 mit `x*.25+3*y+math.sin((x+y)*.01)`.
- `color` RGB UInt8. Pro Band b von 1 bis 3 in Zeilenfolge
  `((x*b+y*(4-b))//7+rng.randrange(8))%256`.
- `flat` Float32 mit konstant 5.

`zsh "$D/prof981"` startete `zsh codec98 R981 Z1 Z2 Z3`.
Zunächst Java-21-Export, dann GDAL-Vollvergleich von Bändern, Werten,
Masken, NoData, Grid und CRS. `zsh "$D/checkboth"` prüfte dieselben
Ausgaben der schnellen Stufen mit beiden CLIs byteweise. Anschliessend
`/usr/bin/time -l java -Xmx64m` mit dem paketlokalen Messaufrufer
`Codec` ausserhalb des Produkts. Je Prozess dieselbe Reihenfolge wie
in der Tabelle. Pro Bild und Stufe 16 bereits gelesene Tiles à 256²
in einen wiederverwendeten Ausgabepuffer kodiert. Inklusive
Predictor 3 für Gleitkomma, sonst 2. Ohne Datei-I/O, TIFF-Layout und
Encoderaufbau. Je drei Prozesse mit zehn Durchläufen, davon fünf
zum Aufwärmen. Die Zellen zeigen Median in ms (Spanne), komprimierte
Nutzbytes und MiB/s für die 15 warmen Durchläufe.

| Quelle | Z1 | Z2 | Z3 (Aircompressor) |
|---|---:|---:|---:|
| alti | 4.49 (2.8–5.2) / 1988091 / 891 | 2.90 (2.8–3.2) / 1986478 / 1379 | 19.75 (18.6–20.9) / 1946283 / 202 |
| zones | 0.80 (0.7–1.1) / 2270 / 2492 | 0.71 (0.7–0.7) / 2270 / 2806 | 4.21 (1.7–4.5) / 21137 / 475 |
| noise | 1.07 (0.8–1.2) / 1048784 / 936 | 0.95 (0.9–1.2) / 1048784 / 1058 | 1.86 (1.7–3.4) / 1048800 / 538 |
| ramp | 11.63 (10.4–27.1) / 6172652 / 688 | 10.68 (10.5–11.8) / 6172004 / 749 | 10.33 (9.0–10.8) / 201004 / 775 |
| color | 2.80 (2.7–3.0) / 2992007 / 1071 | 23.24 (21.6–24.6) / 2281129 / 129 | 28.48 (27.7–31.0) / 1732666 / 105 |
| flat | 0.78 (0.8–0.8) / 2208 / 5106 | 0.80 (0.8–0.9) / 2208 / 4979 | 1.27 (1.1–1.8) / 1088 / 3153 |

RSS über den ganzen Codec-Prozess 121,4 MiB Median, 123,0 MiB Maximum.
Die feste Reihenfolge und die Spanne der ersten Läufe erlauben keine
allgemeine Rangfolge für kleine Zeitdifferenzen.

### Export und CPU-Stichproben

`python3 compare98.py trial981 R981 gd16` verwendete die 16 schweizerischen
Originalkacheln aus R9.3 mit dem gleichen GDAL-VRT-Vollvergleich,
Float32, Predictor 3, ZSTD-Stufe 1, Tiles 256² und acht Workern,
JVM-Heap 32 MiB und GDAL-Cache 16 MiB. Kompletter Export einschliesslich
Mosaikaufbau und Publikation. Wie R9.4 Vorlauf, drei Prozesse mit je
sechs Aufrufen bei warmem Dateicache, erster Aufruf kalt, letzte drei
warm, separate Diagnose der Allokationen, Vergleich jeder Datei.
R9.6 ist binär identisch mit dem gemessenen Java-Produkt.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R981 | 8 | 777.4 (744–798) | 493.1 (463–516) | 129.8 | 192.6/200.8 | 165.7 | 113871030 |
| gd16 | 8 | 583.1 (558–586) | 645.2 (617–667) | 99.2 | 135.5/136.4 | – | 109478390 |

Separat `java -XX:StartFlightRecording=settings=profile,filename=…`
mit `Codec bench 120 Z1 Z2` und `Run 8 8 inputs/swiss*.tif` sowie
`java Events codec981.jfr mos981.jfr`. Erste Raster-Methode je
`jdk.ExecutionSample`, keine Wandzeitanteile. Alle acht profilierten
Mosaike waren bytegleich mit dem Vorlauf.

- Codec mit Predictor, 530 Stichproben. 224 in `FastZstdEncoder.block`,
  181 in den beiden Predictor-Methoden, 95 im Huffman-Stream und 18
  beim Schreiben der Sequenzen. 108 der 224 lagen beim Weiterspringen nach einem Fehlschlag
  der Hash-Suche, 56 an der Bestimmung der Trefferlänge.
- Mosaik, 1409 Stichproben. 989 in `TiffLzwInputStream.read` auf der
  Eingabeseite, 123 im Huffman-Stream, 116 in der Blocksuche, 13 in
  der Vorauswahl und 9 beim Schreiben der Sequenzen. Hier begrenzt
  vor allem das Dekodieren der Originale die Wirkung am Encoder.
- R9.8.2 soll regelmässige Distanzen auf der Float64-Rampe und beim
  Farbraster prüfen. R9.8.3 soll die Literalkosten bei wenigen
  Treffern und die Wiederverwendung passender Tabellen messen.
  Für die spätere Auswahl sind die hohen Kosten von Z2 bei RGB,
  der Grössenvorteil von Z3 bei der Rampe und die unkomprimierbaren
  Zufallsbytes besonders aufschlussreich. Die Messung gilt lokal
  und entscheidet die Profilwahl zur Laufzeit nicht.

### Ergänzter Gesamtvergleich

Nach unabhängigem Review und Vereinfachungsreview auf `08c73418`
den Generator oben bitgenau beschrieben und vollständige Exporte
mit zwei weiteren Datensätzen ergänzt. `zsh "$D/ex981"` verwendete
`python3 ex98.py x981 {R981,gd16}_{color,ramp}_2` mit zwei Workern,
ZSTD-Stufe 2, Tiles 256², Predictor 2 bzw. 3, unkomprimierter
Eingabedatei, JVM-Heap 32 MiB und GDAL-Cache 16 MiB. Öffnen,
vollständige Ausgabe und Schliessen, sonst gleiches Verfahren wie
beim Mosaik. Vorlauf mit GDAL-Vollvergleich einschliesslich
Farbrollen. MP/s zählen Pixel unabhängig von der Bandanzahl.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R981_color_2 | 2 | 108.7 (108–109) | 13.1 (13–14) | 80.0 | 71.9/72.6 | 1.7 | 2281445 |
| R981_ramp_2 | 2 | 74.6 (71–76) | 9.1 (8–16) | 115.8 | 73.2/73.2 | 3.9 | 6172304 |
| gd16_color_2 | 2 | 3.2 (3–3) | 2.5 (2–3) | 416.8 | 64.0/64.4 | – | 1525189 |
| gd16_ramp_2 | 2 | 6.7 (7–7) | 5.9 (6–6) | 178.1 | 74.0/74.1 | – | 226291 |

Je 160 separate Exporte mit JFR-Profil und Vergleich der sechs
abschliessenden Dateien pro Fall. `java Events color.jfr ramp.jfr`
ergab bei RGB 152 von 228 Stichproben in der Blocksuche, 36 im
Predictor und 26 im Sequenzschreiber. Bei Float64 entfielen 66 von
138 auf den Predictor, 35 auf den Huffman-Stream und 29 auf die
Blocksuche. Das bestätigt die unterschiedlichen Schwerpunkte
und die grosse Grössenabweichung bei der Rampe.

`zsh "$D/build" 981b`, `cmp` der JARs und `zsh "$D/checkboth"`
wiederholten die Produktabnahme erfolgreich am identischen Produkt.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview von
`94daba5f` ohne offene Befunde. Temporäre Aufrufer für Profiling und Messung genügen.
`zsh "$D/docs"` prüfte UTF-8, Links, Anker, Skill-Verweise,
Frontmatter und Whitespace. Lokal auf macOS ARM64 abgenommen.

## R9.8.2 – Wiederkehrende Suchabstände (20.12.2026)

`git switch -c codex/r982-matches` ab `4dbe037`, Index und Arbeitsbaum
sauber. Hypothese aus R9.8.1: Die Nullfolgensuche übersieht bei
Gleitkommadaten mit Predictor 3 lange Wiederholungen in benachbarten
Zeilen. Stufen 1 und 2 verwenden jetzt einen Hinweis auf die Zeile
darüber oder eine um ein Byte versetzte Folge. Der Hinweis gilt ab
rund einem Achtel übereinstimmender Stichproben ohne Nullwörter.
Jedes siebte der ohnehin geprüften Wörter dient dazu. Die ungerade
Schrittweite wechselt zwischen Byteebenen. Jeder Treffer wird geprüft.
Die allgemeine Suche versucht ausserdem die zuletzt erfolgreiche
Distanz vor dem Hash-Treffer. Die Ausgabe kodiert weiterhin explizite
Distanzen. Keine zusätzlichen Arrays, keine Änderung von API,
Arbeitsfenster oder Dependencies.

### Varianten und Abnahme

`gdalpython samples.py` prüfte die Wiederholungen auf dem ersten
Tile. `python3 try982`, `python3 row982`, `python3 hint982` und
`zsh "$D/variant" NAME` mit Java 21 in temporären Kopien von R9.8.1,
GDAL-Prüfung und Codec-Messung wie dort. Die Auswahl erfolgte nach
Nutzbytes der Float64-Rampe unter Kontrolle des DEM. Reihenfolge Z1/Z2.

- Nur allgemeine Suche (`general`) ergab 652’450/531’746 Bytes, beim
  DEM stieg die warme Z2-Zeit auf 10,24 ms und die Datei wuchs.
- Begrenzung nach Anteil grosser Deltas (`large`) blieb bei mehr als
  2,5 MB, mit letzter Distanz (`recent`) bei rund 2,48 MB.
- Bei Übereinstimmung benachbarter Zeilen auf allgemeine Suche
  umschalten (`row`) ergab 497’665/487’832 Bytes. Festes Prüfen
  nur einer Diagonalrichtung (`diag`) erreichte 412’941/410’497
  Bytes, bevorzugte jedoch eine bestimmte Orientierung.
- Auswahl aller drei Richtungen mit jeder vierten Probe (`hint`)
  veränderte die DEM-Ausgabe. Jede siebte Probe (`hint7`) erreichte
  413’943/412’560 Bytes bei unveränderten Grössen des DEM-Ausschnitts.
  Das ist die gewählte Variante.

`./gradlew test --tests '*RasterWriterTest.fastZstd*'` und
`zsh "$D/build" 982` mit denselben Gradle-Aufrufen und Abhängigkeiten
wie R9.4 bestanden. Je 112 JVM- und Native-Tests, Javadoc,
GDAL-Referenzlauf mit JAR auf Java 21 und beiden CLIs, externer
Java-21- und Native-Verbraucher mit CRS und schnellem ZSTD-COG.

`zsh "$D/bench98" R982 R981` prüfte 3456 Frames mit Aircompressor
und libzstd 1.5.7 bitgenau. Je neun Längen bis 262’144 Bytes,
sechs Zeilenbreiten, zwei Stufen und 32 Muster mit Zufallsdaten,
kurzen Alphabeten, periodischen Werten, verschobenen Zeilen,
Nullfolgen und gemischten Blocktypen bei 32 MiB Heap. Danach
`codec98` und `checkboth` für Z1 und Z2 wie R9.8.1 mit GDAL und
beiden CLIs. Beim Codec-Lauf 92,5/93,2 MiB RSS Median/Maximum.
`python3 ex98.py` und `python3 compare98.py` verglichen den
vollständigen Export, Eingaben und Verfahren wie R9.8.1.
Zwei Worker mit Z2 für RGB und Float64, acht mit Z1 für das
64-Megapixel-Mosaik. Keine Native-Zeitmessung.

| Quelle | Z1 ms (Spanne) / Bytes / MiB/s | Z2 ms (Spanne) / Bytes / MiB/s |
|---|---:|---:|
| alti | 2.87 (2.7–5.1) / 1988091 / 1393 | 3.08 (3.0–3.1) / 1986478 / 1298 |
| zones | 0.89 (0.7–1.0) / 1400 / 2247 | 0.74 (0.7–0.8) / 1400 / 2718 |
| noise | 1.05 (0.9–1.2) / 1048784 / 953 | 0.96 (0.9–1.1) / 1048784 / 1038 |
| ramp | 7.42 (7.2–7.7) / 413943 / 1078 | 7.29 (6.9–7.6) / 412560 / 1097 |
| color | 2.87 (2.7–3.0) / 2992007 / 1044 | 19.16 (18.5–19.5) / 2280927 / 157 |
| flat | 0.86 (0.8–1.1) / 2208 / 4632 | 0.86 (0.8–0.9) / 2208 / 4645 |

| Export | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R981_color_2 | 2 | 129.4 (118–134) | 16.5 (15–21) | 63.7 | 72.3/73.0 | 1.7 | 2281445 |
| R981_ramp_2 | 2 | 88.8 (88–90) | 10.8 (10–19) | 97.1 | 72.8/75.4 | 3.9 | 6172304 |
| R982_color_2 | 2 | 133.9 (124–182) | 16.5 (15–21) | 63.7 | 72.1/72.2 | 1.7 | 2281243 |
| R982_ramp_2 | 2 | 76.7 (69–99) | 11.0 (9–14) | 95.6 | 72.0/73.1 | 3.9 | 412860 |
| gd16_color_2 | 2 | 3.7 (4–5) | 3.1 (3–4) | 333.2 | 64.2/69.6 | – | 1525189 |
| gd16_ramp_2 | 2 | 7.8 (8–8) | 7.0 (7–7) | 148.9 | 73.5/74.1 | – | 226291 |
| R981 | 8 | 771.7 (738–794) | 459.6 (438–491) | 139.3 | 188.6/194.2 | 165.9 | 113871030 |
| R982 | 8 | 758.9 (683–909) | 467.5 (443–530) | 136.9 | 157.6/193.0 | 165.6 | 113827471 |
| gd16 | 8 | 549.9 (539–583) | 618.8 (588–625) | 103.4 | 138.9/139.2 | – | 109478390 |

Übernahme wegen der deutlich kleineren Float64-Ausgabe (−93,3 %)
und der kleineren Zonen-Blöcke. Die warmen Exportzeiten überlappen
sich. Beim DEM liegt der neue Median 1,7 % höher. GDAL liefert
kleinere Dateien, liegt beim warmen Mosaik in dieser Serie zeitlich
hinter beiden Java-Varianten und benötigt weniger maximalen RSS.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview von
`3377d615` ohne offene Befunde. Die vorhandene Stichprobe und ein zusätzlicher ganzzahliger Zeilenabstand genügen.
`zsh "$D/docs"` prüfte UTF-8, Links, Anker, Skill-Verweise,
Frontmatter und Whitespace. Lokal auf macOS ARM64 abgenommen.

## R9.8.3 – Literalkosten und Tabellenwiederverwendung (20.12.2026)

`git switch -c codex/r983-entropy` ab `7f036ed` mit sauberem Stand.
[RFC 8878, Literale](https://www.rfc-editor.org/rfc/rfc8878.html#section-3.1.1.3.1)
und [Sequenzen](https://www.rfc-editor.org/rfc/rfc8878.html#section-3.1.1.3.2)
für den Blockaufbau geprüft. Keine Codeübernahme. Die Auswahl rechnet
die Stichprobe auf die Literalzahl hoch und berücksichtigt Tabellen-
und Headerkosten. Nur erfolgreich ausgegebene komprimierte Blöcke
ändern die aktuelle Tabelle. Der nächste Frame startet ohne Tabelle.
Die vierte feste Tabelle gewichtet kleine Differenzen. Bei vielen
kleinen Deltas ohne auffällige Wiederholungen kann die Suche entfallen.
Die Periodenprüfung nimmt dazu eine zweite Stichprobe mit Schritt 61.
Die Stichproben können das Datenmuster verfehlen. Eine Platzersparnis
gegenüber Rohblöcken wird vor der Ausgabe geprüft.

### Varianten und Abnahme

`python3 "$D/entropy"` und `zsh "$D/variant" NAME` wie R9.8.2.
Die Messungen mit 64 MiB Heap und der GDAL-Vollvergleich erfolgten
jeweils auf denselben sechs Rastern aus R9.8.1.

- `treeless` berücksichtigt die Tabellenkosten. Beim DEM-Ausschnitt sank
  die Z1-Nutzgrösse von 1’988’091 auf 1’986’011 Bytes.
- `nohits` erlaubt zusätzlich komprimierte Literale ohne Sequenzen.
  Bei RGB sank die Z1-Nutzgrösse von 2’992’007 auf 1’912’142 Bytes.
- `bypass` überspringt bei passenden Differenzen die Suche. Bei RGB
  sank die warme Z2-Zeit der Kodierung von 18,06 auf 4,20 ms.
- `delta` mit vierter Tabelle erreichte bei RGB auf beiden Stufen
  1’874’475 Nutzbytes. Der Produktstand priorisiert erkannte
  Zeilenwiederholungen vor dem Überspringen der Suche.

`./gradlew test --tests '*RasterWriterTest.fastZstd*' --tests '*RasterWriterTest.huffman*'`
und `zsh "$D/build" 983` bestanden mit den Gradle-Aufrufen und
Abhängigkeiten von R9.4. Je 113 JVM- und Native-Tests, Javadoc,
GDAL-Referenz mit Java-21-JAR und beiden CLIs, externer Java-21-
und Native-Verbraucher mit CRS und schnellem ZSTD-COG.
`zsh "$D/bench98" R983 R982` wiederholte die 3456 Frame-Vergleiche,
GDAL-, CLI- und Laufzeitprüfungen wie R9.8.2. Codec-RSS 92,7 MiB
Median und 93,4 MiB Maximum.

| Quelle | Z1 ms (Spanne) / Bytes / MiB/s | Z2 ms (Spanne) / Bytes / MiB/s |
|---|---:|---:|
| alti | 2.97 (2.8–5.3) / 1985759 / 1348 | 3.18 (3.0–3.3) / 1984822 / 1257 |
| zones | 0.87 (0.7–1.0) / 1400 / 2296 | 0.72 (0.7–0.7) / 1400 / 2771 |
| noise | 1.25 (1.0–1.6) / 1048784 / 802 | 1.18 (1.0–1.7) / 1048784 / 846 |
| ramp | 7.49 (7.3–8.2) / 413943 / 1068 | 7.44 (7.3–8.1) / 412560 / 1076 |
| color | 4.60 (4.5–4.7) / 1874475 / 652 | 4.51 (4.4–4.7) / 1874475 / 665 |
| flat | 0.86 (0.8–1.1) / 2208 / 4638 | 0.84 (0.8–0.9) / 2208 / 4744 |

| Export | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R982_color_2 | 2 | 112.3 (103–118) | 14.9 (14–16) | 70.2 | 73.2/74.8 | 1.7 | 2281243 |
| R982_ramp_2 | 2 | 69.2 (65–72) | 7.9 (7–16) | 133.2 | 72.3/74.5 | 3.9 | 412860 |
| R983_color_2 | 2 | 68.3 (65–71) | 5.9 (5–9) | 176.6 | 71.7/72.1 | 1.7 | 1874791 |
| R983_ramp_2 | 2 | 69.8 (67–72) | 9.8 (8–12) | 107.5 | 73.3/73.9 | 3.9 | 412860 |
| gd16_color_2 | 2 | 3.6 (3–4) | 2.9 (3–3) | 361.5 | 65.3/65.3 | – | 1525189 |
| gd16_ramp_2 | 2 | 7.5 (7–10) | 6.4 (6–7) | 162.7 | 73.4/74.6 | – | 226291 |
| R982 | 8 | 700.3 (671–725) | 362.0 (349–382) | 176.8 | 158.5/176.6 | 162.7 | 113827471 |
| R983 | 8 | 742.6 (672–770) | 358.1 (350–404) | 178.7 | 199.6/209.0 | 163.2 | 113600376 |
| gd16 | 8 | 585.9 (572–602) | 552.7 (550–572) | 115.8 | 134.7/140.1 | – | 109478390 |

`gdalpython trees` mit den Ergebnissen beider schneller Stufen und
dem Z1-Mosaik prüfte die Header und die erste Tabelle pro Frame.
Im Mosaik enthielten 2018 Blöcke eine Tabelle, 1918 übernahmen sie,
96 waren RLE und 64 hatten rohe Literale. Bei RGB bestanden alle
48 Blöcke aus Huffman-kodierten Literalen ohne Sequenzen, davon
31 mit übernommener Tabelle. Die Rampe verwendete rohe Literale.

Der RGB-Export mit Z2 braucht warm 5,9 statt 14,9 ms bei rund 18 %
kleinerer Datei. Reines RGB-Kodieren mit Z1 ist langsamer als in
R9.8.2, liefert aber ebenfalls die kleinere Datei. Bei Float64
überlappen die Zeitbereiche. Das Mosaik spart 227’095 Bytes bei
ähnlicher warmer Laufzeit, höherem kaltem Median und höherem
maximalem RSS. Die vierte Tabelle ist statisch, pro Encoder wird
eine Referenz auf die letzte Tabelle gespeichert.

Zusatzmessung `python3 compare98.py low983 R982-prof R983-prof`
mit je 32 MiB Heap, `-XX:CICompilerCount=2 -XX:+UseSerialGC`.

| Export | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R982-prof | 8 | 819.2 (769–836) | 378.6 (368–397) | 169.1 | 106.8/108.1 | 164.0 | 113827471 |
| R983-prof | 8 | 815.6 (796–896) | 371.2 (359–412) | 172.4 | 106.9/110.3 | 163.7 | 113600376 |

Mit dem optionalen JVM-Profil bleibt der Median bei rund 107 MiB.
Ein unverändertes RSS-Maximum lässt sich nicht zusichern. Übernahme
wegen der geringeren Ausgabemenge und der RGB-Beschleunigung auf
Stufe 2 bei gleichbleibender Grösse der Arbeitsarrays.

### Korrektur nach Review

Beim unabhängigen Review auf `0d89eded` wurde eine periodische
UInt8-Datei mit fünf wiederkehrenden Zeilen von 1’277 auf 52’587
Bytes vergrössert. Nach Vereinfachungsreview am selben Stand prüft
die zweite Stichprobe Wörter in Abständen von 16 Bytes. Damit trifft
sie in allen unterstützten Tile-Breiten dieselben Spalten jeder Zeile.
`./gradlew test --tests '*RasterWriterTest.smallDeltas*' --tests '*RasterWriterTest.huffman*'`
zeigte zunächst noch einen Fehlschlag bei 16 Zeilen. Die schnelle
Hash-Suche konnte trotz erkannter Periode den Treffer überspringen.
Die Stichprobe liefert daher den Abstand direkt als Suchkandidaten.
Erneuter gezielter Test erfolgreich.

`zsh "$D/build" 983b` wiederholte die Produktabnahme mit je 114 Tests
erfolgreich. `zsh "$D/recheck983"` prüfte den externen Aufrufer
mit Perioden von 5, 6, 8, 10, 12, 16, 21 und 32 Zeilen auf beiden
Stufen gegen GDAL. Alle Ausgaben waren kleiner als zwei Perioden,
bei fünf Zeilen 1’268 Bytes. Erneut 3456 Frames, sechs GDAL-Vollvergleiche
je Stufe, CLI-Vergleich und alle Messungen wie oben. Codec-RSS
92,1/92,8 MiB. Im Mosaik gleiche Blockverteilung, bei RGB jetzt
47 bzw. 46 Blöcke ohne Sequenzen.

| Quelle | Z1 ms (Spanne) / Bytes / MiB/s | Z2 ms (Spanne) / Bytes / MiB/s |
|---|---:|---:|
| alti | 2.96 (2.7–3.1) / 1985759 / 1354 | 3.20 (3.1–3.4) / 1984822 / 1250 |
| zones | 0.95 (0.8–1.0) / 1400 / 2112 | 0.72 (0.7–0.7) / 1400 / 2772 |
| noise | 1.06 (0.9–1.6) / 1048784 / 939 | 0.98 (0.9–1.3) / 1048784 / 1025 |
| ramp | 7.31 (7.1–8.1) / 413943 / 1094 | 7.29 (7.0–8.3) / 412560 / 1098 |
| color | 4.91 (4.8–5.2) / 1874480 / 610 | 5.55 (5.3–6.0) / 1889650 / 541 |
| flat | 0.86 (0.8–1.1) / 2208 / 4646 | 0.82 (0.8–0.9) / 2208 / 4862 |

| Export | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R982_color_2 | 2 | 112.8 (110–116) | 15.0 (14–17) | 70.0 | 72.2/72.9 | 1.7 | 2281243 |
| R982_ramp_2 | 2 | 68.9 (66–72) | 8.2 (7–13) | 128.5 | 72.4/72.7 | 3.9 | 412860 |
| R983b_color_2 | 2 | 74.7 (73–75) | 10.9 (9–14) | 96.1 | 74.4/75.0 | 1.7 | 1889966 |
| R983b_ramp_2 | 2 | 68.7 (64–76) | 8.4 (8–21) | 125.0 | 73.5/73.5 | 3.9 | 412860 |
| gd16_color_2 | 2 | 3.6 (4–4) | 2.9 (3–3) | 362.2 | 64.2/65.1 | – | 1525189 |
| gd16_ramp_2 | 2 | 7.2 (7–8) | 6.5 (6–7) | 162.4 | 74.4/76.7 | – | 226291 |
| R982 | 8 | 713.4 (710–996) | 442.7 (428–479) | 144.6 | 184.4/189.0 | 165.3 | 113827471 |
| R983b | 8 | 725.4 (712–800) | 444.7 (432–498) | 143.9 | 143.6/197.0 | 165.5 | 113600376 |
| gd16 | 8 | 564.8 (544–592) | 593.3 (576–616) | 107.9 | 135.6/137.5 | – | 109478390 |
| R982-prof | 8 | 846.3 (819–884) | 459.7 (433–475) | 139.2 | 107.4/107.6 | 166.2 | 113827471 |
| R983b-prof | 8 | 880.8 (858–970) | 441.7 (429–482) | 144.9 | 106.9/108.8 | 167.2 | 113600376 |

Auf dem korrigierten Stand sinkt die warme Zeit für RGB mit Stufe 2
von 15,0 auf 10,9 ms, die Dateigrösse um 17,2 %. Das Mosaik bleibt
warm innerhalb der Streuung des Vorgängers. Der Spitzen-RSS bleibt
in beiden Profilen etwas höher.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview von
`a9a23917` ohne offene Befunde. Die Periodenprüfung verwendet die vorhandene Hashtabelle.
`zsh "$D/docs"` prüfte UTF-8, Links, Anker, Skill-Verweise,
Frontmatter und Whitespace. Lokal auf macOS ARM64 abgenommen.

## R9.8.4 – Automatische Kompression (20.12.2026)

`git switch -c codex/r984-selection` ab `29f383e`, Index und Arbeitsbaum
sauber. `RasterCompression.compare` testet die verlustfreien Varianten,
`select` liefert direkt die Einstellungen. CLI-Diagnose `compression`
und Schreiboption `--compression auto`. Keine Änderung der Vorgaben
für bestehende Aufrufer. Keine neue Abhängigkeit.

### Getrennte Kostenmessung

`javac --release 21` und `/usr/bin/time -l java -Xmx32m -cp 'helper:static/R983b/*' ch.so.agi.raster.Cost`
auf Temurin 21 wie R9.8.1. Jeweils das erste Tile der sechs Eingaben
in drei Grössen. Kodierung mit Predictor im bestehenden Encoder,
Lesen des gesamten Tiles inklusive Rohwertmaterialisierung vom
offenen Reader bei warmem Dateicache. Jeweils alle Werte geprüft.
Hohe Startkosten beim ersten Bild, deshalb vollständiger
Aufwärmdurchlauf vor Wiederholung in drei frischen Prozessen.
`python3 calstats.py` zeigt Mediane der letzten fünf von neun
Wiederholungen je Fall und Prozess über alle passenden Bilder.
Schreiben/Lesen in ns pro Rohbyte, ohne Anspruch auf Übertragbarkeit.

| Codec | Predictor | 64 | 128 | 256 |
|---|---:|---:|---:|---:|
| DEFLATE | 1 | 5.92/1.80 | 7.37/1.32 | 13.40/1.26 |
| DEFLATE | 2 | 6.72/2.37 | 5.81/1.53 | 9.37/1.29 |
| DEFLATE | 3 | 6.01/2.31 | 7.97/2.13 | 7.40/2.09 |
| LZW | 1 | 2.87/2.42 | 3.82/2.17 | 5.17/2.35 |
| LZW | 2 | 3.48/2.90 | 4.08/2.67 | 4.50/2.56 |
| LZW | 3 | 3.28/3.01 | 4.02/2.86 | 5.52/2.84 |
| NONE | 1 | 0.04/1.80 | 0.03/0.89 | 0.02/0.46 |
| Z1 | 1 | 0.19/1.45 | 0.11/0.47 | 0.09/0.18 |
| Z1 | 2 | 0.91/2.40 | 0.84/1.43 | 0.78/1.04 |
| Z1 | 3 | 1.15/1.43 | 0.85/1.08 | 0.75/0.93 |
| Z2 | 1 | 0.60/1.23 | 0.17/0.36 | 0.12/0.19 |
| Z2 | 2 | 1.04/2.42 | 0.92/1.40 | 0.80/1.05 |
| Z2 | 3 | 1.19/1.46 | 0.95/0.99 | 0.81/0.94 |
| Z3 | 1 | 4.21/1.56 | 1.49/0.94 | 3.04/1.06 |
| Z3 | 2 | 2.87/2.53 | 1.69/1.40 | 1.30/1.09 |
| Z3 | 3 | 2.34/1.51 | 1.41/1.05 | 1.19/1.06 |

Aus den Grössenordnungen abgeleitete feste Gewichte für Schreiben
und Lesen pro Rohbyte, mit einem konservativen Lesewert für schnelle
ZSTD-Stufen, damit unkomprimierbare Blöcke keine künstliche Prämie
für Kompression erhalten.

| NONE | Z1 | Z2 | Z3 | DEFLATE | LZW | Aufschlag Predictor 2 oder 3 |
|---|---|---|---|---|---|---|
| 0,03/0,46 | 0,15/0,5 | 0,25/0,5 | 2/0,85 | 8/1,3 | 4/2,3 | 0,7/0,75 |

Die Gewichte sind ein Modell. Die ausgewogene Bewertung setzt ein
zusätzliches Byte mit 16 ns an. Pro Kachel kommen pauschal 2048
Byteäquivalente für Zugriff und Verwaltung hinzu. Das berücksichtigt
die höheren Lesekosten kleiner Kacheln. Ein Versuch mit drei linear
verteilten Positionen und geringerem Aufschlag wählte für das
swissALTI3D-Mosaik 64er Tiles mit 119’502’967 Bytes. Verschiedene
Kachelgrössen trafen dabei auf unterschiedliche Geländeabschnitte.
Jetzt werden die Rasterdrittel räumlich versetzt beprobt. Bei bis
zu vier Kacheln wird die gesamte Stufe geprüft. Das ist keine
vollständige Optimierung über alle Stellen oder Auflösungen.

### Prüfung

`./gradlew test installDist javadoc` und `gdalpython "$D/check94"`.
Beim Wechsel auf vier Proben für kleine Raster schlug zunächst die
bisherige Testgrenze von drei fehl. Angepasst und erfolgreich wiederholt.
`zsh "$D/cases984" R984` mit beiden CLIs bestätigte identische
Ranglisten bei neun Quellen. Einschliesslich RIDX, 64-GiB-Sparse-TIFF,
RGB und Masken. Mit 32 MiB Heap auf der JVM. Alle ausgegebenen
Rohwerte und Masken gegen GDAL verglichen. Automatisch kodiertes
Mosaik gegen GDAL-VRT, paralleles Minimum gegen `raster neighbors`
und COG-Ausgabe auf dem DEM geprüft.

`zsh "$D/build" 984` wiederholte die Gradle-Aufrufe und die
GDAL-Referenzabnahme wie R9.4 erfolgreich. Je 116 Tests, JAR auf
Temurin 21, JVM- und Native-CLI sowie externer Java-21- und
Native-Verbraucher mit CRS, ZSTD und Auswahl auf der verketteten
Sicht. Keine zusätzlichen Laufzeitabhängigkeiten.

### End-to-End auf der JVM

`zsh "$D/perf984" R984` startete `python3 ex984.py` und
`python3 compare984.py`. Wie R9.8.1 mit warmem Dateicache,
32 MiB JVM-Heap, 16 MiB GDAL-Cache und drei Prozessen pro Variante
nach GDAL-Vollvergleich. Erster API-Aufruf und letzte drei von sechs,
separate Allokationsmessung, jede Ausgabe mit dem Vorlauf verglichen.
R984 schliesst bei jedem Export die gesamte Auswahl ein.
Bei RGB und Float64 zwei Worker, bei swissALTI3D acht. R983b und
GDAL schreiben direkt ZSTD 1 mit Predictor 2 bzw. 3 und Tiles 256².
Die Auswahl traf bei diesen drei Eingaben dieselbe Entscheidung.

| Export | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R983b_color_1 | 2 | 67.5 (67–71) | 8.0 (5–10) | 130.5 | 72.2/74.2 | 1.7 | 1874796 |
| R983b_ramp_1 | 2 | 67.6 (61–73) | 10.1 (7–13) | 104.0 | 70.9/72.7 | 3.9 | 414243 |
| R984_color_1 | 2 | 180.7 (172–185) | 68.6 (66–72) | 15.3 | 84.3/84.9 | 21.0 | 1874796 |
| R984_ramp_1 | 2 | 255.3 (250–257) | 114.6 (110–124) | 9.2 | 90.1/90.7 | 39.2 | 414243 |
| gd16_color_1 | 2 | 3.1 (3–3) | 2.3 (2–3) | 452.4 | 65.3/65.5 | – | 1523267 |
| gd16_ramp_1 | 2 | 7.1 (7–10) | 6.2 (6–7) | 169.7 | 72.7/78.0 | – | 220936 |
| R983b | 8 | 768.9 (735–824) | 460.5 (438–510) | 139.0 | 205.8/210.0 | 165.2 | 113600376 |
| R984 | 8 | 843.8 (822–865) | 559.4 (528–597) | 114.4 | 180.1/181.0 | 187.2 | 113600376 |
| gd16 | 8 | 565.9 (545–575) | 600.1 (531–645) | 106.6 | 135.5/136.1 | – | 109478390 |

Der Aufpreis der Auswahl ist bei kleinen Rastern besonders sichtbar.
Beim Mosaik steigt der warme Median von 460,5 auf 559,4 ms.
Im separaten Diagnoselauf dauerte allein die Auswahl zuletzt
149–160 ms. Bei häufig wiederholtem Export derselben Daten können
Aufrufer die ermittelten Optionen direkt wiederverwenden.
Die Ergebnisse sind keine Prognose für andere Dateiverteilungen.

### Korrektur nach Review

Beim unabhängigen Review von `adc592e8` verwies ein Testfall mit
4’194’304 × 1 Float32-Werten auf eine falsche Prüfung der
Classic-TIFF-Grenze. Nach Vereinfachungsreview auf demselben Stand
nutzen Sparse-Ausgaben auch für NONE die vorhandene Endprüfung pro
geschriebenem Block. Dichte unkomprimierte Ausgaben prüfen weiterhin
vorab die Obergrenze. `./gradlew installDist`, `gdalpython "$D/check94"`
und `zsh "$D/build" 984b` wiederholten erfolgreich die Abnahme
mit je 116 Tests und dem neuen Regressionstest bei beiden CLIs.
Das dichte Classic TIFF wurde wie erwartet abgewiesen, die impliziten
Leerblöcke blieben mit GDAL vollständig lesbar.
`zsh "$D/cases984" R984b` und `zsh "$D/perf984" R984b` wiederholten
die zusätzlichen CLI-Fälle und die End-to-End-Messung.

| Export | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| R983b_color_1 | 2 | 69.0 (68–76) | 7.1 (5–10) | 147.1 | 72.1/72.4 | 1.7 | 1874796 |
| R983b_ramp_1 | 2 | 68.4 (68–71) | 10.0 (7–20) | 105.2 | 72.1/73.3 | 3.9 | 414243 |
| R984b_color_1 | 2 | 185.6 (175–207) | 71.7 (67–77) | 14.6 | 84.0/84.9 | 21.0 | 1874796 |
| R984b_ramp_1 | 2 | 255.1 (254–267) | 117.0 (111–124) | 9.0 | 90.1/91.7 | 39.2 | 414243 |
| gd16_color_1 | 2 | 3.2 (3–3) | 2.4 (2–2) | 444.3 | 65.1/65.9 | – | 1523267 |
| gd16_ramp_1 | 2 | 7.7 (7–10) | 6.6 (6–7) | 159.6 | 73.5/74.3 | – | 220936 |
| R983b | 8 | 768.2 (725–781) | 442.3 (434–465) | 144.7 | 190.0/194.1 | 165.0 | 113600376 |
| R984b | 8 | 804.7 (797–868) | 531.0 (511–573) | 120.5 | 183.3/196.0 | 187.4 | 113600376 |
| gd16 | 8 | 561.3 (549–590) | 599.4 (584–609) | 106.8 | 137.3/138.9 | – | 109478390 |

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview von
`7178058b` ohne offene Befunde. Die Rangliste verwendet dieselben Encoder und Maskenfunktionen wie der Writer.
`zsh "$D/docs"` prüfte UTF-8, Links, Anker, Skill-Verweise,
Frontmatter und Whitespace. Lokal auf macOS ARM64 abgenommen.

## R9.8.5 – Kompressionsprofile (20.12.2026)

`git switch -c codex/r985-profiles` ab `54c64dc` auf sauberem Stand.
`RasterCompression.Profile` und `--profile` verwenden die festen
Kandidaten und Kosten aus R9.8.4. Die Bewertung ist im
[Handbuch](writing/compression.adoc#compression) beschrieben.
Die Zahlen sind Gewichtungen für verschiedene Zielsetzungen.
`BALANCED` erhält das bisherige Verhalten. Die bestehenden APIs,
die Standardkompression DEFLATE und das explizite JPEG bleiben erhalten.
Keine Migration oder neue Laufzeitabhängigkeit.

### Abnahme

`./gradlew test installDist javadoc` und
`./gradlew test --tests '*RasterWriterTest.profiles*'` bestanden.
`gdalpython "$D/check94"` und `zsh "$D/cases985"` prüften alle fünf
Profile, die Kommandozeilenbeispiele, die Ranglisten auf RIDX und
einem DEM, verlustfreien RGB-Export, Masken, COG, HTTP-Ausschnitt,
Konflikte, vollständige Mosaikausgabe und verkettete Filter.
Beide CLIs lieferten identische Ranglisten. JVM-Heap 32 MiB.

`zsh "$D/doc985"` prüfte die Beispiele mit beiden CLIs, einem
Java-21-Aufrufer und GDAL. `zsh "$D/build" 985` bestand mit
den Gradle-Prüfungen und unveränderten Dependencies von R9.4.
Je 117 erfolgreiche Tests. Referenzabnahme mit dem JAR auf
Temurin 21 und beiden CLIs. Externes `HeightRaster` nutzte alle
fünf Profile auf einer berechneten Sicht mit CRS, ZSTD und Masken
auf Java 21 und als Native Image. Bytegleiche Ausgaben laut `cmp`.

### Profilvergleich auf der JVM

`zsh "$D/perf985"` startete `python3 compare985.py` für dieselben
16 swissALTI3D-Kacheln wie R9.8.1. Java analysiert bei jedem
vollständigen Mosaikexport die Daten erneut. R984b ist die bisherige
ausgewogene Auswahl. GDAL erhält die zugehörigen festen Einstellungen
ohne Analyse. Für DEFLATE wurde die Standardstufe 6 verwendet.
Die Zahlen der ZSTD-Stufen bedeuten unterschiedliche Suchverfahren
in beiden Produkten. Für alle Varianten 8000² Float32-Werte mit
acht Workern, JVM-Heap 32 MiB, GDAL-Cache 16 MiB, warmer Dateicache.
Erster API-Aufruf und letzte drei von sechs Aufrufen in je drei
Prozessen in wechselnder Reihenfolge nach Vorlauf mit GDAL-VRT.
Wie R9.8.1 komplette Dateien gegen den jeweiligen Vorlauf geprüft,
Allokationen mit getrenntem Diagnoselauf.

| Profil | Codec | Predictor | Tile-Seite |
|---|---|---:|---:|
| FAST | NONE | 1 | 256 |
| SIZE | DEFLATE | 3 | 128 |
| BALANCED | ZSTD 1 | 3 | 256 |
| READ | ZSTD 2 | 1 | 128 |
| CLOUD | ZSTD 3 | 3 | 64 |

| Export | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| BALANCED | 8 | 844.4 (784–940) | 557.2 (537–579) | 114.9 | 179.7/184.4 | 188.1 | 113600376 |
| CLOUD | 8 | 2260.7 (2205–2499) | 1700.9 (1656–1780) | 37.6 | 193.9/204.3 | 3686.8 | 113049462 |
| FAST | 8 | 719.3 (687–754) | 527.0 (481–566) | 121.4 | 180.3/195.2 | 188.8 | 268444140 |
| R984b | 8 | 857.5 (841–880) | 567.9 (537–606) | 112.7 | 189.6/208.8 | 187.4 | 113600376 |
| READ | 8 | 1139.4 (1134–1141) | 773.5 (743–833) | 82.7 | 163.3/182.1 | 199.8 | 239125596 |
| SIZE | 8 | 1458.7 (1458–1466) | 1228.1 (1213–1252) | 52.1 | 178.1/186.5 | 165.1 | 110491691 |
| gd-BALANCED | 8 | 559.7 (546–578) | 615.5 (597–635) | 104.0 | 137.9/138.1 | – | 109478390 |
| gd-CLOUD | 8 | 531.3 (516–539) | 628.7 (603–647) | 101.8 | 118.3/119.4 | – | 111903187 |
| gd-FAST | 8 | 486.8 (477–493) | 477.3 (459–500) | 134.1 | 111.6/114.4 | – | 268444322 |
| gd-READ | 8 | 362.5 (354–374) | 473.8 (455–506) | 135.1 | 131.1/138.5 | – | 172838303 |
| gd-SIZE | 8 | 545.7 (525–555) | 655.8 (634–683) | 97.6 | 123.3/123.9 | – | 110481779 |

Bei FAST liegen die warmen Zeiten teilweise im Bereich von
BALANCED. Die unkomprimierte Datei ist mehr als doppelt so gross.
SIZE liefert hier die kleinste der fünf Java-Ausgaben, benötigt
aber mehr als doppelt so lange wie BALANCED. CLOUD erzeugt bei
vielen kleinen Tiles mit Aircompressor erhebliche kurzlebige
Allokationen. 3687 MiB summiert pro Export sind vom gemessenen
maximalen RSS von 204 MiB und dem 32-MiB-Heap zu unterscheiden.
Für allgemeine Exporte bleibt BALANCED die automatische Vorgabe.

### Lesen und HTTP

`zsh "$D/read985"` mit `python3 read985.py` misst das sequentielle
Öffnen und Lesen aller Werte in 256²-Fenstern, an Rändern abgeschnitten.
Beide Reader lesen dieselben, zuvor vollständig mit GDAL überprüften
Java-Ausgaben. Pro Fenster einen Wert in eine Kontrollsumme aufgenommen,
alle Summen gleich. Wie beim Export drei Prozesse mit sechs Durchläufen,
gleiche Heaps bzw. Caches und separater Allokationslauf.

| Eingabe | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| BALANCED | 1 | 405.4 (392–408) | 240.7 (239–247) | 265.9 | 95.6/95.9 | 713.0 | 113600376 |
| READ | 1 | 304.0 (301–311) | 139.8 (130–149) | 457.8 | 92.4/95.8 | 815.9 | 239125596 |
| gd-BALANCED | 1 | 240.1 (240–243) | 239.1 (239–243) | 267.6 | 72.0/72.3 | – | 113600376 |
| gd-READ | 1 | 69.9 (70–73) | 68.6 (68–70) | 933.0 | 72.2/72.3 | – | 239125596 |

READ verkürzt die warme Lesezeit auf der JVM um rund 42 % bei
mehr als doppelter Dateigrösse. GDAL liest beide Dateien schneller,
bei BALANCED überlappen sich die gemessenen Zeiten.

`gdalpython http985.py` prüfte auf dem lokalen Range-Server das
64²-Fenster ab (221,287) der COGs aus `alti`. Pro Variante dreimal
frischer Java-21-Prozess bzw. geleerter GDAL-VSI-Cache. Summe aller
4096 Werte gleich der unkomprimierten Quelle. GET-Zahlen und
Nutzbytes schliessen das Öffnen ein, die Wandzeiten messen nur das
Lesen bei offenem Reader. Die JVM summiert die Werte innerhalb der
Zeitmessung. Die GDAL-Python-Prüfung summiert anschliessend.
Der GDAL-Prozess bleibt geöffnet. Die Zeiten dienen zur Einordnung
innerhalb der jeweiligen Variante.

| COG | Reader | Cache | GET | Bytes | Median ms (Spanne) |
|---|---|---|---:|---:|---:|
| cog-cloud.tif | JVM | cold | 7 | 45056 | 10.759 (10.673–10.815) |
| cog-cloud.tif | JVM | warm | 0 | 0 | 1.626 (1.605–1.636) |
| cog-cloud.tif | GDAL | cold | 3 | 49263 | 0.417 (0.417–0.466) |
| cog-cloud.tif | GDAL | warm | 0 | 0 | 0.013 (0.010–0.013) |
| cog-balanced.tif | JVM | cold | 13 | 249856 | 21.250 (21.023–22.002) |
| cog-balanced.tif | JVM | warm | 0 | 0 | 7.621 (7.433–7.680) |
| cog-balanced.tif | GDAL | cold | 2 | 262144 | 0.923 (0.877–0.965) |
| cog-balanced.tif | GDAL | warm | 0 | 0 | 0.014 (0.014–0.019) |

Beim einmaligen JVM-Zugriff sinkt die Übertragung von 249’856 auf
45’056 Bytes. Der erste GDAL-Zugriff braucht mit CLOUD einen GET
mehr, überträgt aber ebenfalls deutlich weniger Daten. Die direkte
Wiederholung desselben Fensters braucht bei beiden Lesern keine
weiteren GETs. Das konkrete Fenster und der lokale Server erlauben
keine allgemeine Prognose über Netzlatenzen.

### Präzisierung nach dem Review

Der erste unabhängige Review am Baum `1ba4b04a` zeigte, dass das
Handbuch die Layout-Vorgaben mit dem erzeugten Layout gleichsetzte.
Der anschliessende Vereinfachungsreview ergab keinen weiteren Befund.
Die Korrektur betrifft nur die Dokumentation. `zsh "$D/layout985"`
startete zunächst vor Abschluss von `nativeCompile`. Nach dem Build
bestätigten beide CLIs und GDAL mit identischen Rasterwerten die
Unterschiede. Bei 4’194’304 × 1 Float32-Pixeln mit drei Einsen und
`--sparse` ergab BALANCED Classic TIFF und SIZE BigTIFF. Bei
339 × 263 fortlaufenden UInt32-Werten mit `--cog` ergaben sich
je nach Profil eine bis drei Overviews.

`zsh "$D/build" 985b`, `zsh "$D/doc985b"` und `zsh "$D/cases985"`
bestanden erneut mit je 117 JVM- und Native-Tests, Referenzabnahme,
externem Verbraucher und Beispielen. Das neue Distributions-JAR
ist laut `cmp` bytegleich mit dem JAR der Messreihe. Die
Leistungsmessungen gelten unverändert.

### Abschluss

Erneuter unabhängiger Review und anschliessender Vereinfachungsreview
am Baum `1fed1ed3` ohne offene Befunde. Alle fünf Profile verwenden
dieselben Stichproben und Encoder. Die CLI übernimmt die Rangliste
der Java-API. `zsh "$D/docs"` prüfte UTF-8, Links, Anker, Skill-Verweise,
Frontmatter und Whitespace. R9.3, R9.4, R9.6 und alle fünf Schritte von
R9.8 sind lokal auf macOS ARM64 abgenommen.

## Linux-CI und Snapshot für R9.3, R9.4, R9.6 und R9.8 (20.12.2026)

Nach dem Fast-Forward von `b33806c` auf `27c205c` prüfte
[GitHub Actions](https://github.com/edigonzales/raster-java/actions/runs/50639132596)
den gemeinsamen Stand aller acht Commits auf `main`.

Im [Linux-Job](https://github.com/edigonzales/raster-java/actions/runs/50639132596/job/156255096268)
auf Ubuntu 24.04 x86_64 mit GraalVM 25 liefen
`./gradlew clean check`, `./gradlew installDist`, `./gradlew nativeCompile`
und `./gradlew nativeTest` erfolgreich durch. Alle 117 Native-Tests bestanden. Die CI
prüfte die Laufzeitabhängigkeiten und die native Verlinkung.
Der GDAL-Vergleich mit `src/test/reference/verify.py` bestand für das
JAR auf Java 21, die installierte JVM-CLI und die Native-CLI.

Der [Publikationsjob](https://github.com/edigonzales/raster-java/actions/runs/50639132596/job/156258041138)
veröffentlichte `ch.so.agi:raster-java:0.1.0-SNAPSHOT` auf SOGEO
mit der Version `0.1.0-20261220.145304-6`. Er prüfte die Maven-Metadaten
und lud alle sechs Artefakte erneut herunter. Bibliotheks-JAR,
Quellcode-JAR, Javadoc-JAR, Distributions-ZIP, POM und Gradle-Modulmetadaten
stimmten bytegenau mit den im Job erzeugten Dateien überein.

### Abschluss der Dokumentationsänderung

Unabhängiger Review und anschliessender Vereinfachungsreview am
Baum `11bd09e3` ohne offene Befunde. `python3 /tmp/r7-mosaic/docs.py`,
`git diff --check` und `git diff --cached --check` bestanden.

## R9.9.1 – Referenz und Baseline (20.12.2026)

`git switch -c codex/r991-zstd-baseline` ab `1f6b247` auf sauberem Stand.
Messverzeichnis `D=/tmp/r99-1f6b247`. Die mit `cp -R` gesicherte
Distribution unter `static/base` enthält die drei Laufzeit-JARs
von R9.8.5. Seit der letzten Abnahme änderte sich nur die Dokumentation.
Kein neuer Produktcode. Für den Vergleich gelten die Tools und der
lokale CRS-Snapshot von R9.8.5.

`javac --release 21` und `Legacy` erzeugten aus 32 × 32 UInt8-Werten
die bisherigen ZSTD-Frames. Stufen 1 und 2 waren hier bytegleich.
`gdalpython` erzeugte zusätzlich GDAL-Stufe 9 und libzstd 1.5.7 Stufe 1.
Vier verschiedene Frames sind im Reader-Test mit analytischer Erwartung
archiviert. Python mit `hashlib.sha256` bestätigte alle 16 Dateien
gegen STAC aus R7, zusammen 254’686’007 Bytes.

`python3 corpus.py` erzeugte ausserhalb des Repositorys 600 weitere
Frames mit libzstd 1.5.7 (Seed 991, 1 Byte bis 1 MiB, Stufen −2,
1, 3, 6, 9, 15 und 19, Fensterlog 10 bis 23, jeweils wechselnde
Inhaltsgrössen- und Prüfsummenflags). `Cross corpus.bin` auf Java 21
mit 32 MiB Heap las alle Rohbytes korrekt über den bisherigen Stream.

### Abnahme

`zsh "$D/build" 991` führte mit GraalVM 25 die Gradle-Wrapper-Aufgaben
`dependencies --configuration runtimeClasspath`, `clean check`,
`installDist javadoc`, `nativeCompile`, `nativeTest` aus.
Je 121 JVM- und Native-Tests erfolgreich. Abhängigkeiten CRS Java
0.1.0-SNAPSHOT und Aircompressor 2.0.3. `cmp` bestätigte das bytegleiche
Produkt-JAR. `gdalpython -u src/test/reference/verify.py` mit JAR auf
Temurin 21.0.10, installierter CLI und Native-CLI gegen GDAL 3.13.3
bestanden. `HeightRaster` mit EPSG:2056, ZSTD-Stufe 3, COG, Masken
und allen Profilen auf Java 21 und als externer Native-Verbraucher
mit `native-image --no-fallback` bestanden. Ausgabe mit `cmp` geprüft.
Die bekannte Unsafe-Warnung von Aircompressor bleibt vorerst bestehen.

### Messung

`zsh "$D/baseline"`, macOS 27.0.1 ARM64, Apple M5. `zsh codec98 base Z1 Z2 Z3`
und `python3 codecstats.py base` wie R9.8.1 inklusive Predictor,
64 MiB Heap, drei Prozesse mit je fünf warmen Messungen nach fünf
Vorläufen. Alle Ausgaben mit GDAL geprüft. RSS Median/Maximum aller
Stufen in einem Prozess 122,3/123,5 MiB. Je Feld ms (Spanne), Nutzbytes
und MiB/s.

| Quelle | Z1 | Z2 | Z3 |
|---|---|---|---|
| alti | 3.40 (3.2–4.9) / 1985759 / 1175 | 3.44 (3.3–3.7) / 1984822 / 1163 | 21.51 (20.7–23.6) / 1946283 / 186 |
| zones | 0.99 (0.9–1.6) / 1400 / 2028 | 0.87 (0.8–1.2) / 1400 / 2306 | 4.94 (4.6–5.6) / 21137 / 405 |
| noise | 1.21 (1.0–2.2) / 1048784 / 827 | 1.11 (1.0–1.2) / 1048784 / 905 | 1.90 (1.8–2.1) / 1048800 / 527 |
| ramp | 8.19 (8.0–8.7) / 413943 / 976 | 8.14 (8.0–8.3) / 412560 / 983 | 10.28 (9.9–10.9) / 201004 / 778 |
| color | 5.30 (5.0–6.2) / 1874480 / 566 | 6.12 (5.8–6.5) / 1889650 / 490 | 31.51 (30.3–34.7) / 1732666 / 95 |
| flat | 0.89 (0.8–1.2) / 2208 / 4495 | 0.86 (0.8–0.9) / 2208 / 4644 | 1.31 (1.2–1.7) / 1088 / 3047 |

`python3 measure` mit `Run`, `Read985`, GDAL-VRT und GDAL-Reader.
Export von 16 LZW-Originalen, 8000² Float32, ZSTD 3, Predictor 3,
Tiles 256², acht Worker. Vollvergleich mit GDAL einschliesslich Maske,
Grid und CRS, Wiederholungen mit `cmp` gegen die geprüfte Ausgabe.
Lesen aller 256²-Fenster derselben Dateien in einem Thread einschliesslich
Öffnen, je Fenster ein Wert für die Kontrollsumme. `base` bezeichnet
R9.8.5, `gd` GDAL. Nach `r` steht die gelesene Datei mit Erzeuger,
ZSTD-Stufe und Kachelseite. Java 21 mit 32 MiB Heap, GDAL-Cache
16 MiB, warmer Dateicache. Nach Vorlauf drei frische Prozesse mit
je sechs Aufrufen in wechselnder Reihenfolge. Median der ersten
Aufrufe und Median der drei Prozessmediane der letzten drei Aufrufe,
Spanne über die jeweiligen Einzelwerte. Allokationen in separatem
Diagnoselauf mit ThreadMXBean. RSS je Prozess mit `os.wait4`.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| base-3x256 | 8 | 1199.5 (1188–1231) | 930.3 (901–989) | 68.8 | 185.0/187.4 | 1297.3 | 110330089 |
| gd-3x256 | 8 | 612.6 (610–616) | 596.2 (585–681) | 107.4 | 135.0/136.3 | – | 109737779 |
| base-rbase-1x256 | 1 | 437.0 (400–452) | 258.6 (256–357) | 247.5 | 94.3/95.3 | 713.0 | 113600376 |
| base-rbase-3x256 | 1 | 479.3 (477–519) | 288.8 (285–298) | 221.6 | 94.5/94.6 | 393.1 | 110330089 |
| base-rgd-3x256 | 1 | 424.2 (419–530) | 278.9 (265–539) | 229.4 | 92.1/97.0 | 393.4 | 109737779 |
| gd-rbase-1x256 | 1 | 264.0 (242–309) | 334.6 (241–437) | 191.3 | 76.1/84.8 | – | 113600376 |
| gd-rbase-3x256 | 1 | 411.2 (312–436) | 296.8 (282–400) | 215.7 | 78.0/84.0 | – | 110330089 |
| gd-rgd-3x256 | 1 | 271.7 (263–296) | 267.4 (261–321) | 239.3 | 72.2/72.8 | – | 109737779 |

Die JVM benötigt warm rund 930 ms zum Schreiben und 289 ms zum
Lesen ihrer Stufe 3. Die hohe Streuung beim Lesen einiger Dateien
erfordert beim Vergleich neue, gepaarte Läufe. Die kumulierten
1297 MiB Allokationen beim Schreiben übersteigen den Heap um ein
Vielfaches. `-XX:StartFlightRecording=settings=profile` separat für
50 Codec-Durchläufe der Stufe 3 und 14 Lesevorgänge des eigenen
Mosaiks. `Events` fand beim Schreiben 153 von 279 CPU-Stichproben
in `DoubleFastBlockCompressor` (count und compressBlock), beim Lesen
112 von 335 in `Huffman.decodeTail`. `jfr print --events jdk.ObjectAllocationSample`
zeigte unter anderem den Kompressionszustand, FSE-Tabellen und
Bitstrom-Loader. Das spricht für wiederverwendete Tabellen und
gebündelte Bitzugriffe.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview des
Baums `6483a169` ohne offene Befunde. Vier kurze Testvektoren genügen für das dauerhafte Archiv.
`zsh "/tmp/r99-1f6b247/doc"` prüfte UTF-8, Links, Anker, Skill-Verweise, Frontmatter
und Whitespace. Lokal auf macOS ARM64 abgenommen. Linux-Abnahme siehe [R9.9](#linux-ci-und-snapshot-für-r99-20122026).

## R9.9.2 – ZSTD-Array-Decoder (20.12.2026)

`git switch -c codex/r992-zstd-decoder` ab `168920c` bei sauberem
Arbeitsbaum. Eigene Implementierung nach [RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html)
mit den vorhandenen Sequenzalphabeten. Der Encoder invertiert die
gemeinsamen FSE-Tabellen. Kein fremder Quelltext übernommen.
Kleine Blöcke laufen über den neuen Decoder, wenn das Fenster die
Ausgabe abdeckt. Grössere Blöcke und Stufe 3 beim Schreiben verwenden
weiter Aircompressor. Keine API- oder CLI-Änderung.

`./gradlew test installDist` und nach dem Test für die Isolation
wiederverwendeter Huffman-Bäume `./gradlew test --tests '*RasterReaderTest*'`
bestanden. `zsh "$D/cases992"` mit dem gebauten JAR und Java 21
prüfte 600 libzstd-Frames im Dekodierkern, hier mit vollständigem
Ausgabearray auch oberhalb der Produktgrenze des Direktpfads.
30’000 reproduzierbare Ein-Bit-Änderungen, 18’978 kontrollierte
Fehler, keine unerwarteten Exceptions. Gültige Änderungen oder
geänderte Nutzdaten ohne Prüfsumme sind nicht immer erkennbar.
`Frames | Verify -` bestätigte alle 3456 Varianten aus R9.8.3 mit
eigenem Decoder und Aircompressor. `All` verglich mit vier Threads
sämtliche Höhenwerte der fünf Mosaike (Java 1–3 und GDAL 1 und 3)
gegen das in R9.9.1 geprüfte Mosaik der Stufe 1. 32 MiB Heap.
`Codec check`, `gdalpython check98.py` und `cmp` für alle 18
Referenzausgaben bestanden, bytegleich mit R9.8.5.

`zsh "$D/build" 992` wie R9.9.1 inklusive Referenzen und externem
Verbraucher bestanden, je 122 JVM- und Native-Tests. Gleiche
Abhängigkeiten und Plattform. Der Direktpfad ist ein Zwischenstand.
`Read985 expected-base-3x256.tif 7` mit 32 MiB Heap und separater
JFR-Aufzeichnung zeigte 288 von 415 CPU-Stichproben in `Bits.peek`
und 62 weitere in `symbols`. Der erste Einzelsymbol-Decoder ist
deutlich langsamer als der Ausgangsstand. Für R9.9.3 werden mehrere
Symbole je Wort dekodiert und die Lesegrenzen erneut gemessen.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview des
Baums `7f8c7526` ohne offene Befunde. Encoder und Decoder teilen Alphabet und Tabellenaufbau. Leistungsentscheid folgt in R9.9.3.
`zsh "/tmp/r99-1f6b247/doc"` prüfte UTF-8, Links, Anker, Skill-Verweise, Frontmatter
und Whitespace. Lokal auf macOS ARM64 abgenommen. Linux-Abnahme siehe [R9.9](#linux-ci-und-snapshot-für-r99-20122026).

## R9.9.3 – ZSTD-Streaming und Leseleistung (20.12.2026)

`git switch -c codex/r993-zstd-stream` ab `9140b9e` auf sauberem Stand.
Ein Dekodierkern für direkte Ausgabe und Streaming. Das Ringfenster
speichert die ursprünglichen Bytes vor der Predictor-Rückrechnung.
Bei grossen Strips wird der XXH64-Zustand in 32-Byte-Vielfachen bis
zum letzten Teilstück fortgeführt. Der Reader behält pro inaktivem
Puffersatz maximal 512 KiB Nutzpuffer und die Codetabellen. Das
Ringfenster und der zusätzliche Streaming-Block gehen nach dem Lesen
zurück an die Speicherbereinigung. Kein Aircompressor mehr im Lesepfad.

### Versuche und Messung

`zsh "$D/fast"` für einzelne Varianten. JFR wie R9.9.2 mit
`Read985`, `Events` und `Lines`. Fünf Huffman-Symbole je 64-Bit-Zugriff
auf vier unabhängigen Strömen, gemeinsame Extraktion der Zusatz- und
Zustandsbits, begrenzte Wortkopien kurzer Sequenzen. Varianten mit
grösseren Zustandstabellen, zusätzlichem Bitcache und vollständig
entrollter Schleife zeigten keinen zuverlässigen Vorteil. Das
Float32-Profil zeigte noch 133 von 564 Stichproben in `copyFloatRows`.
Die Summen für die Startwerte verwenden nun mehrere Bytes pro
Zugriff. Bei konstantem höchstwertigem Byte entfällt eine Addition
pro Pixel. Ein Versuchsskript namens `math.py` verdeckte das Python-Modul
vor dem Start einer Messung. Nach Umbenennung erfolgreich wiederholt.

`python3 measure paired` und `python3 stats.py paired.jsonl` wie R9.9.1.
`stream` ist der neue Java-21-Reader. Getrennte Wiederholung
`paired2` der beiden Java-Varianten auf der bisherigen Stufe 3
wegen der Nähe zur Toleranzgrenze.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| base-rbase-1x256 | 1 | 410.9 (403–544) | 243.1 (238–254) | 263.2 | 89.1/95.0 | 713.0 | 113600376 |
| base-rbase-3x256 | 1 | 467.9 (455–509) | 271.1 (259–279) | 236.0 | 93.9/95.0 | 392.5 | 110330089 |
| base-rgd-3x256 | 1 | 401.7 (398–407) | 249.2 (248–256) | 256.8 | 92.9/92.9 | 393.4 | 109737779 |
| gd-rbase-1x256 | 1 | 241.0 (240–245) | 239.5 (239–240) | 267.2 | 72.0/72.5 | – | 113600376 |
| gd-rbase-3x256 | 1 | 281.5 (281–288) | 281.8 (280–346) | 227.1 | 72.0/74.5 | – | 110330089 |
| gd-rgd-3x256 | 1 | 261.2 (261–262) | 259.9 (259–261) | 246.2 | 72.3/72.6 | – | 109737779 |
| stream-rbase-1x256 | 1 | 341.4 (340–348) | 214.0 (212–216) | 299.0 | 79.1/89.2 | 246.2 | 113600376 |
| stream-rbase-3x256 | 1 | 497.9 (487–508) | 280.2 (279–287) | 228.4 | 82.3/83.1 | 246.2 | 110330089 |
| stream-rgd-3x256 | 1 | 495.6 (423–499) | 233.7 (233–237) | 273.8 | 93.9/94.2 | 246.3 | 109737779 |
| base-rbase-3x256 | 1 | 521.1 (469–532) | 269.8 (258–274) | 237.2 | 93.8/94.2 | 392.5 | 110330089 |
| stream-rbase-3x256 | 1 | 515.5 (499–549) | 280.8 (280–291) | 227.9 | 82.0/82.1 | 246.2 | 110330089 |

Auf der bisherigen Stufe 3 steigt die warme Zeit um 3,4 % bzw. 4,1 %.
Der mediane Spitzen-RSS sinkt um rund 12 %. Auf der Stufe 1 und der
GDAL-Datei sinkt die warme Zeit um 12 % bzw. 6 %. Die GDAL-Datei
kostet rund 1 % mehr RSS. Damit liegen alle drei Lesevergleiche
innerhalb der vereinbarten Grenzen. Der erste Zugriff auf GDAL-Stufe 3
ist mit dem neuen Reader langsamer. Die Zeitangaben betreffen die JVM.

### Abnahme

`./gradlew test installDist`, `zsh "$D/build" 993` wie R9.9.1 mit je
123 erfolgreichen Tests, Referenzabnahme und externem Verbraucher.
`cmp` bestätigte das bytegleiche Mess-JAR. `zsh "$D/cases992"` mit
angepasstem `Verify` wiederholte die Korrektheitsprüfungen von R9.9.2
mit dem neuen Streaming-Pfad, zusätzlich alle 600 Frames mit 96 und
262’144 Bytes Ausgabekapazität. `zsh "$D/large"` las mit beiden CLIs
aus einem 96-MiB-Strip mit 8-MiB-Fenster den letzten Wert 14 wie GDAL
(24 MiB JVM-Heap). GDAL bestätigte die vollständigen Float32-Rohdaten
nach Übersetzung von Big-Endian-Strips mit Predictor 3 und 1023,
1024, 1025, 2064 und 4096 Spalten. Neue Testdatei im Reader-Test
aus libzstd 1.5.7 mit Stufe 3, Fensterlog 17, ohne Inhaltsgrösse,
mit Prüfsumme und Werten i modulo 61.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview des
Baums `095ad7cb` ohne offene Befunde. Ein Kern genügt für beide Ausgabepfade. Die vollständigen Messaufrufe in zsh waren
`python3 measure paired 1:{stream,base,gd}-r{base-3,gd-3,base-1}x256`
und `python3 measure paired2 1:{base,stream}-rbase-3x256`.
`zsh "/tmp/r99-1f6b247/doc"` prüfte UTF-8, Links, Anker, Skill-Verweise, Frontmatter
und Whitespace. Lokal auf macOS ARM64 abgenommen. Linux-Abnahme siehe [R9.9](#linux-ci-und-snapshot-für-r99-20122026).

## R9.9.4 – Eigene ZSTD-Stufe 3 (20.12.2026)

`git switch -c codex/r994-zstd-level3` ab `fcf5a92`. Die Standardstufe
verwendet pro Schreibslot eine begrenzte Hashtabelle mit verketteten
Fundstellen und prüft auch den nächsten Startpunkt. 256 KiB Fenster,
128 KiB Blöcke und XXH64 über das gesamte Tile. Eigene dynamische
Huffman- und FSE-Tabellen nach RFC 8878, gemeinsame Bit-Ausgabe mit
Stufe 1 und 2. Nur tatsächlich komprimierte Blöcke ändern den Zustand
für Folgetabellen und Wiederholungsabstände. Der Writer prüft vor
der Allokation die Obergrenze für Rohblöcke inklusive Frame und
Prüfsumme. API, CLI und Standardwert unverändert. Die Abhängigkeit
bleibt bis zur Entscheidung R9.9.5 im Build.

### Abnahme

Ein erster GDAL-Vergleich mit Rauschen zeigte eine überlaufende
Kostenabschätzung bei fehlender Huffman-Tabelle. Nach Korrektur
`./gradlew test installDist`, in `$D` auf Java 21 `Codec check 1 Z1 Z2 Z3`
und `gdalpython check98.py Z1 Z2 Z3` erfolgreich für alle 18 Ausgaben.
`cmp` gegen R9.8 bestätigte identische Dateien der Stufen 1 und 2.
`zsh "$D/cross"` sowie `Edge` mit `densecheck.py`, `Verify` und `Cross`
verglichen insgesamt 4’800 Frames byteweise mit libzstd 1.5.7, eigenem
Decoder und altem Aircompressor-Reader (Java 21, 32 MiB Heap).
Wechselnde Alphabete, Rauschen, Blockgrenzen, 256 KiB Rückverweis
und lange Wiederholungen, 1 Byte bis 1 MiB. Neuer Regressionstest für
Verweise in einen Rohblock und beschädigte Prüfsumme.

`STOP=1 python3 measure preview 8:dense-3x256` vor Konsolidierung
der Bit-Ausgabe ergab 111’126’916 Bytes (+0,72 %). GDAL bestätigte
Werte, Gültigkeit, Grid und CRS. `All` verglich sämtliche Werte
mit beiden Java-Readern, jeweils vier Threads. `gdalpython what.py`
zählte 9,07 Mio. Sequenzen, gegenüber 9,19 Mio. bisher und 4,73 Mio.
bei GDAL. Die Vergleichsmessung und Optimierung folgen in R9.9.5.

`zsh "$D/build" 994` wie R9.9.1 mit je 124 erfolgreichen Tests,
GDAL 3.13.3 einschliesslich gemischter Blöcke aller drei Stufen,
externem Java- und Native-Verbraucher und identischen Ausgaben.
Nach Aktualisierung der Optionsbeschreibung nochmals `./gradlew javadoc`.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview des
Baums `50b28394` ohne offene Befunde. Sequenzen und Huffman-Codes nutzen dieselbe Bit-Ausgabe je Codierungsart ohne neue öffentliche Typen. Der Review prüfte zusätzlich 12’749 Frames gegen den alten Reader und BigTIFF über beide CLIs mit GDAL.
`zsh "/tmp/r99-1f6b247/doc"` prüfte UTF-8, Links, Anker, Skill-Verweise, Frontmatter
und Whitespace. Lokal auf macOS ARM64 abgenommen. Linux-Abnahme siehe [R9.9](#linux-ci-und-snapshot-für-r99-20122026).

## R9.9.5 – Suchkosten und Profile (20.12.2026)

`git switch -c codex/r995-zstd-costs` ab `7789c33`. Datensätze,
Plattform und Messverfahren wie R9.9.1. `python3 measure first995 8:v994-3x256`
ergab vor Optimierung 656,8 ms warm (574–669), 139,5/155,5 MiB RSS,
153,6 MiB Allokationen und 111’126’916 Bytes. Separates JFR-Profil
`Codec bench 50 Z3` mit `Events` wie R9.9.1. Von 325 CPU-Stichproben
entfielen 177 auf die Suche und 85 auf die Blockverarbeitung.
Nur eine Stichprobe im FSE-Tabellenbau. Weitere Tabellen-Caches oder
eine separate Spezialisierung auf Höhenmodelle lohnen sich hier kaum.

`python3 vary.py`, `unchain.py`, `more.py`, `long.py`, `one.py`, `rein.py`
und `zsh variant second` ausserhalb des Projekts. GDAL-Vollvergleich
je Mosaik, zusätzliche Prüfung der sechs Bilder mit `zsh six`.
Nach einem fehlerhaften Klassenpfad und einer belegten temporären
Zieldatei die betroffenen Versuche einzeln wiederholt. Mit vier Bytes
Mindestlänge und weniger Kandidaten wuchs das Mosaik auf 111’907’043
Bytes. Sechs Bytes für neue Abstände senkten es bereits mit der
bisherigen Suche auf 109’639’382 Bytes. Die gewählte Variante speichert
einen Treffer je Sechs-Byte-Hash und prüft zwei kürzlich genutzte
Abstände bereits ab vier Bytes. Eine zusätzliche Position am Anfang
des Treffers hilft bei versetzten Zeilen. Die Verkettung entfällt.
Das spart pro aktivem Encoder bei grossen Tiles 256 KiB.

### Kalibrierung

`./gradlew test installDist`, dreimal `/usr/bin/time -l java -Xmx32m`
mit `ch.so.agi.raster.Cost` und `python3 calstats.py` wie R9.8.4.
Schreiben/Lesen in ns pro Rohbyte, je Predictor und Tile-Seite.

| Stufe | Predictor | 64 | 128 | 256 |
|---|---:|---:|---:|---:|
| Z1 | 1 | 0.17/0.78 | 0.12/0.26 | 0.09/0.11 |
| Z1 | 2 | 0.90/1.92 | 0.86/1.24 | 0.79/1.00 |
| Z1 | 3 | 1.14/1.27 | 0.90/0.91 | 0.77/0.82 |
| Z2 | 1 | 0.56/0.96 | 0.17/0.25 | 0.12/0.11 |
| Z2 | 2 | 1.04/1.96 | 0.94/1.23 | 0.81/1.01 |
| Z2 | 3 | 1.19/1.27 | 0.96/0.89 | 0.82/0.84 |
| Z3 | 1 | 1.73/1.34 | 1.08/0.80 | 0.83/1.01 |
| Z3 | 2 | 2.34/2.31 | 1.56/1.35 | 1.22/1.12 |
| Z3 | 3 | 2.01/1.28 | 1.34/0.93 | 1.19/0.91 |

Feste Schreib-/Lesegewichte wie [R9.8.4](#r984--automatische-kompression-20122026)
mit 1,1 statt 2 für das Schreiben auf Stufe 3. Das entspricht dem
mittleren Wert der drei Grössen ohne Predictor. Lesekosten 0,85
für Stufe 3 und konservativ 0,5 für Stufen 1 und 2. Alle Profile
entscheiden weiterhin unabhängig von gemessenen Laufzeiten.

`./gradlew test installDist`, `zsh cross` (2’400 Frames) und
`zsh codec98 tuned Z1 Z2 Z3` mit GDAL erfolgreich.
`python3 codecstats.py tuned` wie R9.9.1. RSS 97,2/98,9 MiB.
Je Feld ms (Spanne), Nutzbytes und MiB/s.

| Quelle | Z1 | Z2 | Z3 |
|---|---|---|---|
| alti | 3.40 (2.8–5.9) / 1985759 / 1178 | 3.08 (2.9–3.3) / 1984822 / 1300 | 19.17 (17.7–21.6) / 1930877 / 209 |
| zones | 1.00 (1.0–1.3) / 1400 / 1994 | 0.83 (0.7–1.0) / 1400 / 2421 | 1.09 (1.1–2.1) / 1078 / 1833 |
| noise | 1.10 (1.0–1.6) / 1048784 / 913 | 1.14 (0.9–1.3) / 1048784 / 874 | 1.50 (1.5–1.6) / 1048848 / 665 |
| ramp | 7.66 (7.0–9.2) / 413943 / 1045 | 7.17 (6.9–8.4) / 412560 / 1116 | 11.33 (9.1–12.5) / 233339 / 706 |
| color | 4.80 (4.5–5.0) / 1874480 / 626 | 5.32 (5.0–6.6) / 1889650 / 564 | 6.95 (6.6–7.4) / 1535733 / 432 |
| flat | 1.06 (1.0–1.1) / 2208 / 3756 | 0.83 (0.8–1.1) / 2208 / 4796 | 1.24 (1.1–1.3) / 928 / 3231 |

Die Nutzlast der synthetischen Float64-Rampe wächst gegenüber R9.9.1 um 16,1 %
und braucht rund 10 % mehr Zeit. Dagegen sinkt die RGB-Nutzlast um
11,4 %, die der Zonen um 94,9 %. Bei Rauschen bleiben 48 Bytes mehr
für die Frame-Header. Die Grenzen beziehen sich auf swissALTI3D.

### Primärvergleich

`python3 measure main995 8:{base,tuned,gd}-3x256` und
`python3 measure newread995 1:{base,tuned,gd}-rtuned-3x256`.
`python3 stats.py` wie R9.9.1. `tuned` bezeichnet den neuen Stand.
GDAL-Vollvergleich, `cmp` und zweimal `All` mit vier Threads über
alle 64 Mio. Werte der neuen Datei mit beiden Readern erfolgreich.
Zusätzlich unabhängige Wiederholung der Java-Exporte mit
`python3 measure rss995 8:{tuned,base}-3x256` in den letzten zwei Zeilen.

| Variante | Worker | kalt ms | warm ms | MP/s warm | RSS Median/Max MiB | allokiert MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| base-3x256 | 8 | 1215.8 (1175–1290) | 918.4 (883–1017) | 69.7 | 144.1/146.8 | 1299.2 | 110330089 |
| gd-3x256 | 8 | 607.3 (606–631) | 610.7 (578–648) | 104.8 | 137.2/138.7 | – | 109737779 |
| tuned-3x256 | 8 | 987.2 (857–1026) | 551.3 (535–612) | 116.1 | 173.7/185.5 | 157.9 | 109424606 |
| base-rtuned-3x256 | 1 | 418.0 (409–432) | 267.4 (261–279) | 239.4 | 87.3/93.9 | 393.4 | 109424606 |
| gd-rtuned-3x256 | 1 | 262.2 (259–288) | 256.0 (253–266) | 250.0 | 72.1/72.3 | – | 109424606 |
| tuned-rtuned-3x256 | 1 | 386.8 (380–409) | 233.3 (232–246) | 274.3 | 84.8/86.0 | 246.4 | 109424606 |
| base-3x256 | 8 | 1505.1 (1373–1513) | 1194.4 (1172–1232) | 53.6 | 177.2/183.8 | 1299.1 | 110330089 |
| tuned-3x256 | 8 | 1021.4 (980–1218) | 738.0 (729–824) | 86.7 | 117.0/120.8 | 158.0 | 109424606 |

Der mediane Spitzen-RSS stieg im ersten Vergleich um 20,5 % und
sank im zweiten um 34,0 %. Wegen dieser Streuung neun weitere
Prozesspaare mit `START=5 STOP=14 python3 measure repeat995 8:{base,tuned}-3x256`.
`python3 grouped.py main995.jsonl rss995.jsonl repeat995.jsonl`
berücksichtigt alle 15 Prozesse je Variante ohne die Einzeldurchläufe
zum Vorwärmen und zur Allokationsdiagnose.

| Variante | Prozesse | kalt ms | warm ms | MP/s warm | RSS Median (Spanne) MiB |
|---|---:|---:|---:|---:|---:|
| base-3x256 | 15 | 1427.0 (1175–1601) | 1162.0 (883–1232) | 55.1 | 170.0 (118.8–190.0) |
| tuned-3x256 | 15 | 1026.3 (852–1218) | 729.6 (512–824) | 87.7 | 123.2 (115.1–188.4) |

Über alle 15 Prozesspaare sinken die warme Zeit um 37,2 % und der
mediane Spitzen-RSS um 27,5 %. Die Dateigrösse sinkt um 0,82 %
gegenüber der bisherigen Stufe 3 und um 0,29 % gegenüber GDAL.
Die kumulierten Allokationen im separaten Diagnoselauf sinken um
87,8 %. Im direkten Dreiervergleich war die neue Stufe 3 warm rund
10 % schneller als GDAL, beim ersten Aufruf aber deutlich langsamer.
Die Schwankungen zwischen den Messreihen erlauben keine generelle
Aussage über den Geschwindigkeitsvorteil gegenüber GDAL.

### Weitere Konfigurationen

`zsh "$D/sweep995"` mit `START=1 STOP=2 python3 side matrix995 {1,2,4}:{base,tuned,gd}-3x256 8:{base,tuned,gd}-3x{64,128,512}`.
Je ein frischer Prozess mit sechs Durchläufen, Median der letzten
drei und deren Spanne, `python3 compact.py matrix995.jsonl`.
Bei 512² wegen der gleichzeitigen Roh- und Ausgabepuffer für beide
Java-Versionen 96 MiB Heap. Sonst wie im Primärvergleich.
Einzelprozesse zur Orientierung.

| Variante | Worker | kalt ms | warm ms | MP/s warm | Spitzen-RSS MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|
| base-3x256 | 1 | 2352 | 2098 (2091–2111) | 30.5 | 129.0 | 110330089 |
| gd-3x256 | 1 | 1160 | 1172 (1138–1225) | 54.6 | 92.0 | 109737779 |
| tuned-3x256 | 1 | 2341 | 2003 (1999–2005) | 31.9 | 126.3 | 109424606 |
| base-3x256 | 2 | 1577 | 1307 (1304–1320) | 49.0 | 134.3 | 110330089 |
| gd-3x256 | 2 | 804 | 863 (851–900) | 74.1 | 101.2 | 109737779 |
| tuned-3x256 | 2 | 1549 | 1244 (1238–1249) | 51.5 | 170.8 | 109424606 |
| base-3x256 | 4 | 1290 | 1048 (1034–1106) | 61.1 | 159.2 | 110330089 |
| gd-3x256 | 4 | 709 | 711 (707–726) | 90.0 | 121.3 | 109737779 |
| tuned-3x256 | 4 | 1309 | 961 (956–968) | 66.6 | 155.2 | 109424606 |
| base-3x128 | 8 | 1345 | 950 (948–999) | 67.3 | 139.6 | 110245052 |
| base-3x512 | 8 | 1000 | 684 (679–714) | 93.6 | 255.5 | 109543947 |
| base-3x64 | 8 | 2292 | 1619 (1613–1622) | 39.5 | 179.3 | 113049462 |
| gd-3x128 | 8 | 409 | 536 (518–552) | 119.3 | 122.8 | 110166754 |
| gd-3x512 | 8 | 685 | 775 (772–794) | 82.5 | 157.6 | 109511786 |
| gd-3x64 | 8 | 563 | 649 (620–663) | 98.6 | 118.5 | 111903187 |
| tuned-3x128 | 8 | 1404 | 897 (895–954) | 71.3 | 122.8 | 109531546 |
| tuned-3x512 | 8 | 999 | 634 (601–655) | 100.9 | 222.7 | 109251830 |
| tuned-3x64 | 8 | 2314 | 1537 (1507–1544) | 41.6 | 128.2 | 110863261 |

Alle Dateien der neuen Stufe 3 waren kleiner als beim bisherigen
Writer. Die Parallelität änderte die Ausgaben innerhalb einer Variante
nicht. Bei zwei Workern den höheren einzelnen RSS-Wert mit
`START=2 STOP=4 python3 measure two995 2:{base,tuned}-3x256`
überprüft.

### Profile

`javac --release 21`, `Profiles inputs/swiss*.tif` mit beiden JARs
und `cmp base.settings tuned.settings` bestätigten die unveränderte
Auswahl aus R9.8.5. FAST wählt NONE, SIZE DEFLATE, BALANCED Z1,
READ Z2 und CLOUD Z3. `START=1 STOP=2 python3 measure profiles995 8:{base,tuned,gd}-{FAST,SIZE,BALANCED,READ,CLOUD}`
mit `ProfileExport` und `python3 compact.py profiles995.jsonl`.
Einzelprozesse wie im Zusatzvergleich einschliesslich Java-Auswahl,
GDAL mit vorgegebener entsprechender Kodierung.

| Variante | Worker | kalt ms | warm ms | MP/s warm | Spitzen-RSS MiB | Bytes |
|---|---:|---:|---:|---:|---:|---:|
| base-BALANCED | 8 | 938 | 610 (609–635) | 104.9 | 169.3 | 113600376 |
| base-CLOUD | 8 | 2318 | 1670 (1663–1706) | 38.3 | 197.6 | 113049462 |
| base-FAST | 8 | 670 | 519 (513–564) | 123.4 | 171.4 | 268444140 |
| base-READ | 8 | 1257 | 776 (764–864) | 82.5 | 143.2 | 239125596 |
| base-SIZE | 8 | 1306 | 1219 (1204–1258) | 52.5 | 189.7 | 110491691 |
| gd-BALANCED | 8 | 560 | 637 (624–640) | 100.4 | 134.4 | 109478390 |
| gd-CLOUD | 8 | 540 | 647 (619–667) | 98.9 | 117.6 | 111903187 |
| gd-FAST | 8 | 493 | 521 (521–525) | 122.8 | 110.9 | 268444322 |
| gd-READ | 8 | 370 | 480 (463–482) | 133.4 | 134.5 | 172838303 |
| gd-SIZE | 8 | 574 | 679 (652–690) | 94.2 | 125.8 | 110481779 |
| tuned-BALANCED | 8 | 830 | 551 (548–581) | 116.1 | 187.6 | 113600376 |
| tuned-CLOUD | 8 | 2291 | 1630 (1613–1658) | 39.3 | 170.3 | 110863261 |
| tuned-FAST | 8 | 708 | 587 (548–605) | 109.1 | 212.4 | 268444140 |
| tuned-READ | 8 | 1141 | 787 (774–804) | 81.3 | 201.4 | 239125596 |
| tuned-SIZE | 8 | 1550 | 1278 (1264–1306) | 50.1 | 136.4 | 110491691 |

CLOUD profitiert von der kleineren Ausgabe. Bei den anderen Profilen
bleiben die Dateigrössen gleich. Zeit und RSS der einzelnen Prozesse
schwanken stark, auch bei FAST mit unkomprimierter Ausgabe.

### Ergänzung zum Zwei-Worker-Versuch

`python3 stats.py twoall.jsonl` für die drei Java-Durchläufe pro
Variante aus `matrix995` und `two995` (GDAL nur im ersten Durchlauf).
Die warme Zeit sank von 1534,7 auf 1276,6 ms. Der mediane Spitzen-RSS
stieg von 136,8 auf 170,8 MiB bei ähnlichen Maxima von 173,2 und
174,1 MiB. Im letzten Prozess schwankten die drei warmen Zeiten
des neuen Writers zwischen 1386 und 2932 ms.

Deshalb sechs weitere Paare mit
`START=5 STOP=11 python3 measure moretwo995 2:{tuned,base}-3x256`.
`python3 grouped.py twoall.jsonl moretwo995.jsonl` über alle neun
Prozesse je Variante ergab 1554,6 gegenüber 1379,5 ms warm und einen
RSS-Median von 167,3 gegenüber 168,7 MiB (+0,8 %). Maxima 174,8
und 174,1 MiB. Die grosse Streuung bleibt eine Einschränkung.

### Übernahme

Die vereinbarten Grenzwerte sind für den Reader aus R9.9.3 und
die Schreibstufe 3 im Primärvergleich erfüllt. Auch die neue Datei
lesen beide Reader vollständig und exakt. Beide Pfade übernehmen.
`zsh "$D/build" 995` wie R9.9.1 mit je 124 erfolgreichen Tests,
GDAL-Referenzabnahme und externem Java- und Native-Verbraucher.
`cmp` bestätigte das mit der Messreihe identische JAR.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview des
Baums `5e748eae` ohne offene Befunde. Eine Hashtabelle genügt, die Auswahl bleibt ohne Laufzeitmessung. Der unabhängige Review prüfte 5’008 weitere Frames mit libzstd und rechnete die Primärmessung nach.
`zsh "/tmp/r99-1f6b247/doc"` prüfte UTF-8, Links, Anker, Skill-Verweise, Frontmatter
und Whitespace. Lokal auf macOS ARM64 abgenommen. Linux-Abnahme siehe [R9.9](#linux-ci-und-snapshot-für-r99-20122026).

## R9.9.6 – Aircompressor entfernen (20.12.2026)

`git switch -c codex/r996-remove-aircompressor` ab `fa94f99`.
Abhängigkeit, zugehörige Distributionstexte und die versionsgebundene
Unsafe-Ausnahme aus den Repository-Anweisungen und dem Native-Skill
entfernt. Keine Übernahme von Aircompressor-Code. Die archivierten
Testframes bleiben. Keine Migration für Nutzer der Raster-API.
Wer Aircompressor bisher eigenständig über die transitive Abhängigkeit
angesprochen hat, muss es selbst deklarieren.

### Lokale Artefakte

`zsh "$D/publish996"` mit `./gradlew dependencies --configuration testRuntimeClasspath`
und `./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/test-repository"`.
Runtime- und Testgraph ohne Aircompressor. POM und Gradle-Modulmetadaten
enthalten nur CRS Java 0.1.0-SNAPSHOT als externe Bibliothek.
Python mit `zipfile`, `json` und `ElementTree` prüfte die Metadaten,
JARs inklusive Sources und Javadocs, Lizenz, Startskripte und
`bindist`. Beide Runtime-JARs im ZIP sind bytegleich mit `installDist`.
`cmp` bestätigte das identische Raster-JAR gegenüber R9.9.5.
`jdeps --multi-release 21 --recursive -s` meldet neben CRS Java
nur java.base, java.net.http und java.xml.

`zsh "$D/consumer996"` mit lokal ergänztem CRS-Snapshot aus R9.9.1,
zwei externen Builds und ausschliesslich Raster Java als deklarierter
Bibliothek. `./gradlew -p . --offline compileJava classpath` per
Repository-Wrapper und `mvn -o` mit `compiler:compile` und
`dependency:build-classpath` (Maven 3.9.16, Java 21.0.10).
Beide lösten genau Raster und CRS aus dem Test-Repository auf.
`HeightRaster` jeweils erfolgreich ausgeführt. `cmp` bestätigte
identische Resultate. Keine externe Publikation.

### Kompatibilität

`zsh "$D/final996"` startete die entpackte JVM-CLI auf dem alten
Mosaik der Stufe 3 und prüfte einen neuen Export mit GDAL.
`All` verglich alle Werte der alten drei Stufen, beider GDAL-Dateien
und der neuen Stufe 3 mit vier Threads. `Verify` las 600 Fremdframes
und lehnte 18’978 der 30’000 Bitmutationen ab. Ohne Prüfsumme oder bei
Änderungen ungenutzter Bits können weiterhin gültige Frames entstehen.
`Generate`, `densecheck.py` und `Verify` bestätigten 2’400 eigene
Frames mit libzstd 1.5.7 und dem neuen Decoder. Dafür genügte der
Produktklassenpfad ohne Aircompressor.

`zsh "$D/build" 996` wie R9.9.1 mit je 124 erfolgreichen JVM- und
Native-Tests, Referenzabnahme gegen GDAL 3.13.3 und externem
Java- und Native-Verbraucher mit CRS-Katalog. Der Native-Build
meldete beim externen Verbraucher die überholten Fallback-Optionen
von GraalVM 25. Keine Unsafe-Warnung. Dessen Ausgabe war mit der des
Gradle-Projekts bytegleich. `zsh "$D/large"` wiederholte die Fälle
aus R9.9.3. Zusätzlich beide gebauten CLIs mit `sample` auf dem
alten Mosaik (Wert 550,84143) und `translate` auf `alti.tif` mit
Predictor 3 und ZSTD 1, 2 und 3. Je Stufe bytegleiche Dateien.
GDAL bestätigte Pixel, Geotransformation und CRS.

### Abschluss

Unabhängiger Review und anschliessender Vereinfachungsreview des
Baums `5ad52564` ohne offene Befunde. Der direkte Codec braucht weder eine zusätzliche Buildaufgabe noch eine Abhängigkeit für die archivierten Frames. Der Review bestätigte auch die CLI aus dem ZIP und sieben Exporte mit GDAL.
`zsh "/tmp/r99-1f6b247/doc"` prüfte UTF-8, Links, Anker, Skill-Verweise, Frontmatter
und Whitespace. Lokal auf macOS ARM64 abgenommen. Linux-Abnahme siehe [R9.9](#linux-ci-und-snapshot-für-r99-20122026).

## Linux-CI und Snapshot für R9.9 (20.12.2026)

Nach `git fetch origin main` bestätigte `git merge-tree --write-tree`
den konfliktfreien Stand. `git merge --ff-only codex/r996-remove-aircompressor`
übernahm alle sechs Commits ab `1f6b247`. `git push origin refs/heads/main:refs/heads/main`
startete [Raster Java CI Nr. 21](https://github.com/edigonzales/raster-java/actions/runs/50651677528)
für `6bf3a14`. Beide Jobs waren erfolgreich.

- [Linux x86_64](https://github.com/edigonzales/raster-java/actions/runs/50651677528/job/156294433808)
  bestand die JVM- und Native-Prüfungen mit 124 erfolgreichen Native-Tests.
  GDAL bestätigte das JAR unter Java 21 und beide CLIs einschliesslich
  gemischter Blöcke der drei ZSTD-Stufen. Die Laufzeitprüfung ergab
  CRS Java als einzige externe Bibliothek.
- [Snapshot-Publikation](https://github.com/edigonzales/raster-java/actions/runs/50651677528/job/156297422122)
  veröffentlichte `ch.so.agi:raster-java:0.1.0-SNAPSHOT` als
  `0.1.0-20261220.164933-7` bei SOGEO. Die CI verglich JAR, Sources,
  Javadocs, POM, Gradle-Modulmetadaten und CLI-ZIP bytegenau mit dem Build.

Eine zusätzliche Python-Prüfung über die öffentlichen
[Maven-Metadaten](https://jars.sogeo.services/snapshots/ch/so/agi/raster-java/0.1.0-SNAPSHOT/maven-metadata.xml)
bestätigte alle sechs Artefakte. Alle 38 Java-Quelldateien im Sources-JAR
stimmten mit `git show` für `6bf3a14` überein. Das CLI-ZIP enthält
nur die beiden JARs von Raster Java und CRS Java.

Der unabhängige Review und der anschliessende Vereinfachungsreview
des Dokumentationsbaums `178cfac2` ergaben keine offenen Befunde.
`zsh /tmp/r99-1f6b247/doc` prüfte UTF-8, lokale Links, Anker,
Skill-Verweise, Frontmatter und Whitespace. Keine Beispiele geändert.

## Englisches Raster-Handbuch (20.12.2026)

Ausgangsstand `7789c33`, separater Worktree `codex/raster-handbook` ohne die
laufenden R9.9.5-Änderungen. Biblios-Konfiguration, Bildgenerator und
Gradle-Aufgabe nach Terrain Java `595a79c` (MIT, Stefan Ziegler, identischer
Lizenztext). Solothurner Ausschnitt und Quellenangabe aus derselben Revision
(©swisstopo). Bibliotheksreferenz ins Handbuch migriert.

- macOS ARM64, Oracle GraalVM 25.4.4.1.1, `./gradlew clean check installDist nativeCompile nativeTest`
  erfolgreich, je 124 JVM- und Native-Tests. `jar tf` und `jdeps --multi-release 21 --ignore-missing-deps --print-module-deps`
  am Produkt-JAR ohne Beispielklassen oder java.desktop. Installierte Bibliotheken
  raster-java und crs-java 0.1.0-SNAPSHOT sowie aircompressor 2.0.3.
- QGIS-Python 3.12 mit GDAL 3.13.3, `src/test/reference/verify.py` gemäss
  [Referenzabnahme](entwicklung.md#referenzabnahme) mit Temurin 21.0.10,
  installiertem JAR und beiden CLIs einschliesslich HTTP(S), COG und BigTIFF erfolgreich.
  Kein zusätzlicher öffentlicher COG- oder Linux-Lauf.
- Alle Rezeptbefehle mit Java 21 und beiden CLIs in getrennten Verzeichnissen.
  Nach Korrektur der Optionsreihenfolge bei `sample` je 27 CLI-TIFFs mit
  GDAL gegen die Java-Ausgaben geprüft (Werte, Grid, Masken und CRS-Code).
  Synthetische Werte und Filter am Kontrollpunkt zusätzlich mit NumPy geprüft.
- Nach Einbindung der Bilder zweimal `./gradlew docImages` mit Temurin 25.0.5,
  `shasum -c` bestätigte alle 18 PNGs. Lokaler Biblios-Build gemäss
  [README](../README.md#handbuch) mit thoth-biblios-0.0.1-SNAPSHOT-all.jar.
  Chromium zeigte 18 geladene Abbildungen, zwölf Java-Ausschnitte und
  vollständige Sprungziele. Einstieg und Beispielgrafiken visuell geprüft.
  UTF-8, lokale Links, Anker, Skill-Frontmatter und `git diff --cached --check` geprüft.

Unabhängiger `review-change` und anschliessender `simplify-change` am
unveränderten Baum `ca365281` ohne offene Befunde. Ein separates
Beispiel-Source-Set und eine Gradle-Aufgabe genügen. Die Rezepte binden
den ausführbaren Code direkt ein. Kein zusätzlicher Produktpfad.
Bei einer späteren Integration mit R9.9.5 (`fa94f99`) Speicherangaben
und Profile erneut abgleichen und die Kompressionsabbildung neu erzeugen.

## GitHub Pages für das Raster-Handbuch

Auf Basis von `a2910a8` den [Terrain-Workflow](https://github.com/edigonzales/terrain-java/blob/49bdbac/.github/workflows/pages.yml)
für Raster übernommen. Pull Requests prüfen den Build. Nur `main`
veröffentlicht das Handbuch. Der Workflow benötigt dort auch die Handbuchquellen.

Lokaler Biblios-Build gemäss README mit Version `0.0.1-20261007.115442-55`,
`actionlint .github/workflows/pages.yml` und `git diff --cached --check`
erfolgreich. Eine lokale Python-Prüfung bestätigte UTF-8, Markdown-Verweise,
Skill-Frontmatter, interne Sprungziele und 18 bytegleiche Bilder.
Unabhängiger Review und Vereinfachungsprüfung ohne Befunde. Keine Änderungen
an Beispielen oder Produktcode. Die [Live-Prüfung](#linux-ci-snapshot-und-github-pages-für-das-handbuch-20122026) folgte nach dem Merge.

## Integration des Handbuchs mit R9.9.6 (20.12.2026)

`git merge --no-commit codex/raster-pages` auf `codex/pages-r99`
ab `710e384` mit `ff7db67`. Die englische AsciiDoc-Referenz ersetzt
die bisherige Markdown-Bibliotheksreferenz. Links umgestellt, beide
Protokollverläufe übernommen und die ZSTD-Angaben aus R9.9.5 und
R9.9.6 einschliesslich der 640 KiB pro Encoder nachgeführt.

- `zsh "$D/build" pages` wie R9.9.1 auf macOS ARM64 mit GraalVM 25.
  Je 124 JVM- und Native-Tests, GDAL-Referenzabnahme und externe
  Java-21- und Native-Verbraucher erfolgreich. Produkt-JAR laut `cmp`
  bytegleich mit R9.9.5. Nur CRS Java als Laufzeitabhängigkeit.
- Zweimal `./gradlew docImages` mit Temurin 25.0.5 und `shasum -c`.
  Alle 18 Abbildungen reproduzierbar. Nur die Kompressionsgrafik
  änderte sich. Nach einem verfrühten Start vor Ende von `nativeCompile`
  das Schreibbeispiel in einem frischen Verzeichnis wiederholt.
  `HeightRaster.java` und `Export.java` mit Java 21, beide CLIs mit
  `compression` und `translate`. SIZE (1070 Bytes) und FAST (16044 Bytes)
  jeweils bytegleich. GDAL bestätigte Werte, Grid und CRS aller fünf Profile.
- `actionlint .github/workflows/pages.yml` und Biblios gemäss
  [README](../README.md#handbuch) mit dem SHA-256-geprüften Workflow-JAR
  erfolgreich. Chromium über lokales HTTP bestätigte 35 interne Sprungziele
  und die HTML-Verweise auf alle 18 bytegleichen Bilder. Kompressionsgrafik
  visuell geprüft. GitHub Pages verwendet bereits GitHub Actions.

Unabhängiger Review und anschliessender Vereinfachungsreview am Baum
`8b75882f` ohne offene Befunde. Ein Beispiel-Source-Set und eine
Gradle-Aufgabe genügen. `python3 "$D/pages/docs.py"` und
`git diff --cached --check` bestätigten UTF-8, Markdown-Links einschliesslich
AsciiDoc-Ankern, Skill-Verweise, Frontmatter und Whitespace.

## Linux-CI, Snapshot und GitHub Pages für das Handbuch (20.12.2026)

`git push origin main:main` veröffentlichte den Merge-Commit `e70d7da`.
Beide GitHub-Workflows für diesen Commit waren erfolgreich.

- [Raster Java CI Nr. 22](https://github.com/edigonzales/raster-java/actions/runs/50653953051)
  bestätigte unter Linux x86_64 die JVM- und Native-Tests, die
  Laufzeitabhängigkeiten und den Vergleich des JARs unter Java 21
  sowie beider CLIs mit GDAL.
- Der [Snapshot-Job](https://github.com/edigonzales/raster-java/actions/runs/50653953051/job/156305209778)
  publizierte `ch.so.agi:raster-java:0.1.0-SNAPSHOT` als
  `0.1.0-20261220.171302-8` bei SOGEO. Die CI verglich alle sechs
  Artefakte bytegenau mit dem Build. Eine zusätzliche Python-Prüfung
  über die [Maven-Metadaten](https://jars.sogeo.services/snapshots/ch/so/agi/raster-java/0.1.0-SNAPSHOT/maven-metadata.xml)
  bestätigte die Dateien. Alle 38 Java-Quellen im Sources-JAR stimmten
  mit dem Merge-Commit überein.
- [Raster Java handbook Nr. 1](https://github.com/edigonzales/raster-java/actions/runs/50653953063)
  baute das Handbuch mit Thoth Biblios und veröffentlichte es auf
  [GitHub Pages](https://edigonzales.github.io/raster-java/raster/main/).
  Die Python-Prüfung der Live-Seite fand alle 35 internen Sprungziele.
  Alle 18 Bilder stimmten bytegenau mit dem Repository überein.

Der unabhängige Review und der anschliessende Vereinfachungsreview
des Nachtrags am Baum `0fe373cf` ergaben keine offenen Befunde.
`python3 "$D/pages/docs.py"` und `git diff --cached --check` bestanden.

## Kommandoreferenz im Handbuch (20.12.2026)

Ausgehend von `061bdaef` erhielten alle 13 Kommandos eigene Abschnitte
mit Syntax, Parametern, Java-Aufrufen und Rezepten. Die gemeinsamen
Schreiboptionen stehen an einer Stelle. Die Beispiele prüfen jetzt auch
LV95 gegen WKT und lesen zwei Zellen über die Kachelgrenze eines RIDX.

- `./gradlew check installDist docImages --rerun-tasks` bestand mit 124 Tests.
  Nach `./gradlew docImages --rerun-tasks` bestätigte `shasum -c build/first.sha`
  alle 18 PNGs. Die Abbildungen blieben unverändert.
- `python3 build/recipes.py` führte lokal die Shellblöcke der Rezepte und
  alle Java-Ausschnitte der Referenz mit der installierten JVM-Distribution aus.
  RIDX lieferte 634,25 und 635,25 m, im Mittel 634,75 m. Der CRS-Vergleich
  ergab horizontal MATCH und vertikal UNKNOWN. Ein Java-Vergleich der
  Ausschnitte, Ausrichtungen und Mosaike bestätigte gleiche Werte und
  Georeferenzierung auch bei unterschiedlicher Kompression.
- Thoth Biblios baute den Arbeitsbaum mit `--use-local-working-tree` gemäss
  README. `node build/check-site.cjs` prüfte in Chromium Navigation,
  Tabellen, Bilder und interne Ziele. `python3 build/links.py`, Ruby YAML
  und `git diff --cached --check` prüften UTF-8, lokale Links mit Ankern,
  Skill-Verweise, Frontmatter und Whitespace. Die Hilfsskripte blieben lokal.
- Unabhängiger Fachreview und anschliessender Vereinfachungsreview des
  Baums `5162ddb5` ohne offene Befunde. Reine Dokumentationsänderung mit
  Beispielen, keine erneute Native- oder GDAL-Abnahme und keine Publikation.

## Handbuchnavigation (20.12.2026)

Ab `cd952ab` zeigt Biblios links höchstens drei Ebenen.
Der lokale Biblios-Build mit `--use-local-working-tree` und die HTML-Prüfung
mit Python bestätigten alle 37 Navigationseinträge, internen Ziele und
18 Bildpfade. Raster enthält derzeit keine Überschrift der vierten Ebene.
`python3 build/links.py`, Ruby YAML und `git diff --cached --check` prüften
UTF-8, Links, Skill-Verweise, Frontmatter und Whitespace. Fachreview und
anschliessender Vereinfachungsreview zu `e21f9835` ohne Befund.
Keine betroffenen Beispiele oder Produktänderungen.
