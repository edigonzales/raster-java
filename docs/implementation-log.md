# Etappenprotokoll

Nur tatsächliche Arbeiten und Resultate dokumentieren. Pro Etappe: Revision,
Umfang, Befehle und Resultate, Referenzabnahme, Native Image, relevante
Messwerte, Review/Befunde und Restrisiken. Keine fiktiven Messresultate,
keine Vollständigkeitsbehauptung bei ausgelassenen Prüfungen.

## B0 – Vorbereitung (28.11.2026)

### Vorgeschichte des Ausgangsstands

Die Arbeitsgrundlage mit AGENTS.md, fünf Repository-Skills, Etappenplan und
diesem Protokoll wurde vor der Abnahme als Dateibaum und ZIP vorbereitet.

Vorlagen: `gretl-runtime` (AGENTS.md, simplify-change, review-change),
`hop-raster-type-plugin`, `hop-vector-raster-plugin`,
`hop-geoprocessing-plugin` (AGENTS.md, CI-/Integrationsregeln),
`pointcloud-java` (AGENTS.md und Correctness-/Performance-Skills).
Die Regeln wurden auf die Rasterbibliothek zugeschnitten; projektspezifische
Maven/Hop-/GRETL-Aufgaben wurden nicht übernommen.

Für diese Vorbereitung wurden UTF-8, lokale Links, Skill-Frontmatter und
Skill-Verweise in den neun Markdown-Dateien geprüft. Das ZIP wurde auf
vollständige Einträge inklusive `.agents` und fehlerfreie Extraktion geprüft.
Die Herstellerdokumentation zu Codex und OpenCode diente als Referenz für
die gemeinsame Struktur und den Delegationsablauf.

### Abnahme

Ausgangscommit `bb6dcf5` mit leerem Index-Diff und sauberem Arbeitsbaum.
`git switch -c codex/b0` legte den Etappenbranch an. Der B0-Diff überarbeitet
die neun Markdown-Dateien und hält den Abschlussablauf in AGENTS.md fest.

- `git status --short --branch`, `git ls-files` und `git diff --check HEAD`
  bestätigten den Dokumentationsumfang und einen Diff ohne Whitespace-Fehler.
  Ein einmaliger Python-Aufruf prüfte elf reguläre Dateien, neun
  UTF-8-Markdown-Dateien, 17 lokale Links samt Ankern und fünf Skill-Verweise.
  `ruby -rpsych` bestätigte für alle fünf Skills gültiges YAML-Frontmatter und
  die Übereinstimmung von Namen und Verzeichnissen.
- Die offizielle Dokumentation von Codex und OpenCode bestätigt `AGENTS.md`,
  `.agents/skills/` und unabhängige Subagentenkontexte. Codex CLI `0.160.0`
  erkannte die Projektanweisungen mit `codex debug prompt-input` und alle fünf
  Skill-Pfade über `skills/list` in `codex app-server --stdio`. Die beiden
  unabhängigen Reviews liefen in separaten Codex-Agentenkontexten.
- OpenCode `2.0.28` meldete mit `opencode api --param "location[directory]=$PWD" skill.list`
  alle fünf Repository-Skill-Pfade. `agent.list` mit demselben Parameter und
  `opencode debug agents` zeigten die Subagenten General und Explore. Der
  erste Versuch mit `--standalone` ergab leere Listen. Die Abfragen des
  laufenden lokalen Dienstes waren erfolgreich. Für das Einlesen der
  Projektanweisungen in einen OpenCode-Modellturn und die Kinddelegation
  diente die Herstellerdokumentation als Nachweis.
- Die vier Quellrepositories und die genannten Dateien wurden über die
  GitHub-Repository- und Tree-API verifiziert. Der Etappenplan behält die
  Lizenzprüfung für jede konkrete spätere Übernahme bei.
- Der erste unabhängige Review fand eine mehrdeutige Behandlung von
  `PixelIsPoint`. Das anschliessende Vereinfachungsreview empfahl einen
  eindeutigen Fehlerpfad und weniger doppelte Prozessvorgaben. R0 verlangt
  jetzt die Ablehnung nicht unterstützter Georeferenzierung und prüft
  `PixelIsPoint` und `ModelTransformationTag` mit Negativ-Fixtures. Die
  korrigierte Fassung bestand die wiederholten Pflichtprüfungen. Der zweite
  unabhängige Review und das anschliessende Vereinfachungsreview ergaben am
  selben Stand keine offenen relevanten Befunde.

B0 ist abgenommen. Java-21-Laufzeitprüfung, Produktbuild, GDAL-Referenzabnahme,
Messungen, CI und Native-Image-Abnahme sind Gegenstand von R0.
