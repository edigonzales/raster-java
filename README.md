# Raster Java

**Status** — R5.1 und R5.2 auf macOS ARM64 abgenommen.
Der Snapshot ist lokal geprüft. Die [Migration](#migration-auf-die-bibliotheks-api)
beschreibt die Änderungen für Java-Aufrufer.

Schlanke Java-Bibliothek für numerische Georaster. Der Reader liest lokale
Classic TIFFs und BigTIFFs auch über HTTP(S), mit Strips oder Tiles, beiden Byte-Reihenfolgen
und pixelweisen oder separaten Bandblöcken. Unterstützt werden UInt8, Int8,
UInt16, Int16, UInt32, Int32, Float32 und Float64. Numerische Bänder haben
einen einheitlichen Typ. UInt8-RGB und RGBA behalten ihre gespeicherten
Farb- und Alphawerte einschliesslich der Alpha-Deklaration.

Alle Blöcke unterstützen Predictor 1. Bei DEFLATE (8 oder 32946), LZW und
ZSTD sind auch Predictor 2 für Ganzzahlen und Predictor 3 für Float32
und Float64 verfügbar. Kleine Ausschnitte greifen nur auf überlappende
Blöcke zu.

Für GeoTIFF unterstützt der Reader nordorientierte Raster mit PixelScale
und Tiepoint oder Modellmatrix. Er verwendet für PixelIsArea und
PixelIsPoint die äusseren Pixelecken als gemeinsame Grid-Konvention. Die
Metadaten enthalten Rastergrenzen, signierte Schritte, Pixelzentren,
GeoKeys mit SHORT-, DOUBLE- und ASCII-Werten sowie explizite horizontale,
vertikale und Basis-CRS-Codes. TIFFs ohne Georeferenzierung bleiben als
Pixelraster lesbar. Rotation, Scherung, widersprüchliche Grids und
interne Masken werden abgelehnt.

## Bibliothek

Bibliothek und JVM-CLI benötigen Java 21 oder neuer. Das JAR entsteht unter
`build/libs/raster-java-0.1.0-SNAPSHOT.jar`. Die einzige externe Runtime-Dependency ist
`io.airlift:aircompressor:2.0.3` (Apache-2.0), die `installDist`
mitsamt Lizenz und Notices ausliefert. Aircompressor initialisiert seinen direkt aufgerufenen
Pure-Java-ZSTD-Codec intern über `sun.misc.Unsafe`. Die versionsgebundene
Ausnahme für diesen reflektiven Zugriff steht in [AGENTS.md](AGENTS.md#architektur).

Der [Snapshot](#snapshot-publikation) ist als
`ch.so.agi:raster-java:0.1.0-SNAPSHOT` im [SOGEO-Repository](https://jars.sogeo.services/snapshots)
verfügbar.

Dieses Beispiel schreibt ein berechnetes Float64-COG mit Höhe und Anzahl
in EPSG:2056 mit Höhenbezug EPSG:5728. Es liest einen DEM-Wert, schneidet
das Raster aus und schreibt die Maxima beider Bänder auf ein 2-m-Grid.
Für das Zählband ist das die höchste Anzahl pro Feinpixel innerhalb
der Zielzelle. Die explizite Einheit `1` kennzeichnet das Zählband als
dimensionslos. Ohne diese Angabe kann GDAL die Einheit des Höhen-CRS
auch für dieses Band anzeigen. Speichere den Code als `HeightRaster.java` und verwende
zwei neue Ausgabepfade, etwa `heights.tif` und `maxima.tif`.

```java
import ch.so.agi.raster.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

public class HeightRaster {
    public static void main(String[] args) throws IOException {
        var keys = GeoKeys.projected(2056, OptionalInt.of(5728));
        var grid = RasterGrid.of(70, 38, 2600000, 1200000, 1, -1, keys);
        var bands = List.of(
                new RasterMetadata.BandMetadata(Optional.of("height"), OptionalDouble.empty(),
                        OptionalDouble.empty(), Optional.of("m"), Optional.empty()),
                new RasterMetadata.BandMetadata(Optional.of("count"), OptionalDouble.empty(),
                        OptionalDouble.empty(), Optional.of("1"), Optional.empty()));
        var data = RasterMetadata.numeric(grid, SampleType.Float64, OptionalDouble.of(-9999), bands);
        var cog = new RasterWriter.Options(RasterWriter.Container.AUTO, true, TiffCompression.ZSTD,
                3, 16, 16, RasterWriter.Overview.NEAREST, false);
        Path file = Path.of(args[0]);
        RasterWriter.write(file, data, cog, (x, y, w, h) -> {
            var tile = new RasterSamples(data.sampleType(), w * h * data.bandCount());
            double[] values = tile.doubles();
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    int col = x + i, row = y + j, k = 2 * (j * w + i);
                    boolean missing = col < 2 && row < 2;
                    values[k] = missing ? -9999 : 600.25 + col + 2 * row;
                    values[k + 1] = missing ? -9999 : 1 + col % 4;
                }
            }
            return tile;
        });

        var catalog = CrsCatalog.load();
        try (var dem = RasterReader.open(file)) {
            int epsg = dem.metadata().horizontalEpsg().orElseThrow();
            double z = RasterOperations.sample(dem, 0, grid.centerX(2), grid.centerY(2)).orElseThrow();
            if (catalog.resolve(epsg).orElseThrow().epsg() != 2056 || z != 606.25) {
                throw new IOException("Unexpected CRS or height");
            }
            var clip = RasterOperations.clip(dem, new RasterGrid.Window(2, 2, 66, 34));
            var target = RasterGrid.of(33, 17, 2600002, 1199998, 2, -2, keys);
            var maxima = RasterOperations.align(clip, target, RasterOperations.Resampling.MAX, catalog);
            maxima.write(Path.of(args[1]), cog);
        }
    }
}
```

Mit der lokal installierten Distribution kannst du das Beispiel direkt ausführen.

```sh
java -cp 'build/install/raster/lib/*' HeightRaster.java heights.tif maxima.tif
```

Ein Window beginnt bei der nullbasierten Spalte und Zeile oben links. Die
Werte liegen zeilenweise vor, mit nach unten zunehmender Zeile. Breite und
Höhe sind positiv und das Window muss vollständig im Raster liegen.
Bandindizes beginnen bei 0. `readBands` liest alle Bänder in einem Aufruf
und legt sie pro Pixel in der ursprünglichen Bandreihenfolge ab. Die
Rückgabe enthält ein primitives Array in der gespeicherten Breite. Bei den
unsigned Typen enthält es die originalen Bits und `value(index)` liefert
den vorzeichenlosen Zahlenwert exakt als `double`. `readFloat` liest das
erste Float32-Band direkt als `float[]`. Die Reader-API liefert gespeicherte
Samples einschliesslich NoData-Sentinels und NaN. `metadata().noData()`
unterscheidet einen fehlenden Wert von explizitem NaN und liefert den
Sentinel in der Genauigkeit des gespeicherten Sample-Typs. Die optionalen
Bandbeschreibungen, Scale, Offset, explizite Bandeinheiten (`unit`) und
GDAL-Farbrollen (`colorInterpretation`) stehen in `metadata().bands()`.
Eine Bandeinheit wie `ft` bleibt unabhängig von den CRS-Einheiten erhalten.
Ohne GDAL-Farbrolle gelten die Angaben des TIFF-Farbmodells.
Ein Reader hält einen Dateikanal oder einen HTTP-Client offen. Mehrere
Threads können unabhängige oder überlappende Windows desselben Readers
lesen. Der Aufrufer legt die Zahl der Worker fest und wartet auf laufende
Reads, bevor er den Reader schliesst. Die unveränderlichen Metadaten
bleiben nach `close()` verfügbar.
Blocktabellen werden beim Öffnen strukturell geprüft. Vor der
Window-Allokation prüft der Reader die Positionen und ByteCounts der
betroffenen Blöcke. Komprimierte Blöcke werden bis zum Ende geprüft. Bei
einem TIFF mit einem einzigen komprimierten Block umfasst das den ganzen
Rasterinhalt. Das Window muss in ein Java-Array und in den Heap passen.
ZSTD unterstützt je Strip oder Tile einen Frame mit bis zu 8 MiB
ZSTD-Fenstergrösse. ZSTD-Wörterbücher werden abgelehnt. Ein Strip oder Tile
kann grösser als das ZSTD-Fenster sein. BigTIFF-Dateipositionen reichen bis
zum adressierbaren Bereich eines Java-`long`.

### HTTP(S) und interne Overviews

`RasterReader.open(URI)` öffnet eine öffentliche HTTP(S)-Quelle. Ein
Server muss unkomprimierte Byte-Ranges mit Status 206 liefern. Der
Reader folgt keinen Weiterleitungen. Er prüft die Antwortgrenzen, die
Dateigrösse und vorhandene Validatoren. Starke ETags werden mit
`If-Range` geprüft. Last-Modified und schwache ETags erlauben eine
eingeschränkte Erkennung von Änderungen. Serveranwendungen
müssen zulässige Hosts und Netzziele an ihrer eigenen Vertrauensgrenze
festlegen. HTTPS verwendet die Zertifikats- und Hostnamenprüfung des JDK.

Pro Quelle speichert der Reader höchstens 512 KiB in 4-KiB-Seiten
und fasst fehlende benachbarte Seiten bis 64 KiB pro Anfrage zusammen.
Die Frist von 15 Sekunden gilt pro Versuch und lässt sich beim Öffnen
explizit setzen. Bei Timeout oder HTTP 502, 503 und 504 ist ein weiterer
Versuch möglich. Bei einem erkannten Quellenwechsel scheitern weitere
Lesezugriffe auf denselben Reader.

`overviews()` listet kompatible interne reduzierte Bilder nach absteigender
Pixelanzahl. `readOverview` und `readOverviewBand` wählen einen nullbasierten
Index. Die Fenster beziehen sich auf das gewählte Grid. Reduzierte Grids
übernehmen die Pixelkonvention und äusseren Grenzen des Hauptbildes, auch
wenn gerundete Abmessungen zu nichtganzzahligen Schrittverhältnissen führen.
Die bisherigen Leseaufrufe verwenden weiterhin die Originalauflösung.

### TIFF, BigTIFF und COG schreiben

`RasterWriter.write(target, reader, options)` übernimmt Grid, GeoKeys,
rohe Samples und Bandmetadaten des Hauptbilds. Für berechnete Raster nimmt
der Writer `RasterMetadata` und eine Funktion an, die ein Window als
pixel-interleaved `RasterSamples` liefert. Der Hauptbild-Durchlauf fordert
die Tiles zeilenweise an. Für COGs liest der Writer vorher die
gleichen Werte in 2×2-Tile-Gruppen für die erste Overview. Die Quelle muss
in beiden Durchläufen dieselben Werte liefern.

Standard sind gekacheltes TIFF, automatische Containerwahl, DEFLATE,
Predictor 1 und 256×256 Pixel pro Tile. Der Writer speichert Little
Endian mit pixelweisen Bandblöcken und füllt Rand-Tiles mit Nullen
ausserhalb des Rasters. Classic und BigTIFF sind explizit wählbar.
Die automatische Auswahl verwendet eine obere Schranke für die Ausgabe.
Pro Tile müssen die rohen und komprimierten Bytes in Java-Arrays passen.
Die ZSTD-Frame-Fenstergrenze des Readers ist von der Rohgrösse eines Tiles
unabhängig. Das GeoTIFF-Grid übernimmt auch eine vorhandene Z-Skalierung
und den Z-Offset, ohne die gespeicherten Samples umzurechnen.
GDAL-Bandtexte folgen der XML-Zeilenendennormalisierung. Für numerische
Bänder unterstützt der Export explizites `Red`, `Green`, `Blue`, `Gray`
und `Undefined`, auch bei anderer Bandreihenfolge als RGB. Bei TIFF-RGB
müssen die Rollen mit den Kanälen übereinstimmen. `Alpha` setzt einen
deklarierten vierten Alphakanal voraus. Andere Farbrollen führen vor
Publikation zu einem Fehler.

COG benötigt ein GeoTIFF-Grid mit Modell-GeoKey sowie quadratische Tiles
bis 1024×1024. Das Hauptbild-IFD und die internen Overview-IFDs stehen
vor den Tile-Daten. Die Daten beginnen mit der kleinsten Overview.
Pro Stufe halbiert sich die Pixelanzahl je Achse mit Aufrundung, bis die
kleinste Auflösung in ein Tile passt. Nearest übernimmt links oben je
2×2-Gruppe. Average berücksichtigt die gültigen Rohwerte der Gruppe.
Ganzzahlen werden zur nächstgelegenen Zahl gerundet, mit gerader Zahl bei
Gleichstand. Eine leere Gruppe erhält den NoData-Sentinel oder bei
Gleitkomma ohne Sentinel NaN. Eine Kollision eines gültigen Ergebnisses
mit dem Sentinel führt zum Abbruch. RGB und RGBA unterstützen Nearest.
Bei deklariertem NoData trägt jede geschriebene Overview ihren eigenen
`GDAL_NODATA`-Tag. So erkennt auch GDAL die ungültigen Pixel jeder Stufe.

Der Writer legt seine temporären Dateien im Zielverzeichnis an. Er
veröffentlicht eine neue Datei atomar per Hardlink. Explizites
Überschreiben verwendet einen atomaren Move. Bei identischer Quelle und
Ziel werden auch Symlinks und Hardlinks erkannt. Das Dateisystem muss
die für die gewählte Publikation erforderliche Operation unterstützen.

### Sampling, Clip und Grid-Alignment

`RasterGrid` verwendet äussere Pixelecken und eine negative Y-Schrittweite.
X umfasst `[west, east)`, Y umfasst `(south, north]`. An einer inneren
Kante gehört die Koordinate zum östlichen bzw. südlichen Pixel. Die
Pixelzentren müssen von beiden Kanten unterscheidbar sein. Bei mehreren
Pixeln pro Achse verlangt das Grid mindestens zwei darstellbare Schritte
der Gleitkommazahl (ULPs) am gröberen Achsenende. Bei genau zwei ULPs
muss der Ursprung auf diesem Zahlenraster liegen. Pixel-Clip bleibt bei
darstellbaren Aussenecken auch ohne darstellbare Zentren möglich.

Für HAG liefert `sample` den Rohwert der enthaltenden Zelle als
`OptionalDouble`. Ausserhalb des Rasters, bei NoData, NaN oder
Unendlichkeit ist das Resultat leer. Mit einem LAS-WKT prüft die Methode
zusätzlich die CRS-Kompatibilität.

Verwende dafür die Überladung
`RasterOperations.sample(dem, 0, x, y, catalog, lasWkt)`.

`clip` und `align` erzeugen lesbare Sichten. Auch bei einer Kette wie
im [Java-Beispiel](#bibliothek) berechnen sie nur angeforderte Windows.
Für die Operationen ist keine Zwischen-TIFF nötig. Der COG-Writer legt
reduzierte Stufen temporär im Zielverzeichnis ab. Halte den Quellreader
bis zum Ende aller Lese- und Schreibzugriffe geöffnet und die Quelle
unverändert. Überlappende Windows können parallel gelesen werden.
Jede Rückgabe hat ein eigenes, veränderbares Array. Der Aufrufer bestimmt
Fenstergrösse und Parallelität, damit auch die benötigten Eingabefenster
und Ausgabepuffer in den Speicher passen.

`RasterOperations.clip` übernimmt ein Pixel-Window oder eine BBOX in
den Koordinaten des Rasters. BBOX-Clip schneidet zuerst am Rasterrand ab
und nimmt alle Pixel mit positiver Überlappung auf. Eine leere
Schnittmenge führt zu einem Fehler. Pixel-Clip funktioniert auch bei
Rastern ohne GeoTIFF-Grid und übernimmt alle Rohwerte und Bandmetadaten.
Bei einem vorhandenen Grid müssen die neuen Aussenecken darstellbar sein.
Ein PixelIsPoint-Export wird abgelehnt, wenn die Tiepoint-Kodierung die
gewünschte Ursprungsecke verschieben würde.

Alignment verwendet Abmessungen, Ecken und Schritte des Zielgrids.
Pixelkonvention, Rohwerteinheiten, GeoKeys und Bandmetadaten stammen
aus der Quelle. Die horizontalen CRS müssen nach dem CRS-Katalog
übereinstimmen. Für Alignment und HAG mit WKT gilt dieselbe Höhenprüfung.
Fehlt ein Höhen-CRS auf mindestens einer Seite, bleibt die Operation
zulässig. Deklarieren beide Seiten ein Höhen-CRS, ist ein bestätigtes
`MATCH` nötig. Sowohl `DIFFERENT` als auch `UNKNOWN` führen dann zum Fehler.

- Nearest übernimmt das Pixel, das das Zielzentrum enthält. In der
  Originalrepräsentation bleiben auch die Bits ungültiger Quellenwerte
  erhalten. Ein expliziter Ausgabesentinel ersetzt ungültige Werte.
- Bilinear interpoliert zwischen den Pixelzentren in Float64. Es
  berücksichtigt nur gültige Nachbarn mit positivem Gewicht und
  renormalisiert am Rand und bei NoData.
- Max übernimmt den grössten gültigen Rohwert einer Zielzelle. Die
  Auflösungsverhältnisse müssen ganzzahlig sein und beide Ursprünge
  müssen auf dem groben Raster liegen. Eine teilweise bedeckte Zelle
  verwendet die verfügbaren Feinpixel. Die ursprüngliche Sample-Breite
  bleibt erhalten.

Bei numerischen Operationen gelten NaN, Unendlichkeit und der
deklarierte Sentinel als ungültig. Band-Scale, Band-Offset und
GeoTIFF-Z-Abbildung bleiben Metadaten. Die Rohwerte bestimmen
Interpolation und Max, auch bei einem negativen Scale. Die Ausgabe
verwendet den Quellen-Sentinel oder bei Gleitkomma NaN, sofern kein
expliziter Sentinel angegeben ist. Bei ungültigen Integer-Ausgabepixeln
braucht der Aufruf einen darstellbaren Sentinel. Eine Kollision eines
gültigen Ergebnisses mit diesem Sentinel führt zum Fehler. RGB/RGBA
unterstützen Clip und Nearest.

### Migration auf die Bibliotheks-API

Kompiliere Java-Aufrufer nach dem Wechsel auf diesen Snapshot neu.

- Ersetze den bisherigen `RasterMetadata`-Konstruktor mit 19 Argumenten
  für numerische Raster durch `RasterMetadata.numeric(grid, type, noData, bands)`.
  Ohne Georeferenzierung verwende `numeric(width, height, type, noData, bands)`.
  Die Bandliste bestimmt `bandCount()`. Für ein Band ohne Zusatzangaben
  genügt `List.of(RasterMetadata.BandMetadata.EMPTY)`. `GeoKeys.projected`
  prüft den Wertebereich der EPSG-Codes. Der Aufrufer bestimmt, welche
  Codes das horizontale Projektionssystem und den Höhenbezug bezeichnen.
- Byte-Reihenfolge, BigTIFF, Kompressions- und Predictor-Tag,
  Planarkonfiguration und Blocklayout liefert `reader.storage()` bzw.
  `reader.overviewStorage(index)`. Für die Ausgabe wählt
  `RasterWriter.Options` das Layout. Verwende `TiffCompression` direkt.
  Tag-Kodierung und die CLI-Klasse sind intern.
- `clip`, `align` und die Writer-Überladung für Leser akzeptieren jetzt
  `RasterSource`. Sowohl `RasterReader` als auch `RasterOperations.Result`
  bieten `metadata()` und `readBands(...)`. Nur der Reader wird geschlossen.
  Verwende bei bestehender Quelle diesen Writer-Pfad oder `result.write(...)`.
  Bei einem eigenen Tile-Callback kennt der Writer versteckte Eingabedateien
  nicht. Deren Schutz übernimmt der Aufrufer.
- Für GDAL-Bänder gibt es zusätzlich `unit()` und `colorInterpretation()`.
  Der kurze Konstruktor für Beschreibung, Scale und Offset bleibt verfügbar.
  Beziehe WKT-Identität und CRS-Vergleich über `CrsCatalog.identify` und
  `compare`. Die Records enthalten nun auch `verticalDeclared()` bzw.
  `bothVerticalDeclared()`, damit ein unbekannter Höhenbezug von einem
  fehlenden unterschieden werden kann.

Für `pointcloud-java` bleiben Punktzuordnung, Stützmaske, begrenztes
Vorladen und gemeinsame Publikation mehrerer Ausgaben beim Aufrufer.
`terrainvis` (künftig `terrain`) benötigt mindestens Java 21. Parallele
Erzeugung und Zwischenablage teurer Tiles für wiederholte COG-Lesezugriffe
bleiben dort. Hop Raster Type und Vector/Raster müssen die Zentrumstransformation
in äussere Pixelecken übersetzen und pro Band die Fensterwerte bereitstellen.
Serialisierung, Identität und Operationsketten bleiben im Plugin. Für
Reprojektion, Rotation, JPEG und Paletten braucht es das bestehende Backend.

## CLI und Build

### Fertige Binärdistribution

Für die CLI genügt Java 21 oder neuer. Das ZIP mit dem Maven-Classifier
`bindist` enthält die Startskripte für Linux, macOS und Windows, alle
Java-Abhängigkeiten und Lizenztexte. Die [Snapshot-Metadaten](https://jars.sogeo.services/snapshots/ch/so/agi/raster-java/0.1.0-SNAPSHOT/maven-metadata.xml)
enthalten die aktuelle Buildnummer. Mit Python 3 und `unzip` kannst du
die aktuelle Version in einem leeren Verzeichnis herunterladen und testen.

```sh
python3 - <<'PY'
from urllib.request import urlopen, urlretrieve
from xml.etree import ElementTree

base = "https://jars.sogeo.services/snapshots/ch/so/agi/raster-java/0.1.0-SNAPSHOT"
with urlopen(f"{base}/maven-metadata.xml") as response:
    metadata = ElementTree.parse(response)
version = metadata.findtext(".//snapshotVersion[classifier='bindist'][extension='zip']/value")
if not version:
    raise SystemExit("Kein bindist-ZIP vorhanden")
urlretrieve(f"{base}/raster-java-{version}-bindist.zip", "raster.zip")
PY
unzip raster.zip
./raster-0.1.0-SNAPSHOT/bin/raster crs EPSG:2056
```

Unter Windows verwende nach dem Entpacken `raster-0.1.0-SNAPSHOT\bin\raster.bat`.
Lokal erzeugt `./gradlew distZip` die Datei
`build/distributions/raster-0.1.0-SNAPSHOT.zip`.

### Aus dem Quellcode bauen

Setze `JAVA_HOME` für den Build auf GraalVM 25 und stelle den plattformspezifischen
C-Compiler und die Linker-Voraussetzungen von Native Image bereit. Auf macOS
sind dies die Xcode Command Line Tools.

```sh
./gradlew clean check
./gradlew installDist
./gradlew nativeCompile
./gradlew nativeTest

build/install/raster/bin/raster info input.tif
build/install/raster/bin/raster sample input.tif --col 100 --row 200 --band 0
build/native/nativeCompile/raster stats input.tif --window 100,200,32,16
build/native/nativeCompile/raster info https://example.org/input.tif
build/native/nativeCompile/raster stats input.tif --overview 0 --window 50,100,16,8
build/install/raster/bin/raster crs EPSG:2056
build/native/nativeCompile/raster compare-crs input.tif --wkt coordinates.wkt
build/native/nativeCompile/raster translate input.tif output.tif --cog --compression zstd --predictor 3
build/native/nativeCompile/raster sample-world input.tif --xy 2607400.25,1228500.5
build/native/nativeCompile/raster clip input.tif cut.tif --window 100,200,32,16
build/native/nativeCompile/raster align input.tif reference.tif aligned.tif max --nodata -9999
```

`sample` und `stats` akzeptieren optional `--band` mit einem nullbasierten
Index. Ohne Angabe verwenden sie das erste Band. `info`, `sample` und
`stats` akzeptieren `--overview` mit einem nullbasierten Index. `info`
listet in Originalauflösung auch die Abmessungen interner Overviews.
`stats` gibt die Anzahl der Samples und NaNs sowie Minimum, Maximum und
arithmetisches Mittel aus. Die Summe wird kompensiert berechnet. Bei
Überlauf der Summe endlicher Werte wird sie mit `BigDecimal` neu berechnet.
NaNs gehen nur in ihre Anzahl ein. Numerische
NoData-Sentinels und Unendlichkeiten werden wie andere gespeicherte Werte
behandelt. Wenn alle Samples NaN sind, sind auch Minimum, Maximum und Mittel
NaN. Bei Fehlern gibt die CLI eine Meldung auf stderr aus und endet mit
Exit-Code 1.

`translate` akzeptiert für die Ausgabe `--format auto|classic|bigtiff`,
`--compression none|deflate|lzw|zstd`, `--predictor 1|2|3` und
`--tile <Breite>,<Höhe>`. `--cog` schaltet die COG-Ausgabe ein und
`--overview nearest|average` wählt deren Resampling. `--replace`
erlaubt das Überschreiben eines bestehenden Ziels.
`clip` und `align` verwenden dieselben Writer-Optionen. `align` nimmt
`nearest`, `bilinear` oder `max` und optional `--nodata` vor den
Writer-Optionen entgegen. `sample-world` akzeptiert eine nullbasierte
Bandnummer und optional eine WKT-Datei für die CRS-Prüfung.

## Koordinatenreferenzsysteme

Der optionale `CrsCatalog` enthält EPSG:2056, 21781, 4326, 3857, 25832,
5728 und 5729. Das Lesen von TIFFs benötigt den Katalog nicht. Er stellt
CRS-Typ, Achsrichtungen und Einheiten bereit. WKT1 und WKT2 werden für die
hinterlegten Formen anhand von Datum, Projektion, Parametern, Achsen und
Einheiten erkannt. `compare-crs` gibt horizontalen und vertikalen Vergleich
separat als `MATCH`, `DIFFERENT` oder `UNKNOWN` aus. Die Bibliothek stellt
die ursprüngliche WKT-Zeichenfolge auch bei unbekannter Definition bereit.
Ein positives Resultat setzt passende GeoTIFF-Modell- und Katalogtypen
voraus. Widersprüchliche Basis-CRS, Einheiten und ungeprüfte explizite
Definitionsparameter führen zu `UNKNOWN`.

Bei EPSG:4326 prüft der Katalog die von GDAL in GeoTIFF 1.0 zusätzlich
geschriebenen Ellipsoidparameter 2057 und 2059. Für GeoTools 35.1 werden
die geprüften WKT1-Formen von EPSG:2056, 3857 und 25832 erkannt.
Eine Längengrad-zuerst-Definition von EPSG:4326 weicht von der hinterlegten
Achsenreihenfolge ab. Sie und die geprüfte LV03-Variante (21781) mit
`Oblique_Mercator` und Datumsshift bleiben `UNKNOWN`.

`crs` und `compare-crs` nehmen optional `--catalog <file>` entgegen.
Die zusätzliche UTF-8-TSV-Datei verwendet je Zeile EPSG-Code, CRS-Typ
(`PROJECTED`, `GEOGRAPHIC` oder `VERTICAL`), Einheit, kommaseparierte
Achsrichtungen, Name und mindestens eine vollständige WKT-Definition.
Zeilen mit `#` sind Kommentare. Jeder zusätzliche Code muss eindeutig
sein. Der eingebettete Katalog enthält Daten aus dem EPSG Geodetic
Parameter Dataset (Eigentümer IOGP), Version 12.029. [EPSG-Nutzungsbedingungen](https://epsg.org/terms-of-use.html)

## Abhängigkeiten und SOGEO-Mirror

[settings.gradle](settings.gradle) setzt mit vollständigen Zugangsdaten
den [SOGEO-Mirror](https://jars.sogeo.services/maven-all/) an die erste
Stelle. Gradle authentifiziert sich per HTTP Basic über HTTPS. Für fehlende
Plugins folgt das Gradle Plugin Portal, für fehlende Projektabhängigkeiten
Maven Central. Ohne Mirror-Zugangsdaten verwendet Gradle diese öffentlichen
Quellen direkt. Eine einzelne Property führt zu einem Konfigurationsfehler.
Ein abgewiesener Zugang ist ein Buildfehler.

Hinterlege lokale Properties in `~/.gradle/gradle.properties`. Die CI
übergibt sie als Umgebungsvariablen mit dem Präfix `ORG_GRADLE_PROJECT_`.
Für GitHub Actions richte unter [Settings → Secrets and variables → Actions](https://github.com/edigonzales/raster-java/settings/secrets/actions)
vier Repository Secrets ein.

| GitHub Secret | Gradle-Property | Zugriff |
|---|---|---|
| `SOGEO_MAVEN_MIRROR_USERNAME` | `sogeoMirrorUsername` | Mirror lesen |
| `SOGEO_MAVEN_MIRROR_PASSWORD` | `sogeoMirrorPassword` | Mirror lesen |
| `SOGEO_MAVEN_USERNAME` | `sogeoSnapshotsUsername` | Snapshots schreiben |
| `SOGEO_MAVEN_PASSWORD` | `sogeoSnapshotsPassword` | Snapshots schreiben |

## Snapshot-Publikation

Gradle erzeugt das Bibliotheks-JAR, Sources, Javadocs, POM,
Gradle-Modulmetadaten und das ZIP mit dem Classifier `bindist`. Die Maven-Koordinaten sind
`ch.so.agi:raster-java:0.1.0-SNAPSHOT`. Aircompressor wird als
Laufzeitabhängigkeit aufgelöst. Für eine lokale Prüfung ohne Zugangsdaten
kannst du ein separates Maven-Repository unter `build/` verwenden.

```sh
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/test-repository"
```

Der [Workflow Raster Java CI](.github/workflows/ci.yml) veröffentlicht
bei einem Push auf `main` automatisch eine `-SNAPSHOT`-Version. Ändern sich
bei einem Push oder Pull Request ausschliesslich Dateien mit der Endung
`.md` oder `.markdown`, startet die CI nicht. Gemischte Änderungen lösen
die CI aus. Der manuelle Start bleibt immer möglich. Für einen
manuellen Lauf wähle **Actions → Raster Java CI → Run workflow → main**.
Beide Wege durchlaufen zuerst die JVM-, Native- und GDAL-Prüfungen.
Auf anderen Branches laufen nur die Prüfungen. Pull Requests verwenden
das Gradle Plugin Portal und Maven Central ohne SOGEO-Zugangsdaten.

Der Job `publish-snapshot` serialisiert Uploads und bricht ab, wenn
`main` beim Checkout bereits weitergezogen ist. Er benötigt alle vier
Secrets. Nur der Upload-Schritt erhält die Schreibdaten. Danach prüft
der Job die öffentlichen Maven-Metadaten und vergleicht JAR, Sources,
Javadocs, POM, Gradle-Modulmetadaten und das bindist-ZIP bytegenau mit dem lokalen Build.

Lokale Builds laden nichts hoch. Für eine ausdrücklich beauftragte
manuelle Publikation verwende
`./gradlew publishMavenJavaPublicationToSogeoSnapshotsRepository`.

## Referenzabnahme

Setze `JAVA21` auf den Pfad zu `bin/java` eines JDK 21. Für die
Referenzprüfung muss Python 3 die GDAL-Python-Bindings samt PROJ-Daten
finden. Die HTTPS-Prüfung verwendet OpenSSL und das `keytool` des JDK 21
für ein temporäres Testzertifikat.
Das Skript erzeugt die TIFFs mit GDAL, vergleicht die Fenster des JARs
bitgenau mit GDAL und prüft beide gebauten CLIs gegen die Referenz. Es
prüft auch Ausgaben der drei Produkte mit dem GDAL-COG-Validator aus
`osgeo_utils.samples`. Der Grenztest erzeugt eine BigTIFF-Ausgabe mit
einem tatsächlichen Tile-Offset über 4 GiB und löscht sie wieder.

```sh
python3 src/test/reference/verify.py \
  --java21 "$JAVA21" --jar build/install/raster/lib/raster-java-*.jar \
  --runtime-lib-dir build/install/raster/lib \
  --cli build/install/raster/bin/raster --cli build/native/nativeCompile/raster
```

macOS ARM64 ist die Pflichtplattform für die Native-Abnahme. Die
GitHub-Actions-CI führt die Prüfungen zusätzlich auf Linux x86_64 aus.
Ein separater Lauf mit `--public-cog` vergleicht ein kleines Fenster des
öffentlichen Solothurner swissALTI3D-COG über HTTPS mit GDAL.

## Performance-Baseline wiederholen

```sh
python3 src/test/reference/verify.py --performance-fixture /tmp/raster-baseline.tif
```

Für JVM und Native Image dieselben drei Befehle mit dem jeweiligen Binary
messen. Ein ungemessener Lauf pro Kommando wärmt Dateicache und Programmdateien
auf. Danach je sieben frische Prozesse ohne parallele Builds starten und die
Wandzeit und Peak RSS erfassen, auf macOS mit `/usr/bin/time -l`.

```sh
"$RASTER" info /tmp/raster-baseline.tif
"$RASTER" stats /tmp/raster-baseline.tif --window 250,250,32,32
"$RASTER" stats /tmp/raster-baseline.tif --window 128,128,2048,1536
```

Die Messbedingungen und Ergebnisse stehen im
[Etappenprotokoll](docs/implementation-log.md).

## Einstieg mit Codex oder OpenCode

Starte die Sitzung im Repository-Stamm. Codex und OpenCode verwenden dort
dieselbe `AGENTS.md` und dieselben Skills unter `.agents/skills/`. Die lokale
Installation muss Lesezugriff und für den Etappenabschluss unabhängige
Agentendelegation erlauben.

- Codex. [AGENTS.md](https://developers.openai.com/codex/guides/agents-md), [Skills](https://developers.openai.com/codex/skills), [Subagents](https://developers.openai.com/codex/subagents)
- OpenCode. [Instructions](https://opencode.ai/docs/instructions/), [Skills](https://opencode.ai/docs/skills/), [Agents](https://opencode.ai/docs/agents/)

## Projektdokumentation

- [Etappenplan und Produktumfang](docs/roadmap.md)
- [Repository-Anweisungen und Skills](AGENTS.md)
- [Etappenprotokoll](docs/implementation-log.md)
