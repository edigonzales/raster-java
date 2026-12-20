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

## Handbuch

Das englische [Handbuch](https://edigonzales.github.io/raster-java/raster/main/) führt vom [Einstieg](docs/getting-started.adoc)
über die [Kommandoreferenz](https://edigonzales.github.io/raster-java/raster/main/#command-reference) zu den [bebilderten Rezepten](docs/recipes/index.adoc).
Erzeuge ein [Höhenmodell mit Zählband](docs/recipes/writing/height.adoc) oder
untersuche [Nachbarschaften in Solothurn](docs/recipes/operations/local.adoc)
mit einem lokalen swissALTI3D-Ausschnitt (©swisstopo). Das Beispiel zum
[virtuellen Mosaik](docs/recipes/operations/join.adoc#recipe-index) liest direkt über eine Kachelgrenze.

```sh
./gradlew docImages
```

Der [Generator](examples/DocImages.java) führt die Beispiele aus und erzeugt
alle PNGs unter `docs/images/` aus [lokalen Daten](examples/fixtures/README.md).
Verwende für bytegleiche Bilder dasselbe JDK und dieselben Systemschriften.

Setze für die lokale Vorschau mit Thoth Biblios `BIBLIOS_JAR` auf das ausführbare
`thoth-biblios-…-all.jar`. Die lokale Konfiguration verwendet den ausgecheckten
Branch einschliesslich uncommitteter Änderungen.

```sh
mkdir -p build
sed -e "s|https://github.com/edigonzales/raster-java.git|file://$PWD|" \
    -e "s|: main$|: $(git branch --show-current)|" docs/biblios.yml > build/biblios.local.yml
java -jar "$BIBLIOS_JAR" build --config build/biblios.local.yml --use-local-working-tree --output build/docs-site
```

Öffne `build/docs-site/raster/<branch>/index.html`, auf `main` also
`build/docs-site/raster/main/index.html`.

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

## CI und Snapshots

Die [CI](.github/workflows/ci.yml) prüft JVM und Native Image.
Die [Snapshot-Publikation](docs/entwicklung.md#snapshot-publikation) liefert
Bibliothek, Quellen, Javadoc und CLI-Distribution.

## Kommandozeile

Starte im Repository-Stamm mit JDK 25. Verschiebe vor einer Wiederholung die erzeugten TIFFs aus `build/`.

```sh
./gradlew check installDist
java -cp 'build/install/raster/lib/*' examples/writing/HeightRaster.java
build/install/raster/bin/raster info build/heights.tif
build/install/raster/bin/raster sample build/heights.tif --col 2 --row 2
build/install/raster/bin/raster stats build/heights.tif --window 2,2,2,2
```

Die Höhe beträgt 606,25 m, das Mittel der vier Zellen 607,75 m.

## Java-Bibliothek

Binde `ch.so.agi:raster-java:0.1.0-SNAPSHOT` aus dem
[SOGEO-Snapshot-Repository](https://jars.sogeo.services/snapshots) ein.
Ab R9.9 ist `crs-java` die einzige Laufzeitabhängigkeit und wird
transitiv geladen. Raster Java liest und schreibt ZSTD direkt mit
JDK-APIs. Importiere
`GeoKeys` und `CrsCatalog` aus `ch.so.agi.crs` und kompiliere bestehende
Aufrufer neu. Für lokale Builds vor dem Upload siehe
[Entwicklung](docs/entwicklung.md#abhängigkeiten-und-sogeo-mirror).

Das [Java-Beispiel](examples/reading/Windows.java) liest beide Bänder
aus einem 2 × 2 Pixel grossen Fenster und liest einen Wert der ersten reduzierten Auflösung.
Die [Migration](docs/getting-started.adoc#migration) beschreibt die Änderungen für bestehende Aufrufer.

## Verfahren und Optionen

| Aufgabe | Befehle |
|---|---|
| Fenster, Werte und Statistik | [`info`](docs/reading/info.adoc), [`sample`](docs/reading/sample.adoc), [`stats`](docs/reading/stats.adoc) |
| Koordinaten und CRS | [`sample-world`](docs/georeferencing/sample-world.adoc), [`crs`](docs/georeferencing/crs.adoc), [`compare-crs`](docs/georeferencing/compare-crs.adoc) |
| TIFF, BigTIFF und COG schreiben | [`translate`](docs/writing/translate.adoc), [`compression`](docs/writing/compression.adoc) |
| Ausschneiden und ausrichten | [`clip`](docs/operations/clip.adoc), [`align`](docs/operations/align.adoc) |
| Rechnen und filtern | [`calc`](docs/operations/calc.adoc) |
| Lokale und virtuelle Mosaike | [`mosaic`](docs/operations/mosaic.adoc), [`index`](docs/operations/index.adoc) |

Weitere Angaben findest du in [Entwicklung und Abnahme](docs/entwicklung.md)
und im [Etappenplan](docs/roadmap.md).
