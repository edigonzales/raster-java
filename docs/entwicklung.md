# Entwicklung und Abnahme

## Fertige Binärdistribution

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

Unter [Voraussetzungen und Build](../README.md#voraussetzungen-und-build)
findest du den Windows-Aufruf und die Befehle für den lokalen Build mit
JDK 25. Führe die folgenden Gradle- und Testbefehle im Repository-Stamm aus.

## Native Image und Produkttests

Setze `JAVA_HOME` für Native Image auf GraalVM 25 und stelle den plattformspezifischen
C-Compiler und die Linker-Voraussetzungen von Native Image bereit. Auf macOS
sind dies die Xcode Command Line Tools.

```sh
./gradlew clean check
./gradlew installDist
./gradlew nativeCompile
./gradlew nativeTest
```

`installDist` legt die JVM-Distribution unter `build/install/raster/` ab.
Das Native Binary liegt auf macOS und Linux unter
`build/native/nativeCompile/raster`. Die [Referenzabnahme](#referenzabnahme)
vergleicht die beiden CLIs und das Bibliotheks-JAR mit GDAL.

## Abhängigkeiten und SOGEO-Mirror

[CRS Java](https://github.com/edigonzales/crs-java) stellt GeoKeys, WKT
und den Katalog über `ch.so.agi:crs-java:0.1.0-SNAPSHOT` bereit. Diese
API-Abhängigkeit kommt gezielt aus dem öffentlichen SOGEO-Snapshot-Repository.
Für eine lokale Integration publiziere zuerst CRS Java in ein separates
Maven-Verzeichnis und setze dessen Pfad für den Raster-Build.

```sh
export ORG_GRADLE_PROJECT_sogeoSnapshotsUrl="$(mktemp -d)"
(cd ../crs-java && ./gradlew publishToMavenLocal -Dmaven.repo.local="$ORG_GRADLE_PROJECT_sogeoSnapshotsUrl")
./gradlew clean check installDist
```

Der ZSTD-Reader und die Standardstufe 3 des Writers verwenden `io.airlift:aircompressor:2.0.3`
(Apache-2.0). Die Distribution enthält auch Lizenz und Notices.
Aircompressor initialisiert seinen direkt aufgerufenen Pure-Java-ZSTD-Codec
intern über `sun.misc.Unsafe`. Die versionsgebundene
Ausnahme für diesen reflektiven Zugriff steht in [AGENTS.md](../AGENTS.md#architektur).
Für kleine ZSTD-Blöcke verwendet der Reader `ZstdDecompressor` direkt.
Komprimierte und dekodierte Daten müssen in die [Arbeitspuffer](bibliothek.md#ressourcen-und-parallele-zugriffe)
von je maximal 256 KiB passen. Das ZSTD-Fenster muss die gesamte Ausgabe
abdecken, weil die Array-API Rückverweise bis zum Anfang des Ausgabearrays
zulässt. Sonst bleibt der Reader bei `ZstdInputStream`. Beide Wege prüfen
genau einen Frame und die vom TIFF-Layout vorgegebene Ausgabelänge.

Die [schnellen Schreibstufen](bibliothek.md#zstd-stufen) verwenden
JDK-Arrays und einen eigenen Encoder nach
[RFC 8878](https://www.rfc-editor.org/rfc/rfc8878.html).
Er schreibt Blöcke bis 64 KiB. Für Literale stehen drei feste
Huffman-Tabellen und die unkomprimierte Ablage zur Verfügung.
Sequenzen verwenden vordefinierte FSE-Tabellen, bei Nullfolgen
einen konstanten Offset-Code. Ein Little-Endian-`VarHandle` schreibt
mehrere Codes gemeinsam ins Bytearray.

[settings.gradle](../settings.gradle) setzt mit vollständigen Zugangsdaten
für Plugins und die weiteren Dependencies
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

Der [Workflow Raster Java CI](../.github/workflows/ci.yml) veröffentlicht
bei einem Push auf `main` automatisch eine `-SNAPSHOT`-Version. Ändern sich
bei einem Push oder Pull Request ausschliesslich Dateien mit der Endung
`.md` oder `.markdown`, startet die CI nicht. Gemischte Änderungen lösen
die CI aus. Der manuelle Start bleibt immer möglich. Für einen
manuellen Lauf wähle **Actions → Raster Java CI → Run workflow → main**.
Beide Wege durchlaufen zuerst die JVM-, Native- und GDAL-Prüfungen.
Auf anderen Branches laufen nur die Prüfungen. Pull Requests verwenden
das Gradle Plugin Portal und Maven Central ohne SOGEO-Zugangsdaten.

Der Job `publish-snapshot` serialisiert Uploads und veröffentlicht den
geprüften Commit des jeweiligen Laufs, auch wenn inzwischen weitere
Commits auf `main` liegen. Er benötigt alle vier Secrets. Nur der Upload-Schritt erhält die Schreibdaten. Danach prüft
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
bei verlustfreien Codecs bitgenau mit GDAL und prüft beide gebauten CLIs
gegen die Referenz. Für denselben JPEG-Datenstrom erlaubt die Prüfung
bis zu vier Kanalstufen Abweichung. Beim JPEG-Export des glatten
Testverlaufs mit Qualität 85 gelten gegenüber den unkomprimierten
Werten je Stufe und Kanal höchstens zwölf Stufen, im Mittel höchstens
drei. Diese Schwellen gelten nur für die Testbilder. Es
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

Für eine reine JVM-Prüfung entfällt der zweite `--cli`-Parameter mit
dem Native Binary. Dieser Lauf prüft das JAR und die installierte JVM-CLI.

## Performance-Baseline wiederholen

```sh
python3 src/test/reference/verify.py --performance-fixture /tmp/raster-baseline.tif
```

Setze `RASTER` für die JVM auf `build/install/raster/bin/raster` und für
Native Image auf `build/native/nativeCompile/raster`. Miss jeweils dieselben
drei Befehle. Ein ungemessener Lauf pro Kommando wärmt Dateicache und Programmdateien
auf. Danach je sieben frische Prozesse ohne parallele Builds starten und die
Wandzeit und Peak RSS erfassen, auf macOS mit `/usr/bin/time -l`.

```sh
"$RASTER" info /tmp/raster-baseline.tif
"$RASTER" stats /tmp/raster-baseline.tif --window 250,250,32,32
"$RASTER" stats /tmp/raster-baseline.tif --window 128,128,2048,1536
```

Die Messbedingungen und Ergebnisse stehen im
[Etappenprotokoll](implementation-log.md).

## Einstieg mit Codex oder OpenCode

Starte die Sitzung im Repository-Stamm. Codex und OpenCode verwenden dort
dieselbe [AGENTS.md](../AGENTS.md) und dieselben Skills unter `.agents/skills/`. Die lokale
Installation muss Lesezugriff und für den Etappenabschluss unabhängige
Agentendelegation erlauben.

- Codex. [AGENTS.md](https://developers.openai.com/codex/guides/agents-md), [Skills](https://developers.openai.com/codex/skills), [Subagents](https://developers.openai.com/codex/subagents)
- OpenCode. [Instructions](https://opencode.ai/docs/instructions/), [Skills](https://opencode.ai/docs/skills/), [Agents](https://opencode.ai/docs/agents/)
