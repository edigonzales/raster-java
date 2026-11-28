# Raster Java

Schlanke Java-Bibliothek für GeoTIFF, BigTIFF und Cloud Optimized GeoTIFF.
Ziel: numerische Raster ohne schwergewichtiges GIS-Framework, ohne zwingende
CRS-Datenbank und mit GraalVM-Native-Image-Kompatibilität.

**Status:** B0 – vorbereiteter Entwicklungsrahmen, noch keine Implementierung.

## Einstieg mit Codex oder OpenCode

Die Dateien gehören direkt in den Repository-Stamm (einschliesslich des
versteckten Ordners `.agents`). Beide Werkzeuge unterstützen AGENTS.md und
`.agents/skills/`; es gibt nur eine gemeinsame Skill-Sammlung. Keine
zusätzliche Projektkonfiguration erforderlich, sofern die lokale Installation
Projektanweisungen, Skills und unabhängige Agentendelegation zulässt.

Starte eine neue Sitzung im Repository-Stamm. Lass zuerst B0 gemäss AGENTS.md
prüfen, unabhängig reviewen und committen; beginne R0 erst bei ausdrücklichem
Auftrag. Ein möglicher Einstiegsprompt lautet:

> Lies AGENTS.md und den Etappenplan. Schliesse ausschliesslich B0 gemäss dem
> verbindlichen Ablauf ab. Nutze die Repository-Skills und einen unabhängigen
> Reviewer. Kein Java-Code, kein Build, kein Push oder Merge.

Dokumentation zur lokalen Erkennung:
[Codex – Skills](https://developers.openai.com/codex/skills),
[Codex – AGENTS.md](https://developers.openai.com/codex/guides/agents-md),
[OpenCode – Skills](https://opencode.ai/docs/skills/),
[OpenCode – Instructions](https://opencode.ai/docs/instructions/).

- [Etappenplan und Produktumfang](docs/roadmap.md)
- [Repository-Anweisungen und Skills](AGENTS.md)
- [Etappenprotokoll](docs/implementation-log.md)
