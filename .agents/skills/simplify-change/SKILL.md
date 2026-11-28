---
name: simplify-change
description: Find unnecessary complexity in a raster-java design, specification, or code change. Use before new abstractions, larger changes, and each stage acceptance.
---

# Vereinfachung

Bestimme den erforderlichen Produktvertrag, die heutigen Verbraucher und die
notwendigen Grenzen (z. B. positionsbasierte I/O, Datentypen, Kompression,
Speicher, GeoKeys oder Native Image). Vergleiche Entwurf oder Diff mit der
kleinsten direkten Implementierung, die diese Anforderungen erfüllt.

Suche insbesondere nach hypothetischen Erweiterungspunkten, trivialer Delegation,
Factory/Provider/Registry-Konstruktionen, doppelten Rastermodellen, unnötiger
AWT-Bildabstraktion, Umwandlungen/Kopien, parallelen Reader-/Writer-Pfaden,
überflüssigen Hashes, Test-/Build-Infrastruktur und nicht mehr genutztem Code.
Bevorzuge Löschen, Konsolidieren, direkte Aufrufe und Standard-JDK-/Gradle-APIs.

Reduziere niemals die fachliche Genauigkeit, Formatkompatibilität des
beauftragten Umfangs, Ressourcen- und Eingabesicherheit oder sinnvolle
Regressionstests zur blossen Reduktion der Codegrösse.

Nenne je Befund die betroffene Komponente, ihren tatsächlichen Verbraucher,
die einfachere Lösung und den Trade-off. Priorisiere konkrete
Wartungsvorteile. Im unabhängigen Review keine Produktdateien verändern.

Bei der Etappenabnahme erfolgt dieses Review nach review-change. Werden
Befunde korrigiert, wiederhole die Pflichtprüfungen und beide Reviews gemäss
AGENTS.md, bevor die Etappe abgeschlossen wird.
