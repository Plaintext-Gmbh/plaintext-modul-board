# plaintext-modul-board

Kanban-Board für Plaintext-Anwendungen (Karte 2193): Boards, sortierbare Stapel mit
WIP-Limit, Karten (Titel, Markdown-Beschreibung, Reihenfolge/Priorität, Fälligkeit,
Labels, Bearbeiter), Kommentare. Ersetzt das Nextcloud-Deck des «Plaintext-Backlog» —
die Karten-IDs aus dem Deck bleiben bei der Migration gleich.

REST-API deck-kompatibel: `~/scripts/deck` (Backend-Schalter `backend=nextcloud|app`)
spricht dieselben Endpunkte gegen die App; MCP-Werkzeuge (`board_*`) steuern das
Board natuerlichsprachlich — SCOPE_READ zum Lesen, SCOPE_WRITE zum Schreiben.

Offen, MPL-2.0.

## Einbau in eine Plaintext-App

1. **Abhängigkeit** (Version siehe Releases):

   ```xml
   <dependency>
       <groupId>ch.plaintext</groupId>
       <artifactId>plaintext-modul-board</artifactId>
       <version>1.0.0</version>
   </dependency>
   ```

2. **Fertig.** Das Modul meldet sich selbst (`BoardAutoConfiguration`,
   `META-INF/spring/…AutoConfiguration.imports`): REST-API unter `/api/deck/v1`,
   MCP-Werkzeuge (`board_list_boards`, `board_list_stacks`, `board_get_card`,
   `board_create_card`, `board_move_card`, `board_append_description`,
   `board_add_comment`, `board_set_label`), Tabellen per Flyway (`db/migration`);
   die Seiten «Kanban», «Entscheide» und «Briefings» als Skripte. Dafür braucht die Instanz
   `plaintext-modul-skripte` ab 1.1.1 (Karte 3406), ohne startet diese Fassung nicht.

3. **Zugriff für Skripte/Agenten:** API-Token (ADMIN-Scope) als
   `Authorization: Bearer <token>`, wie die anderen MCP-/REST-Werkzeuge der App.

## Support-Meldungen annehmen (Karten 3451, 3456 und 3464)

`POST /api/board/v1/support` legt aus einer anderen Anwendung eine Karte in der Spalte `vorrat` an, mit Label `Feedback`. Mehr kann sie nicht.

- **Einschalten:** ROOT erzeugt unter «Board → Support-Zugänge» je Quelle ein Token für ein Mandat und Board. Es erscheint genau einmal, gespeichert ist nur sein
  Prüfwert. Widerrufen geht dort auch. Zum Ersetzen denselben Namen nehmen, dann gilt das neue Token als dieselbe Quelle.
- **Zugang aus der Umgebung:** gilt weiterhin, mit `plaintext.board.feedback.board` (Id des Boards) und `plaintext.board.feedback.pruefwert` (SHA-256 des Tokens als
  Hex, `openssl rand -hex 32`).
- **Aufruf:** JSON, Token im Kopf `X-Support-Schluessel`, nur von Server zu Server. Pflicht: `kennung` (UUID), `art` (`FEHLER`,
  `VERBESSERUNG`, `FRAGE` oder `IDEE`), `titel`, `beschreibung`, `modul`, `seite`, `autor`. Freiwillig: `version`, `angesehenAls`, `fenster`, `darstellung`, `bilder`.
- **Alte Namen:** `POST /api/board/v1/feedback` mit dem Kopf `X-Feedback-Schluessel` gilt unverändert weiter, mit denselben Token.
- **Bilder:** höchstens 3, PNG oder JPEG als Base64, je 5 MB, die ganze Anfrage 11 MB.
- **Antwort:** 201 oder, bei schon bekannter `kennung`, 200, beide mit `nummer` und `link`. Nochmals senden ist darum immer erlaubt.
  Hat eine andere Quelle dieselbe `kennung` benutzt: 409 ohne Nummer. Falsches oder widerrufenes Token: 401, nach 10 falschen je Minute und Adresse 429.
- **Testen:** `{"probe": true}` legt nichts an und antwortet mit `app`, `mandat` und `board` des Tokens.
- **Aus derselben Anwendung** (Karte 3456) geht es über den Bus: `IFeedbackAnBoard.Meldung` senden, `FeedbackErgebnis` kommt zurück. Gleiche Prüfung, kein
  Schlüssel, es genügt `plaintext.board.feedback.board`. `IFeedbackAnBoard.Probe` prüft die Einrichtung, ohne eine Karte anzulegen.

## Karten suchen und auflisten per MCP (Karte 3082)

`board_list_stacks` liefert eine kompakte Liste: `spalten` (Id, Titel, Treffer), `gesamt`, `karten` (Id, Titel, Spalte,
Labels, Tags, Kurzstand) und `naechsteSeite`. Die Beschreibung liefert nur `board_get_card`.

