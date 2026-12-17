---
name: review-change
description: Independently review a raster-java change against its base or audit a complete snapshot, including library usability, consumers, documentation and test evidence.
---

# Unabhängiger Review

Lies Auftrag, [AGENTS.md](../../../AGENTS.md), [Etappenplan](../../../docs/roadmap.md)
und relevante Skills. Prüfe im separaten Agentenkontext selbst. Starte keinen
weiteren Reviewer. Lasse die geprüften Dateien unverändert.

- **Änderungsreview** — Prüfe den tatsächlichen Diff gegen den Ausgangscommit
  einschliesslich gestagter, ungestagter und neuer, auch unversionierter Dateien.
  Verfolge geändertes Verhalten über Aufrufer, API und CLI bis zu Rasterwerten,
  Metadaten und Ausgaben. Prüfe bei Übernahmen Herkunft, Lizenz und Dependencies.
- **Bestandsaudit** — Prüfe den vereinbarten Dateibaum auch ohne Diff. Benenne
  Revision und lokale Abweichungen je untersuchtem Repository. Gleiche
  Produktcode, Tests, Build, Distribution und Dokumentation ab. Suche nach
  Altlasten, ungenutztem Code, Doppelungen und unnötigen Abhängigkeiten.
  Unterscheide nachgewiesene Integration, kleine externe Versuche und Annahmen.
- **Dokumentation** — Kontrolliere Aussagen und Beispiele am tatsächlichen
  Produkt. Trenne historische Abnahme, heutigen Vertrag und geplante Änderungen.
  Prüfe Prozessregeln samt Auslösern und Verweisen auf Widersprüche.

Beurteile öffentliche APIs aus Sicht der betroffenen Verbraucher. Welche
TIFF-Kenntnisse, Kopien, Konvertierungen oder Zwischendateien setzt der Aufruf
voraus? Sind Lebensdauer, Parallelität, Speicherbedarf und Fehler eindeutig?
Benenne Brüche und den nötigen Migrationsaufwand je Verbraucher.

Prüfe die [auftragsbezogenen Nachweise](../../../AGENTS.md#prüfungen-nach-auftrag)
einschliesslich anwendbarer Native-Abnahme. Führe gezielte Prüfungen für
konkrete Risiken und bei fachlichem Verdacht einen unabhängigen GDAL-Vergleich
aus. Berichte in Markdown über Stand, Umfang, priorisierte Befunde mit
Fundstelle, Auslöser, Auswirkung und Korrekturvorschlag, tatsächlich ausgeführte
und ausgelassene Prüfungen, Restrisiken und Gesamturteil. Bei Integrationsaudits
gib ein Urteil je Verbraucher ab. Keine Freigabe bei fehlender Pflichtprüfung.

Reihenfolge und Wiederholungen regelt der
[Etappenabschluss](../../../AGENTS.md#verbindlicher-abschluss-jeder-etappe).
