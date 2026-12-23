# 4. Änderungsprotokoll

Neueste oben, ein Eintrag je PR. Ältere Änderungen stehen im Git-Verlauf.

| Datum | Karte | Änderung |
|-------|-------|----------|
| 23.12.2026 | 3079 | Neues Vertragsmodul `plaintext-modul-board-api` 1.0.0 mit `IBoardDiagrammKarten`, umgesetzt in `BoardDiagrammKarten`: Karten mit Diagramm und Spalten mit Anzahl. `ci/release.sh` und `ci/vertrag-regel.groovy` wie im Diagramm-Modul (eigene feste Version der -api) |
| 22.12.2026 | 3052 | Mandatsprüfung in `BoardDeckService` und `BoardImportService` vereinheitlicht, Tests mit zwei Mandaten |
| 22.12.2026 | 3046 | `board.css` auf die Tokens `--pt-*`, Seitenkopf auf «Board», «Entscheide» und «Briefings», Kartentitel in Textfarbe statt grün auf weiss. |
| 22.12.2026 | 2969 | Korrektur: «Entscheid gefallen» nur, wenn genau diese Änderung der Beschreibung die letzte offene Rückfrage beantwortet (vorher bei jedem Nachtrag). Karten mit «Entscheid offen» erscheinen immer auf der Seite «Entscheide», auch bei einer Frage in freiem Format |
| 22.12.2026 | 3015 | Ein technischer Entscheid schliesst keine Rückfrage an Daniel mehr: Ohne `Zur Rückfrage (<agent>, <zeit>)` zählt nur `## Entscheid Daniel`, mit dieser Zeile schliesst jeder Entscheid genau die genannte Rückfrage. Vorher schloss jede Überschrift `## Entscheid…` die jüngste offene |
| 21.12.2026 | 2969 | Entscheid per `deck append` oder MCP (Chat, Widget): Label wechselt beim Schreiben der Beschreibung auf «Entscheid gefallen», sobald keine Rückfrage mehr offen ist. Beantwortete Karten mit altem Label «Entscheid offen» erscheinen nicht mehr als «Rückfrage nicht lesbar» auf der Seite «Entscheide» |
| 19.12.2026 | 2941 | Mehrere Rückfragen an einer Karte: ein `## Entscheid…` beantwortet die jüngste davor offene Rückfrage; «Entscheid offen» bleibt, bis keine mehr offen ist. Seite und Kartendialog zeigen die jüngste offene Frage, der Entscheid nennt sie mit `Zur Rückfrage (<agent>, <zeit>)` |
| 17.12.2026 | 2926 | `BoardProjektQuelle`: Board-POC der Projektplanung (Karten und Themen einplanen, Rückfluss der Fälligkeit hinter Schalter `plaintext.board.projekt-rueckfluss`, Vorgabe aus); Bezug `plaintext-modul-projekt-api` 1.0.0 provided |
| 17.12.2026 | 2920 | Fällig-Feld im Dialog gespeichert, an der Karte als TT.MM.JJJJ. «Board löschen» (ADMIN/ROOT, Rückfrage). Lane-Umschalter ohne Neuladen. Rückfragen haben wieder Ja/Nein (eigener `p:confirmDialog` ohne Knöpfe entfernt). Dialogkopf ohne fremden Titel, Dialog breiter. `board_zeigen`: Zoom aufs Element geht (SVG eingebettet), neu `lane`, `nurDas`, `vollbild`, `abschnitt`, `scrollen`. Karte 2937: `@JsonProperty` durch `@McpToolParam` ersetzt (Jackson-3-Regel der app) |
| 15.12.2026 | 2913 | Landkarte mit Hauptgruppen, Kurznamen, Versionen und Filter, Seite «Briefings», «Briefing live». MCP `board_landkarte`, `board_landkarte_aendern`, `board_briefing_ablegen`, `board_zeigen`. Tabellen `board_gruppe`, `board_landkarte`, `board_briefing` |
| 15.12.2026 | 2914 | REST nimmt das Mandat des Tokens klein geschrieben, wie der MCP-Zugang. Vorher blieb ein per REST angelegtes Board je nach Token unsichtbar |
| 15.12.2026 | 2914 | Dialog «Board einrichten» mit Spalten und Prozessen, Sperre beim Spaltenwechsel mit Grund (REST 409), Ausnahme mit Begründung als Kommentar, MCP `board_list_prozesse` und `board_create_prozess`. Neue Tabellen `board_prozess`, `board_prozess_regel` |
| 15.12.2026 | 2914 | Swimlanes nach Thema (Akkordeon, «Ohne Lanes / Eine offen / Alle offen»), Thema im Kartendialog und per Ziehen, MCP `board_set_thema`. Feste Reihenfolge bei gleicher Priorität (nach Id). Diagramme mit Betrachter, fester Platz für das Kontextdiagramm. arc42-Doku angelegt |
