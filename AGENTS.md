# Repository-Anweisungen

Das Hauptprodukt von Raster Java ist die öffentliche Java-API für numerische
Georaster, GeoTIFF, BigTIFF und Cloud Optimized GeoTIFF (COG). Die CLI nutzt
diese API für die Arbeit mit Rasterdaten, Diagnose und Abnahme.
Der [Etappenplan](docs/roadmap.md) bestimmt Umfang und Reihenfolge.

## Arbeitsweise

- Prüfe Auftrag, Branch, Ausgangscommit, Index, Arbeitsbaum, betroffenen Code
  und Tests. Bewahre fremde Änderungen. Arbeite bei Änderungen auf einem
  eigenen Branch. Push, Merge, Release und Änderungen an anderen Repositories
  benötigen einen ausdrücklichen Auftrag.
- Bearbeite ausschliesslich beauftragte Etappen in ihrer Reihenfolge. Führe
  mehrere beauftragte Etappen autonom ohne Zwischenfreigaben aus. Bei einer
  unauflösbaren Pflichtvoraussetzung dokumentiere den Blocker und halte an.
  Keine stillschweigend ausgelassenen Prüfungen oder vorgezogenen Features.
- Dokumentiere tatsächlich ausgeführte Befehle, Resultate, Abweichungen und
  offene Punkte knapp im [Etappenprotokoll](docs/implementation-log.md).
  Verwende Standardberichte. Keine zusätzlichen Statusdateien oder eigenen
  Abnahme-Gates. Für reine Audits gilt die Ausnahme in der Tabelle.

## Prüfungen nach Auftrag

