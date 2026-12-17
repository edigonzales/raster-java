---
name: simplify-change
description: Assess complexity in raster-java designs, code and documentation across the library boundary. Use before new abstractions, larger designs and after independent review.
---

# Vereinfachung

Bestimme den Produktvertrag, die heutigen Verbraucher und die notwendigen
Grenzen für I/O, Datentypen, Kompression, Speicher, GeoKeys und Native Image.
Vergleiche den Entwurf oder Prüfstand mit der kleinsten direkten Lösung.

- Betrachte Bibliothek und Aufrufer gemeinsam. Skizziere einen realen Aufruf,
  etwa ein berechnetes Höhenraster mit Zählband oder eine Kette aus Clip,
  Alignment und Ausgabe. Welche Pflichtparameter, künstlichen TIFF-Angaben,
  Kopien und Zwischendateien kann der Aufrufer einsparen? Eine kleine Methode
  kann wiederkehrende Arbeit in mehreren Projekten beseitigen.
- Prüfe, ob bestehende Typen und Methoden genügen. Begründe jede gemeinsame
  Schnittstelle durch konkrete Aufrufer. Halte Fachlogik beim Verbraucher.
  Vermeide doppelte Rastermodelle, triviale Delegation, Factory-, Provider-
  und Registry-Konstruktionen sowie unnötige AWT-Abstraktionen.
- Suche nach parallelen Reader- und Writer-Pfaden, doppelten Window- und
  Grössenprüfungen, ungenutztem Code, unnötig grosser Sichtbarkeit,
  überflüssigen Hashes und entbehrlicher Test- oder Build-Infrastruktur.
  Bevorzuge Löschen, Konsolidieren, direkte Aufrufe und Standard-JDK-/Gradle-APIs.
- Prüfe Dokumentation auf doppelte Vorgaben, veraltete Arbeitsaufträge,
  unnötige Prozessschritte und Anforderungen ohne Bezug zum Auftrag.

Bewahre Genauigkeit, Formatkompatibilität, Ressourcen- und Eingabesicherheit
sowie sinnvolle Regressionstests. Unterscheide redundante Prüfungen von
Schutz an verschiedenen Vertrauensgrenzen. Nenne je Befund Fundstelle,
Bedarf, einfachere Lösung, Nachteile und konkreten Wartungsgewinn.

Prüfe beim [Abschluss](../../../AGENTS.md#verbindlicher-abschluss-jeder-etappe)
nach `review-change` denselben unveränderten Stand.
