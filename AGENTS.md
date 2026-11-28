# Repository-Anweisungen

Raster Java ist eine schlanke Java-Bibliothek für numerische Georaster und
GeoTIFF, BigTIFF und Cloud Optimized GeoTIFF (COG). Der
[Etappenplan](docs/roadmap.md) definiert Umfang und Abnahme. Der erste
Konsument ist `pointcloud-java`, danach `terrainvis` und später Apache Hop.

## Arbeitsweise

- Prüfe Branch, Ausgangscommit, Index, Arbeitsbaum, betroffenen Code und Tests.
  Bewahre fremde Änderungen und arbeite auf einem eigenen Branch. Bei einem
  noch leeren Git-Repository dokumentiere den fehlenden Ausgangscommit und
  prüfe alle neuen Dateien; kein künstlicher Basiscommit. Push, Merge, Release
  und Änderungen an anderen Repositories benötigen einen ausdrücklichen Auftrag.
- Bearbeite nur beauftragte Etappen in ihrer Reihenfolge. Bei mehreren
  beauftragten Etappen arbeite autonom und ohne Zwischenfreigaben des Benutzers.
  Bei einer objektiv unauflösbaren Pflichtvoraussetzung dokumentiere den
  Blocker und halte an. Keine stillschweigend ausgelassenen Prüfungen oder
  vorgezogenen Features.
- Halte tatsächlich ausgeführte Befehle, Resultate, Abweichungen und offene
  Punkte knapp im [Etappenprotokoll](docs/implementation-log.md) fest. Keine
  zusätzlichen Statusdateien oder selbst gebauten Abnahme-Gates.

## Verbindlicher Abschluss jeder Etappe

1. Bearbeite ausschliesslich den beauftragten Umfang. Fachliche und
   prozessuale Änderungen an der Dokumentation gehören zum Prüfstand.
