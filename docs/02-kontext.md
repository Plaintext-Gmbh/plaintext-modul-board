# 2. Systemkontext

![Systemkontext](kontext.drawio.svg)

| Nachbar | Richtung | Was |
|---------|----------|-----|
| Browser | ein | `board.html` (Kanban), `briefings.html` (Verlauf der Refinements), `entscheide.html` (Antworten auf Rückfragen) |
| Agenten per MCP | ein | Werkzeuge `board_*` samt Landkarte, Briefing und Live-Anzeige, Lesen mit `SCOPE_READ`, Schreiben mit `SCOPE_WRITE` |
| deck-CLI | ein | REST `/api/deck/v1`, Pfade und JSON wie Nextcloud-Deck, Bearer-Token je Aufruf |
| Modul support | ein/aus | Bus: `IFeedbackAnBoard` herein, `FeedbackErgebnis` zurück, legt nur Karten an (Karte 3456) |
| Andere Anwendung (Support) | ein | `POST /api/board/v1/support` mit eigenem Token je Quelle, legt nur Karten an; `/api/board/v1/feedback` gilt weiter (Karten 3451, 3456 und 3464) |
| App-Hülle (plaintext-root) | Laufzeit | Anmeldung, Mandat, Rollen, Einstellungen, Ablage je Benutzer (`TableStateStore`: Zustand der Lanes), Einstellung `board.spalten` je Mandat (Spalten neuer Boards) |
| `plaintext-modul-skripte` | führt aus | `SkriptModul` (`BoardSeiten`), Dateien unter `META-INF/plaintext/skripte/board/`: Seiten, Menü und «Skripte» (nur ROOT) |
| drawio-Modul | lose, im Browser | Bild `drawio/api/diagramme/<id>/bild`, Betrachter `nosec/drawio/betrachter.js`. Fehlt es, bleibt das Board benutzbar |
| PostgreSQL | liest/schreibt | Tabellen `board*` (Flyway im Modul) |
| Projektplanung (`plaintext-modul-projekt-api`) | lose, über den Vertrag | `BoardProjektQuelle` bietet Karten und Themen zum Einplanen an; das Ereignis `VorgangTermineGeaendert` setzt die Fälligkeit, nur mit `plaintext.board.projekt-rueckfluss=true` (Karte 2926) |
| plaintext-modul-freigabe | lose, über den Vertrag in root | `VerbindungsQuelle`, typ `board`: Boards, Spalten und Labels zur Auswahl, Karten mit Fälligkeit zum Lesen (Karte 3196) |
| root (`/deeplink`) | ein | `DeepLinkTarget`, type `boardkarte`: Link aus dem Kalender auf eine Karte |
| Übersetzungen (`plaintext-admin-i18n` in root) | ein, über den Bus | `I18nSeedsRead` nach jedem Start: `BoardWiderspruchKarte` führt eine einzige offene Karte mit den Widersprüchen und vermerkt aufgelöste, nur mit `plaintext.board.widerspruch-stapel=<Stapel-Id>` (Karte 3190) |
| drawio-Modul, Seite «Projekt im Raum» (`plaintext-modul-board-api`) | lose, über den Vertrag | `BoardDiagrammKarten` liefert Karten mit `{drawio:<id>}` und die Spalten mit Anzahl, nur lesend (Karte 3079) |
| Pushover | aus | Sammelmeldung offener Entscheide |
