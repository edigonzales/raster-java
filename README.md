# Raster Java

**Status** — R0 auf macOS ARM64 abgenommen.

Schlanke Java-Bibliothek für numerische Georaster. R0 liest lokale Classic
TIFFs und GeoTIFFs mit einem IEEE-Float32-Band, Strips oder Tiles und beiden
Byte-Reihenfolgen. Unterstützt werden unkomprimierte Blöcke und DEFLATE
(Kennungen 8 und 32946) mit Predictor 1. Die Bibliothek nutzt ausschliesslich
das JDK. Kleine Ausschnitte greifen nur auf überlappende Blöcke zu.

Für GeoTIFF unterstützt R0 nordorientierte PixelIsArea-Raster mit PixelScale
und Tiepoint. Die Metadaten enthalten die äusseren Rastergrenzen, die
Rasterauflösung mit negativem Y-Schritt, skalare SHORT-GeoKeys und, falls
vorhanden, einen expliziten horizontalen EPSG-Code. TIFFs ohne
Georeferenzierung bleiben als Pixelraster lesbar. BigTIFF, andere Sample-Typen
und Codecs, PixelIsPoint, affine Matrizen, Remote-I/O, Overviews, Reprojektion
und Writer gehören zu späteren Etappen. Der Reader unterstützt die
Standardorientierung und die Standard-Bitreihenfolge.

## Bibliothek

Bibliothek und JVM-CLI benötigen Java 21 oder neuer. Das JAR entsteht unter
`build/libs/raster-java.jar`.

```java
import ch.so.agi.raster.RasterReader;
import java.nio.file.Path;

try (var raster = RasterReader.open(Path.of("input.tif"))) {
    var metadata = raster.metadata();
    float[] values = raster.readFloat(100, 200, 32, 16);
}
```

Ein Window beginnt bei der nullbasierten Spalte und Zeile oben links. Die
Werte liegen zeilenweise vor, mit nach unten zunehmender Zeile. Breite und
Höhe sind positiv und das Window muss vollständig im Raster liegen.
Das Ergebnisarray braucht vier Bytes pro Sample und muss in den Heap passen.
`readFloat` liefert gespeicherte Samples einschliesslich NoData-Sentinels und
NaN. `metadata().noData()` unterscheidet einen fehlenden Wert von explizitem
NaN. Der Reader hält einen Dateikanal offen und ist für jeweils einen Thread
vorgesehen. Die unveränderlichen Metadaten bleiben nach `close()` verfügbar.
Blocktabellen werden beim Öffnen strukturell geprüft. Vor der
Window-Allokation prüft der Reader die Positionen und ByteCounts der
betroffenen Blöcke. Jeder betroffene DEFLATE-Block wird bis zu seinem
Streamende geprüft. Bei einem TIFF mit einem einzigen komprimierten Block
umfasst das den ganzen Rasterinhalt.

## CLI und Build

Setze `JAVA_HOME` für den Build auf GraalVM 25 und stelle den plattformspezifischen
C-Compiler und die Linker-Voraussetzungen von Native Image bereit. Auf macOS
sind dies die Xcode Command Line Tools.

```sh
./gradlew clean check
./gradlew installDist
./gradlew nativeCompile
./gradlew nativeTest

build/install/raster/bin/raster info input.tif
build/install/raster/bin/raster sample input.tif --col 100 --row 200
build/native/nativeCompile/raster stats input.tif --window 100,200,32,16
```

`stats` gibt die Anzahl der Samples und NaNs sowie Minimum, Maximum und
arithmetisches Mittel aus. NaNs gehen nur in ihre Anzahl ein. Numerische
NoData-Sentinels und Unendlichkeiten werden wie andere gespeicherte Werte
behandelt. Wenn alle Samples NaN sind, sind auch Minimum, Maximum und Mittel
NaN. Bei Fehlern gibt die CLI eine Meldung auf stderr aus und endet mit
Exit-Code 1.

## Referenzabnahme

Setze `JAVA21` auf den Pfad zu `bin/java` eines JDK 21. Für die
Referenzprüfung muss Python 3 die GDAL-Python-Bindings samt PROJ-Daten finden.
Das Skript erzeugt die TIFFs mit GDAL, vergleicht die Fenster des JARs
bitgenau mit GDAL und prüft beide gebauten CLIs gegen die Referenz.

```sh
python3 src/test/reference/verify.py \
  --java21 "$JAVA21" --jar build/libs/raster-java.jar \
  --cli build/install/raster/bin/raster --cli build/native/nativeCompile/raster
```

macOS ARM64 ist die Pflichtplattform für die R0-Native-Abnahme. Die
GitHub-Actions-CI führt die Prüfungen zusätzlich auf Linux x86_64 aus.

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
