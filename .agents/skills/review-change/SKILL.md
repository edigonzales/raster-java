---
name: review-change
description: Independently review a raster-java change for correctness, regressions, interoperability, resource safety, and test coverage against the stated base.
---

# Unabhängiger Review

Lies Auftrag, AGENTS.md, Etappenplan und relevante Skills. Prüfe den tatsächlichen
Diff gegen den beauftragten Ausgangscommit und die betroffenen Aufrufer, nicht
nur die Zusammenfassung des Implementierers. Berücksichtige gestagte,
ungestagte und zum Auftrag gehörende neue Dateien (auch untracked). Falls
B0 noch keinen Ausgangscommit hat, prüfe den vollständigen neuen Dateibaum.
Verfolge verändertes Verhalten
über öffentliche API/CLI bis zu den tatsächlichen Rasterwerten und Ausgaben.
Prüfe bei übernommenem Code auch dessen Lizenz und die entfernten Dependencies.

Lasse Produktdateien unverändert. Führe gezielte vorhandene Prüfungen für
konkrete Risiken aus. Nutze einen unabhängigen GDAL-Gegencheck, wenn ein
konkreter Verdacht ihn erfordert. Prüfe ab R0 die Native-Image-Abnahme.
Beim Etappenabschluss folgt nach diesem Review das separate
Vereinfachungsreview gemäss simplify-change. Nach Korrekturen sind die
Pflichtprüfungen und beide Reviews am korrigierten Stand zu wiederholen.

Berichte in einem Markdown-Report: Ausgangs- und Review-Stand (Commit plus
Arbeitsbaum/Diff, soweit vorhanden), Umfang,
priorisierte Befunde (Datei/Methode, Auslöser, Auswirkung, notwendige Korrektur),
tatsächlich ausgeführte Prüfungen, ausgelassene wesentliche Prüfungen,
Restrisiken und Gesamtbeurteilung. Keine Befunde erfinden. Keine falsche
Freigabe bei fehlender Pflichtprüfung.

Der Implementierer beauftragt den Review in einem separaten Agentenkontext
über die native Delegation von Codex oder OpenCode gemäss AGENTS.md. Der
beauftragte Reviewer führt die Prüfung selbst durch und startet keinen
weiteren Reviewer. Falls eine unabhängige Prüfung nicht möglich ist,
kann ein gekennzeichneter Selbstreview Befunde liefern, ersetzt sie aber
nicht; die Etappe bleibt offen. Externe Dienste, Push und PR sind nicht
implizit erlaubt.
