# Raster Java – Produktumfang und Etappen

**Stand** — R9.9.6 ist auf der JVM und als Native Image unter
macOS ARM64 und Linux x86_64 abgenommen. Die
[Linux-CI und Snapshot-Publikation für R9.9](implementation-log.md#linux-ci-und-snapshot-für-r99-20122026)
bestätigten den gemeinsamen Stand `6bf3a14`. Die Leistungsvergleiche
mit GDAL für R9.9 liefen ausschliesslich auf der JVM.
R6 verwendete swissALTI3D als Geländereferenz. Die [Nachweise](implementation-log.md)
trennen die lokalen Prüfungen von der Linux-CI. Die [Snapshot-Publikation](entwicklung.md#snapshot-publikation)
wurde vor R6 lokal und mit einem manuellen Upload nach SOGEO geprüft.
Die [Linux-CI mit Snapshot-Publikation](implementation-log.md#linux-ci-und-snapshot-für-r93-r94-r96-und-r98-20122026)
bestätigte den gemeinsamen Stand `27c205c` auf x86_64.
R5.1 und R5.2 basieren auf dem Audit von `6f6418d`.

## Ziel und Grenzen

Das Hauptprodukt ist eine kleine Java-Bibliothek für numerische Georaster.
Die [README](../README.md) beschreibt die Nutzung. Für Architektur,
Abhängigkeiten, Pflichtprüfungen und Abschluss gilt [AGENTS.md](../AGENTS.md).
JAR und JVM-CLI benötigen Java 21, Build und Native Image verwenden JDK 25
bzw. GraalVM 25. CRS Java liefert die öffentlichen GeoKeys und
den Katalog. Raster Java liest und schreibt ZSTD mit JDK-APIs.
CRS Java ist die einzige Laufzeitabhängigkeit.

- GeoTIFF, BigTIFF und COG mit Strips oder Tiles, lokalen und HTTP(S)-Quellen,
  expliziten Overviews und speicherbegrenzten Windows. Numerische Bänder
  ohne stillen Präzisionsverlust sowie verlustfreies UInt8-RGB und RGBA.
- NONE, DEFLATE (8 und 32946), LZW und ZSTD mit den jeweils zulässigen
  Prädiktoren. Zusätzlich Baseline-JPEG für UInt8-RGB ohne Alpha oder NoData,
  explizit verlustbehaftet mit YCbCr 4:2:0 schreiben. PackBits, LERC, WebP, JPEG 2000 und CCITT liegen ausserhalb
  des aktuellen Umfangs.
- GeoKeys als eigenständige Metadaten und kleiner, optional erweiterbarer
  CRS-Katalog. Keine allgemeine Projektionsengine. Reprojektion, Paletten
  und komplexe Farbräume verbleiben bei den bisherigen Verbrauchern.

## Reihenfolge

| Etappe | Ergebnis oder geplanter Lieferumfang |
|---|---|
| B0 | Projektanweisungen, fünf gemeinsame Skills und Dokumentation. |
| R0 | Lokaler Float32-Reader, CLI, Java-21-JAR und Native Image. |
| R1 | BigTIFF, weitere Sample-Typen, Multiband, RGB/RGBA, LZW, ZSTD und Predictor 2/3. |
| R2 | GeoKeys, CRS-Katalog, WKT, NoData, Bandmetadaten und PixelIsPoint. |
| R3 | HTTP Range, begrenzter Cache, Overviews und parallele Window-Reads. |
| R4 | TIFF-, BigTIFF- und COG-Writer mit gemeinsamen Codecs und Tagdefinitionen. |
| R5 | Sampling, Clip, Alignment mit Nearest, Bilinear und Max. |
| [R5.1](#r51--korrektheit-und-regressionstests) | Fehler aus dem Audit reproduzieren, beheben und mit unabhängigen Referenzen absichern. |
| [R5.2](#r52--bibliotheks-api-und-distribution) | Java-API vereinfachen, Artefakte bereitstellen und externe Nutzung nachweisen. |
| [R6](#r6--gemeinsame-crs-und-pointcloud) | `pointcloud-java` integrieren und gegen PDAL und GDAL prüfen. |
| [R7](#r7--mosaik) | Lokale Raster parallel zu einer Datei zusammenfügen. |
| [R7.1](#r71--mosaik-performance) | Mosaike mit weniger Dekodierungen, Dateizugriffen und Kopien schreiben. |
| [R7.2](#r72--codec-performance) | LZW und Float32-Predictor beschleunigen und ZSTD-Arbeitsspeicher untersuchen. |
| [R7.3](#r73--zstd-performance) | Schnellere ZSTD-Ausgabe mit begrenztem Speicher für Java-API und CLI. |
| [R7.4](#r74--adaptive-zstd-kompression) | Bits bündeln, Literale mit Huffman kodieren und Nullfolgen erkennen. |
| [R7.5](#r75--float32-und-zstd-lesen) | Float32-Predictor beschleunigen, kleine ZSTD-Blöcke direkt dekodieren und Arbeitspuffer wiederverwenden. |
| [R8](#r8--rasterrechner) | Pixelweise Formeln in Java und CLI. |
| [R9](#r9--jpeg-und-ycbcr) | JPEG für RGB-Orthofotos lesen und schreiben. |
| [R9.1](#r91--jpeg-export-auf-der-jvm) | JPEG-Export beschleunigen und mit GDAL vergleichen. |
| [R9.2](#r92--paralleler-export-und-speicher) | Puffer je Worker wiederverwenden, fertige Tiles begrenzt vorhalten und JVM-Speicherprofile vergleichen. |
| [R9.3](#r93--virtuelle-mosaike) | Räumlicher Index und virtuelle lokale Mosaike. |
| [R9.4](#r94--masken-und-sparse-tiff) | Interne Gültigkeitsmasken und implizite Leerblöcke. |
| [R9.6](#r96--nachbarschaftsoperationen) | Fensterstatistik, Faltung und Interpolation. |
| [R9.8.1](#r98--adaptive-kompression) | ZSTD-Encoder und Export profilieren. |
| R9.8.2 | Match-Suche mit Rasterdaten optimieren. |
| R9.8.3 | Entropiekodierung und Tabellenkosten optimieren. |
| R9.8.4 | Reproduzierbare automatische Kompressionsauswahl. |
| R9.8.5 | Optimierungsprofile für Java und CLI. |
| [R9.9.1](#r99--eigenständiger-zstd-codec) | ZSTD-Referenzdaten, Profiling und Ausgangsmessungen. |
| R9.9.2 | Eigener Decoder für kleine Blöcke. |
| R9.9.3 | Streaming, Decoder-Optimierung und Lesevergleich. |
| R9.9.4 | Eigene ZSTD-Stufe 3 mit Prüfsumme. |
| R9.9.5 | Encoder optimieren und feste Kosten neu kalibrieren. |
| R9.9.6 | Aircompressor nach erfolgreicher Ablösung entfernen. |
| R10 | `terrainvis` (künftig `terrain`) integrieren und grosse parallele Arbeitslasten prüfen. |
| R11 | Apache Hop Raster Type und Vector/Raster mit ihren gemeinsamen Schnittstellen prüfen und den Backend-Wechsel eingrenzen. |

Umfang und Abnahme von R10 und R11 werden vor dem jeweiligen Auftrag
konkretisiert. Änderungen an den Verbraucherprojekten benötigen einen
ausdrücklichen Auftrag.

## R9.3 – Virtuelle Mosaike

- Lokale Dateien als schliessbare Rasterquelle anbieten, optional mit
  versioniertem Index. Die räumliche Suche auch für physische Mosaike nutzen.
- Priorität, Lücken und Metadaten erhalten. Geänderte Dateien erkennen,
  Eingaben schützen, Leser und Speicher für parallele Fenster begrenzen.
- Gegen GDAL-VRT, die 16 swissALTI3D-Kacheln und synthetische Bestände
  mit 100, 1’000 und 10’000 Dateien prüfen.

## R9.4 – Masken und Sparse TIFF

- Interne 1-Bit-Masken einschliesslich Overviews separat erhalten. In
  Operationen sowohl Masken als auch NoData berücksichtigen.
- Implizite Leerblöcke lesen und nur auf ausdrücklichen Wunsch schreiben.
  Mit GDAL, HTTP, BigTIFF, kleinen Heaps und defekten Eingaben prüfen.

## R9.6 – Nachbarschaftsoperationen

- Acht Fensterstatistiken, Gaussfilter, freie Faltung, Erosion, Dilatation
  und distanzgewichtete Lückenfüllung in Java und im Rasterrechner.
- Überlappende Fenster parallel berechnen. Nur die Lückenfüllung ersetzt
  ungültige Zentren. Ränder, Masken und verschachtelte Ausdrücke prüfen.

## R9.8 – Adaptive Kompression

1. ZSTD und vollständigen Export mit unterschiedlichen Rastern profilieren.
2. Match-Suche, wiederholte Abstände und rastertypische Bytefolgen prüfen.
3. Entropiekodierung, Tabellenwiederverwendung und Kodierungskosten prüfen.
4. Verlustfreie Verfahren, Predictor und Tile-Grössen anhand fester
   Stichproben und separat ermittelter Kosten vergleichen.
5. Profile für Geschwindigkeit, Grösse, ausgewogene Kosten, Lesen und
   Cloud-Zugriffe als API und CLI bereitstellen. JPEG bleibt explizit.

Für R9.3 bis R9.8 gelten die JVM- und Native-Produktprüfungen.
Leistungsvergleiche laufen auf der JVM gegen Vorgänger und GDAL.
Die [R9.2-Messungen](implementation-log.md#r92--paralleler-export-und-speicher-20122026)
liefern die Ausgangswerte für den Mosaikvergleich.

## R9.9 – Eigenständiger ZSTD-Codec

1. Die Ausgangsversion `1f6b247` mit Aircompressor 2.0.3 sichern,
   Altdateien und Fremdframes prüfen, Lesen und Schreiben getrennt messen.
2. Den Decoder für das bestehende TIFF-Profil nach
   [RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html) entwickeln.
   Ein Frame je Block, höchstens 8 MiB Fenster, keine Wörterbücher.
   Alle Blocktypen, Huffman, FSE, Wiederholungsabstände und XXH64 prüfen.
3. Für grosse Strips und Tiles mit demselben Kern streamen. Begrenzte
   Puffer je Worker wiederverwenden und nach Fehlern Frame-Zustand verwerfen.
4. Stufe 3 mit blockübergreifender Suche, dynamischen Tabellen und
   Prüfsumme schreiben. API, CLI, Vorgaben und schnelle Stufen erhalten.
5. Suchkosten, Tabellen und Allokationen optimieren. Die fünf Profile
   mit separat gemessenen, festen Kosten bewerten.
6. Nach erfolgreicher Übernahme beider Richtungen Aircompressor auch
   aus Tests, Distribution und Publikation entfernen. Die Unsafe-Ausnahme
   aufheben. Externe Java- und Native-Verbraucher erneut prüfen.

Korrektheit auf JVM und Native Image mit Altdateien, GDAL und libzstd
belegen. Leistung ausschliesslich auf der JVM gegen den Ausgangsstand
und GDAL vergleichen. Die [R9.8-Daten](implementation-log.md#r981--zstd-und-export-profilieren-20122026)
umfassen sechs Raster und die 16 swissALTI3D-Kacheln. Beim Mosaik
dürfen die warme Laufzeit und der Median der Prozessspitzen (RSS)
je Richtung um höchstens 5 % steigen. Stufe 3 soll mindestens die
bisherige Dichte erreichen, höchstens 1 % grössere Dateien sind zulässig.
Primärvergleich mit einem Leser bzw. acht Schreib-Workern, 256²-Tiles
und Predictor 3. Grenzfälle unabhängig nachmessen. Verfehlt ein Pfad
die Ziele trotz Optimierung, dort Aircompressor beibehalten, die
Abweichung dokumentieren und die vollständige Entfernung zurückstellen.

## R8 – Rasterrechner

- Eine gemeinsame Formelsprache für Java und CLI ohne neue Abhängigkeit.
  Deckungsgleiche Eingaben fensterweise zu einem Float64-Band mit NaN
  verarbeiten. Verkettete Sichten und Schutz aller Quellen erhalten.
- Arithmetik, Bandwahl, Bedingungen, NoData, falsche Grids, CRS, parallele
  Fenster und COG-Ausgaben mit JVM, Native und GDAL prüfen.

## R9 – JPEG und YCbCr

- Baseline-JPEG für dreikanalige UInt8-Orthofotos in reinem Java.
  RGB und YCbCr lesen, explizit mit YCbCr 4:2:0 schreiben.
- Gemeinsame JPEG-Tabellen, Randkacheln, Farbabweichungen und jede
  Overview mit GDAL prüfen. SWISSIMAGE zusätzlich per HTTP lesen.

LERC, PackBits und ASCII Grid bleiben mögliche spätere
Erweiterungen ohne Etappenzuteilung.

## R9.1 – JPEG-Export auf der JVM

- Farbkonvertierung, Vorwärtstransformation, Huffman-Kodierung und
  verlustfreie Zwischenstufen der JPEG-COGs beschleunigen. Die vorhandene
  parallele Tile-Verarbeitung für den Export über Java und CLI öffnen.
- Bei gleicher [SWISSIMAGE-Eingabe](implementation-log.md#eingabe-und-messverfahren)
  mit R9 und GDAL vergleichen. Zeit, Spitzen-RSS, Speicher für die
  Zwischenstufen, Dateigrösse und Farbfehler messen. Serielle und
  parallele Ausgaben samt Overviews vergleichen. Nur JVM-Abnahme.

## R9.2 – Paralleler Export und Speicher

- Die [Versuche zu Parallelität und Speicher](implementation-log.md#parallelität-und-speicher-nach-r91-auf-der-jvm-20122026)
  auf den gemeinsamen Writer von Java-API und CLI übertragen. Interne
  Zielarrays und Arbeitspuffer je Worker wiederverwenden. Öffentlich
  gelesene Windows behalten eigene Arrays, jeder ZSTD-Frame eigenen Zustand.
- Fertige Tiles mit begrenztem Vorlauf in unveränderter Reihenfolge
  schreiben. Ausgabepuffer vom Encoder trennen. Fehler, Randkacheln,
  Mosaike und Overviews prüfen.
- Speicherarmes JVM-Profil prüfen und dokumentieren. Lesen, Export und
  Mosaik mit denselben 16 swissALTI3D-Kacheln gegen R9.1 und GDAL messen,
  kalt und warm mit Spitzen-RSS. Ausschliesslich JVM.

## R7.5 – Float32 und ZSTD lesen

- Die ersten drei Optimierungen aus der [Decoder-Untersuchung](implementation-log.md#zstd-decoder-nach-r74-auf-der-jvm-20122026)
  im gemeinsamen Reader von Java-API und CLI umsetzen. Ganze Float32-Zeilen
  mit Predictor 3 direkt rekonstruieren. Für kleine geeignete TIFF-Blöcke
  die damalige Array-API von Aircompressor nutzen (abgelöst in R9.9).
  Arbeitspuffer begrenzt und exklusiv wiederverwenden. Jeder ZSTD-Frame
  beginnt mit frischem Zustand.
- Rohbits, Randfenster, parallele Zugriffe, Stream-Fallback und Fehlerfälle
  prüfen. Dieselben 16 swissALTI3D-Kacheln wie bei R7.4 verwenden. Lesen
  und Export kalt und warm mit R7.4 und GDAL auf Laufzeit und Spitzen-RSS
  vergleichen. Abnahme auf der JVM.

## R7.4 – Adaptive ZSTD-Kompression

- Die [ZSTD-Versuche nach R7.3](implementation-log.md#zstd-versuch-nach-r73-auf-der-jvm-19122026)
  auf die schnellen Schreibstufen übertragen. Kleinere Tabellen und
  gebündelte Bitzugriffe, Huffman für Literale und eine blockweise
  ausgewählte Suche nach Nullfolgen. Die bisherigen Puffergrenzen
  einhalten. Stufe 3 bleibt der Standard.
- Wechsel der Suchart, viele kurze Treffer, periodische Daten,
  Rauschen, NoData und weitere Geländekacheln unabhängig prüfen.
  Dieselben 16 swissALTI3D-Kacheln mit R7.3, R7.4 und GDAL vergleichen.
  Prozessstart, erste und wiederholte API-Aufrufe, Durchsatz, Spitzen-RSS
  und Dateigrösse erfassen. Abnahme auf der JVM.

## R7.3 – ZSTD-Performance

- Die Suche nach wiederkehrenden Bytefolgen beschleunigen, schnellere
  Stufen prüfen und Arbeitspuffer pro Encoder wiederverwenden. Die
  bisherige ZSTD-Ausgabe als Standard erhalten. Jede Kachel bleibt ein
  unabhängig lesbarer Frame. Keine nativen Codec-Abhängigkeiten.
- Dieselben 16 [swissALTI3D-Kacheln](implementation-log.md#swissalti3d--vergleich-mit-gdal-19122026)
  mit R7.2, R7.3 und GDAL vergleichen. Laufzeit, Durchsatz, maximalen RSS
  und Dateigrösse erfassen. Rohwerte, Masken, Metadaten und kleine Heaps
  prüfen. Für R7.3 ist die Abnahme auf die JVM beschränkt.

## R7.2 – Codec-Performance

- Die [Codec-Versuche](implementation-log.md#codec-versuch-nach-r71-19122026)
  für kurze LZW-Wörter und Predictor 3 bei einbandigem Float32 übernehmen.
  Teilreads, fehlerhafte Eingaben, Randkacheln und Rohbits absichern.
- Wiederverwendung der ZSTD-Arbeitspuffer je Worker untersuchen und
  Aufwand und Nutzen eines eigenen Encoders bewerten. Speicher begrenzen,
  Pure Java und Native Image erhalten.
- Dieselben 16 swissALTI3D-Kacheln mit R7.1, R7.2 und GDAL mosaikieren.
  JVM und Native, unkomprimierte und ZSTD-Ausgabe, Laufzeit, Durchsatz
  und Spitzen-RSS auch bei kleinem Heap vergleichen. Werte und Metadaten prüfen.

## R7.1 – Mosaik-Performance

- Wiederholtes Öffnen, überlappende Quellblöcke, LZW-Dekodierung,
  Sample-Kopien, NoData-Prüfung und ZSTD-Kosten untersuchen. Nur
  nachweislich wirksame Änderungen übernehmen. Speicher und Zahl
  offener Dateien auch bei grossen Mosaiken begrenzen.
- Die 16 swissALTI3D-Kacheln des [R7-Vergleichs](implementation-log.md#swissalti3d--vergleich-mit-gdal-19122026)
  erneut gegen R7 und GDAL prüfen. Einzel- und Mehrprozessornutzung,
  unkomprimierte und ZSTD-Ausgaben, Laufzeit, Durchsatz und Spitzen-RSS
  vergleichen. Rohwerte und Metadaten verifizieren, mit kleinem Heap
  sowie an Mosaiken über RAM-Grösse testen.

## R7 – Mosaik

- Java-API und CLI schreiben aus lokalen, deckungsgleichen Pixelgittern
  die rechteckige Gesamtausdehnung als TIFF, BigTIFF oder COG. Gleiche
  CRS, Auflösung, Bandsemantik und Datentypen voraussetzen. Kein Resampling.
- Lücken mit NoData füllen, Überlappungen in Eingabereihenfolge auflösen,
  ungültige Ausgaben und Ersetzen einer Quelle verhindern.
- Fensterweise lesen, gleichzeitig offene Dateien und laufende Arbeiten
  begrenzen. Mehrere Prozessoren nutzen und seriellen Betrieb ermöglichen.
- Mit GDAL, Java 21 und Native prüfen, einschliesslich Randkacheln, Fehlern,
  serieller und paralleler Ausgabe sowie Daten grösser als der Arbeitsspeicher.

## R6 – Gemeinsame CRS und Pointcloud

1. **R6.1** verwendet die [CRS-Bibliothek](https://github.com/edigonzales/crs-java)
   für GeoKeys, WKT und Katalog. Prüfe öffentliche Maven-Abhängigkeit,
   externe Java-21- und Native-Verbraucher, CLI, GDAL und bindist.
2. **R6.2** liest in Pointcloud WKT und vollständige GeoKeys aus LAS-VLRs
   und EVLRs. Ungeklärte Metadaten bleiben bei LAS-Kopien erhalten.
3. **R6.3** erzeugt Float64-Raster, DTM und UInt8-Stützmaske mit Raster Java.
   Die gemeinsame Publikation und die Punktzuordnung bleiben in Pointcloud.
4. **R6.4** erhält den Höhenbezug absoluter Höhen und prüft Bandeinheiten.
5. **R6.5** liest lokale DEMs mit Raster Java. Prüfe CRS und Einheiten vor
   dem Sampling sowie NoData vor Scale und Offset. Entferne GeoTools.
6. **R6.6** prüft die Kombination mit lokalen Maven-Artefakten, PDAL, GDAL
   und den vereinbarten Realdaten. Für die HAG-Abnahme liefert
   [swissALTI3D 2019](https://data.geo.admin.ch/browser/index.html#/collections/ch.swisstopo.swissalti3d)
   die Referenzfenster für Stadt, Wald und Riedholz. Die erneute Prüfung
   mit dem kantonalen DTM bleibt wegen HTTP 403 aus. Externe Publikation
   erfolgt separat.

## R5.1 – Korrektheit und Regressionstests

Zuerst die fachlichen Fehler beheben. Die folgenden Fälle beschreiben
Sollverhalten und Abnahme. Für jeden Fehler zuerst das bisherige Verhalten
mit einem kleinen Regressionstest belegen. Nutze die vorhandenen JUnit-Tests
und die [GDAL-Referenzprüfung](../src/test/reference/verify.py).

### P0 – NoData in COG-Overviews

Bei R5 kann der eigene Reader NoData vom Hauptbild erben, obwohl GDAL die
Pixel der Overview als gültig wertet. Schreibe bei deklariertem NoData
`GDAL_NODATA` in jedes veröffentlichte Bild-IFD. Ohne Deklaration bleibt
der Tag abwesend.

- Erzeuge ein Int16-Raster mit EPSG:2056, 513×511 Pixeln, 128×128-Tiles,
  einem 32×32-Feld links oben mit NoData `-9999` und sonst überall `800`.
  Prüfe Nearest und Average, Classic TIFF und BigTIFF einschliesslich ZSTD.
- Öffne das Hauptbild und jede von Raster Java geschriebene Stufe direkt mit
  GDAL. Nach Aufrundung ergeben sich 257×256, 129×128 und 65×64 Pixel.
  Prüfe die Rohwerte,
  `GetNoDataValue() == -9999`, Maskenwerte 0 im Loch und 255 auf gültigen
  Pixeln sowie `ComputeRasterMinMax(False) == (800, 800)`. Ergänze Fälle
  mit explizitem NaN in Float32 und ohne NoData-Deklaration. Die vollständige
  COG-Strukturprüfung muss weiterhin bestehen.

### P1 – Höhenbezug, Bandsemantik und Grid

- **Höhenbezug.** Verwende dieselbe Kompatibilitätsregel für HAG-Sampling
  mit WKT und Alignment. Horizontal ist `MATCH` nötig. Bei zwei deklarierten
  vertikalen CRS ist ebenfalls `MATCH` nötig. Bei fehlender vertikaler Angabe
  bleibt der Vergleich unbekannt und die Operation zulässig. Prüfe ein DEM
  mit EPSG:2056 + 5728 gegen WKT1 und WKT2 sowie entsprechende GeoKeys.
  Für eine Testzelle mit Rohwert 400 muss das Sampling mit 5728 den Wert 400
  liefern. 5729 (`DIFFERENT`) und das im Standardkatalog unaufgelöste
  5773 (`UNKNOWN`) müssen vor der Wertausgabe scheitern. Ein reines
  EPSG:2056 bleibt zulässig.
- **Bandsemantik.** Prüfe mit GDAL ein Höhenband mit Beschreibung, Einheit
  `ft`, Scale 2 und Offset 10, auch mit deklariertem Höhen-CRS. Prüfe ein
  numerisches MINISBLACK-Raster mit expliziten Farbrollen Blau, Grün, Rot
  sowie die bisherigen RGB-/RGBA-Fälle. Erhalte bei Kopie, Clip und zulässigem
  Alignment die unterstützten Rollen, Einheiten und Bandreihenfolge.
  Öffne die Referenzdatei vor dem Vergleich erneut und prüfe ihre tatsächlichen
  Angaben. Verwende für den kombinierten Höhenfall GeoTIFF 1.1.
  Keine stillschweigende Umdeutung zu Metern oder Grauwerten. Lehne nicht
  darstellbare Kombinationen vor Publikation klar ab. Vergleiche die erneut
  geöffneten Bänder mit GDAL und dokumentiere die Grenzen.
- **Pixelzentren.** Reproduziere die Kollision eines Zentrums mit einer
  Kante bei 8×1 Pixeln, `west = 2600000`, `dx = 1.1 * Math.ulp(west)`
  und Werten 20 bis 27. Prüfe die Y-Achse analog. Lehne mehrdeutige Grids
  für zentrumsabhängige Operationen ab. Bei akzeptierten Grids müssen alle
  Zentren wieder ihre Spalte bzw. Zeile ergeben. Identisches Nearest ohne
  Sentinel-Wechsel erhält die Rohwerte bitgenau. Bewahre den Pixel-Clip
  bei darstellbaren Aussenecken auch ohne darstellbare Zentren.

### P2 – Rundung, Interoperabilität und gemeinsame Prüfungen

- **Overview-Grids.** Für ein 33×33-Raster ab `(-33, 33)` mit Schritten
  `(1, -1)` und 16×16-Tiles muss `RasterGrid.from(reader.overviewMetadata(i))` für
  17×17 und 9×9 gelingen. Die Aussengrenzen bleiben gleich. Berücksichtige
  den Rundungsfehler des gesamten Rechenausdrucks nahe null. Prüfe mit
  einer Gegenprobe, dass widersprüchliche Grenzen weiter scheitern.
- **CLI-Statistik.** Konsolidiere die Mittelwertberechnung für Float32 und
  Float64. Prüfe Auslöschung mit `[1e16, 1, -1e16]` in Float64 (Mittel 1/3)
  und `[2⁶⁰, 3, −2⁶⁰]` in Float32 (Mittel 1). Prüfe auch Überlauf der
  Zwischensumme, NaN, Unendlichkeiten und numerische NoData-Sentinels
  gemäss dem dokumentierten Vertrag von `stats`.
- **CRS-Varianten.** Vergleiche GDAL-GeoTIFF 1.0 und 1.1 für EPSG:4326
  einschliesslich der Ellipsoid-Keys 2057 und 2059. Prüfe die im Audit
  abweichenden WKT-Formen aus GeoTools 35.1 für 21781, 4326, 3857 und 25832
  anhand kleiner Referenzdaten. Akzeptiere nur belegte semantische Gleichheit.
  Teste abweichende Achsen, Einheiten und Parameter als Gegenproben.
  Dokumentiere verbleibende `UNKNOWN`-Fälle. Kein GeoTools im Kern.
- **Windows.** Konsolidiere doppelte Geometrie- und Arraygrössenprüfungen
  in Reader und Operationen, soweit die Verträge übereinstimmen. Teste
  leere und überstehende Windows, Überlauf und Multiband-Grenzen. Bewahre
  die Blockprüfung vor der Allokation und die getrennte Bandauswahl.

**Abnahme.** Vollständige [Produktprüfung](../AGENTS.md#korrektheit-build-und-tests)
mit Java-21-Verbraucher, JVM-CLI und Native Binary. Belege die betroffenen
Erfolgs- und Fehlerfälle an jedem verfügbaren Produktpfad. Bei Schreibfehlern
bleibt das Ziel unverändert. Aktualisiere README und API-Verträge für die
korrigierte Semantik. Halte GDAL-/PROJ-Versionen und begründete Toleranzen
fest. Der öffentliche COG-Test bleibt ein separater Lauf. Protokolliere
externe HTTP-Fehler und einen allfälligen Ersatzvergleich getrennt von den
reproduzierbaren lokalen HTTP(S)-Tests.

## R5.2 – Bibliotheks-API und Distribution

Voraussetzung ist die abgenommene R5.1. Ziel ist ein aus Maven und Gradle
nutzbares JAR mit nachvollziehbaren API-Verträgen. Die Verbraucherprojekte
bleiben in dieser Etappe unverändert.

### API und Dokumentation

- Ermögliche berechnete numerische Raster ohne den bisherigen Konstruktor
  mit 19 Argumenten. Eine direkte Methode wie `RasterMetadata.numeric(...)`
  ist eine Option. Trenne Grid, Sample-Typ, Bänder, GeoKeys und NoData von
  Dateilayout und Writer-Optionen. Aufrufer und `RasterOperations` sollen
  keine Byte-Reihenfolge, TIFF-Variante oder Blockgrössen erfinden müssen.
- Belege am Beispiel `clip → align → write` den Bedarf für verkettete
  Window-Operationen ohne Zwischen-TIFF und vollständige Materialisierung.
  Prüfe zunächst vorhandene Typen. Begründe eine gemeinsame Schnittstelle
  für Metadaten und `readBands` durch tatsächliche Aufrufer. Erhalte die
  Lebensdauer des Quellreaders, parallele Reads, den Schutz vor Überschreiben
  der Quelle samt Aliasen und reproduzierbare Werte in beiden COG-Durchläufen.
- Prüfe Sichtbarkeit und Nutzen der öffentlichen API und interner Helfer.
  Dokumentiere Eigentum an Arrays und Ressourcen, Thread-Sicherheit,
  Bandindizes, Koordinaten, NoData, Fehler und Formatgrenzen in Javadocs.
  Behebe fehlende öffentliche API-Dokumentation und prüfe verbleibende
  Javadoc-Warnungen auf ihre Ursache. Kompiliere und teste die
  README-Beispiele gegen das gelieferte JAR. Beschreibe API-Änderungen
  und die Migration der bekannten Aufrufer.

### Artefakte und Abnahme

- Nutze die vorbereitete Maven-Publikation für
  `ch.so.agi:raster-java:0.1.0-SNAPSHOT` in einem isolierten lokalen
  Test-Repository. Prüfe POM, Gradle-Modulmetadaten, JAR, Sources,
  Javadocs, CRS-Ressourcen, MIT-Lizenz und erforderliche Drittanbietertexte
  einschliesslich der CLI-Distribution. Die damalige Anforderung an
  Aircompressor 2.0.3 entfällt mit R9.9. Ein Upload ins
  [SOGEO-Snapshot-Repository](https://jars.sogeo.services/snapshots)
  erfordert einen separaten Auftrag.
- Führe die vollständige Produktprüfung aus. Passe bei geänderten
  Artefaktpfaden CLI-Distribution, Referenzaufrufe, README und CI gemeinsam an.
  Löse die Bibliothek in kleinen externen Maven- und Gradle-Projekten aus
  dem Test-Repository auf und führe die Beispiele mit Java 21 aus.
  Baue und starte zusätzlich den [externen Native-Verbraucher](../.agents/skills/native-image/SKILL.md)
  ohne Konfiguration aus der Raster-CLI.
- Prüfe die folgenden Anwendungsfälle mit kleinen externen Beispielen.
  Halte Referenzstände, Wertevergleiche, Abweichungen und offene Aufgaben
  je Verbraucher fest. Die vollständigen Integrationen folgen in R6, R10 und R11.

| Verbraucher | Nachweis in R5.2 | Grenze der späteren Integration |
|---|---|---|
| `pointcloud-java` | Berechnetes Float64-COG mit Höhe und Anzahl, NoData und Höhenbezug mit GDAL prüfen. DEM-Abfragen gegen bekannte Werte und Randfälle vergleichen. | Punktzuordnung, begrenztes Vorladen, Stützmaske und gemeinsame Publikation mehrerer Ausgaben bleiben beim Verbraucher. |
| `terrainvis` / `terrain` | Überlappende Windows parallel lesen. Clip, Max und Bilinear mit Referenzwerten und einer geschriebenen Ausgabe vergleichen. | Java 17 genügt für das JAR nicht. Wechsel auf mindestens Java 21 einplanen. Parallele Tile-Erzeugung und nötige Zwischenablage für wiederholte COG-Reads erhalten. |
| Hop Raster Type und Vector/Raster | An gemeinsamen Grid-, Window- und Tile-Typen den Übergang von Zentrum zu Ecke, Bandreihenfolge, NoData und wiederholtes Öffnen prüfen. | Serialisierung, Identität und Operationsketten erhalten. Bestehendes Backend für Reprojektion, Rotation, weitere JPEG-Varianten, Paletten und weitere nicht abgedeckte Funktionen beibehalten. |

## Historische Abnahmekriterien

### B0 – Vorbereitung

B0 umfasste den gesamten damaligen Dateibaum einschliesslich README,
AGENTS.md, Skills, Etappenplan und Protokoll. Geprüft wurden Umfang,
Konsistenz, UTF-8, Links, Skill-Namen und Frontmatter, Whitespace sowie
Erkennung und unabhängige Delegation in Codex und OpenCode anhand der
Herstellerdokumentation und lokaler Nachweise. B0 hatte keinen Produktbuild.

### R0 – verbindlich kleiner Reader-Prototyp

R0 umfasste ein Gradle-Projekt ohne externe Runtime-Dependencies, einen
lokalen Classic-TIFF-Reader für ein Float32-Band, Metadaten, Window-Reads,
Ressourcenschluss und die CLI mit `info`, `sample` und `stats`.

- Beide Byte-Reihenfolgen, Strips, Tiles, NONE und beide DEFLATE-Tags mit
  Predictor 1, Randblöcke und blockübergreifende Windows. Zeilenweise
  Rohwerte einschliesslich NoData und begrenzter Zugriff bei kleinen Windows.
- PixelIsArea, PixelScale und Tiepoint einschliesslich Rasterkoordinaten,
  expliziter horizontaler EPSG-Code und Pixelraster ohne Georeferenzierung.
  PixelIsPoint und Modellmatrix lagen damals ausserhalb des Umfangs.
- JUnit- und GDAL-Vergleiche, Fehlerfälle für unzulässige Windows, Offsets,
  Grössen, defekte Streams und nicht unterstützte Eingaben. Externer
  Java-21-Verbraucher, JVM- und Native-Messungen, GraalVM 25 auf macOS ARM64
  und Einrichtung der Linux-x86_64-CI.

Den [ursprünglichen Etappenplan](https://github.com/edigonzales/raster-java/blob/6f6418d0b8c5e99fbf0075dd5caa1578cb5a34cc/docs/roadmap.md)
und die [Abnahmen von B0 bis R5](implementation-log.md) bei historischen
Fragen heranziehen. Linux ARM64 und Windows x86_64 bleiben weitere
Zielplattformen. Eine Freigabe erfordert dort ausgeführte Native-Tests.

## Quellen für Code-Wiederverwendung

| Repository | Referenzen |
|---|---|
| [hop-raster-type-plugin](https://github.com/edigonzales/hop-raster-type-plugin) | `CogTiff`, `CogOutput`, `CogBlockStore`, `OverviewPyramid`, `CogTileCodec`, `StrictHttpRangeReader`, `CogWriteTest`, `CogJpegTest`, `RemoteCogTest`, backendneutrale Metadaten/Windows aus `hop-raster-core`. |
| [hop-vector-raster-plugin](https://github.com/edigonzales/hop-vector-raster-plugin) | `scripts/check-cog-output.py`, COG- und Rasterbeispiele, Integrationstests. |
| [pointcloud-java](https://github.com/edigonzales/pointcloud-java) | `GeoTiffOutput`, `HagDem`, `GroundGridTest`, PDAL/GDAL-Abnahme, GeoKeys in LAS, Float64, NoData, vertikales CRS, atomare Ausgabe. |
| [terrainvis](https://github.com/edigonzales/terrainvis) | `RasterSource`, `RasterMetadata`, `RasterBlock`, `GridAlignment`, Tile-/Window-Logik, diskbasierte Ausgabe und Remote-Range-Tests. |

Prüfe zuerst die bereits vorhandenen Implementierungen in Raster Java.
Die genannten Projekte dienen als Referenz für Verhalten und Integration.
Prüfe bei externen Codecs, Parsern oder Portierungen die konkrete Revision
und dokumentiere Herkunft, Lizenz und erforderliche Notices. Die MIT-Lizenz
dieses Projekts deckt fremden Code nicht automatisch ab.