2. Führe die gezielten Tests und die Pflichtprüfungen der Etappe aus.
   Für [B0](docs/roadmap.md#b0--vorbereitung) sind das Dokumentations- und
   Strukturprüfungen, ab R0 gehört die Native-Image-Abnahme dazu.
3. Beauftrage einen unabhängigen Review gemäss `review-change` in einem
   separaten Agentenkontext. Warte auf den vollständigen Befund.
4. Führe anschliessend das Vereinfachungsreview gemäss `simplify-change` aus.
   Beide Reviews beurteilen denselben unveränderten Arbeitsstand.
5. Bei relevanten Beanstandungen oder fehlgeschlagenen Pflichtprüfungen:
   korrigieren und vereinfachen, dann zurück zu Schritt 2. Wiederhole Tests
   und beide Reviews am korrigierten Stand. Eine Selbstprüfung ersetzt
   keinen unabhängigen Review; ist dieser nicht möglich, bleibt die Etappe offen.
6. Erst wenn alle Pflichtprüfungen erfolgreich und alle relevanten Befunde
   behoben oder nachvollziehbar widerlegt sind, ergänze den Abschluss im
   Etappenprotokoll und aktualisiere allfällige Statusangaben in der Dokumentation.
7. Committe die abgeschlossene Etappe eigenständig.
8. Beginne erst danach die nächste bereits beauftragte Etappe, ohne erneut
   eine Benutzerfreigabe einzuholen.

Nutze die vorhandenen Skills und Standardwerkzeuge für die Abnahme.

## Architektur

- KISS und Ockham's Razor: Suche zuerst nach vorhandenem Code. Jede neue Klasse,
  Schnittstelle, Dependency, Modulgrenze und Buildaufgabe benötigt einen
  heutigen Verbraucher oder eine konkret notwendige Grenze. Bevorzuge direkte
  Implementierungen, Standard-JDK-APIs und Standardwerkzeuge. Keine Factory-,
  Provider-, Registry-, SPI- oder Plugin-Architektur auf Vorrat.
- Ein Gradle-Projekt mit Groovy DSL. Build- und Native-Image-Referenz: JDK 25.
  Angestrebtes Library-Release-Level: Java 21 wegen Apache Hop; prüfe es in R0
  mit einer echten Java-21-JVM. Keine Behauptung der Kompatibilität ohne Test.
  Ändere die Mindestversion nur als begründete, explizite Projektentscheidung.
- R0 hat keine externen Runtime-Dependencies. Für ZSTD ist Aircompressor in
  einer nachweislich passenden Pure-Java-Variante vorgesehen. Keine weiteren
  Dependencies ohne konkrete Begründung. Kein GeoTools, ImageIO-Ext, ImageN,
  JTS, HSQLDB, SQLite, GDAL oder `java.desktop` im Raster-Core. Keine JNI/JNA
  oder zusätzlich zu installierenden nativen Drittbibliotheken.
- Native Image ist ein Produktvertrag ab R0. Keine Reflection oder dynamische
  Service-/Codec-Erkennung für den regulären Produktpfad. Falls Ressourcen oder
  Reachability-Metadaten nötig sind, besitzt die Bibliothek ihre Konfiguration;
  Verbraucher müssen sie nicht nachpflegen. Teste das tatsächlich erzeugte Binary.
  Die ausdrücklich genehmigte Ausnahme gilt für den internen reflektiven
  Zugriff auf `sun.misc.Unsafe` bei der Initialisierung des direkt
  aufgerufenen Pure-Java-ZSTD-Codecs aus `io.airlift:aircompressor:2.0.3`.
  Java 21 bleibt die Mindestversion. Die Ausnahme ist an diese Version und
  diesen Codec gebunden. Die normale Native-Abnahme gilt auch für ZSTD.
- Primitive Arrays, explizite Sample-Typen, Pixel-Windows, positionsbasierte
  I/O-Zugriffe und begrenzter Speicher. Keine stillschweigende Konvertierung
  von Float64/UInt32 nach Float32; keine Bild-/Coverage-Abstraktion auf Vorrat.
  Kein vollständiges Laden eines Rasters für kleine Ausschnitte.
- GeoKeys, Georeferenzierung und numerische Daten sind getrennt von der
  CRS-Auflösung. Kein obligatorischer EPSG-Gesamtkatalog; unbekannte CRS nicht
  erfinden. Reprojektion ist vorerst ausserhalb des Kernumfangs.
- Wiederverwenden statt neu erfinden: vor allem den eigenen COG-Writer und
  HTTP-Range-Code aus `hop-raster-type-plugin`, sowie bewährte Rasterlogik aus
  `terrainvis` und `pointcloud-java`. Referenzcode nicht unbesehen übernehmen.
  Prüfe Ursprung und Lizenz jeder kopierten oder portierten Implementierung;
  bewahre erforderliche Copyright-/NOTICE-/Lizenztexte. Details im Etappenplan.

## Korrektheit, Build und Tests

Ab R0 ist der Gradle Wrapper der kanonische Buildpfad: `./gradlew clean check`,
`./gradlew installDist`, `./gradlew nativeCompile` und `./gradlew nativeTest`.
Führe zusätzlich die CLI aus dem tatsächlich erzeugten Native Binary auf den
betroffenen Fixtures aus. Die konkreten Aufrufe und Voraussetzungen werden in
R0 dokumentiert. In der Vorbereitungsphase existiert noch kein Build.

Prüfe das Produkt direkt mit JUnit, kleinen unabhängigen Fixtures und GDAL als
externer Referenz (nur Entwicklung/Test). Vergleiche Rasterwerte, Georeferenzierung,
Bandsemantik, NoData und echte Datei-/HTTP-Ausgaben. Teste Fehlerpfade und
Ressourcenschluss. Keine Tests von Tests, keine duplizierten Prüfmechanismen,
keine Fingerprints/Hashes ohne einen konkreten von vorhandenen Mechanismen
nicht abgedeckten Fehler. Verwende Standardberichte und Gradle-Testselektion.

Keine Teilausgaben veröffentlichen. Leere/ungültige Daten, nicht unterstützte
Formate und I/O-Fehler eindeutig behandeln. Prüfe Grössen und Offsets vor
Allokation und Zugriff. Keine grossen Realdatendownloads im Standardtestlauf.
Keine künstlichen Speicherbudgets pro Algorithmus; nutze begrenzte Puffer,
Cache- und Parallelitätsgrenzen dort, wo sie einen konkreten Zweck erfüllen.

Vor der ersten stabilen Veröffentlichung dürfen interne APIs und Modelle bei
nachgewiesenem Vereinfachungsgewinn geändert werden. Passe alle aktiven
Verbraucher im erlaubten Umfang an; keine Legacy-Pfade auf Vorrat.

## Codex und OpenCode

Diese AGENTS.md und `.agents/skills/<name>/SKILL.md` sind die gemeinsame
Quelle der Repository-Anweisungen und Skills für beide Werkzeuge. Starte
Codex oder OpenCode im Repository-Stamm. Verwende die native Skill-Funktion,
wenn sie die Definition aus diesem Repository anbietet. Bei fehlender
Erkennung oder bei Namenskonflikten gilt die verlinkte `SKILL.md` des
Repositories. Lies sie direkt, soweit die Berechtigungen das zulassen.
Die Auslöser gelten unabhängig von der automatischen Erkennung.

Für unabhängige Reviews nutze die native Subagent-/Delegationsfunktion des
jeweiligen Werkzeugs in einem eigenen Kontext. Übermittle Auftrag,
Ausgangsstand, aktuellen Arbeitsstand und die Pfade zu AGENTS.md sowie
review-change; der Reviewer muss den tatsächlichen Diff einschliesslich
neuer Dateien sehen und einschlägige Prüfungen ausführen können. Keine
fest verdrahteten Modelle, externen Review-Dienste oder rekursiven Reviews.
Bei fehlender unabhängiger Review-Möglichkeit gilt der Blocker aus dem
Etappenabschluss. Globale Berechtigungen, Sandbox und Benutzerfreigaben
nicht verändern oder umgehen. Keine tool-spezifischen Kopien der Skills.

## Skills

Lies und nutze die passenden Repository-Skills bei ihrem jeweiligen Auslöser:

- [simplify-change](.agents/skills/simplify-change/SKILL.md): vor neuen
  Abstraktionen, grösseren Entwürfen und jeder Etappenabnahme.
- [review-change](.agents/skills/review-change/SKILL.md): vor Abschluss jeder
  Etappe (inkl. B0); unabhängige Prüfung gegen den Ausgangsstand.
- [raster-correctness](.agents/skills/raster-correctness/SKILL.md): bei TIFF,
  GeoKeys, Kompression, Rasteroperationen, HTTP, Writer und Fehlerpfaden.
- [native-image](.agents/skills/native-image/SKILL.md): ab R0 bei jeder Etappe
  sowie bei JDK-, Dependency-, Ressourcen- und Buildänderungen.
- [raster-performance](.agents/skills/raster-performance/SKILL.md): bei
  Performance-, Speicher-, Parallelitäts-, I/O-, SIMD- und Native-Versuchen.
