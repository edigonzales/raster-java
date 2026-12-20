# Raster Java

Mit Raster Java liest, verarbeitest und schreibst du numerische Georaster
als TIFF, GeoTIFF, BigTIFF und Cloud Optimized GeoTIFF (COG). Über die
[Java-API](#java-bibliothek) und die [Kommandozeile](#kommandozeile)
kannst du Werte abfragen, Formeln auswerten, Raster zuschneiden, auf ein gemeinsames
Pixelraster ausrichten und lokale Kacheln zu einem Mosaik zusammenfügen.
Die übrigen Rasterbefehle lesen lokale Dateien und HTTP(S)-URLs.

Georeferenzierte Raster müssen nordorientiert sein. Rotation, Scherung
und Reprojektion werden nicht unterstützt. TIFFs ohne
Georeferenzierung lassen sich mit Pixelkoordinaten bearbeiten.

## Voraussetzungen und Build

Für Bibliothek und CLI brauchst du **Java 21 oder neuer**. Du kannst die
[fertige Binärdistribution](docs/entwicklung.md#fertige-binärdistribution)
als `bindist`-ZIP mit allen Java-Abhängigkeiten herunterladen. Zum Bauen aus
dem Quellcode verwendest du JDK 25 und den mitgelieferten Gradle Wrapper.

| Befehl | Ergebnis |
|---|---|
| `./gradlew build` | Baut und testet das Projekt. Das Bibliotheks-JAR liegt unter `build/libs/raster-java-0.1.0-SNAPSHOT.jar`. |
| `./gradlew distZip` | Baut gezielt die Binärdistribution `build/distributions/raster-0.1.0-SNAPSHOT.zip`. |

Entpacke das ZIP und wechsle in den Ordner `raster-0.1.0-SNAPSHOT`.
Mit `./bin/raster --help` siehst du alle Befehle. Unter Windows verwendest
du `.\bin\raster.bat` anstelle von `./bin/raster`.

## Java-Bibliothek

Binde `ch.so.agi:raster-java:0.1.0-SNAPSHOT` aus dem
[SOGEO-Snapshot-Repository](https://jars.sogeo.services/snapshots) ein.
Ab R9.9 ist `crs-java` die einzige Laufzeitabhängigkeit und wird
transitiv geladen. Raster Java liest und schreibt ZSTD direkt mit
JDK-APIs. Importiere
`GeoKeys` und `CrsCatalog` aus `ch.so.agi.crs` und kompiliere bestehende
Aufrufer neu. Für lokale Builds vor dem Upload siehe
[Entwicklung](docs/entwicklung.md#abhängigkeiten-und-sogeo-mirror).
Mit dem [Java-Beispiel für ein Höhenmodell](docs/bibliothek.md#beispieldaten-erzeugen)
kannst du die Dateien `heights.tif` und `maxima.tif` für die folgenden
Beispiele selbst erzeugen.

Dieses Programm liest aus Band 0 ein 2 × 2 Pixel grosses Fenster ab
Spalte 2, Zeile 2. Der erste Rohwert im Fenster ist `606.25`.

```java
import ch.so.agi.raster.RasterReader;
import java.io.IOException;
import java.nio.file.Path;

public class ReadWindow {
    public static void main(String[] args) throws IOException {
        try (var raster = RasterReader.open(Path.of("heights.tif"))) {
            var window = raster.readBand(0, 2, 2, 2, 2);
            System.out.println(window.value(0));
        }
    }
}
```

Du kannst den Code auch als `ReadWindow.java` in der entpackten Distribution
speichern und dort mit einem JDK über `java -cp "lib/*" ReadWindow.java` starten.

## Kommandozeile

Die Beispiele laufen im Verzeichnis der entpackten Distribution. Verwende die
[Beispieldaten](docs/bibliothek.md#beispieldaten-erzeugen) oder ersetze
Dateinamen und Koordinaten durch eigene. Spalten und Zeilen beginnen oben
links bei 0. Bei Fehlern schreibt die CLI eine Meldung auf stderr und endet
mit Exit-Code 1.

### Raster und Auflösungen untersuchen

`info` zeigt unter anderem Grösse, Bänder, Datentyp, Koordinatensystem,
NoData und die verfügbaren reduzierten Auflösungen (Overviews).

```sh
./bin/raster info heights.tif
./bin/raster info heights.tif --overview 0
```

Das Höhenmodell hat 70 × 38 Pixel und zwei Bänder. Die erste Overview
hat 35 × 19 Pixel. Bei `info`, `sample` und `stats` wählt `--overview` die
Auflösung. Pixelkoordinaten beziehen sich auf die gewählte Stufe.

Als Rastereingabe kannst du auch eine URL verwenden. Der Server muss
Byte-Range-Anfragen direkt mit HTTP 206 beantworten, wie bei dieser
swissALTI3D-Kachel von swisstopo.

```sh
./bin/raster info https://data.geo.admin.ch/ch.swisstopo.swissalti3d/swissalti3d_2025_2607-1228/swissalti3d_2025_2607-1228_0.5_2056_5728.tif
```

### Einzelne Werte abfragen

`sample` liest den Bandwert (bei JPEG den dekodierten Farbwert) an einer Pixelposition, einschliesslich
eines allfälligen NoData-Werts.

```sh
./bin/raster sample heights.tif --col 2 --row 2 --band 0
```

| Parameter | Bedeutung | Standard |
|---|---|---|
| `--col` | Spalte von links | erforderlich |
| `--row` | Zeile von oben | erforderlich |
| `--band` | Bandindex ab 0 | `0` |
| `--overview` | Index der reduzierten Auflösung ab 0 | Originalauflösung |

`sample-world` erwartet mit `--xy` die Koordinaten `x,y` im
Koordinatensystem des Rasters. Die folgenden LV95-Koordinaten liegen
im Zentrum desselben Pixels. Beide Abfragen liefern `606.25`.

```sh
./bin/raster sample-world heights.tif --xy 2600002.5,1199997.5
```

Optional wählst du mit `--band` ein anderes Band oder prüfst mit
`--wkt lv95.wkt` das [Koordinatensystem](#koordinatenreferenzsysteme-prüfen)
der Abfrage. Ausserhalb des Rasters und bei NoData, NaN oder unendlichen
Werten gibt `sample-world` `invalid` aus.

### Statistik für ein Fenster berechnen

`stats` benötigt `--window Spalte,Zeile,Breite,Höhe`. Das Fenster muss
vollständig im Raster liegen. `--band` und `--overview` funktionieren wie
bei `sample`.

```sh
./bin/raster stats heights.tif --window 2,2,2,2
```

```text
samples=4
nan=0
min=606.25
max=609.25
mean=607.75
```

`stats` zählt NaN separat. Numerische NoData-Werte wie `-9999` und
Unendlichkeiten gehen in die Statistik ein.

### Masken und leere Blöcke

`info` meldet mit `hasMask` eine interne 1-Bit-Maske. `stats` wertet
standardmässig Rohwerte aus. `--valid-only` schliesst gesperrte Pixel und
ungültige Bandwerte einschliesslich NoData aus.

```sh
./bin/raster translate heights.tif masked.tif --mask validity.tif --sparse
./bin/raster stats masked.tif --window 0,0,16,16 --valid-only
```

`--mask` verknüpft die vorhandene Maske mit einem deckungsgleichen
UInt8-Band auf dem Ausgaberaster. Nur gültige Werte ungleich null
geben ein Pixel frei. Die Rohwerte bleiben erhalten. `--sparse`
spart vollständig mit NoData oder bei fehlendem NoData mit null
belegte Datenkacheln aus. Einige TIFF-Reader verstehen diese
GDAL-Erweiterung nicht. [Details zur Java-API](docs/bibliothek.md#masken-und-sparse-tiff).

### Koordinatenreferenzsysteme prüfen

`crs` zeigt Name, Typ, Einheit und Achsen eines EPSG-Codes.
`compare-crs` vergleicht das Raster mit einer WKT-Datei. Für die beiden
letzten Aufrufe benötigst du die [WKT- und Katalogdateien](docs/bibliothek.md#wkt-und-eigenen-katalog-vorbereiten).

```sh
./bin/raster crs EPSG:2056
./bin/raster crs EPSG:32632 --catalog zusatz.tsv
./bin/raster compare-crs heights.tif --wkt lv95.wkt
```

Beide Befehle akzeptieren mit `--catalog` einen zusätzlichen TSV-Katalog.
Der Vergleich meldet für Lage und Höhe getrennt `MATCH`, `DIFFERENT`
oder `UNKNOWN`. Das Beispiel ergibt `horizontal=MATCH` und `vertical=UNKNOWN`,
weil `lv95.wkt` keinen Höhenbezug enthält.

### Dateiformat und Kompression wählen

`translate` schreibt die Eingabe mit den gewählten
[Schreiboptionen](#gemeinsame-schreiboptionen) in eine lokale Datei.
Die Beispiele erzeugen ein Classic TIFF, ein BigTIFF und ein COG mit
ZSTD-Kompression und gemittelten Overviews.

```sh
./bin/raster translate heights.tif classic.tif --format classic
./bin/raster translate heights.tif big.tif --format bigtiff --compression lzw
./bin/raster translate heights.tif cog.tif --cog --compression zstd --predictor 3 --tile 32,32 --overview average
```

### Orthofotos mit JPEG komprimieren

Für ein RGB-Orthofoto mit drei UInt8-Bändern ohne NoData und ohne
Alphakanal kannst du ein JPEG-komprimiertes COG schreiben.

```sh
./bin/raster translate ortho.tif ortho-cog.tif --cog --compression jpeg --jpeg-quality 85 --threads 4
```

Mit `--threads 4` liest und komprimiert `translate` bis zu vier Tiles
gleichzeitig. Die Anzahl ist auf die verfügbaren Prozessoren begrenzt.
Ohne diese Option arbeitet `translate` seriell. Jeder zusätzliche Worker
braucht eigene Puffer. JPEG-COGs benötigen im Zielverzeichnis Platz für
unkomprimierte Übersichtsbilder.

Der Writer speichert die Helligkeit in voller Auflösung und die beiden
Farbkomponenten je 2×2-Pixel-Gruppe (YCbCr 4:2:0). **JPEG ist auch bei
Qualität 100 verlustbehaftet.** Beim Lesen erhältst du RGB-Werte. Jeder
erneute JPEG-Export kann sie verändern. Für Messwerte und Klassifikationen
bleiben die verlustfreien Verfahren geeignet.
[Formatgrenzen und Java-Beispiel](docs/bibliothek.md#jpeg-für-orthofotos)

### Raster zuschneiden

`clip` übernimmt alle Bänder. Beide Aufrufe schneiden denselben Ausschnitt
von 66 × 34 Pixeln aus. Wähle entweder ein Pixelfenster mit `--window`
oder ein Rechteck im Koordinatensystem des Rasters mit
`--bounds West,Süd,Ost,Nord`.

```sh
./bin/raster clip heights.tif pixel.tif --window 2,2,66,34
./bin/raster clip heights.tif ausschnitt.tif --bounds 2600002,1199964,2600068,1199998
```

### Raster an einer Referenzdatei ausrichten

`align` übernimmt Auflösung und Ausdehnung der zweiten Datei. Im Beispiel
stammen die Werte aus `heights.tif` und das 2-m-Grid aus `maxima.tif`.
Die horizontalen Koordinatensysteme müssen übereinstimmen. Haben beide
Raster einen Höhenbezug, muss auch dieser übereinstimmen.

```sh
./bin/raster align heights.tif maxima.tif aligned.tif max --nodata -9999 --compression deflate
```

| Methode | Wert pro Zielpixel |
|---|---|
| `nearest` | Wert des Quellpixels am Zielzentrum. Auch für RGB und RGBA. |
| `bilinear` | Gewichteter Wert aus gültigen Nachbarpixeln als Float64. |
| `max` | Grösster gültiger Wert im Zielpixel. Pro Achse müssen ganze Quellpixel ins Zielpixel passen. Beide Ursprünge müssen auf dem Zielgrid liegen. |

Mit `--nodata` legst du den Ersatzwert für ungültige Pixel fest. Die Option
steht vor den Schreiboptionen. Ohne sie übernimmt `align` die NoData-Angabe
der Quelle. Fehlt sie, verwendet es bei Gleitkommawerten NaN. Bei Ganzzahlrastern
kann eine interne Maske vollständig fehlende Pixel markieren. Übrige
Lücken benötigen einen darstellbaren NoData-Wert.

### Lokale Raster zu einem Mosaik zusammenfügen

Bei `mosaic` steht die Zieldatei zuerst. Dieses Beispiel teilt das
Höhenmodell in zwei Hälften und setzt es als ZSTD-COG wieder zusammen.

```sh
./bin/raster clip heights.tif west.tif --window 0,0,35,38
./bin/raster clip heights.tif ost.tif --window 35,0,35,38
./bin/raster mosaic gesamt.tif west.tif ost.tif --cog --compression zstd --predictor 3 --nodata -9999 --threads 4
./bin/raster mosaic schnell.tif west.tif ost.tif --cog --compression zstd --zstd-level 1 --predictor 3 --nodata -9999 --threads 4
```

Alle Eingaben müssen auf demselben Pixelgitter liegen und in GeoKeys,
Datentyp und Bandmetadaten übereinstimmen. Bei Überlappung gewinnt pro
numerischem Band der letzte gültige Wert. Für Lücken gilt `--nodata`,
sonst der Wert der ersten Datei oder bei Gleitkommazahlen ersatzweise NaN.
Bei Ganzzahlen brauchen Lücken einen NoData-Wert, ausser wenn eine
vorhandene Maske das gesamte Pixel sperrt.

`--threads 1` arbeitet seriell. Standard sind bis zu vier verfügbare
Prozessoren. Du kannst auch mehr anfordern. Der Speicherbedarf hängt von
Kachelgrösse, Bandzahl, parallelen Aufgaben und Anzahl der Dateien ab.
Die [Java-API](docs/bibliothek.md#mosaik) beschreibt Grenzen und Farbwerte.

### Virtuelles Mosaik

```sh
./bin/raster index ./swissalti3d schweiz.ridx
./bin/raster info schweiz.ridx
./bin/raster sample-world schweiz.ridx --xy 2607500,1228500
./bin/raster clip schweiz.ridx solothurn.tif --bounds 2606000,1227000,2610000,1231000
```

`index` erfasst lokale `.tif` und `.tiff` rekursiv in lexikografischer
Pfadreihenfolge. Aktualisiere den Index nach Änderungen mit `--replace`.
Der [Index](docs/bibliothek.md#virtuelle-mosaike) verweist auf die
Quelldateien und enthält keine Pixel. Öffne nur vertrauenswürdige Indizes.
Verwende sie wie ein Raster für Abfragen, Statistik, Clip, Alignment,
Formeln und Export in Originalauflösung.

### Optionales Speicherprofil für die JVM

Für wiederholte Mosaike in derselben HotSpot-JVM kannst du Serial GC
und zwei Compiler-Threads ausprobieren. Beim
[swissALTI3D-Vergleich](docs/implementation-log.md#r92--paralleler-export-und-speicher-20122026)
sank damit der Spitzenverbrauch des Prozesses. Der erste Aufruf dauerte
länger. Übergib die Optionen beim Start deiner Java-Anwendung oder für
einen einzelnen Lauf der JVM-CLI über `JAVA_OPTS`. Das Beispiel setzt
passende lokale swissALTI3D-Kacheln voraus.

```sh
JAVA_OPTS="-Xmx32m -XX:CICompilerCount=2 -XX:+UseSerialGC" \
  ./bin/raster mosaic gesamt.tif swiss*.tif --compression zstd --predictor 3 --zstd-level 1 --threads 8 --tile 256,256
```

Die 32 MiB begrenzen nur den Java-Heap. Grössere Tiles, mehr Bänder
oder andere Codecs können mehr Heap oder weniger Worker erfordern.
Die Standardoptionen bleiben unverändert.

### Mit Rasterwerten rechnen

`calc` wertet pro Pixel eine Formel aus. Das erste Beispiel wandelt das
Höhenband der Beispieldatei von Metern in Zentimeter um. Das zweite
berechnet die Höhe über Grund aus einem Oberflächenmodell und einem
Geländemodell auf demselben Grid.

```sh
./bin/raster calc cm.tif 'A[0] * 100' A=heights.tif
./bin/raster calc ndom.tif 'max(0, DOM - DTM)' DOM=dom.tif DTM=dtm.tif --cog --compression zstd
```

Jeder Name steht für eine lokale Datei oder HTTP(S)-URL. Bandnummern
beginnen bei 0. Ohne Index gilt Band 0. Das Ergebnis hat ein Float64-Band
mit NaN für ungültige Werte. Die [Formelsprache](docs/bibliothek.md#rasterrechner)
ist in Java und CLI identisch.

Für [Nachbarschaftsfilter](docs/bibliothek.md#nachbarschaftsfilter)
liest `calc` über die Kachelgrenzen hinaus. `--threads` begrenzt die
parallele Ausgabe, standardmässig arbeitet `calc` seriell. Ränder werden
abgeschnitten und ungültige Zentren bleiben erhalten. `fillNoData`
füllt erreichbare Lücken in einem Durchgang.

```sh
./bin/raster calc smooth.tif 'focalMean(fillNoData(A,2),1)' A=heights.tif --threads 4
./bin/raster calc dx.tif 'convolve(A,K)' A=heights.tif --kernel K=0.5,0,-0.5
```

### Verlustfreie Kompression automatisch wählen

```sh
./bin/raster compression heights.tif --cog
./bin/raster translate heights.tif auto.tif --compression auto --cog
./bin/raster compression heights.tif --profile size
./bin/raster translate heights.tif cloud.tif --profile cloud --cog
```

`compression` zeigt die [Rangliste](docs/bibliothek.md#automatische-kompression).
`--compression auto` übernimmt die erste Wahl einschliesslich Predictor
und Kachelgrösse. Das funktioniert auch bei berechneten Ausgaben und
Mosaiken. Die Stichprobe kostet zusätzliche Lese- und Kodierzeit.
Mit `--profile fast|size|balanced|read|cloud` aktivierst du die
Automatik und wählst das Ziel. Ohne Profil verwendet `--compression auto`
die ausgewogene Bewertung. Ohne beide Optionen bleibt DEFLATE der
Standard. JPEG ist immer explizit.

### Gemeinsame Schreiboptionen

Diese Optionen gelten für `translate`, `clip`, `align`, `calc` und `mosaic`.

| Option | Werte und Bedeutung | Standard |
|---|---|---|
| `--mask` | Deckungsgleiches UInt8-Raster zur weiteren Einschränkung der Gültigkeit | keine zusätzliche Maske |
| `--sparse` | Implizite Leerblöcke im GDAL-Format erlauben | aus |
| `--format` | `auto`, `classic` oder `bigtiff` | `auto` |
| `--compression` | `auto`, `none`, `deflate`, `lzw`, `zstd` oder `jpeg` | `deflate` |
| `--profile` | Automatische Auswahl für schnelles Schreiben, kleine Dateien, ausgewogene Kosten, Lesen oder Fensterzugriff. Kombinierbar mit `--compression auto`. | aus |
| `--jpeg-quality` | Nur mit `--compression jpeg`. Qualität von 1 bis 100. JPEG erfordert Predictor 1 und RGB, daher für `calc` ausgeschlossen. | `85` |
| `--zstd-level` | Nur mit `--compression zstd`. `1` für schnelle Suche, `2` für dichtere Suche, `3` für blockübergreifende Suche mit Prüfsumme. | `3` |
| `--predictor` | `1` ohne Vorhersage, `2` für komprimierte Ganzzahlen, `3` für komprimierte Gleitkommawerte | `1` |
| `--tile` | `Breite,Höhe` in Pixeln, jeweils positive Vielfache von 16 | `256,256` |
| `--cog` | COG mit internen Overviews nach Bedarf. Erfordert ein GeoTIFF-Grid mit Modell-GeoKey und quadratische Tiles bis 1024 × 1024 Pixel. | aus |
| `--overview` | Nur mit `--cog`. `nearest` übernimmt den Wert links oben, `average` mittelt gültige Werte. Für RGB und RGBA nur `nearest`. | `nearest` |
| `--replace` | Vorhandene Zieldatei überschreiben | aus |

Alle drei ZSTD-Stufen sind verlustfrei. Die schnellen Stufen 1 und 2
können grössere Dateien erzeugen und lassen die optionale Frame-Prüfsumme
weg. Die Stufen sind [Profile von Raster Java](docs/bibliothek.md#zstd-stufen).

## Weiterführende Dokumentation

- [Java-API, Beispieldaten und Formatgrenzen](docs/bibliothek.md) · [Migration](docs/bibliothek.md#migration-auf-die-bibliotheks-api)
- [Entwicklung, Native Image und Abnahme](docs/entwicklung.md) · [Snapshot-Publikation](docs/entwicklung.md#snapshot-publikation)
- [Etappenplan](docs/roadmap.md) · [Etappenprotokoll](docs/implementation-log.md) · [Repository-Anweisungen](AGENTS.md)
