# 2. Systemkontext

![Systemkontext](kontext.drawio.svg)

| Nachbar | Richtung | Was |
|---------|----------|-----|
| Browser | ein | `board.html` (Kanban), `briefings.html` (Verlauf der Refinements), `entscheide.html` (Antworten auf Rückfragen) |
| Agenten per MCP | ein | Werkzeuge `board_*` samt Landkarte, Briefing und Live-Anzeige, Lesen mit `SCOPE_READ`, Schreiben mit `SCOPE_WRITE` |
| deck-CLI | ein | REST `/api/deck/v1`, Pfade und JSON wie Nextcloud-Deck, Bearer-Token je Aufruf |
| App-Hülle (plaintext-root) | Laufzeit | Anmeldung, Mandat, Rollen, Einstellungen, Ablage je Benutzer (`TableStateStore`: Zustand der Lanes), Einstellung `board.spalten` je Mandat (Spalten neuer Boards) |
| drawio-Modul | lose, im Browser | Bild `drawio/api/diagramme/<id>/bild`, Betrachter `nosec/drawio/betrachter.js`. Fehlt es, bleibt das Board benutzbar |
| PostgreSQL | liest/schreibt | Tabellen `board*` (Flyway im Modul) |
| Pushover | aus | Sammelmeldung offener Entscheide |
