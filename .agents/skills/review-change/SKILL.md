---
name: review-change
description: Independently review a raster-java change for correctness, regressions, interoperability, resource safety, and test coverage against the stated base.
---

# Unabhängiger Review

Lies Auftrag, AGENTS.md, Etappenplan und relevante Skills. Prüfe den tatsächlichen
Diff gegen den Ausgangscommit der Etappe. Berücksichtige gestagte, ungestagte
und zum Auftrag gehörende neue Dateien (auch untracked). Prüfe in B0 den
vollständigen Dateibaum und den gesamten Dokumentationsstand, auch wenn schon
ein Ausgangscommit vorliegt. Verfolge ab R0 verändertes Verhalten über die
betroffenen Aufrufer und die öffentliche API/CLI bis zu den Rasterwerten und
Ausgaben. Prüfe bei übernommenem Code Lizenz und entfernte Dependencies.

Lasse Produktdateien unverändert. Führe gezielte vorhandene Prüfungen für
konkrete Risiken aus. Nutze einen unabhängigen GDAL-Gegencheck, wenn ein
konkreter Verdacht ihn erfordert. Prüfe ab R0 die Native-Image-Abnahme.
Die Reihenfolge der Reviews und Wiederholungen regelt der
[Etappenabschluss](../../../AGENTS.md#verbindlicher-abschluss-jeder-etappe).

Berichte in Markdown über Ausgangs- und Review-Stand (Commit plus
Arbeitsbaum/Diff, soweit vorhanden), Umfang, priorisierte Befunde
(Datei/Abschnitt oder Methode, Auslöser, Auswirkung, notwendige Korrektur),
tatsächlich ausgeführte Prüfungen, ausgelassene wesentliche Prüfungen,
Restrisiken und Gesamtbeurteilung. Keine Befunde erfinden. Keine falsche
Freigabe bei fehlender Pflichtprüfung.

Der Implementierer beauftragt den Review in einem separaten Agentenkontext
über die native Delegation von Codex oder OpenCode gemäss AGENTS.md. Der
beauftragte Reviewer führt die Prüfung selbst durch und startet keinen
weiteren Reviewer.
