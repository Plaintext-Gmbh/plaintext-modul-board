# 5. Security

## Rollen und Rechte

- Jeder Zugriff läuft über das Mandat des Aufrufers (`BoardZugriff`). Eine Karte, ein Tag oder eine Spalte aus einem
  fremden Mandat oder von einem anderen Board wird abgelehnt.
- MCP: `@PreAuthorize` mit `SCOPE_READ` oder `SCOPE_WRITE`. REST: Bearer-Token je Aufruf, ohne Sitzung.
- Die Agenten-Tokens laufen unter Daniels Benutzer. Als Autor eines REST-Kommentars steht deshalb der Tokenname.

## Daten

- Titel, Beschreibungen und Kommentare sind Freitext und können interne Angaben enthalten. Keine Geheimnisse in Karten.
- Der Zustand der Lanes liegt je Benutzer in den Benutzereinstellungen der Hülle (nur Tag-Ids).

## Vertrauensgrenzen

- Markdown wird nach dem Rendern immer bereinigt (jsoup). Aus `{drawio:<id>}` gelangen nur Ziffern in eine Adresse.
- Das drawio-Modul prüft Rolle, Mandat und Ablage beim Bild selbst.

## Geheimnisse

Pushover-Zugang im Secret-Backend der App (`board.pushover.app-token`, `board.pushover.user-key`), nie im Log.

## Risiken

- Beschreibungen: Der letzte Schreibende gewinnt. Die Seite führt reine Anhänge zusammen und meldet echte Konflikte.
