# 1. Scope

**plaintext-modul-board** ist das Kanban-Board der plaintext-Anwendungen. Es ersetzt das Nextcloud-Deck des
Plaintext-Backlogs (Karte 2193) und läuft als Laufzeit-Modul in der App-Hülle.

Was das Modul tut:

- Boards je Mandat mit Spalten (Stapeln), Karten, Labels, Tags, Fälligkeit und Kommentaren.
- Swimlanes nach Thema: jedes Thema ist eine aufklappbare Lane über alle Spalten.
- Spalten je Board frei: anlegen, umbenennen, ordnen, leere löschen, als Vorgabe für neue Boards des Mandats merken.
- Prozesse je Board: Regeln sperren einen Spaltenwechsel und nennen, was fehlt. Ohne aktiven Prozess gilt keine Regel.
- Landkarte für das Refinement per Stimme: Hauptgruppen je Spalte und kurze Namen, gepflegt nur von der KI, versioniert.
- Briefings: Seite mit dem Verlauf der Refinements, dazu «Briefing live», bei dem das offene Board der KI folgt.
- Entscheidungs-Fluss: Agenten stellen Rückfragen, Daniel antwortet auf «Entscheide» oder in der Karte.
- Diagramme der Karte als Bild, ziehbar und zoombar, sobald das drawio-Modul den Betrachter liefert.
- Dieselben Daten über die Seite, über MCP (`board_*`) und über die deck-kompatible REST-API.

Was das Modul nicht tut: Es zeichnet und speichert keine Diagramme (drawio-Modul), verwaltet keine Benutzer
und Tokens (App-Hülle) und startet keine Agenten.