- **Seiten:** `limit` (Vorgabe 50, höchstens 100). Den Wert `naechsteSeite` als `seite` mitgeben, bis er fehlt. Kommt
  dabei eine andere Karte dazu oder weg, fehlt nichts und nichts ist doppelt. Nur eine Karte, die selbst den Platz wechselt,
  kann zweimal oder gar nicht erscheinen.
- **Filter, gelten zusammen:** `tag` oder `tags` (alle, mit `einTagGenuegt` eines), `spalte`, `label`, `suche` (wörtlich in
  Titel oder Beschreibung).
- **«done»** nur mit `spalte: done` oder `mitDone`. Archivierte Karten fehlen immer.
- **Kurzstand:** Anfang des letzten Abschnitts `## …`, ohne «Messung» und «Kontext-Diagramm».

## Entscheidungs-Fluss (Karte 2824, ab 1.1.0)

Agenten stellen Daniel Entscheidungsfragen an einer Karte; Daniel antwortet auf dem Handy
oder in der Webapp mit einem Tipp:

- **MCP** `board_frage_stellen(cardId, frage, optionen, empfehlung, agent)` hängt einen Abschnitt
  `## Rückfrage (<agent>, <zeit>)` mit nummerierten Optionen und Empfehlung an die Karte und
  setzt das Label `Entscheid offen`. `board_update_card` (Titel, Fälligkeit) und
  `board_remove_label` ergänzen die Werkzeuge.
- **Seite «Entscheide»** (`entscheide.html`, mobil-erst, auch im Menü): je offener Karte Frage,
  nummerierte Optionen als Tippflächen (Empfehlung vorgewählt), optionales Detail,
  «Entscheid senden» → Abschnitt `## Entscheid Daniel (<zeit>)` mit `Option n: <Text>` in der
  Karte, Label wechselt auf `Entscheid gefallen`. Derselbe Block steckt im Kartendialog; dort
  sind neu auch Labels und Fälligkeit editierbar.
- **Mehrere Fragen an einer Karte** (Karten 2941, 3015): Ein Abschnitt `## Entscheid…` mit der Zeile
  `Zur Rückfrage (<agent>, <zeit>)` beantwortet genau diese Rückfrage. Ohne diese Zeile beantwortet
  nur `## Entscheid Daniel` (auch `## Entscheide Daniel`) die jüngste davor noch offene; andere
  Entscheide, zum Beispiel `## Entscheid im Auftrag Daniels`, lassen sie offen.
  Seite und Kartendialog zeigen die jüngste offene Frage; der Entscheid nennt sie mit `Zur Rückfrage (<agent>, <zeit>)`. `Entscheid offen` bleibt, bis
  keine Rückfrage der Karte mehr offen ist; `Entscheid gefallen` kommt mit jeder Antwort.
  Grenze: Eine alte Rückfrage, die nie einen solchen Entscheid bekam, gilt als offen und
  erscheint nach der nächsten Antwort wieder auf der Seite.
- **Entscheid ausserhalb der Seite** (Karte 2969): Kommt der Entscheid per
  `deck append` oder MCP (Chat, Widget), wechselt das Label beim Schreiben der Beschreibung
  ebenso auf `Entscheid gefallen`, wenn genau diese Änderung die letzte offene Rückfrage
  beantwortet. Andere Nachträge lassen das Label stehen. Trägt eine Karte `Entscheid offen` ohne
  offene Rückfrage im lesbaren Format, zeigt die Seite sie mit «Rückfrage nicht lesbar».
- **Pushover-Sammler** (PlaintextCron, Takt jede Minute): sendet gesammelt höchstens alle
  `board.pushover.intervall_min` Minuten (Vorgabe 30) eine Nachricht «n offene Entscheide» mit
  Link, nachts nicht (Ruhezeit `board.pushover.ruhe_von`–`ruhe_bis`, Vorgabe 22:00–07:00) —
  aufgelaufene kommen als eine Nachricht um 07:00. Schalter `board.pushover.aktiv`,
  Link `board.pushover.link`; der Zeitpunkt der letzten Nachricht steht in
  `board.pushover.letzte_nachricht` (kein Doppelversand nach Neustart). Alles Einstellungen der
  App (`set_setting`), Zeitzone Europe/Zurich.
- **Pushover-Zugang** aus dem Secret-Backend der App (Root → Secrets):
  `board.pushover.app-token` und `board.pushover.user-key` (per `set_secret` setzen; die Werte
  liegen im Vault und sind dieselben wie beim Werkzeug build-pushover). Sie werden nie geloggt.

## Entwicklung

```bash
mvn verify   # braucht Erreichbarkeit von maven.plaintext.ch (LAN) für den root-Parent
```

Der Parent ist `plaintext-root-parent`; alle root-Teile sind `provided` — die
Zielanwendung bringt sie mit. Die Modul-Version ist unabhängig von der root-Version.