| Auftrag | Umfang |
|---|---|
| Implementierungsetappe | Vollständige [Produktprüfung](#korrektheit-build-und-tests), etappenspezifische Abnahme und beide Reviews. |
| Eigenständige fachliche Fehlerkorrektur | Fehler reproduzieren, Regressionstest ergänzen, JVM und Native samt gebauten CLIs testen, betroffene Referenzfälle und beide Reviews durchführen. |
| Reine Dokumentationsänderung | Fachliche Aussagen mit Code und Tests abgleichen. Betroffene Beispiele, UTF-8, lokale Links samt Ankern, Skill-Verweise und Frontmatter sowie den Diff auf Whitespace prüfen. Unabhängiger fachlicher Review und Vereinfachungsreview. |
| Bestandsaudit ohne Änderungen | Vereinbarten Stand und Umfang unabhängig prüfen. Befunde, Belege und Prüflücken im vereinbarten Bericht festhalten. Kein Branch, Protokolleintrag oder Commit. |
| Performance-Experiment | Korrektheit und reproduzierbaren Vergleich gemäss `raster-performance` belegen. Für die Übernahme gelten die Prüfungen der jeweiligen Änderung. |

Bei gemischten Änderungen gilt der Prüfumfang der Produktänderung einschliesslich
der zugehörigen Dokumentation. Eine als Etappe geplante Fehlerkorrektur
durchläuft die vollständige Etappenabnahme.

## Verbindlicher Abschluss jeder Etappe

Der Ablauf gilt auch für eigenständige Korrekturen und Dokumentationsänderungen
mit den jeweils oben genannten Prüfungen.

1. Prüfe den beauftragten Stand einschliesslich fachlicher und prozessualer
   Dokumentation. Führe die zugehörigen Tests und Pflichtprüfungen aus.
2. Beauftrage einen unabhängigen Review gemäss `review-change` in einem
   separaten Agentenkontext. Warte auf den vollständigen Befund.
3. Führe anschliessend `simplify-change` am selben unveränderten Stand aus.
4. Bei relevanten Beanstandungen oder fehlgeschlagenen Pflichtprüfungen
   korrigiere und vereinfache. Wiederhole die Prüfungen und beide Reviews
   ab Schritt 1. Eine Selbstprüfung ersetzt keinen unabhängigen Review.
   Ist dieser nicht möglich, bleibt der Abschluss offen.
5. Erst wenn alle Pflichtprüfungen bestanden und alle relevanten Befunde
   behoben oder nachvollziehbar widerlegt sind, ergänze den Abschluss im
   Etappenprotokoll und aktualisiere betroffene Statusangaben.
6. Committe die abgeschlossene Arbeit eigenständig. Beginne erst danach
   die nächste bereits beauftragte Etappe.

## Dokumentation und Beispiele

- Führe die Dokumentation mit jeder Änderung nach. Prüfe README, Javadoc,
  CLI-Hilfe, Handbuch und Beispiele zusammen. Entferne veraltete Angaben,
  Aufrufe und Bilder. Halte geplante Funktionen in der Roadmap.
- Pflege das englische AsciiDoc-Handbuch mit Thoth Biblios wie bei den
  Hop-Plugins. `docs/biblios.yml` baut `docs/master.adoc` als eine Seite.
  Binde Einstieg, Referenz nach Fachgebiet und `docs/recipes/index.adoc`
  mit den Rezepten in dieser Reihenfolge ein. Nutze stabile Anker und
  verlinke Referenz und Rezepte gegenseitig.
- Gib jedem Algorithmus **ein bis drei bebilderte Beispiele** nach dem
  [GeoScript-Cookbook](https://geoscript.github.io/geoscript-groovy/cookbook/1.20.0/index.html).
  Gruppiere nach Fachgebiet und Aufgabe. Java und CLI für dieselbe Aufgabe
  zählen als ein Beispiel. Beginne mit dem Standardfall. Zeige Varianten
  nur, wenn sie eine weitere fachliche Frage beantworten.
- Zeige je Rezept Ziel, reproduzierbare Eingabe, ausführbaren Java-Code
  unter `examples/`, passenden CLI-Aufruf und ein überprüfbares Ergebnis.
  Erzeuge die Abbildung aus dem tatsächlichen Lauf. Lege sie lokal unter
  `docs/images/` ab, mit Alt-Text, Bildlegende und relevanten Einheiten.
- Erzeuge **sämtliche Handbuchbilder mit `./gradlew docImages`**. Nimm
  jedes neue Bild im selben Schritt in den Generator auf. Verwende feste
  synthetische Eingaben und kleine lokale Realdatenausschnitte mit Quelle.
  Nutze einheitliche Skalen für Vergleiche, Schrift und Bildgrössen.
  Keine manuellen Nacharbeiten, Downloads im Generator oder zusätzlichen
  Laufzeitabhängigkeiten. Prüfe zwei Läufe auf identische Bilddateien.
- Führe betroffene Beispiele aus und baue das [Handbuch](README.md#handbuch)
  aus dem Arbeitsbaum. Prüfe Werte, Bilder, Anker und Navigation in der
  gerenderten Ausgabe. Benenne offen, was ungeprüft bleibt.

## Architektur

- KISS und Ockham's Razor gelten auch für den Aufwand der Aufrufer. Suche
  zuerst in `raster-java` nach vorhandenem Code. Jede neue Klasse, Schnittstelle,
  Dependency, Modulgrenze und Buildaufgabe braucht einen heutigen Verbraucher
  oder eine konkret notwendige Grenze. Bevorzuge direkte Implementierungen
  und Standard-JDK-APIs. Keine Factory-, Provider-, Registry-, SPI- oder
  Plugin-Architektur auf Vorrat.
- Prüfe API-Änderungen aus einem externen Java-Projekt. Berechnete
  Raster sollen ohne Kenntnis des TIFF-Layouts entstehen. Ermögliche bei
  konkretem Bedarf verkettete Operationen auf Windows ohne Zwischendatei.
  Dokumentiere Lebensdauer, Thread-Sicherheit, Speicherverantwortung und
  Fehlerverhalten. Halte öffentliche Javadocs, README und Verhalten konsistent.
- Vor dem ersten stabilen Release sind begründete API- und Modelländerungen
  zur Vereinfachung erwünscht. Prüfe Auswirkungen auf aktive Verbraucher,
  passe sie im erlaubten Umfang an und benenne verbleibende Migrationen.
  Keine Legacy-Pfade auf Vorrat.
- Fachlogik bleibt bei `pointcloud-java`, `terrainvis` (künftig `terrain`) und
  den Apache-Hop-Plugins Raster Type und Vector/Raster. Prüfe vor einer
  Übernahme von [Referenzcode](docs/roadmap.md#quellen-für-code-wiederverwendung)
  Ursprung, Revision und Lizenz. Bewahre erforderliche Copyright-, NOTICE-
  und Lizenztexte.
- Nutze primitive Arrays, explizite Sample-Typen, Pixel-Windows,
  positionsbasierte I/O und begrenzten Speicher. Kein vollständiges Laden
  für kleine Ausschnitte, keine stille Konvertierung von Float64 oder UInt32
  nach Float32, keine Bild- oder Coverage-Abstraktion auf Vorrat.
- Erhalte unterstützte Metadaten verlustfrei nach ihrer dokumentierten
  Semantik. Benenne Einschränkungen und lehne verlustbehaftete Ausgaben
  eindeutig ab. Einzige Ausnahme für Pixelwerte ist ausdrücklich gewähltes
  JPEG für dreikanalige UInt8-RGB-Fotos ohne NoData oder Alpha.
  Trenne GeoKeys, Georeferenzierung und numerische Werte von
  der CRS-Auflösung. Keine erfundenen CRS, kein obligatorischer EPSG-
  Gesamtkatalog und keine Reprojektion im Kern.
- Ein Gradle-Projekt mit Groovy DSL. Java 21 ist die Mindestversion für JAR
  und JVM-CLI. JDK 25 und GraalVM 25 sind die Build- und Native-Referenz.
  Eine Änderung der Mindestversion erfordert einen expliziten Projektentscheid.
- `ch.so.agi:crs-java:0.1.0-SNAPSHOT` ist die öffentliche API-Abhängigkeit
  für GeoKeys, WKT und CRS-Identifikation in Raster und Pointcloud.
  `io.airlift:aircompressor:2.0.3` liefert Pure-Java-ZSTD. Begründe jede weitere
  Dependency konkret. Kein GeoTools, ImageIO-Ext, ImageN, JTS, HSQLDB,
  SQLite, GDAL oder `java.desktop` im Raster-Core. Keine JNI/JNA oder
  zusätzlich zu installierenden nativen Drittbibliotheken.
- Native Image ist ein Produktvertrag. Keine Reflection oder dynamische
  Service-/Codec-Erkennung im regulären Produktpfad. Nur für die genannte
  Version und den direkt aufgerufenen ZSTD-Codec ist der interne reflektive
  Zugriff auf `sun.misc.Unsafe` bei der Initialisierung genehmigt. Die normale
  Native-Abnahme gilt auch dafür. Nötige Ressourcen und Reachability-Metadaten
  liefert die Bibliothek mit.

## Korrektheit, Build und Tests

Verwende den Gradle Wrapper mit `./gradlew clean check`, `./gradlew installDist`,
`./gradlew nativeCompile` und `./gradlew nativeTest`. Führe die
[Referenzabnahme](docs/entwicklung.md#referenzabnahme) mit dem gebauten JAR auf einer
echten Java-21-JVM, der installierten JVM-CLI und dem erzeugten Native Binary
gegen GDAL aus. Prüfe die betroffenen Fälle direkt an den Produkten.
Für Plattformen und externe Native-Verbraucher gilt `native-image`.

Nutze JUnit, Gradle-Testselektion, kleine unabhängige Fixtures und GDAL
ausschliesslich für Entwicklung und Test. Vergleiche Rasterwerte, Grid,
Bandsemantik, NoData und echte Datei- und HTTP-Ausgaben. Prüfe Fehlerpfade
und Ressourcenschluss. Keine Tests von Tests, doppelten Prüfmechanismen
oder Fingerprints ohne konkret belegte Prüflücke. Keine grossen
Realdatendownloads im Standardlauf.

Veröffentliche keine Teilausgaben. Behandle leere oder ungültige Daten,
nicht unterstützte Formate und I/O-Fehler eindeutig. Prüfe Grössen und
Offsets vor Allokation und Zugriff. Begrenze Puffer, Caches und Parallelität
nach konkretem Bedarf. Keine künstlichen Speicherbudgets pro Algorithmus.

## Codex und OpenCode

Diese AGENTS.md und `.agents/skills/<name>/SKILL.md` sind die gemeinsame
Quelle für beide Werkzeuge. Starte im Repository-Stamm. Nutze die native
Skill-Funktion, wenn sie die Definition aus diesem Repository anbietet.
Bei fehlender Erkennung oder Namenskonflikten lies die verlinkte Datei
direkt, soweit die Berechtigungen das zulassen. Die Auslöser gelten
unabhängig von der automatischen Erkennung.

Für unabhängige Reviews nutze die native Delegation in einem eigenen
Agentenkontext. Übermittle Auftrag, Ausgangsstand, aktuellen Prüfstand und
die Pfade zu AGENTS.md und `review-change`. Der Reviewer muss den relevanten
Dateibaum samt neuen Dateien sehen und einschlägige Prüfungen ausführen
können. Keine fest verdrahteten Modelle, externen Review-Dienste oder
rekursiven Reviews. Globale Berechtigungen, Sandbox und Benutzerfreigaben
nicht verändern oder umgehen. Keine werkzeugspezifischen Skill-Kopien.

## Skills

- [simplify-change](.agents/skills/simplify-change/SKILL.md) vor neuen
  Abstraktionen und grösseren Entwürfen sowie beim Abschluss nach dem Review.
- [review-change](.agents/skills/review-change/SKILL.md) für unabhängige
  Änderungsreviews und Bestandsaudits.
- [raster-correctness](.agents/skills/raster-correctness/SKILL.md) bei TIFF,
  GeoKeys, CRS, Kompression, Rasteroperationen, HTTP, Writer und Fehlerpfaden.
- [native-image](.agents/skills/native-image/SKILL.md) bei Implementierung,
  fachlichen Korrekturen und Änderungen an API, JDK, Dependencies, Ressourcen,
  Build oder Distribution.
- [raster-performance](.agents/skills/raster-performance/SKILL.md) bei
  Performance-, Speicher-, Parallelitäts-, I/O-, SIMD- und Native-Versuchen.
