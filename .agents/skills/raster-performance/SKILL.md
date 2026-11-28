---
name: raster-performance
description: Evaluate raster I/O, compression, memory, concurrency and JVM/native performance reproducibly before accepting optimizations.
---

# Raster-Performance

Begrenze Hypothese, Baseline, Daten, Operation und Varianten vorab. Prüfe
fachliche Gleichheit vor der Messung. Trenne Metadaten/Start, lokales I/O oder
HTTP, Dekodierung/Predictor, Window-Assembly, Rasteroperation und End-to-End.
Miss Writer einschliesslich Overviews, Kompression, temporärer Dateien und
Publikation. Eine Mikrobenchmark allein rechtfertigt keinen Produktumbau.

Miss ohne konkurrierende Builds, Tests oder Benchmarks. Halte Hardware,
OS/Architektur, JDK/GraalVM, Heap-Optionen, Dateityp, Sample-Typ, Tile-Grösse,
Kompression/Predictor, Window-Muster, Wiederholungen, Warm-up und
Streuung fest. Unterscheide Cold Start und Warmbetrieb; dokumentiere den
Datei-/HTTP-Cache-Zustand. Vergleiche dieselbe Aufgabe mit der gewählten
Baseline. GDAL oder die bisherige Implementierung eignen sich als Referenz,
wenn sie dieselbe Aufgabe abdecken. Setup und Datenkopien gehören in den
Messumfang, soweit sie Teil der gemessenen Aufgabe sind.

Erfasse Wandzeit, Durchsatz, peak RSS (nicht nur Java-Heap), gegebenenfalls
temporären Plattenbedarf, HTTP-Requestzahl und übertragene Bytes. Prüfe kleine
Windows auf grossen Rastern und Parallelität mit begrenztem Speicher. Teste
mindestens einen repräsentativen End-to-End-Lauf vor einer Übernahme.

Bevorzuge weniger Arbeit, Kopien, I/O und Objektallokationen vor komplexeren
Caches, SIMD, FFM oder eigenen Speicherverwaltungen. Keine globalen
Speicherbudgets ohne konkreten nachgewiesenen Bedarf. Begründe Übernahme,
isolierte Aufbewahrung oder Verwerfung anhand der Messwerte; entferne
entbehrlichen Versuchscode. Dokumentiere Resultate und Grenzen im
Etappenprotokoll, nicht in einem zusätzlichen Gate-System.
