# 3. Anforderungs-Log

Neueste oben.

| Datum | Karte | Anforderung | Analyse / Umsetzung | Stand |
|-------|-------|-------------|---------------------|-------|
| 23.12.2026 | 3079 | Board-Karten und Landkarte als oberste Stockwerke der Seite «Projekt im Raum» | Neuer lesender Vertrag `plaintext-modul-board-api` (`IBoardDiagrammKarten`). Leer ohne Zugang zur Board-Seite, nur eigenes Mandat, nur Verweise auf die angefragten Diagramme | umgesetzt |
| 22.12.2026 | 3046 | Seiten auf die UI-Grundlage bringen: Seitenkopf, Tokens, hell/dunkel, Handy | Karten, Spalten und Dialoge folgten im Dunkelmodus nicht dem Thema, weil die alten Variablen `--surface-*` nicht mehr gesetzt sind. Nur Darstellung, keine Fachlogik | umgesetzt |
| 22.12.2026 | 3015 | Ein Abschnitt schliesst eine Rückfrage nur, wenn er sie meint | In Karte 2976 verschwand eine Frage an Daniel durch einen anderen technischen Entscheid. `BoardFrageService.offeneKoepfe` prüft jetzt Überschrift und Bezugszeile | umgesetzt |
| 17.12.2026 | 2926 | POC Projektplanung: Karten und Themen im Gantt einplanen, Zeiten fliessen über die API zurück in die Karte | `BoardProjektQuelle` setzt `ExterneVorgangQuelle` der `plaintext-modul-projekt-api` um (Karten = Vorgang mit Fälligkeit, Themen = Abschnitt). Rückfluss: Ereignis `VorgangTermineGeaendert` setzt das Ende als Fälligkeit, nur mit `plaintext.board.projekt-rueckfluss=true` (Vorgabe aus, Entscheid im Auftrag Daniels 17.12.2026) | umgesetzt |
| 17.12.2026 | 2920 | Nacharbeiten aus Daniels Test: Fällig-Feld, Board löschen, Lane-Umschalter | Fällig kam nie zum Server (rohes `input` ohne Namen). Board löschen nur ADMIN/ROOT mit Rückfrage. Umschalter liegt ausserhalb des neu gezeichneten Bereichs, jetzt mit eigener Hülle | umgesetzt |
| 17.12.2026 | 2920 | Befunde Live-Briefing (2913): kein Zoom aufs Element, Karte allein ohne Hervorhebung, fremder Titel über der Karte | Zoom: Der Betrachter findet Elemente nur in eingebettetem SVG, die Karte zeigte ein `img`. Jetzt wird das SVG eingebettet (ohne Skripte). Hervorhebung: ein Filter von Hand versteckte die Karte, «Briefing live» hebt ihn dann auf. Titel: Kopf des Dialogs wurde bei Ajax nie neu gezeichnet, jetzt fest «Karte» | umgesetzt |
| 17.12.2026 | 2920 | Wünsche Live-Briefing (2913): scrollen und zu Abschnitt springen, Grafik im Vollbild, Lanes und Gruppen zuklappen, Karte schliessen, Dialog auf dem iPad breiter und weiter oben | `board_zeigen` mit `abschnitt`, `scrollen` (Pixel je Sekunde), `vollbild`, `lane`, `nurDas`. Schliessen: Aufruf ohne `oeffnen`. Dialog bis 72rem breit, oben am Rand | umgesetzt |
| 15.12.2026 | 2913 | Landkarte, die man per Stimme sagen kann: Spalte, Gruppe, Karte auf Nachfrage, done nur aus der Sitzung | `board_landkarte`, Standard Ebene 2. Für done zählt die letzte Änderung der Karte, nicht der Wechsel selbst | umgesetzt |
| 15.12.2026 | 2913 | Landkarte lernt mit, grosse Umbauten nur mit Okay | Einordnen und Kurznamen frei, Gruppen nur mit `okDaniel`. Jede Änderung ist eine Version mit Grund | umgesetzt |
| 15.12.2026 | 2913 | Briefing-Doku auf der Modulseite, Briefing am offenen Board | Seite «Briefings», Schalter «Briefing live», `board_zeigen` | umgesetzt |
| 15.12.2026 | 2914 | «Das Board bekommt Swimlanes, gegliedert nach Themen», als Akkordeon, «wahlweise nur eine Lane aufgeklappt oder alle» | Entscheid Daniel: Thema = ein Tag der Karte, die KI setzt es, von Hand änderbar, sonst «Ohne Thema». Feld `thema` an der Karte, Lanes serverseitig, Zustand je Benutzer und Board | umgesetzt |
| 15.12.2026 | 2914 | Spalten frei definierbar, pro Board bzw. pro Mandat | Dialog «Board einrichten». Die Id der Spalte bleibt beim Umbenennen, darum laufen deck-CLI und Agenten weiter | umgesetzt |
| 15.12.2026 | 2914 | Prozesse: Wechsel mit unerfülltem Kriterium sperren, zeigen was fehlt, Ausnahme nur Daniel mit Begründung | Regel = Eintrittsbedingung einer Spalte, gilt auch beim Überspringen. Geprüft im Dienst, also gleich für Seite, MCP, REST und Import | umgesetzt |
| 15.12.2026 | 2914/2915 | Grafik in der Karte ziehen und zoomen, Kontextdiagramm an festem Platz | Markup für den Betrachter des drawio-Moduls, Platz oben in der Karte | umgesetzt, wirkt mit drawio ab 3.3 |
| 13.12.2026 | 2881 | Frei definierbare Tags, getrennt von den Labels | `board_tag`, Filter in UI und MCP | umgesetzt |
| 12.12.2026 | 2859 | Filter «mit Bild», Nummer im Titel, Priorisieren per Ziehen, Handy-Übersicht | siehe README | umgesetzt |
| 07.12.2026 | 2824 | Entscheidungs-Fluss für Rückfragen | Seite «Entscheide», `board_frage_stellen`, Pushover-Sammler | umgesetzt |
| 2026 | 2193 | Board ersetzt das Nextcloud-Deck | deck-kompatible REST-API, Karten-Ids bleiben | umgesetzt |
