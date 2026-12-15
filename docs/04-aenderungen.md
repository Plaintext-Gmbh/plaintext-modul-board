# 4. Änderungsprotokoll

Neueste oben, ein Eintrag je PR. Ältere Änderungen stehen im Git-Verlauf.

| Datum | Karte | Änderung |
|-------|-------|----------|
| 15.12.2026 | 2913 | Landkarte mit Hauptgruppen, Kurznamen, Versionen und Filter, Seite «Briefings», «Briefing live». MCP `board_landkarte`, `board_landkarte_aendern`, `board_briefing_ablegen`, `board_zeigen`. Tabellen `board_gruppe`, `board_landkarte`, `board_briefing` |
| 15.12.2026 | 2914 | REST nimmt das Mandat des Tokens klein geschrieben, wie der MCP-Zugang. Vorher blieb ein per REST angelegtes Board je nach Token unsichtbar |
| 15.12.2026 | 2914 | Dialog «Board einrichten» mit Spalten und Prozessen, Sperre beim Spaltenwechsel mit Grund (REST 409), Ausnahme mit Begründung als Kommentar, MCP `board_list_prozesse` und `board_create_prozess`. Neue Tabellen `board_prozess`, `board_prozess_regel` |
| 15.12.2026 | 2914 | Swimlanes nach Thema (Akkordeon, «Ohne Lanes / Eine offen / Alle offen»), Thema im Kartendialog und per Ziehen, MCP `board_set_thema`. Feste Reihenfolge bei gleicher Priorität (nach Id). Diagramme mit Betrachter, fester Platz für das Kontextdiagramm. arc42-Doku angelegt |
