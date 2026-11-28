# Etappenprotokoll

Nur tatsächliche Arbeiten und Resultate dokumentieren. Pro Etappe: Revision,
Umfang, Befehle und Resultate, Referenzabnahme, Native Image, relevante
Messwerte, Review/Befunde und Restrisiken. Keine fiktiven Messresultate,
keine Vollständigkeitsbehauptung bei ausgelassenen Prüfungen.

## B0 – Vorbereitung (28.11.2026)

Die Arbeitsgrundlage wurde als Dateibaum vorbereitet: AGENTS.md, fünf
Repository-Skills, Etappenplan und dieses Protokoll. Es wurde bewusst kein
Java-Code, Build oder CI erstellt. R0 und sämtliche Implementierungstests
sind noch offen.

Vorlagen: `gretl-runtime` (AGENTS.md, simplify-change, review-change),
`hop-raster-type-plugin`, `hop-vector-raster-plugin`,
`hop-geoprocessing-plugin` (AGENTS.md, CI-/Integrationsregeln),
`pointcloud-java` (AGENTS.md und Correctness-/Performance-Skills).
Die Regeln wurden auf die Rasterbibliothek zugeschnitten; projektspezifische
Maven/Hop-/GRETL-Aufgaben wurden nicht übernommen.

Das geplante Repository `edigonzales/raster-java` lieferte beim Zugriff via
GitHub-Connector 404; der Connector stellt keine Repository-Erstellung zur
Verfügung. Der vorbereitete Dateibaum ist deshalb noch nicht committed oder
gepusht. Java-21-Release-Level und Native-25-Build sind Arbeitsvorgaben für
R0, keine bereits nachgewiesene Kompatibilität.

Strukturprüfung der neun Markdown-Dateien: UTF-8, relative Links,
Skill-Frontmatter (Name/Description) und Skill-Referenzen in AGENTS.md
geprüft; keine Fehler. Kein Produktbuild in B0 möglich oder vorgesehen.

### B0 – Präzisierung des Abschlussprozesses

Der Ablauf wurde an die vorgegebene Phasenfolge angepasst: unabhängiger
Review vor Vereinfachungsreview, Rücksprung zu den Tests und Wiederholung
beider Reviews nach Korrekturen, Statusaktualisierung und Commit vor der
nächsten beauftragten Phase. AGENTS.md ist verbindlich; der Etappenplan
visualisiert den Ablauf, die beiden Review-Skills präzisieren ihn.
Die neun Markdown-Dateien wurden erneut auf UTF-8, lokale Links und
Skill-Frontmatter geprüft. Das ist eine Strukturprüfung, kein unabhängiger
Review. B0 bleibt bis zu unabhängigem Review und Commit offen. Kein
Produktbuild, Push oder Merge ausgeführt.

### B0 – Gemeinsames Paket für Codex und OpenCode

Die gemeinsame Repository-Struktur wurde anhand der offiziellen Dokumentation
beider Werkzeuge überprüft (28.11.2026; Links in README.md). AGENTS.md und
`.agents/skills/` werden von beiden unterstützt. Keine doppelten Skill-Dateien,
keine Symlinks, keine tool-spezifische Projektkonfiguration. Unabhängige
Delegation, Sichtbarkeit neuer Dateien und Umgang mit einem leeren Repository
wurden präzisiert. Lokale Skills und Subagents müssen in der verwendeten
Installation verfügbar sein.

Die neun Markdown-Dateien und das ZIP wurden auf UTF-8, gültige relative Links,
Skill-Frontmatter, vollständige Einträge (inkl. `.agents`) und fehlerfreie
Extraktion geprüft. Codex und OpenCode wurden hier nicht tatsächlich gestartet;
ein unabhängiger Review und der B0-Commit stehen weiterhin aus. Kein Java-Code,
Build oder CI ergänzt.
