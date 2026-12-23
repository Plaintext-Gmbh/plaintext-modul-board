/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.mcp;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson;
import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardDeckJson.CommentJson;
import ch.plaintext.board.BoardDeckService;
import ch.plaintext.board.BoardFrageService;
import ch.plaintext.board.BoardLandkarteService;
import ch.plaintext.board.BoardLandkarteService.Briefing;
import ch.plaintext.board.BoardLandkarteService.GruppeNeu;
import ch.plaintext.board.BoardLandkarteService.Landkarte;
import ch.plaintext.board.BoardListeService;
import ch.plaintext.board.BoardListeService.Filter;
import ch.plaintext.board.BoardListeService.Liste;
import ch.plaintext.board.BoardLiveService;
import ch.plaintext.board.BoardLiveService.Zeige;
import ch.plaintext.board.BoardProzessService;
import ch.plaintext.board.BoardProzessService.ProzessInfo;
import ch.plaintext.board.BoardProzessService.RegelNeu;
import ch.plaintext.mcp.McpLiterale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * MCP-Tools fuer das Kanban-Board (Karte 2193): natuerlichsprachliche Board-Arbeit ohne REST-Aufrufe.
 * Das Mandat kommt ausschliesslich aus {@link PlaintextSecurity} — es ist kein Mandats-Parameter
 * erlaubt; das Scoping erledigt der {@link BoardDeckService}. Die Karten-Ids entsprechen nach der
 * Migration (Phase 2) den Nextcloud-Deck-Ids — Agenten und Memories verweisen unveraendert darauf.
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class BoardMcpTools {

    private final BoardDeckService service;
    private final BoardListeService listeService;
    private final BoardFrageService frageService;
    private final BoardProzessService prozessService;
    private final BoardLandkarteService landkarteService;
    private final BoardLiveService liveService;
    private final PlaintextSecurity security;

    // ── Tools ──────────────────────────────────────────────

    @McpTool(name = "board_list_boards",
            description = "Listet die Kanban-Boards des eigenen Mandats: id und Titel. Ein Mandat kann mehrere "
            + "Boards haben (Plaintext-Backlog: Backlog und System); ein anderes Mandat braucht einen Token jenes Mandats.")
    @PreAuthorize("hasAuthority('SCOPE_READ')")
    public List<BoardJson> listBoards() {
        log.info("MCP: board_list_boards mandat={}", security.getMandat());
        return demaskiert("board_list_boards", () -> service.boards(security.getMandat()));
    }

    @McpTool(name = "board_list_stacks",
            description = "Kompakte, seitenweise Kartenliste eines Boards (Karte 3082). spalten: alle Stapel mit id, "
            + "Titel und Zahl der Treffer. karten: id, Titel, Spalte, Labels, Tags und kurzstand (Anfang des letzten "
            + "Abschnitts der Karte), in der Reihenfolge des Boards. Die ganze Beschreibung liefert nur board_get_card. "
            + "Die Filter gelten zusammen. Ist naechsteSeite gesetzt, denselben Aufruf mit seite=naechsteSeite "
            + "wiederholen, bis sie fehlt; gesamt zaehlt ueber alle Seiten. Die Spalte done fehlt ohne spalte='done' "
            + "oder mitDone=true, ihre Treffer stehen trotzdem in spalten. Archivierte Karten fehlen immer. "
            + "boardId weglassen, wenn das Mandat genau ein Board hat.")
    @PreAuthorize("hasAuthority('SCOPE_READ')")
    public Liste listStacks(
            @McpToolParam(required = false,
                    description = "Board-Id (siehe board_list_boards); null/leer = das einzige Board des "
                    + "Mandats — Fehler, wenn es mehrere gibt") Long boardId,
            @McpToolParam(required = false,
                    description = "Ein Tag, z. B. 'Rizenbach' (Gross-/Kleinschreibung egal); mehrere mit tags")
                    String tag,
            @McpToolParam(required = false,
                    description = "Mehrere Tags (siehe board_list_tags): nur Karten, die alle tragen") List<String> tags,
            @McpToolParam(required = false,
                    description = "true = eines der Tags genuegt; Vorgabe false = alle noetig") Boolean einTagGenuegt,
            @McpToolParam(required = false, description = "Nur diese Spalte (Titel), z. B. 'todo'") String spalte,
            @McpToolParam(required = false, description = "Nur Karten mit diesem Label (Titel), z. B. 'Blockiert'")
                    String label,
            @McpToolParam(required = false,
                    description = "Text, der woertlich in Titel oder Beschreibung vorkommt (Gross-/Kleinschreibung "
                    + "egal). Mehrere Woerter gelten als eine zusammenhaengende Stelle") String suche,
            @McpToolParam(required = false, description = "true = auch Karten der Spalte done; Vorgabe false")
                    Boolean mitDone,
            @McpToolParam(required = false, description = "naechsteSeite aus der vorigen Antwort; leer = erste Seite")
                    String seite,
            @McpToolParam(required = false, description = "Karten je Seite, 1 bis 100, Vorgabe 50") Integer limit) {
        log.info("MCP: board_list_stacks boardId={} tag={} tags={} spalte={} label={} seite={} limit={} mandat={}",
                boardId, tag, tags, spalte, label, seite, limit, security.getMandat());
        return demaskiert("board_list_stacks", () -> {
            List<String> alleTags = new ArrayList<>(tags == null ? List.of() : tags);
            alleTags.add(tag);
            return listeService.liste(board(boardId), new Filter(spalte, alleTags, Boolean.TRUE.equals(einTagGenuegt),
                    label, suche, Boolean.TRUE.equals(mitDone)), seite, limit, security.getMandat());
        });
    }

    @McpTool(name = "board_list_tags",
            description = "Listet die frei definierbaren Tags des Boards (id, Titel, Karte 2881) — "
            + "die Gruppierungs-Markierungen der Karten, getrennt von den farbigen Status-Labels. "
            + "boardId weglassen, wenn das Mandat genau ein Board hat.")
    @PreAuthorize("hasAuthority('SCOPE_READ')")
    public List<BoardDeckJson.TagJson> listTags(
            @McpToolParam(required = false,
                    description = "Board-Id (siehe board_list_boards); null/leer = das einzige Board des "
                    + "Mandats — Fehler, wenn es mehrere gibt") Long boardId) {
        log.info("MCP: board_list_tags boardId={} mandat={}", boardId, security.getMandat());
        return demaskiert("board_list_tags", () -> service.tags(board(boardId), security.getMandat()));
    }

    @McpTool(name = "board_get_card",
            description = "Liefert eine Karte vollstaendig: id, Titel, Beschreibung, Stapel, Reihenfolge, "
            + "Faelligkeitsdatum, Labels und ALLE Kommentare (neueste zuletzt).")
    @PreAuthorize("hasAuthority('SCOPE_READ')")
    public CardInfo getCard(
            @McpToolParam(description = "Karten-Id (entspricht der Deck-Id)") Long cardId) {
        log.info("MCP: board_get_card cardId={} mandat={}", cardId, security.getMandat());
        return demaskiert("board_get_card", () -> {
            pflicht(cardId, "cardId");
            return new CardInfo(service.card(cardId, security.getMandat()),
                    service.comments(cardId, security.getMandat()));
        });
    }

    @McpTool(name = "board_create_card",
            description = "Legt eine neue Karte im gegebenen Stapel an (Titel Pflicht, Beschreibung "
            + "Markdown). Ohne Reihenfolge landet die Karte am Stapelende. Der Titel bekommt hinten «-<id>» "
            + "(fehlt die Nummer). Liefert die angelegte Karte.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson createCard(
            @McpToolParam(description = "Stapel-Id (siehe board_list_stacks)") Long stackId,
            @McpToolParam(description = "Kartentitel") String titel,
            @McpToolParam(required = false, description = "Beschreibung (Markdown), optional") String beschreibung,
            @McpToolParam(required = false,
                    description = "Position im Stapel (0 = oben); ohne Angabe ans Ende") Integer reihenfolge) {
        log.info("MCP: board_create_card stackId={} mandat={}", stackId, security.getMandat());
        return demaskiert("board_create_card", () -> {
            pflicht(stackId, "stackId");
            if (titel == null || titel.isBlank()) {
                throw new IllegalArgumentException("titel darf nicht leer sein");
            }
            return service.createCard(stackId, titel.trim(),
                    McpLiterale.ohneNullLiteral(beschreibung), reihenfolge, null, security.getMandat());
        });
    }

    @McpTool(name = "board_move_card",
            description = "Verschiebt eine Karte in einen anderen Stapel (z.B. todo -> inprogress -> done) "
            + "und/oder an eine neue Position. Ohne Reihenfolge ans Stapelende. Ist am Board ein Prozess aktiv "
            + "(board_list_prozesse) und fehlt etwas, ist der Wechsel gesperrt und die Meldung nennt, was fehlt: "
            + "erst erfuellen, dann nochmals verschieben. Eine Ausnahme macht nur Daniel auf der Board-Seite.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public String moveCard(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Ziel-Stapel-Id (siehe board_list_stacks)") Long zielStackId,
            @McpToolParam(required = false,
                    description = "Position im Zielstapel (0 = oben); ohne Angabe ans Ende") Integer reihenfolge) {
        log.info("MCP: board_move_card cardId={} zielStackId={} mandat={}", cardId, zielStackId,
                security.getMandat());
        return demaskiert("board_move_card", () -> {
            pflicht(cardId, "cardId");
            pflicht(zielStackId, "zielStackId");
            service.moveCard(cardId, zielStackId, reihenfolge == null ? 999 : reihenfolge, security.getMandat());
            return "Karte " + cardId + " nach Stapel " + zielStackId + " verschoben";
        });
    }

    @McpTool(name = "board_append_description",
            description = "Haengt Text an die Beschreibung einer Karte an (bestehender Text, Leerzeile, "
            + "neuer Text) — der uebliche Weg fuer Fortschritts-/Arbeitsnotizen an einer Karte. "
            + "Liefert die Karte mit der neuen Beschreibung.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson appendDescription(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Anzuhaengender Text") String text) {
        log.info("MCP: board_append_description cardId={} mandat={}", cardId, security.getMandat());
        return demaskiert("board_append_description", () -> {
            pflicht(cardId, "cardId");
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("text darf nicht leer sein");
            }
            return service.appendDescription(cardId, text.trim(), security.getMandat());
        });
    }

    @McpTool(name = "board_add_comment",
            description = "Schreibt einen Kommentar an eine Karte — sichtbar fuer alle Board-Nutzer, "
            + "Autor ist der aktuelle Benutzer. Liefert den angelegten Kommentar.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CommentJson addComment(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Kommentartext") String text) {
        log.info("MCP: board_add_comment cardId={} mandat={}", cardId, security.getMandat());
        return demaskiert("board_add_comment", () -> {
            pflicht(cardId, "cardId");
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("text darf nicht leer sein");
            }
            return service.addComment(cardId, text.trim(), String.valueOf(security.getId()),
                    security.getUser(), security.getMandat());
        });
    }

    @McpTool(name = "board_set_label",
            description = "Setzt ein Label an eine Karte — nach Titel gesucht, auf dem Board angelegt, "
            + "wenn es noch fehlt (Farbe nur beim Anlegen relevant, Hex ohne '#'). Bereits gesetzte "
            + "Labels bleiben. Liefert die Karte mit allen Labels.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson setLabel(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Label-Titel, z.B. 'kimi' oder 'Bug'") String titel,
            @McpToolParam(required = false,
                    description = "Farbe beim Anlegen, Hex ohne '#' (Vorgabe 999999 = grau)") String farbe) {
        log.info("MCP: board_set_label cardId={} titel={} mandat={}", cardId, titel, security.getMandat());
        return demaskiert("board_set_label", () -> {
            pflicht(cardId, "cardId");
            if (titel == null || titel.isBlank()) {
                throw new IllegalArgumentException("titel darf nicht leer sein");
            }
            return service.setLabel(cardId, titel.trim(), McpLiterale.ohneNullLiteral(farbe),
                    security.getMandat());
        });
    }

    // ── Entscheidungs-Fluss (Karte 2824) ───────────────────

    @McpTool(name = "board_frage_stellen",
            description = "Stellt Daniel eine Entscheidungsfrage an einer Karte: haengt einen Abschnitt "
            + "'## Rückfrage (<agent>, <zeit>)' mit der Frage, nummerierten Optionen und der empfohlenen "
            + "Option an die Beschreibung und setzt das Label 'Entscheid offen'. Daniel antwortet auf der "
            + "Seite entscheide.html (Handy oder Webapp); die Antwort landet als Abschnitt "
            + "'## Entscheid Daniel' in der Karte, das Label wechselt auf 'Entscheid gefallen'. "
            + "Benachrichtigung laeuft gesammelt ueber den Pushover-Sammler — dieses Werkzeug sendet "
            + "selbst nichts. Warten auf die Antwort: warte-und-melde --entscheid <karte>.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson frageStellen(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Die Frage an Daniel (Markdown, kurz und konkret)") String frage,
            @McpToolParam(description = "Antwort-Optionen in der Reihenfolge der Nummerierung, 2 bis 9; "
                    + "der Aufrufer empfiehlt eine davon") List<String> optionen,
            @McpToolParam(description = "Nummer der empfohlenen Option (1 = erste Option)") Integer empfehlung,
            @McpToolParam(description = "Name des fragenden Agenten, z.B. 'kimi-0261' — erscheint im "
                    + "Abschnitt und im Verlauf") String agent) {
        log.info("MCP: board_frage_stellen cardId={} agent={} mandat={}", cardId, agent, security.getMandat());
        return demaskiert("board_frage_stellen", () -> {
            pflicht(cardId, "cardId");
            return frageService.frageStellen(cardId, frage, optionen, empfehlung, agent, security.getMandat());
        });
    }

    @McpTool(name = "board_update_card",
            description = "Aendert Titel und/oder Faelligkeit einer Karte. Mindestens eines der beiden "
            + "Felder angeben; nicht angegebene Felder bleiben unveraendert. Beschreibung aendern: "
            + "board_append_description.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson updateCard(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(required = false, description = "Neuer Titel, optional") String titel,
            @McpToolParam(required = false,
                    description = "Faelligkeit als ISO-Instant (2026-12-10T00:00:00Z) oder Datum "
                    + "(2026-12-10); leerer Text loescht die Faelligkeit") String faelligkeit) {
        log.info("MCP: board_update_card cardId={} mandat={}", cardId, security.getMandat());
        return demaskiert("board_update_card", () -> {
            pflicht(cardId, "cardId");
            String f = McpLiterale.ohneNullLiteral(faelligkeit);
            if ((titel == null || titel.isBlank()) && f == null) {
                throw new IllegalArgumentException("titel oder faelligkeit angeben");
            }
            return service.updateCard(cardId, titel == null || titel.isBlank() ? null : titel.trim(),
                    f, security.getMandat());
        });
    }

    @McpTool(name = "board_remove_label",
            description = "Entfernt ein Label von einer Karte (gesucht per Titel, Gross-/Kleinschreibung "
            + "egal). Andere Labels bleiben. Liefert die Karte mit den verbleibenden Labels.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson removeLabel(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Label-Titel, z.B. 'Entscheid gefallen'") String titel) {
        log.info("MCP: board_remove_label cardId={} titel={} mandat={}", cardId, titel, security.getMandat());
        return demaskiert("board_remove_label", () -> {
            pflicht(cardId, "cardId");
            if (titel == null || titel.isBlank()) {
                throw new IllegalArgumentException("titel darf nicht leer sein");
            }
            return service.removeLabelByTitel(cardId, titel.trim(), security.getMandat());
        });
    }

    // ── Tags (Karte 2881): frei definierbar, on the fly, getrennt von den Status-Labels ──

    @McpTool(name = "board_set_tag",
            description = "Setzt ein frei definierbares Tag an eine Karte — nach Titel gesucht, auf dem "
            + "Board angelegt, wenn es noch fehlt (on the fly, z. B. 'Rizenbach'). Tags sind von den "
            + "farbigen Status-Labels getrennt und tragen keine Farbe. Bereits gesetzte Tags bleiben. "
            + "Das erste Tag einer Karte ohne Thema wird ihr Thema (Swimlane), siehe board_set_thema. "
            + "Liefert die Karte mit allen Tags.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson setTag(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Tag-Titel, frei waehlbar") String tag) {
        log.info("MCP: board_set_tag cardId={} tag={} mandat={}", cardId, tag, security.getMandat());
        return demaskiert("board_set_tag", () -> {
            pflicht(cardId, "cardId");
            if (tag == null || tag.isBlank()) {
                throw new IllegalArgumentException("tag darf nicht leer sein");
            }
            return service.setTag(cardId, tag.trim(), security.getMandat());
        });
    }

    @McpTool(name = "board_set_thema",
            description = "Setzt das Thema einer Karte (Karte 2914): die Swimlane, in der sie auf dem Board liegt. "
            + "Das Thema ist eines ihrer Tags und wird bei Bedarf angelegt; die uebrigen Tags bleiben. Eine Karte "
            + "hat hoechstens ein Thema. Leeres thema = Lane 'Ohne Thema'. Vorhandene Themen: board_list_tags. "
            + "Liefert die Karte.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson setThema(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(required = false, description = "Thema, z. B. 'Rizenbach'; leer = ohne Thema") String thema) {
        log.info("MCP: board_set_thema cardId={} thema={} mandat={}", cardId, thema, security.getMandat());
        return demaskiert("board_set_thema", () -> {
            pflicht(cardId, "cardId");
            return service.setThema(cardId, McpLiterale.ohneNullLiteral(thema), security.getMandat());
        });
    }

    @McpTool(name = "board_remove_tag",
            description = "Entfernt ein Tag von einer Karte (gesucht per Titel, Gross-/Kleinschreibung "
            + "egal). Das Tag bleibt als Board-Tag bestehen (andere Karten koennen es tragen). "
            + "Liefert die Karte mit den verbleibenden Tags.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public CardJson removeTag(
            @McpToolParam(description = "Karten-Id") Long cardId,
            @McpToolParam(description = "Tag-Titel, z.B. 'Rizenbach'") String tag) {
        log.info("MCP: board_remove_tag cardId={} tag={} mandat={}", cardId, tag, security.getMandat());
        return demaskiert("board_remove_tag", () -> {
            pflicht(cardId, "cardId");
            if (tag == null || tag.isBlank()) {
                throw new IllegalArgumentException("tag darf nicht leer sein");
            }
            return service.removeTagByTitel(cardId, tag.trim(), security.getMandat());
        });
    }

    // ── Prozesse (Karte 2914) ──────────────────────────────

    @McpTool(name = "board_list_prozesse",
            description = "Listet die Prozesse eines Boards mit ihren Regeln (Karte 2914). Eine Regel gilt fuer jeden "
            + "Wechsel vorwaerts in ihre Spalte oder ueber sie hinweg; nur aktive Prozesse sperren.")
    @PreAuthorize("hasAuthority('SCOPE_READ')")
    public List<ProzessInfo> listProzesse(
            @McpToolParam(required = false,
                    description = "Board-Id (siehe board_list_boards); null/leer = das einzige Board des "
                    + "Mandats — Fehler, wenn es mehrere gibt") Long boardId) {
        log.info("MCP: board_list_prozesse boardId={} mandat={}", boardId, security.getMandat());
        return demaskiert("board_list_prozesse",
                () -> prozessService.prozesse(board(boardId), security.getMandat()));
    }

    @McpTool(name = "board_create_prozess",
            description = "Legt an einem Board einen Prozess mit Regeln fuer den Spaltenwechsel an (Karte 2914), "
            + "ohne aktiv ausgeschaltet. Aendern, ein-/ausschalten und loeschen geht nur auf der Board-Seite. "
            + "aktiv=true nur im Auftrag Daniels: der Prozess sperrt sofort auch Agenten.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public ProzessInfo createProzess(
            @McpToolParam(description = "Board-Id (siehe board_list_boards)") Long boardId,
            @McpToolParam(description = "Titel des Prozesses") String titel,
            @McpToolParam(description = "Regeln: spalte (Titel oder Id der Spalte, deren Eintritt geprueft wird), "
                    + "kriterium (ABSCHNITT, CHECKLISTE, CHECKLISTE_ABGEHAKT, BEARBEITER, LABEL, OHNE_LABEL) und wert "
                    + "(Abschnitt oder Label; bei CHECKLISTE und CHECKLISTE_ABGEHAKT der Abschnitt, sonst zaehlt die ganze Karte)") List<RegelNeu> regeln,
            @McpToolParam(required = false, description = "Sofort einschalten, Vorgabe false") Boolean aktiv) {
        log.info("MCP: board_create_prozess boardId={} aktiv={} mandat={}", boardId, aktiv, security.getMandat());
        return demaskiert("board_create_prozess", () -> {
            pflicht(boardId, "boardId");
            return prozessService.prozessAnlegen(boardId, titel, regeln, Boolean.TRUE.equals(aktiv),
                    security.getMandat());
        });
    }

    // ── Landkarte und Briefing (Karte 2913) ────────────────

    @McpTool(name = "board_landkarte",
            description = "Landkarte des Boards fuer ein Gespraech ohne Bildschirm (Karte 2913): Spalten, darin "
            + "Hauptgruppen, darin Karten mit kurzen Namen. Standard ist Ebene 2 (Spalten und Gruppen mit Anzahl). "
            + "Ebene 3 (Karten) nur, wenn Daniel tiefer will. Sprich in kurzen Bloecken und nenne keine Kartennummern.")
    @PreAuthorize("hasAuthority('SCOPE_READ')")
    public Landkarte landkarte(
            @McpToolParam(description = "Board-Id (siehe board_list_boards)") Long boardId,
            @McpToolParam(required = false, description = "1 = Spalten, 2 = mit Gruppen (Vorgabe), 3 = mit Karten")
                    Integer ebene,
            @McpToolParam(required = false, description = "Nur diese Spalte (Titel)") String spalte,
            @McpToolParam(required = false, description = "Beginn der Sitzung als ISO-Zeit, z. B. "
                    + "2026-12-16T08:00:00Z: die Spalte done zeigt nur seither geaenderte Karten; ohne Angabe ist "
                    + "sie leer") String sitzungSeit) {
        log.info("MCP: board_landkarte boardId={} ebene={} mandat={}", boardId, ebene, security.getMandat());
        return demaskiert("board_landkarte", () -> {
            pflicht(boardId, "boardId");
            return landkarteService.landkarte(boardId, ebene == null ? 2 : ebene, spalte,
                    sitzungSeit == null || sitzungSeit.isBlank() ? null : java.time.Instant.parse(sitzungSeit.trim()),
                    security.getMandat());
        });
    }

    @McpTool(name = "board_landkarte_aendern",
            description = "Passt die Landkarte an und legt eine neue Version mit Grund ab (Karte 2913). Karten in eine "
            + "bestehende Gruppe ordnen und Kurznamen setzen geht ohne Rueckfrage. Gruppen anlegen, umbenennen oder "
            + "entfernen nur mit Daniels Okay (okDaniel=true), damit sein Kopfbild stabil bleibt. Liefert Ebene 3.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public Landkarte landkarteAendern(
            @McpToolParam(description = "Board-Id (siehe board_list_boards)") Long boardId,
            @McpToolParam(description = "Je Eintrag: spalte und gruppe (Titel), karten (id, kurzname hoechstens 60 "
                    + "Zeichen, sprechbar, ohne Nummer); neuerName benennt die Gruppe um, entfernen=true loest sie auf")
                    List<GruppeNeu> gruppen,
            @McpToolParam(description = "Warum, ein Satz") String grund,
            @McpToolParam(required = false, description = "true nur, wenn Daniel dem Umbau zugestimmt hat")
                    Boolean okDaniel) {
        log.info("MCP: board_landkarte_aendern boardId={} okDaniel={} mandat={}", boardId, okDaniel,
                security.getMandat());
        return demaskiert("board_landkarte_aendern", () -> {
            pflicht(boardId, "boardId");
            return landkarteService.aendern(boardId, gruppen, grund, Boolean.TRUE.equals(okDaniel),
                    security.getMandat());
        });
    }

    @McpTool(name = "board_briefing_ablegen",
            description = "Legt die Doku eines Refinements ab, sichtbar auf der Seite «Briefings» (Karte 2913). inhalt "
            + "in Markdown mit den Abschnitten Entscheide, Neu, In Arbeit, Abgeschlossen, Wartet auf Daniel, "
            + "Vorschlaege zur Landkarte.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public Briefing briefingAblegen(
            @McpToolParam(description = "Board-Id (siehe board_list_boards)") Long boardId,
            @McpToolParam(description = "Titel, z. B. 'Refinement 16.12.2026'") String titel,
            @McpToolParam(description = "Inhalt in Markdown, ohne Geheimnisse") String inhalt,
            @McpToolParam(description = "Anzahl besprochener Karten") Integer besprochen,
            @McpToolParam(description = "Anzahl verschobener Karten") Integer verschoben,
            @McpToolParam(description = "Anzahl neuer Karten") Integer neu) {
        log.info("MCP: board_briefing_ablegen boardId={} mandat={}", boardId, security.getMandat());
        return demaskiert("board_briefing_ablegen", () -> {
            pflicht(boardId, "boardId");
            return landkarteService.briefingAblegen(boardId, titel, inhalt, zahl(besprochen), zahl(verschoben),
                    zahl(neu), security.getMandat());
        });
    }

    @McpTool(name = "board_zeigen",
            description = "Zeigt waehrend des Briefings am offenen Board, worueber du sprichst (Karte 2913/2920): hebt eine "
            + "Spalte, eine Gruppe, eine Lane oder eine Karte hervor (Karte allein genuegt), klappt auf Wunsch alles "
            + "andere zu, oeffnet die Karte, zoomt ihre Grafik auf ein benanntes Element, zeigt die Grafik im Vollbild, "
            + "springt zu einem Abschnitt und scrollt langsam. Jeder Aufruf ersetzt den vorigen: ohne oeffnen "
            + "schliesst er eine offene Karte, nur mit boardId setzt er alles zurueck. Wirkt auf Seiten, auf denen "
            + "«Briefing live» eingeschaltet ist.")
    @PreAuthorize("hasAuthority('SCOPE_WRITE')")
    public Zeige zeigen(
            @McpToolParam(description = "Board-Id (siehe board_list_boards)") Long boardId,
            @McpToolParam(required = false, description = "Titel der Spalte") String spalte,
            @McpToolParam(required = false, description = "Titel der Hauptgruppe") String gruppe,
            @McpToolParam(required = false, description = "Karten-Id") Long karteId,
            @McpToolParam(required = false, description = "true oeffnet die Karte; false schliesst eine offene")
                    Boolean oeffnen,
            @McpToolParam(required = false, description = "Name eines Elements in der Grafik der Karte, oeffnet sie")
                    String element,
            @McpToolParam(required = false, description = "Thema (Swimlane), das offen sein soll") String lane,
            @McpToolParam(required = false, description = "true klappt alles zu, was nicht zu spalte, gruppe und "
                    + "lane gehoert") Boolean nurDas,
            @McpToolParam(required = false, description = "true zeigt die Grafik der Karte im Vollbild (mit element "
                    + "dort gezoomt)") Boolean vollbild,
            @McpToolParam(required = false, description = "Text einer Ueberschrift in der Karte, z. B. «Entscheid "
                    + "Daniel»: springt dorthin") String abschnitt,
            @McpToolParam(required = false, description = "Pixel je Sekunde, mit denen die offene Karte langsam nach "
                    + "unten scrollt (z. B. 30 langsam, 80 zuegig), 0 haelt an") Integer scrollen) {
        log.info("MCP: board_zeigen boardId={} karteId={} mandat={}", boardId, karteId, security.getMandat());
        return demaskiert("board_zeigen", () -> {
            pflicht(boardId, "boardId");
            return liveService.zeigen(boardId, new Zeige(0, leer(spalte), leer(gruppe), karteId,
                    Boolean.TRUE.equals(oeffnen), leer(element), leer(lane), Boolean.TRUE.equals(nurDas),
                    Boolean.TRUE.equals(vollbild), leer(abschnitt), scrollen), security.getMandat());
        });
    }

    private static int zahl(Integer n) {
        return n == null ? 0 : Math.max(0, n);
    }

    private static String leer(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    // ── intern ─────────────────────────────────────────────

    /** Ein Board explizit oder — ohne boardId — das einzige Board des Mandats. */
    private long board(Long boardId) {
        if (boardId != null) {
            return boardId;
        }
        List<BoardJson> boards = service.boards(security.getMandat());
        if (boards.size() != 1) {
            throw new IllegalArgumentException("Mandat hat " + boards.size() + " Boards — boardId angeben");
        }
        return boards.get(0).id;
    }

    private static void pflicht(Long id, String name) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException(name + " muss eine positive Zahl sein");
        }
    }

    /**
     * Garantiert, dass eine geworfene Exception eine NICHT-NULL Message hat — das MCP-Framework baut
     * aus einer message-losen Exception (klassisch NPE) nur die kryptische Assertion
     * "text must not be null" und verschluckt die echte Ursache.
     */
    private <T> T demaskiert(String tool, Supplier<T> body) {
        try {
            return body.get();
        } catch (RuntimeException e) {
            String msg = e.getMessage();
            log.error("MCP {} fehlgeschlagen: {}", tool, msg != null ? msg : e.getClass().getName(), e);
            if (msg == null || msg.isBlank()) {
                throw new IllegalStateException(tool + " fehlgeschlagen: " + e.getClass().getName()
                        + " (Details im Server-Log)", e);
            }
            throw e;
        }
    }

    // ── DTOs ───────────────────────────────────────────────

    /** Eine Karte mit allen Kommentaren — das volle Bild zu einer Karte. */
    public record CardInfo(CardJson karte, List<CommentJson> kommentare) {
    }
}
