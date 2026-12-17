---
name: raster-performance
description: Evaluate raster I/O, memory, concurrency and JVM/native performance reproducibly with representative pointcloud-java, terrainvis and Apache Hop workloads.
---

# Raster-Performance

Begrenze Hypothese, Baseline, Daten, Operation und Varianten vorab. Prüfe
fachliche Gleichheit vor der Messung. Trenne Metadaten/Start, lokales I/O oder
HTTP, Dekodierung/Predictor, Window-Assembly, Rasteroperation und End-to-End.
Miss Writer einschliesslich Overviews, Kompression, temporärer Dateien und
Publikation. Wähle das zum Auftrag passende Nutzungsmuster.

- Bei `pointcloud-java` vergleiche viele DEM-Punktabfragen mit dem begrenzten
  Vorladen derselben Daten. Halte Punktverteilung, CRS-Prüfung, Gültigkeit
  und Randkonvention gleich. Erfasse Ladezeit, Speicher und Punkte pro Sekunde.
- Bei `terrainvis` (künftig `terrain`) miss parallele, überlappende Windows,
  Alignment und grosse Ausgaben samt Plattenbedarf und Anzahl Worker.
- Bei Hop Raster Type und Vector/Raster verfolge Tiles durch eine reale
  Operationskette. Erfasse Kopien, Konvertierungen und gleichzeitig gehaltene
  Daten an den gemeinsamen Schnittstellen.
- Bei HTTP-COGs prüfe kleine und wiederholte Windows auf grossen Dateien.
  Vergleiche Requestzahl und übertragene Bytes bei kaltem und warmem Cache.

Miss ohne konkurrierende Builds, Tests oder Benchmarks. Halte Hardware,
OS/Architektur, JDK/GraalVM, Heap-Optionen, Dateityp, Sample-Typ, Tile-Grösse,
Kompression/Predictor, Window-Muster, Wiederholungen, Warm-up und
Streuung fest. Unterscheide Cold Start und Warmbetrieb. Dokumentiere den
Datei-/HTTP-Cache-Zustand. Vergleiche dieselbe Aufgabe mit der gewählten
Baseline. GDAL oder die bisherige Implementierung eignen sich als Referenz,
wenn sie dieselbe Aufgabe abdecken. Setup und Datenkopien gehören in den
Messumfang, soweit sie Teil der gemessenen Aufgabe sind.

Erfasse Wandzeit, Durchsatz und maximalen RSS zusätzlich zum Java-Heap.
Prüfe Parallelität mit begrenztem Speicher. Teste mindestens einen
repräsentativen End-to-End-Lauf vor einer Übernahme.

Bevorzuge weniger Arbeit, Kopien, I/O und Objektallokationen vor komplexeren
Caches, SIMD, FFM oder eigenen Speicherverwaltungen. Keine globalen
Speicherbudgets ohne konkreten nachgewiesenen Bedarf. Begründe Übernahme,
isolierte Aufbewahrung oder Verwerfung anhand der Messwerte. Entferne
entbehrlichen Versuchscode. Dokumentiere Resultate und Grenzen gemäss
[Auftrag](../../../AGENTS.md#prüfungen-nach-auftrag).
