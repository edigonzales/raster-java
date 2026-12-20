# Raster Java als Bibliothek

Der [Einstieg im README](../README.md#java-bibliothek) zeigt, wie du ein
Fenster liest. Hier erzeugst du die Beispieldaten und erfährst, wie die
Bibliothek Rasterwerte, Georeferenzierung und Ausgaben behandelt.

## Beispieldaten erzeugen

Das Beispiel erzeugt ein Höhenmodell als Float64-COG in EPSG:2056 mit
Höhenbezug EPSG:5728. Es liest eine Höhe, schneidet das Raster aus und
schreibt die Maxima beider Bänder auf ein 2-m-Grid. Die Einheit `1`
kennzeichnet das Zählband als dimensionslos. Ohne sie kann GDAL auch für
dieses Band die Einheit des Höhen-CRS anzeigen.

```java
import ch.so.agi.crs.CrsCatalog;
import ch.so.agi.crs.GeoKeys;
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

Speichere den Code als `HeightRaster.java` im Hauptverzeichnis der
[entpackten Distribution](../README.md#voraussetzungen-und-build).
Führe dort mit einem JDK ab Version 21 folgenden Befehl aus. Beide
Ausgabedateien müssen neu sein.

```sh
java -cp "lib/*" HeightRaster.java heights.tif maxima.tif
```

| Datei | Raster | Band 0 | Band 1 |
|---|---|---|---|
| `heights.tif` | 70 × 38 Pixel, 1 m | Höhe in Metern | Anzahl pro Pixel |
| `maxima.tif` | 33 × 17 Pixel, 2 m | Maximale Höhe | Maximale Anzahl |

Die [CLI-Beispiele](../README.md#kommandozeile) verwenden diese beiden
Dateien. Der Wert an Spalte 2, Zeile 2 in `heights.tif` ist `606.25` m.
In `maxima.tif` enthält das erste Pixel das Maximum der zugehörigen
vier Höhenwerte, also `609.25` m.

## Formate und Georeferenzierung

Der Reader liest Classic TIFF und BigTIFF lokal und über HTTP(S).
Er unterstützt Strips und Tiles, beide Byte-Reihenfolgen sowie pixelweise
oder separate Bandblöcke. Alle numerischen Bänder eines Rasters haben
denselben Datentyp. Möglich sind UInt8, Int8, UInt16, Int16, UInt32, Int32,
Float32 und Float64. Bei verlustfreier Kompression behalten UInt8-RGB und RGBA ihre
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
Pixelraster lesbar. Rotation, Scherung und widersprüchliche Grids werden abgelehnt.

## Masken und Sparse TIFF

`source.hasMask()` bezeichnet eine explizite gemeinsame Pixelmaske.
`source.readMask(x, y, w, h)` liefert ein eigenes Byte-Array in Zeilenfolge.
0 sperrt das Pixel, 255 (Java `-1`) gibt es frei. Ohne Maske sind alle
Einträge 255. `reader.readOverviewMask(index, x, y, w, h)` verwendet
Koordinaten der Übersicht. Der Reader ordnet interne 1-Bit-Masken über
die Abmessungen zu. Mit Hauptmaske bietet er nur Übersichten mit passender
Maske an. Externe .msk-Dateien werden nicht eingelesen.

`readBands` erhält auch gesperrte Rohwerte. Bei Berechnungen müssen sowohl
die Maske als auch `metadata.isValidSample(value)` den Wert zulassen.
Bei Überlappung im Mosaik bleiben frühere gültige Werte unter gesperrten
Pixeln erhalten. Nearest übernimmt die Maske der gewählten Zelle. Average
berücksichtigt nur gültige Beiträge und sperrt Pixel ohne gültiges Band.

```java
try (var source = RasterReader.open(Path.of("heights.tif"));
     var mask = RasterReader.open(Path.of("validity.tif"))) {
    var view = RasterOperations.withMask(source, mask);
    view.write(Path.of("masked.tif"), RasterWriter.Options.DEFAULT.withSparse());
}
```

Die Sicht verknüpft die Eingabemaske mit einem deckungsgleichen
UInt8-Band. Nur gültige Werte ungleich null geben Pixel frei. Beide
Quellen müssen während der Nutzung offen und unverändert bleiben. Eigene
Berechnungen können `RasterWriter.write(path, metadata, options, tiles, maskTiles)`
ein zusätzliches Callback für 0/255 pro Pixel mitgeben. Das reine Tiles-Callback liefert nur Rohwerte,
auch wenn es `readBands` zurückgibt. Für die Übernahme der Maske verwende
das zusätzliche Callback oder übergib die Quelle direkt. Die Maske wird pro
Stufe bitweise und mit DEFLATE gespeichert.

Offset und Bytezahl null stehen beim Lesen für NoData oder, ohne
NoData-Tag, null. Ein einzelnes Nullfeld ist ein Fehler. Nur
`withSparse()` erlaubt dem Writer, solche Blöcke auszulassen. Er prüft
alle Rohwerte einschliesslich gesperrter Zellen und des Vorzeichens
von null. NaN-Blöcke bleiben zur Erhaltung der Bitmuster ausgeschrieben.

## Fenster und Bandwerte lesen

Ein Fenster (Window) beginnt an der angegebenen Spalte und Zeile. Spalten
und Zeilen zählen von der linken oberen Ecke ab 0 nach rechts und unten.
Breite und Höhe sind positiv. Das Fenster muss vollständig im Raster liegen.

`readBand` liest ein einzelnes Band mit Index ab 0. `readBands` liest alle
Bänder in einem Aufruf und legt sie zeilenweise und innerhalb jedes Pixels
in der ursprünglichen Bandreihenfolge ab. Die
Rückgabe enthält ein eigenes primitives Array in der gespeicherten Breite.
Weitere Leseaufrufe und Exporte verändern dieses Array nicht. Bei den
unsigned Typen enthält es die originalen Bits und `value(index)` liefert
den vorzeichenlosen Zahlenwert exakt als `double`. `readFloat` liest das
erste Float32-Band direkt als `float[]`.

Bei JPEG liefert die API dekodierte RGB-Kanäle, sonst gespeicherte Samples einschliesslich
NoData-Sentinels und NaN. `metadata().noData()`
unterscheidet einen fehlenden Wert von explizitem NaN und liefert den
Sentinel in der Genauigkeit des gespeicherten Sample-Typs. Die optionalen
Bandbeschreibungen, Scale, Offset, explizite Bandeinheiten (`unit`) und
GDAL-Farbrollen (`colorInterpretation`) stehen in `metadata().bands()`.
Eine Bandeinheit wie `ft` bleibt unabhängig von den CRS-Einheiten erhalten.
Ohne GDAL-Farbrolle gelten die Angaben des TIFF-Farbmodells.

### Ressourcen und parallele Zugriffe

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

Für ZSTD nutzt jeder gleichzeitige Leseaufruf eigene Arbeitspuffer.
Pro Reader bleibt höchstens ein freier Satz mit bis zu 512 KiB Datenpuffern
(256 KiB Ausgabe, je 128 KiB Eingabe und Literale) und kleinen Codetabellen
erhalten. `close()` gibt die Referenz frei. Bei grösseren Ausgaben hält der
Decoder zusätzlich höchstens ein Frame-Fenster und einen 128-KiB-Block
während des Zugriffs bzw. bis zum Ende des Worker-Einsatzes.
Der Decoder beginnt jeden Frame mit frischem Zustand. Die Puffer kommen
zum Speicher für das angeforderte Window und den Codec hinzu.
Bei Predictor 3 rekonstruiert der Reader vollständige Float32-Zeilen mit
einem Band direkt aus den vier Byte-Ebenen.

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
`readBand` und `readBands` verwenden die Originalauflösung.

### Statistik in der CLI

`stats` gibt die Anzahl der Samples und NaNs sowie Minimum, Maximum und
arithmetisches Mittel aus. Die Summe wird kompensiert berechnet. Bei
Überlauf der Summe endlicher Werte wird sie mit `BigDecimal` neu berechnet.
Die CLI zählt NaN separat und lässt sie bei der Berechnung von Minimum,
Maximum und Mittelwert aus. Numerische NoData-Sentinels und Unendlichkeiten
gehen in die Berechnung ein. Sind alle Werte NaN, sind auch Minimum,
Maximum und Mittelwert NaN.

## TIFF, BigTIFF und COG schreiben

`RasterWriter.write(target, reader, options)` übernimmt Grid, GeoKeys,
die gelesenen Samples und Bandmetadaten des Hauptbilds. JPEG-Ausgabe verändert die Farbwerte. Für berechnete Raster nimmt
der Writer `RasterMetadata` und eine Funktion an, die ein Window als
pixel-interleaved `RasterSamples` liefert. Der Hauptbild-Durchlauf fordert
die Tiles zeilenweise an. Für COGs mit Overviews liest der Writer vorher die
gleichen Werte in 2×2-Tile-Gruppen für die erste Overview. Die Quelle muss
in beiden Durchläufen dieselben Werte liefern.

Für einen Reader oder eine berechnete Sicht kann
`RasterWriter.write(target, source, options, workers)` mehrere Tiles
gleichzeitig lesen und kodieren. Die positive Anzahl ist auf die
verfügbaren Prozessoren und die Zahl der Tiles begrenzt. Halte alle
Quellen bis zur Rückkehr offen und unverändert. Ohne Worker-Angabe
und beim Callback mit `RasterMetadata` bleibt der Export seriell.

Beim direkten Export aus einem `RasterReader` und beim Mosaik verwendet
jeder Worker interne Lese- und Sample-Puffer wieder. Sie gehören zum
Schreibvorgang. Für kleinere Randfenster, zusammengesetzte Tiles und
Overviews können weitere Arrays anfallen. Berechnete Sichten liefern
weiterhin eigene Ergebnisse.

Der Writer schreibt fertige Tiles in Zeilenfolge. Bei N parallelen
Workern verwendet er pro Kodierung höchstens N Encoder und bis zu
2N Ausgabepuffer für unkomprimierte oder N + 1 für komprimierte Tiles.
Der Vorlauf bleibt auf die Anzahl der Tiles begrenzt. Seriell genügt
ein Ausgabepuffer. Für verlustfreie Zwischenstufen von JPEG-COGs
verwendet der Writer separate Puffer und Encoder.

Standard sind gekacheltes TIFF, automatische Containerwahl, DEFLATE,
Predictor 1 und 256×256 Pixel pro Tile. Der Writer speichert Little
Endian mit pixelweisen Bandblöcken und füllt Rand-Tiles mit Nullen
ausserhalb des Rasters. JPEG wiederholt dort den nächsten Randpixel. Classic und BigTIFF sind explizit wählbar.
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

### JPEG für Orthofotos

```java
try (var rgb = RasterReader.open(Path.of("ortho.tif"))) {
    var options = new RasterWriter.Options(RasterWriter.Container.AUTO, true,
            TiffCompression.JPEG, 1, 256, 256, RasterWriter.Overview.NEAREST, false, 0, 85);
    RasterWriter.write(Path.of("ortho-cog.tif"), rgb, options, 4);
}
```

- TIFF-Kompression 7, Baseline-JPEG mit einem gemeinsamen Huffman-kodierten
  Scan, drei pixelweise angeordneten UInt8-Kanälen und Predictor 1.
  Reader und Writer verlangen Bilder ohne Alpha und NoData.
  Graustufen-JPEG, alte Kompression 6, progressive und 12-Bit-JPEGs
  sind ausgeschlossen. Ein JPEG-Block darf je Achse höchstens 65’535 Pixel haben.
- Der Reader unterstützt RGB sowie zentriertes YCbCr mit Standardkoeffizienten
  und 4:4:4, 4:2:2 oder 4:2:0. Er liest die Tabellen je Strip oder Tile
  oder gemeinsam aus `JPEGTables`. Er dekodiert überlappende Blöcke bis
  zum Ende und hält zwei Reihen von JPEG-Blockgruppen für die
  Farbinterpolation. `photometricInterpretation()` und `info` beschreiben
  das dekodierte RGB (2), auch bei gespeichertem YCbCr (6).
  Rundung und Farbinterpolation können zwischen Decodern abweichen.
- Der Writer erzeugt YCbCr 4:2:0 mit gemeinsamen Tabellen pro Bildstufe.
  Die Konstruktoren mit acht und neun Argumenten wählen bei JPEG Qualität
  85, das zehnte Argument `jpegQuality` erlaubt 1 bis 100 und verlangt bei
  anderen Codecs 0. Auch Qualität 100 ist verlustbehaftet. JPEG-COGs
  berechnen alle Nearest-Overviews aus unkomprimierten Zwischenstufen.
  Pro temporärem Tile fallen drei Bytes je Pixel einschliesslich
  Randauffüllung plus TIFF-Verwaltung an. Jede Stufe wird genau einmal
  mit JPEG kodiert. Gegenüber R9 ändern die ganzzahlige Rundung und
  die korrigierte Helligkeitstabelle die erzeugten JPEG-Daten.

### Automatische Kompression

```java
try (var dem = RasterReader.open(Path.of("heights.tif"))) {
    var encoding = RasterCompression.select(dem);
    RasterWriter.write(Path.of("auto.tif"), dem, encoding, 2);
}
```

`RasterCompression.compare(dem, layout)` gibt eine unveränderliche
Liste mit dem besten Kandidaten zuerst zurück. `layout` ist ein
`RasterWriter.Options` und bestimmt Container, COG, Overview-Methode,
Sparse und Ersatz einer vorhandenen Datei. Die Empfehlung
`getFirst().options()` ersetzt Codec, Stufe, Predictor und Tile-Grösse.
`select(dem)` verwendet dafür `Options.DEFAULT`. Reader und Sichten
bleiben im Besitz des Aufrufers. Quelle bis nach dem Schreiben
unverändert offen halten. Unabhängige Analysen können parallel laufen.

Die CLI gibt mit `raster compression <Quelle> [--profile Name] [--cog] [--sparse]` pro
Rang eine Zeile aus. Nach `rank.1=` stehen kommasepariert Codec,
ZSTD-Stufe (sonst 0), Predictor, quadratische Tile-Seite, Anzahl der
Stichproben, geschätzte Bytes und Kostenwert. Kleinere Kosten sind
besser. Die Schreiboption `--compression auto` trifft dieselbe
Entscheidung für die tatsächliche Ausgabesicht. Kombinationen mit
`--tile`, `--predictor`, `--zstd-level` und `--jpeg-quality` sind
Fehler. Analyse und Schreiben melden Lesefehler. Die Analyse legt
keine Zieldatei an.

- Je Seitenlänge 64, 128 und 256 werden NONE, ZSTD 1 bis 3, DEFLATE
  und LZW mit Predictor 1 sowie bei Kompression mit 2 für Ganzzahlen
  oder 3 für Gleitkomma geprüft. Die Suche endet bei einer einzelnen
  Kachel oder vor der ersten Grösse mit mehr als 8 MiB Rohdaten pro
  Kachel. Für noch breitere Pixel die Kodierung manuell festlegen.
- Bis vier Kacheln werden alle geprüft, sonst im oberen, mittleren
  und unteren Drittel je eine aus der mittleren, rechten und linken
  Spaltengruppe. Im Speicher liegen die Stichproben einer Grösse und
  jeweils ein Encoder mit Ausgabe. Die echten Probegrössen enthalten
  Randauffüllung, explizite Masken und gegebenenfalls Sparse-Einsparungen.
- `estimatedBytes` rechnet den Mittelwert auf das Hauptbild hoch, plus
  acht Bytes pro Block für die Positions- und Grössentabelle, bei
  explizitem BigTIFF sechzehn. Header und Overviews fehlen. Der Wert
  ist eine Schätzung und keine Grössengarantie. Eine seltene Datenart
  kann in den Stichproben fehlen.
- Die ausgewogene Bewertung addiert pro Tile 2048 und pro geschätztem
  nicht ausgespartem Rohbyte ein Sechzehntel der Summe fester
  Schreib- und Lesekosten. Die [Kalibrierung](implementation-log.md#r984--automatische-kompression-20122026)
  erfolgte separat. Bei Gleichstand gilt die Reihenfolge der Prüfung.
  Gleiche Eingangsdaten und Codec-Versionen ergeben so dieselbe Wahl
  unabhängig von der aktuellen Systemlast.

### Kompressionsprofile

```java
try (var dem = RasterReader.open(Path.of("heights.tif"))) {
    var compact = RasterCompression.select(dem, RasterCompression.Profile.SIZE);
    RasterWriter.write(Path.of("small.tif"), dem, compact);
}
```

`RasterCompression.compare(dem, layout, profile)` zeigt alle
Kandidaten. Die CLI akzeptiert die Profilnamen mit `--profile`
auch ohne `--compression auto`. Ein expliziter Codec, Predictor,
eine Stufe, JPEG-Qualität oder Tile-Grösse schliessen Profile aus.
Die Profilwahl übernimmt die Vorgaben für Container, COG und
Overview-Methode. Bei `AUTO` können Kodierung und Kachelgrösse
die Wahl zwischen Classic TIFF und BigTIFF beeinflussen. Bei COGs
hängt die Anzahl der Overviews von der Kachelgrösse ab. Ein COG
erfordert weiterhin `--cog` bzw. passende Layout-Optionen.

| Profil | Ziel und Bewertung |
|---|---|
| `fast` | Schnelle Ausgabe. Geschätzte Bytes plus Schreibkosten und 8192 je Kachel. |
| `size` | Kleinste geschätzte Bytezahl des Hauptbilds mit Blocktabellen. |
| `balanced` | Ausgewogene Voreinstellung wie oben. |
| `read` | Sequentielles Lesen. Geschätzte Bytes plus doppelte Lesekosten und 4096 je Kachel. |
| `cloud` | Zugriff auf 64 × 64 Pixel. Pro berührter Kachel mittlere geschätzte Bytes plus ein Sechzehntel der mittleren Lesekosten und 16’384 pro Abruf. |

Die [Kostengewichte](implementation-log.md#r984--automatische-kompression-20122026)
gelten je unkomprimiertem, nicht ausgespartem Rohbyte.
`cloud` modelliert pro Achse mit mehr als einer Kachel im Mittel
1 + 63 / Kachelseite berührte Kacheln. Bei nur einer Kachel gilt 1.
Das Modell ignoriert den konkreten Range-Cache und die Netzlatenz.
Kostenzahlen sind nur innerhalb derselben Analyse vergleichbar.
Die Profile sind Schätzungen. Bei bekannten Lasten lohnt es sich,
die Auswahl gegen eigene Messungen zu prüfen.

### ZSTD-Stufen

Der Konstruktor mit acht Argumenten verwendet bei ZSTD weiterhin Stufe 3. Das neunte Argument `zstdLevel` wählt beim Schreiben
von TIFF, BigTIFF und COG die Suchstrategie für alle Tiles und Overviews.

```java
var fast = new RasterWriter.Options(RasterWriter.Container.AUTO, false,
        TiffCompression.ZSTD, 3, 256, 256, RasterWriter.Overview.NEAREST, false, 1);
RasterOperations.mosaic(List.of(Path.of("west.tif"), Path.of("ost.tif")),
        Path.of("schnell-api.tif"), fast);
```

Hier steht die erste `3` für den Gleitkomma-Predictor und die letzte
`1` für die schnelle ZSTD-Suche. Stufe 2 überspringt bei erfolgloser
Suche weniger Positionen und verwendet eine grössere Hashtabelle.
Beide Stufen wählen je Block zwischen einer allgemeinen Suche und
einer Suche nach langen Nullfolgen, wie sie etwa nach Predictor 3
vorkommen. Wiederholte Bytefolgen in benachbarten Zeilen helfen bei
der Wahl der Suchdistanz. Die allgemeine Suche prüft auch den zuletzt
erfolgreichen Abstand. Für kleine, unregelmässige Differenzen
können die Stufen die Bytes direkt mit Huffman kodieren. Die Wahl
unter vier festen Tabellen berücksichtigt die geschätzte Bitzahl und
die Kosten der Tabellenbeschreibung. Eine passende Tabelle kann
innerhalb desselben Frames wiederverwendet werden.
Die Dateigrösse hängt vom Datenmuster ab. Stufe 2 garantiert keine
kleinere Datei als Stufe 1.

Beide Stufen schreiben pro Tile einen verlustfreien Frame mit 64 KiB
Fenster ohne optionale Frame-Prüfsumme. Sie verwenden pro gleichzeitigem
Encoder bis zu 112 bzw. 128 KiB für Suchdaten, Literale und Sequenzen zusätzlich
zu den Tile-Puffern. Die Puffer gehören dem Schreibaufruf und werden
für nachfolgende Tiles wiederverwendet. Die Datei kann grösser werden
als mit Stufe 3. Die Nummern bezeichnen Strategien von Raster Java.
Gleiche Stufen in GDAL können andere Ergebnisse bei Grösse und Zeit liefern.

Stufe 3 schreibt je Tile einen Frame mit 256 KiB Fenster und
XXH64-Inhaltsprüfsumme (untere 32 Bit). Sie sucht auch in vorherigen
Blöcken desselben Frames nach Wiederholungen. Je Block von höchstens
128 KiB kann sie Huffman- und FSE-Tabellen aus den Daten bilden oder
bereits übertragene Tabellen wiederverwenden. Für Suchdaten, Literale
und Sequenzen benötigt jeder aktive Encoder zusätzlich zu den
Tile-Puffern höchstens 896 KiB, dazu kommen die kleinen Codetabellen.
Der Speicher wird über die Tiles hinweg wiederverwendet.

ZSTD erlaubt nur 1, 2 und 3. Bei anderen Kompressionsarten verlangt der
neunte Parameter 0. Ungültige Kombinationen lösen bereits beim Erzeugen
von `Options` eine `IllegalArgumentException` aus. Bestehende
Konstruktoraufrufe bleiben gültig. Java-Record-Patterns für `Options`
benötigen alle zehn Komponenten einschliesslich `zstdLevel` und `jpegQuality`.
Exhaustive Switch-Ausdrücke über `TiffCompression` um `JPEG` ergänzen.

## Sampling, Clip und Grid-Alignment

`RasterGrid` verwendet äussere Pixelecken und eine negative Y-Schrittweite.
X umfasst `[west, east)`, Y umfasst `(south, north]`. An einer inneren
Kante gehört die Koordinate zum östlichen bzw. südlichen Pixel. Die
Pixelzentren müssen von beiden Kanten unterscheidbar sein. Bei mehreren
Pixeln pro Achse verlangt das Grid mindestens zwei darstellbare Schritte
der Gleitkommazahl (ULPs) am gröberen Achsenende. Bei genau zwei ULPs
muss der Ursprung auf diesem Zahlenraster liegen. Pixel-Clip bleibt bei
darstellbaren Aussenecken auch ohne darstellbare Zentren möglich.

`RasterOperations.sample` liefert den Rohwert der enthaltenden Zelle als
`OptionalDouble`. Ausserhalb des Rasters, bei NoData, NaN oder
Unendlichkeit ist das Resultat leer. Mit einem LAS-WKT prüft die Methode
zusätzlich die CRS-Kompatibilität.

Verwende dafür die Überladung
`RasterOperations.sample(dem, 0, x, y, catalog, lasWkt)`.

`clip` und `align` erzeugen lesbare Sichten. Auch bei einer Kette wie
im [Java-Beispiel](#beispieldaten-erzeugen) berechnen sie nur angeforderte Windows.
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
übereinstimmen. Für Alignment und Sampling mit WKT gilt dieselbe Höhenprüfung.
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
braucht der Aufruf einen darstellbaren Sentinel, sofern keine
vorhandene Maske das gesamte Pixel sperrt. Eine Kollision eines
gültigen Ergebnisses mit diesem Sentinel führt zum Fehler. RGB/RGBA
unterstützen Clip und Nearest.

## Rasterrechner

`RasterOperations.calc` verbindet Reader und berechnete Sichten auf dem
gleichen Pixelgitter. Mit den Imports aus `HeightRaster` kannst du die
Höhe über Grund ohne Zwischendatei berechnen.

```java
try (var dom = RasterReader.open(Path.of("dom.tif"));
     var dtm = RasterReader.open(Path.of("dtm.tif"))) {
    var height = RasterOperations.calc("max(0, DOM - DTM)", Map.of("DOM", dom, "DTM", dtm));
    height.write(Path.of("ndom.tif"), RasterWriter.Options.DEFAULT);
}
```

- Verwende alle übergebenen Namen. Sie unterscheiden Gross- und
  Kleinschreibung. Verwende für portable Namen ASCII-Buchstaben,
  Unterstriche und ab der zweiten Stelle auch Ziffern. `A` entspricht `A[0]`.
- Die Formel erlaubt Dezimalzahlen mit Punkt und Exponent sowie bis zu
  128 Operanden und Operatoren zusammen und 128 Verschachtelungsstufen.
  Potenz `^` bindet rechts und vor unärem Vorzeichen und `!`. Danach folgen
  `* / %`, `+ -`, die Vergleiche `== != < <= > >=`, `&&` und `||`.
  Null ist falsch, jeder andere gültige Wert wahr. Logik und Vergleiche
  ergeben 0 oder 1.
- Funktionen mit einem Argument sind `abs`, `sqrt`, `log` (natürlich),
  `exp`, `round` (zur geraden Zahl bei Gleichstand), `floor`, `ceil`,
  `sin`, `cos` und `tan` (Bogenmass). `min`, `max` und `pow` nehmen zwei.
- Berechnet werden Rohwerte in Float64. NoData, NaN und unendliche
  Zwischenwerte propagieren als NaN, auch bei Vergleichen und Logik.
  `nodata()` erzeugt NaN. `if(isNoData(A), B, A)` füllt Lücken aus B.
  `if` wertet skalar nur den gewählten Zweig aus. Eine ungültige
  Bedingung ergibt NaN. Lesefehler brechen die Operation ab.
- Abmessungen, Ursprung, Schritte und Pixelkonvention müssen übereinstimmen.
  Für mehrere georeferenzierte Quellen gilt die CRS-Prüfung wie bei
  `align`. Reine Pixelraster ohne CRS lassen sich untereinander kombinieren.
  Richte abweichende Grids vorher mit `align` oder `clip` aus.
- Das erste in der Formel verwendete Raster liefert das horizontale Grid.
  Das neue Band übernimmt keine Bandeigenschaften, Höhenreferenz oder Z-Abbildung.
  Halte sämtliche Reader bis zum Ende offen und unverändert. Jedes parallel
  lesbare Fenster benötigt die Bänder jeder Quelle und ein Ergebnisarray.
  Bei Filtern kommen die unten beschriebenen Arbeitsarrays hinzu.
  Der Writer schützt alle lokalen Eingaben auch bei verketteten Operationen.

## Nachbarschaftsfilter

Die Funktionen sind Teil von `RasterOperations.calc`. Ihr erstes Argument
darf selbst ein Ausdruck sein. Radius und Sigma sind Konstanten in Pixeln.

```java
try (var dem = RasterReader.open(Path.of("heights.tif"))) {
    var smooth = RasterOperations.calc("gaussian(fillNoData(A,2),2,1.0)", Map.of("A", dem));
    var dx = RasterOperations.calc("convolve(A,K)", Map.of("A", smooth),
            Map.of("K", new double[][]{{0.5, 0, -0.5}}));
    RasterWriter.write(Path.of("dx.tif"), dx, RasterWriter.Options.DEFAULT, 4);
}
```

| Formel | Bedeutung |
|---|---|
| `focalMin(A,r)`, `focalMax(A,r)`, `focalRange(A,r)` | Minimum, Maximum und Differenz der Extreme |
| `focalSum(A,r)`, `focalCount(A,r)`, `focalMean(A,r)` | Summe, Anzahl und Mittel der gültigen Werte |
| `focalMedian(A,r)`, `focalStdDev(A,r)` | Median mit Mittel der beiden mittleren Werte bei gerader Anzahl und Standardabweichung der Grundgesamtheit |
| `erode(A,r)`, `dilate(A,r)` | Grauwert-Erosion und -Dilatation über Minimum und Maximum |
| `gaussian(A,r,sigma)` | Gaussgewicht exp(−d² / (2 σ²)), normiert über die vorhandenen gültigen Nachbarn, σ positiv und endlich |
| `convolve(A,K)` | Faltung mit dem um beide Achsen gespiegelten Kern, ohne Normierung |
| `fillNoData(A,r)` | Ein Durchgang, nur ungültige Zentren, Kreis mit d ≤ r, Gewichte 1/d² |

Fenster sind mit Ausnahme der Lückenfüllung und eigener Kerne quadratisch
mit Seitenlänge 2r+1. Sie enden am Rasterrand und umfassen das Zentrum.
Gesperrte Zellen, NoData und nicht endliche Werte tragen nichts bei. Ein
ungültiges Zentrum bleibt auch bei `focalCount` ungültig. Nur
`fillNoData` ersetzt es, wenn ursprüngliche gültige Nachbarn vorhanden
sind. Neu berechnete Werte dienen erst bei einem weiteren expliziten
Filter als Eingabe. Die Entfernungen beziehen sich auf Pixelkoordinaten
auch bei unterschiedlich grossen Schritten der Achsen.

Ein Kern besteht aus einer ungeraden Anzahl gleich langer Zeilen mit
ungerader Spaltenzahl und endlichen Koeffizienten. Die API kopiert ihn
beim Aufbau. In der CLI steht je Kern ein `--kernel K=...` unmittelbar
nach den Quellen, vor den Schreiboptionen. Kommas trennen Werte und
Schrägstriche trennen Zeilen. Alle angegebenen Kerne müssen vorkommen.

Positive ganzzahlige Radien summieren sich entlang jeder Verschachtelung
auf höchstens 256. Für die Faltung zählt die grössere halbe Ausdehnung
ohne Zentrum. Damit benötigt eine Arbeitsfläche von höchstens 256 × 256
Pixeln je Richtung höchstens eine weitere solche Fläche als Rand.
Jeder Worker hält je Quelle ein erweitertes Fenster, temporäre
Float64-Arrays für die aktiven Filter und das Ausgabefenster. Mehr
gleichzeitige Zweige, Bänder, Worker und grössere Radien erhöhen den
Speicherbedarf. Die Kosten pro Pixel wachsen mit der Fensterfläche,
beim Median zusätzlich mit dem Sortieraufwand. Filterzweige werden
fensterweise vor den skalaren Ausdrücken berechnet.

## Mosaik

`RasterOperations.mosaic` schreibt die rechteckige Gesamtausdehnung der
lokalen Eingaben direkt in eine Datei. Mit den [beiden Hälften aus dem
CLI-Beispiel](../README.md#lokale-raster-zu-einem-mosaik-zusammenfügen)
und den Imports von `HeightRaster` genügt folgender Aufruf.

```java
var inputs = List.of(Path.of("west.tif"), Path.of("ost.tif"));
RasterOperations.mosaic(inputs, Path.of("mosaik.tif"), RasterWriter.Options.DEFAULT);
```

Das folgende Beispiel wählt einen eigenen NoData-Wert und bis zu acht
Worker. Die Obergrenze ist die Zahl der verfügbaren Prozessoren. Ohne
Angabe verwendet die Methode bis zu vier, mit `1` arbeitet sie seriell.

```java
RasterOperations.mosaic(inputs, Path.of("parallel.tif"), RasterWriter.Options.DEFAULT,
        OptionalDouble.of(-9999), 8);
```

- Die Auflösung muss je Achse identisch sein, die Ursprünge müssen sich
  um ganze Pixel unterscheiden. Die Ausgabe hat höchstens 2³¹−1 Spalten
  bzw. Zeilen. Der eingebettete Katalog muss das horizontale CRS und
  einen allfällig deklarierten Höhenbezug bestätigen.
  Die sortierten GeoKey-Verzeichnisse und Parameter müssen übereinstimmen,
  ebenso Pixelkonvention, Z-Skalierung und Z-Offset, Datentyp, Farbmodell,
  Alpha-Deklaration und Bandmetadaten. Die Dateikompression darf variieren.
- Pro numerischem Band gewinnt der letzte endliche Rohwert, der in seiner
  Quelle freigegeben und kein NoData ist. Für Lücken gilt der explizite Ersatzwert oder
  die NoData-Angabe der ersten Quelle. Fehlen beide, verwenden Float32
  und Float64 NaN. Eine vorhandene Maske kann vollständig fehlende
  Pixel sperren. Fehlende Ganzzahl-Ersatzwerte für die übrigen Lücken und Kollisionen
  gültiger Ergebnisse mit NoData brechen den Schreibvorgang ab.
- Bei RGB und RGBA gewinnt das letzte vollständige Pixel einschliesslich
  Alpha, auch bei Transparenz. Alle NoData-Angaben müssen dabei unverändert
  übereinstimmen. Es findet keine Farbmischung statt.

Halte die Dateien bis zur Rückkehr unverändert. Die Methode verwendet
Reader für nachfolgende Kacheln wieder und schliesst sie vor der
Veröffentlichung. Gleichzeitig sind höchstens so viele Originaldateien
offen wie Worker. Jeder Worker liest die überlappenden Quellfenster
nacheinander und komprimiert eine Ausgabekachel. Die Schreibreihenfolge
ist fest. Deckt genau eine Quelle die Kachel vollständig ab, verwendet
die Methode das gelesene Fenster direkt. Für die
[Ausgabepuffer](#tiff-bigtiff-und-cog-schreiben) gelten dieselben
Grenzen wie beim Export eines einzelnen Rasters.

Die Liste der Eingaben und ihre Lage bleiben im Speicher. Für seitlich
benachbarte Kacheln teilen sich alle Worker pro Mosaik bis zu 17 Puffer
à 64 KiB. Darin bleiben bereits geprüfte, entpackte Quellblöcke verfügbar.
Grössere komprimierte Blöcke werden abschnittsweise dekodiert. Pro Worker
müssen Reader, Kacheln, gegebenenfalls Belegungsbits, Codec-Puffer und bei
COG die Berechnung einer Overview-Kachel in den Speicher passen. Die
Dateigrösse darf den RAM übersteigen. Für die Ausgabe und temporäre
Overview-Dateien muss genügend Platz im Zielverzeichnis vorhanden sein.

### Virtuelle Mosaike

`RasterMosaic.open(inputs)` prüft eine Liste lokaler Pfade in aufsteigender
Priorität. Für eigene Lückenwerte gibt es `open(inputs, outputNoData)`.
Es gelten die Regeln des physischen Mosaiks. Erst beim Lesen eines Fensters
müssen sich dortige Lücken und gültige Werte darstellen lassen.

```java
try (var mosaic = RasterMosaic.open(inputs)) {
    mosaic.writeIndex(Path.of("gebiet.ridx"), false);
}
try (var mosaic = RasterMosaic.open(Path.of("gebiet.ridx"))) {
    var cut = RasterOperations.clip(mosaic, new RasterGrid.Window(0, 0, 16, 16));
    RasterWriter.write(Path.of("ausschnitt.tif"), cut, RasterWriter.Options.DEFAULT, 4);
}
```

Das Öffnen des Index liest Metadaten, relative Pfade, Fensterausdehnungen
und die räumliche Reihenfolge. Die Elternknoten des gepackten R-Baums
entstehen daraus im Speicher. Index und Dateiliste benötigen Speicher
pro Quelle. Parallele Aufrufe lesen je eine Datei zur Zeit. Der Pool
behält höchstens einen unbenutzten Reader je verfügbarem Prozessor.
Schliesse das Mosaik nach allen Zugriffen, auch über abgeleitete Sichten.
Das Schliessen einer berechneten Sicht schliesst keine ihrer Quellen.

Verwende nur vertrauenswürdige lokale Indizes. Verweise auf Dateien und Verzeichnisse werden beim Erstellen über reale Pfade aufgelöst. Die Pfade können auch
ausserhalb des Indexverzeichnisses liegen. Grösse und Änderungszeit
werden bei jedem Zugriff auf die jeweilige Quelle geprüft. Ein Austausch
mit identischer Grösse und Zeit kann unbemerkt bleiben. Halte alle
Dateien stabil und erstelle den Index nach Änderungen neu. Das Format
RIDX Version 2 speichert auch das Vorhandensein einer Maske. Erzeuge
Indizes der Version 1 neu. Version 2 verwendet pro Pfad und Textfeld höchstens 65’535 Bytes
Modified UTF-8. Schreibfehler lassen das Ziel unverändert.

`RasterSource` erlaubt jetzt auch `RasterMosaic`. Ergänze erschöpfende
Typ-Switches entsprechend. Die beiden `sample`-Methoden akzeptieren
`RasterSource` und benötigen beim Wechsel vom alten JAR eine Neukompilierung.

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

### WKT und eigenen Katalog vorbereiten

`crs` und `compare-crs` nehmen optional `--catalog <file>` entgegen.
Die zusätzliche UTF-8-TSV-Datei verwendet je Zeile EPSG-Code, CRS-Typ
(`PROJECTED`, `GEOGRAPHIC` oder `VERTICAL`), Einheit, kommaseparierte
Achsrichtungen, Name und mindestens eine vollständige WKT-Definition.
Zeilen mit `#` sind Kommentare. Jeder zusätzliche Code muss eindeutig
sein. Der eingebettete Katalog enthält Daten aus dem EPSG Geodetic
Parameter Dataset (Eigentümer IOGP), Version 12.029. [EPSG-Nutzungsbedingungen](https://epsg.org/terms-of-use.html)

Für die [CRS-Beispiele](../README.md#koordinatenreferenzsysteme-prüfen)
kannst du eigene Dateien verwenden oder mit dem GDAL-Werkzeug
`gdalsrsinfo` zwei Beispieldateien im Verzeichnis der Distribution erzeugen.
Die folgenden Shell-Befehle schreiben das horizontale CRS von LV95 nach
`lv95.wkt` und ergänzen den Katalog um WGS 84 / UTM Zone 32N in
`zusatz.tsv`. Raster Java selbst benötigt kein GDAL.

```sh
gdalsrsinfo -o wkt2 EPSG:2056 > lv95.wkt
wkt=$(gdalsrsinfo --single-line -o wkt2 EPSG:32632)
printf '32632\tPROJECTED\tmetre\teast,north\tWGS 84 / UTM zone 32N\t%s\n' "$wkt" > zusatz.tsv
```

## Migration auf die Bibliotheks-API

Kompiliere Java-Aufrufer nach dem Wechsel auf diesen Snapshot neu.

- `CrsCatalog` und `GeoKeys` stammen aus `ch.so.agi.crs`.
  `CrsCatalog.Identity` ersetzt `WktIdentity`. Die Methoden `horizontal()`
  und `vertical()` liefern optionale Definitionen mit `epsg()`, `unit()`
  und `axes()`. `wkt()` liefert bei WKT-Eingaben den Originaltext als
  `Optional<String>`. Dieselbe Identifikation ist mit GeoKeys möglich.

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
Reprojektion, Rotation, weitere JPEG-Varianten und Paletten braucht es das bestehende Backend.
