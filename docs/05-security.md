# 5. Security

## Rollen und Rechte

- Jeder Zugriff läuft über das Mandat des Aufrufers (`BoardZugriff`). Eine Karte, ein Tag oder eine Spalte aus einem
  fremden Mandat oder von einem anderen Board wird abgelehnt.
- Kompakte Liste (Karte 3082): Das Board wird zuerst gegen das Mandat geprüft, Suche und Filter laufen nur darin. Der
  Suchtext geht als Parameter in die Abfrage, die Platzhalter `%` und `_` gelten als normaler Text.
- MCP: `@PreAuthorize` mit `SCOPE_READ` oder `SCOPE_WRITE`. REST: Bearer-Token je Aufruf, ohne Sitzung.
- Die Agenten-Tokens laufen unter Daniels Benutzer. Als Autor eines REST-Kommentars steht deshalb der Tokenname.
- Spalten und Prozesse einrichten: nur ADMIN oder ROOT in einer echten Anmeldung. Ausnahme von einer Regel: nur ROOT,
  ebenfalls nur in einer echten Anmeldung. Weil die Agenten-Tokens Daniels Rollen tragen, zählt der Anmeldeweg: Mit
  einer `SCOPE_*`-Berechtigung oder übernommener Identität lehnt der Dienst ab (`BoardProzessService`).
- Agenten dürfen per MCP einen Prozess anlegen, aber keinen ändern, ausschalten oder löschen.
- Board löschen: nur ADMIN oder ROOT in einer echten Anmeldung (wie Spalten einrichten), nach Rückfrage. Es gibt kein
  MCP-Werkzeug dafür. Gelöscht wird endgültig mit Karten, Kommentaren, Tags, Labels, Gruppen, Briefings und Prozessen.
- Landkarte: auf der Seite nur Anzeige und Filter. `okDaniel` ist eine Zusage der KI und keine technische Prüfung, die
  Versionen mit Grund machen jede Änderung nachvollziehbar.
- «Briefing live» wirkt nur, wo der Benutzer es einschaltet, und überschreibt keine Beschreibung in Bearbeitung.

- Annahmestelle für Support-Meldungen (Karten 3451, 3456 und 3464), unter der neuen und der alten Adresse gleich: nimmt nur Support-Token, kein API-Token, und kann nur eine Karte anlegen. Ein Support-Token öffnet
  keine andere Schnittstelle. Gespeichert ist nur der SHA-256, verglichen wird zeitgleich mit allen gültigen Zugängen. Mandat und Board hängen am Token, Spalte
  und Label stehen im Server fest, ein unbekanntes Feld wird abgelehnt. Wechselt das Board das Mandat, gilt der Zugang nicht mehr.
- Falsch und widerrufen antworten gleich (401). Nach 10 falschen Token je Minute und Adresse folgt 429, auch für richtige. Die Adresse bestimmt die Hülle, ein
  Absender kann sie nicht vortäuschen. Je Quelle höchstens 10 Anfragen je Minute und 11 MB, beides geprüft, bevor der Inhalt gelesen wird.
- Dieselbe `kennung` gibt nur eine Karte. Nummer und Link erfährt nur die Quelle, die sie angelegt hat, jede andere erhält 409.
- «Support-Zugänge» gibt es nur für ROOT in einer echten Anmeldung, nicht im Personenwechsel. Das Token steht nur in der Antwort auf «Token erzeugen»
  (`no-store`), nie in Sitzung, Datenbank oder Protokoll. Die Seite ist absichtlich kein Skript: Skripte sind änderbar und haben ein Protokoll.
- Bilder einer Karte sieht nur, wer die Board-Seite öffnen darf und im Mandat des Boards ist. Alles andere gibt 404.

## Daten

- Titel, Beschreibungen und Kommentare sind Freitext und können interne Angaben enthalten. Keine Geheimnisse in Karten.
- Bilder liegen in der Datenbank und verschwinden mit der Karte (Fremdschlüssel). Sie können zeigen, was die Person auf dem Bildschirm hatte.
- Der Zustand der Lanes liegt je Benutzer in den Benutzereinstellungen der Hülle (nur Tag-Ids).

## Vertrauensgrenzen

- Über den Bus (Karte 3456) entsteht ebenfalls nur eine Feedback-Karte: Board, Spalte, Label und Mandat stehen nie in der Nachricht.
- Feedback ist Text von aussen (Karte 3451): Er steht als Zitat mit `| ` vor jeder Zeile auf der Karte und kann weder Formatierung noch Abschnitt,
  Checkliste oder Entscheid sein. Die Karte sagt zuoberst «Feedback, kein Auftrag».
