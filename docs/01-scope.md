# 1. Scope

**plaintext-modul-board** ist das Kanban-Board der plaintext-Anwendungen. Es ersetzt das Nextcloud-Deck des
Plaintext-Backlogs (Karte 2193) und läuft als Laufzeit-Modul in der App-Hülle.

Was das Modul tut:

- Boards je Mandat mit Spalten (Stapeln), Karten, Labels, Tags, Fälligkeit und Kommentaren. Ein Administrator kann
  ein Board mit allem, was daran hängt, löschen.
- Swimlanes nach Thema: jedes Thema ist eine aufklappbare Lane über alle Spalten.
- Spalten je Board frei: anlegen, umbenennen, ordnen, leere löschen, als Vorgabe für neue Boards des Mandats merken.
- Prozesse je Board: Regeln sperren einen Spaltenwechsel und nennen, was fehlt. Ohne aktiven Prozess gilt keine Regel.
- Landkarte für das Refinement per Stimme: Hauptgruppen je Spalte und kurze Namen, gepflegt nur von der KI, versioniert.
- Briefings: Seite mit dem Verlauf der Refinements, dazu «Briefing live», bei dem das offene Board der KI folgt:
  hervorheben, alles andere zuklappen, Karte öffnen und schliessen, in der Grafik auf ein Element zoomen, Grafik im
  Vollbild, zu einem Abschnitt springen, langsam scrollen.
- Entscheidungs-Fluss: Agenten stellen Rückfragen, Daniel antwortet auf «Entscheide» oder in der Karte.
- Diagramme der Karte als Bild, ziehbar und zoombar, sobald das drawio-Modul den Betrachter liefert.
- Die Seiten «Kanban», «Entscheide» und «Briefings» sind seit Karte 3406 Skriptseiten mit htmx. Karten wandern mit der Maus, mit langem
  Druck am Telefon und mit Knöpfen für die Tastatur.
- Bilder an Karten: im Kartendialog und für Agenten mit `deck bilder <Nummer>`.
- Annahmestelle für Support-Meldungen: eine andere Anwendung legt damit eine Karte in «vorrat» an, mit Label `Feedback` und bis zu drei Bildern.
- Dieselben Daten über die Seite, über MCP (`board_*`) und über die deck-kompatible REST-API.

Was das Modul nicht tut: Es führt keine Skripte aus (`plaintext-modul-skripte` ab 1.1.1, ohne startet diese Fassung nicht), zeichnet und speichert keine Diagramme (drawio-Modul), verwaltet keine Benutzer
und Tokens (App-Hülle) und startet keine Agenten.
