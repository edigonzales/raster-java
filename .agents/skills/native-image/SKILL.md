---
name: native-image
description: Maintain GraalVM Native Image compatibility as a product contract; use for every implementation stage and changes to dependencies, codecs, resources, JDK or build.
---

# Native Image

Prüfe zuerst, ob die Änderung neue dynamische Mechanismen, JVM-spezifische
Annahmen, Ressourcen, FFM/JNI, AWT/ImageIO, native Drittbibliotheken oder
transitive Dependencies einführt. Bevorzuge direkte, statisch erreichbare
JDK-Pfade und explizite Pure-Java-Codecs. Kein `java.desktop` im Core.
Vermeide Build-time-Initialisierung von I/O-, TLS-, Cache- oder
umgebungsabhängigen Zuständen. Ressourcenzugriffe möglichst über konstante
Pfade; nötige Reachability-Metadaten gehören zur Bibliothek und nicht zur
Konfiguration des Konsumenten.

1. Dokumentiere konkrete JDK-/GraalVM-Version, Plattform/Architektur und
   tatsächlich aufgelöste Runtime-Dependencies. Führe die Pflichtbefehle aus
   [AGENTS.md](../../../AGENTS.md#korrektheit-build-und-tests) aus.
2. Führe das erzeugte CLI-Binary selbst aus (kein JVM-Fallback). Prüfe positive
   und negative Fälle für den beauftragten Funktionsumfang gegen dieselben
   unabhängigen Fixtures wie unter HotSpot. Vergleiche echte numerische Werte,
   Metadaten, Fehler und erzeugte Dateien; nicht nur Build-Erfolg oder Exit 0.
3. Decke die betroffenen unterstützten Varianten ab. Dazu gehören je nach
   Etappe Codecs, beide Byte-Reihenfolgen, BigTIFF, lokale und HTTP(S)-Quellen,
   CRS-Ressourcen und COG-Ausgabe. Prüfe bei HTTP(S)-Änderungen HTTPS inkl.
   Zertifikatsvalidierung im geeigneten Integrationstest. Führe Tests ohne
   installierte GIS- oder Codec-Laufzeitbibliotheken durch.
4. Prüfe die Java-21-Bibliothekskompatibilität separat mit einer echten JVM,
   falls das Release-Level 21 verwendet wird. Java 25 bleibt Build-/Native-
   Referenz. Keine Plattformfreigabe ohne tatsächlichen Test auf der Plattform.

Halte Befehle, Resultate, Versionsangaben und Plattformlücken im
Etappenprotokoll fest. Ein erfolgreiches `nativeCompile` allein ist keine
Abnahme. Fehlgeschlagene Pflichtprüfungen beheben oder als Blocker dokumentieren.
Performanceuntersuchungen erfolgen nach raster-performance; keine Beschleunigung
unterstellen, bloss weil Native Image funktioniert.
