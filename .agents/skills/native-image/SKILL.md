---
name: native-image
description: Verify raster-java on Java 21 and GraalVM 25 for implementation stages, fixes and changes to the public API, dependencies, codecs, resources, JDK, build or distribution.
---

# Native Image

Prüfe dynamische Mechanismen, JVM-Annahmen, Ressourcen, FFM/JNI, AWT/ImageIO,
native Bibliotheken und transitive Dependencies. Bevorzuge direkte, statisch
erreichbare JDK-Pfade, explizite Pure-Java-Codecs und konstante Ressourcenpfade.
Keine Build-time-Initialisierung von I/O-, TLS-, Cache- oder umgebungsabhängigen
Zuständen. Beachte die [versionsgebundene ZSTD-Ausnahme](../../../AGENTS.md#architektur).

1. Dokumentiere JDK-, GraalVM-Version, Plattform, Architektur und tatsächlich
   aufgelöste Runtime-Dependencies. Führe die
   [Pflichtprüfungen](../../../AGENTS.md#korrektheit-build-und-tests) im
   [beauftragten Umfang](../../../AGENTS.md#prüfungen-nach-auftrag) aus.
   Teste das Library-JAR separat auf einer echten Java-21-JVM.
2. Starte das erzeugte Native Binary selbst. Prüfe positive und negative
   Fälle gegen dieselben unabhängigen Fixtures wie unter HotSpot. Vergleiche
   Zahlenwerte, Metadaten, Fehler und erzeugte Dateien. Prüfe die Laufzeit
   ohne Abhängigkeit von installierten GIS- oder Codec-Bibliotheken.
3. Decke betroffene Codecs, Byte-Reihenfolgen, BigTIFF, lokale und
   HTTP(S)-Quellen, CRS-Ressourcen und COG-Ausgabe ab. Prüfe bei HTTP(S)-
   Änderungen auch HTTPS und Zertifikatsvalidierung.
4. Bei Änderungen an öffentlicher API, Dependencies, Ressourcen oder
   Distribution baue zusätzlich einen kleinen externen Java-Verbraucher
   aus dem gelieferten JAR und dessen Runtime-Dependencies als Native Image.
   Verwende weder die CLI-Buildkonfiguration noch zusätzliche Reachability-
   Metadaten beim Verbraucher. Starte das Binary, lade den eingebetteten
   CRS-Katalog aus dem transitiven `crs-java`-JAR, prüfe EPSG:2056, einen ZSTD-Roundtrip mit bekannten Werten
   und den geänderten API-Pfad. Die Bibliothek liefert nötige Konfiguration mit.

macOS ARM64 ist Pflichtplattform für die Native-Abnahme. Die CI prüft zusätzlich
Linux x86_64. Halte Befehle, Ergebnisse und Plattformlücken im vereinbarten
Bericht oder Etappenprotokoll fest. Keine Plattformfreigabe ohne dort
ausgeführte Tests. Für Leistungsbehauptungen gilt
[raster-performance](../raster-performance/SKILL.md).
