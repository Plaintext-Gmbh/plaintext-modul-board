# 1. Scope

**plaintext-modul-board** ist das Kanban-Board der plaintext-Anwendungen. Es ersetzt das Nextcloud-Deck des
Plaintext-Backlogs (Karte 2193) und läuft als Laufzeit-Modul in der App-Hülle.

Was das Modul tut:

- Boards je Mandat mit Spalten (Stapeln), Karten, Labels, Tags, Fälligkeit und Kommentaren.
- Swimlanes nach Thema: jedes Thema ist eine aufklappbare Lane über alle Spalten.
- Entscheidungs-Fluss: Agenten stellen Rückfragen, Daniel antwortet auf «Entscheide» oder in der Karte.
- Diagramme der Karte als Bild, ziehbar und zoombar, sobald das drawio-Modul den Betrachter liefert.
- Dieselben Daten über die Seite, über MCP (`board_*`) und über die deck-kompatible REST-API.

Was das Modul nicht tut: Es zeichnet und speichert keine Diagramme (drawio-Modul), verwaltet keine Benutzer
und Tokens (App-Hülle) und startet keine Agenten.
