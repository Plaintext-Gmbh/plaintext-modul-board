# 3. Anforderungs-Log

Neueste oben.

| Datum | Karte | Anforderung | Analyse / Umsetzung | Stand |
|-------|-------|-------------|---------------------|-------|
| 15.12.2026 | 2914 | «Das Board bekommt Swimlanes, gegliedert nach Themen», als Akkordeon, «wahlweise nur eine Lane aufgeklappt oder alle» | Entscheid Daniel: Thema = ein Tag der Karte, die KI setzt es, von Hand änderbar, sonst «Ohne Thema». Feld `thema` an der Karte, Lanes serverseitig, Zustand je Benutzer und Board | umgesetzt |
| 15.12.2026 | 2914 | Spalten frei definierbar, pro Board bzw. pro Mandat | Dialog «Board einrichten». Die Id der Spalte bleibt beim Umbenennen, darum laufen deck-CLI und Agenten weiter | umgesetzt |
| 15.12.2026 | 2914 | Prozesse: Wechsel mit unerfülltem Kriterium sperren, zeigen was fehlt, Ausnahme nur Daniel mit Begründung | Regel = Eintrittsbedingung einer Spalte, gilt auch beim Überspringen. Geprüft im Dienst, also gleich für Seite, MCP, REST und Import | umgesetzt |
| 15.12.2026 | 2914/2915 | Grafik in der Karte ziehen und zoomen, Kontextdiagramm an festem Platz | Markup für den Betrachter des drawio-Moduls, Platz oben in der Karte | umgesetzt, wirkt mit drawio ab 3.3 |
| 13.12.2026 | 2881 | Frei definierbare Tags, getrennt von den Labels | `board_tag`, Filter in UI und MCP | umgesetzt |
| 12.12.2026 | 2859 | Filter «mit Bild», Nummer im Titel, Priorisieren per Ziehen, Handy-Übersicht | siehe README | umgesetzt |
| 07.12.2026 | 2824 | Entscheidungs-Fluss für Rückfragen | Seite «Entscheide», `board_frage_stellen`, Pushover-Sammler | umgesetzt |
| 2026 | 2193 | Board ersetzt das Nextcloud-Deck | deck-kompatible REST-API, Karten-Ids bleiben | umgesetzt |