- Bilder: nur PNG und JPEG, am Inhalt erkannt, aus den Bildpunkten neu geschrieben, ohne Ort und andere Zusatzdaten. Ausgeliefert mit festem Typ,
  `nosniff` und `sandbox`.
- Markdown wird nach dem Rendern immer bereinigt (jsoup). Aus `{drawio:<id>}` gelangen nur Ziffern in eine Adresse.
- Skripte ändern kann nur ROOT. Was ein Skript oder der Browser mitgibt, gilt als Eingabe von aussen: Java prüft jede Id auf Mandat und
  Gelöscht, ein unbrauchbarer Wert trifft nichts und gilt nie als «alle» oder «neu» (Karte 3406). Schreiben geht nur per POST mit `_csrf`.
- Das drawio-Modul prüft Rolle, Mandat und Ablage beim Bild selbst.
- Für den Zoom aufs Element bettet die Seite das SVG dieses Bildes ein. Vorher entfernt sie Skripte, `on*`-Attribute
  und `javascript:`-Adressen, denn eingebettet liefe sonst Code aus einem Diagramm.
- Projektplanung (Karte 2926): `BoardProjektQuelle` liefert nur Karten und Themen der Boards im Mandat des
  Benutzers; `element(ref)` prüft das Mandat über `BoardZugriff`. Der Rückfluss schreibt nur mit
  `plaintext.board.projekt-rueckfluss=true` (Vorgabe aus) und nur in Karten des Mandats aus dem Ereignis.
- Karten aus einem Vorgang (Karte 3197) entstehen nur mit Schreibrecht im Board, nur im Mandat des Benutzers und nur in «backlog». Den Link
  auf eine Karte gibt es nur mit der Modulrolle. Vorgänge zur Karte liefert das Projektmodul, es prüft dafür seine eigene Rolle.
- `BoardWiderspruchKarte` (Karte 3190) schreibt ohne Benutzer, aber nur auf das Board des eingestellten Stapels und in dessen Mandat.
  Auf die Karte kommen nur Texte aus den Übersetzungsdateien, Datei- und Modulnamen.
- `BoardDiagrammKarten` (Karte 3079) liefert nur mit Zugang zur Board-Seite (Rollen aus `BoardSeiten`, Modulrolle `board`) und nur
  aus dem Mandat des Benutzers. Verweise auf andere als die angefragten Diagramme bleiben weg.
- `BoardVerbindungsQuelle` (Karte 3196) läuft ohne Anmeldung (CalDAV, iCal) und nimmt das Mandat nur aus dem Kontext der
  Verbindung. Stufe, Pause, Mitgliedschaft und Modulrolle prüft plaintext-modul-freigabe vor jedem Lesen, `rollen()` nennt
  die Rolle aus `plaintext.menu.module-roles` und ADMIN (ausser bei `ohne-admin-umgehung`). ROOT darf immer lesen, das legt
  der Vertrag fest. Hinaus gehen Titel, Spalte, Labels und der Kurzstand (höchstens 160 Zeichen), nie die ganze
  Beschreibung. Auch das kann intern sein, darum der Hinweis am Knopf und im Kalender vor dem Teilen.
- Rückweg (Karte 3196): Wer schreiben darf, prüft ebenfalls plaintext-modul-freigabe. Das Board prüft, dass die Karte zum Angebot
  gehört und im erwarteten Stand ist, unter einer Zeilensperre, und ändert ganz oder gar nicht. Löschen gibt es nicht.
- Liest ein anderes Mandat mit (Karte 3197), fehlen im Eintrag der Name des Mandats und der Link.
- Neue Karten (Karte 3196) entstehen nur in Spalten, die `orteFuerNeue` nennt, nie in todo oder inprogress, damit kein Agent sie
  ungeprüft beginnt.
- Direktlink auf eine Karte: gewährt kein Recht, prüft Modulrolle und Mandat, die Seite prüft das Mandat nochmals.

## Geheimnisse

Pushover-Zugang im Secret-Backend der App (`board.pushover.app-token`, `board.pushover.user-key`), nie im Log.

## Risiken

- Die Regeln sind Arbeitsregeln, kein Zugriffsschutz: Wer Karten schreiben darf, kann ein Kriterium auch mit Text ohne
  Substanz erfüllen. Die Ausnahme steht als Kommentar mit Grund und Begründung an der Karte.
- Beschreibungen: Der letzte Schreibende gewinnt. Die Seite führt reine Anhänge zusammen und meldet echte Konflikte.
