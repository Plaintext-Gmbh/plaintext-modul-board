/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardDeckJson.CommentJson;
import ch.plaintext.board.BoardDeckJson.LabelJson;
import ch.plaintext.board.BoardDeckJson.StackJson;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Fachlogik der Deck-kompatiblen REST-API (Karte 2193). Liest und schreibt ausschliesslich im
 * Mandat des API-Tokens; das Board des Mandanten ist das Kanban-Board (beim Plaintext-Backlog
 * das migrierte Nextcloud-Deck-Board). Einzelzugriffe per Id laufen ueber {@link BoardZugriff}
 * (Sichtbarkeitspruefung, Karte 1533).
 * <p>
 * Beschreibungs-Updates ({@code deck append}, Slot 413) sind bewusst einfach: letzter
 * Schreibende gewinnt, wie im Deck — die Slot-Logik verhindert Mehrfach-Besitzer zeitlich.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BoardDeckService {

    private final BoardRepository boardRepository;
    private final BoardStackRepository stackRepository;
    private final BoardCardRepository cardRepository;
    private final BoardLabelRepository labelRepository;
    private final BoardTagRepository tagRepository;
    private final BoardCommentRepository commentRepository;
    private final BoardZugriff zugriff;
    private final BoardProzessService prozessService;
    private final PlaintextSecurity security;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    // ── Lesen ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<BoardDeckJson.BoardJson> boards(String mandat) {
        return boardRepository.findByMandat(mandat).stream().map(this::boardJsonMitLabels).toList();
    }

    @Transactional(readOnly = true)
    public BoardDeckJson.BoardJson board(long boardId, String mandat) {
        return boardJsonMitLabels(zugriff.board(boardId, mandat));
    }

    @Transactional(readOnly = true)
    public List<StackJson> stacks(long boardId, String mandat) {
        Board b = zugriff.board(boardId, mandat);
        return stackRepository.findByBoardIdOrderBySortIndex(b.getId()).stream()
                .map(s -> {
                    StackJson j = StackJson.of(s, cardRepository.findByStackIdOrderBySortIndex(s.getId()));
                    kommentarzahlFuellen(j.cards);
                    return j;
                })
                .toList();
    }

    /**
     * Karte 3374: wie {@link #stacks(long, String)}, laedt aber die Karten der Spalte «done»
     * (Gross-/Kleinschreibung egal) gar nicht erst — bei Boards mit hunderten erledigten Karten
     * bleibt die Ladezeit klein. Die Spalte selbst kommt mit leerer Kartenliste zurueck;
     * ein Board ohne «done»-Spalte bleibt unveraendert.
     */
    @Transactional(readOnly = true)
    public List<StackJson> stacksOhneErledigte(long boardId, String mandat) {
        Board b = zugriff.board(boardId, mandat);
        return stackRepository.findByBoardIdOrderBySortIndex(b.getId()).stream()
                .map(s -> {
                    List<BoardCard> karten = "done".equalsIgnoreCase(s.getTitle())
                            ? List.of() : cardRepository.findByStackIdOrderBySortIndex(s.getId());
                    StackJson j = StackJson.of(s, karten);
                    kommentarzahlFuellen(j.cards);
                    return j;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CardJson> cards(long boardId, long stackId, String mandat) {
        zugriff.board(boardId, mandat);
        zugriff.stack(boardId, stackId);
        List<CardJson> karten = cardRepository.findByStackIdOrderBySortIndex(stackId).stream()
                .map(CardJson::of).toList();
        kommentarzahlFuellen(karten);
        return karten;
    }

    /**
     * Einzelkarte — Deck-Verhalten (Karte 2193): der GET-Pfad ignoriert Board- UND Stack-Id,
     * die Karte kommt rein per Id (Mandats-Scoping ueber das Board der Karte). Das deck-Skript
     * tastet Systemkarten (413 Deploy-Slot, 320/412/414) mit dem ARBEITSboard ab und
     * entscheidet danach, wohin es schreibt — der Leseweg muss deck-kompatibel sein.
     * Schreibzugriffe (PUT/DELETE/Label) bleiben board-scoped ({@link #karteAufBoard}).
     */
    @Transactional(readOnly = true)
    public CardJson card(long boardId, long stackId, long cardId, String mandat) {
        return CardJson.of(cardById(cardId, mandat));
    }

    @Transactional(readOnly = true)
    public List<CommentJson> comments(long cardId, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        return commentRepository.findByCardIdOrderByCreatedDate(karte.getId()).stream()
                .map(CommentJson::of).toList();
    }

    /** Eine Karte ohne Board-/Stapel-Kontext — bequemer Einstieg fuer MCP und Skripte. */
    @Transactional(readOnly = true)
    public CardJson card(long cardId, String mandat) {
        return CardJson.of(cardById(cardId, mandat));
    }

    // ── Schreiben ──────────────────────────────────────────

    @Transactional
    public BoardDeckJson.BoardJson createBoard(String title, String mandat) {
        Board b = new Board();
        b.setTitle(title);
        b.setMandat(mandat); // ausdruecklich, nicht erst per @PrePersist aus dem Security-Kontext
        return boardJsonMitLabels(boardRepository.save(b));
    }

    /** Vorgaben fuer ein im UI angelegtes Board (Karte 2841): Stapel wie im Plaintext-Backlog. */
    static final List<String> STANDARD_STAPEL = List.of("vorrat", "backup", "todo", "inprogress", "done");

    /** Generische Labels wie im System-Board (Titel -> Deck-Hex ohne '#'), Reihenfolge bleibt. */
    static final java.util.Map<String, String> STANDARD_LABELS = new java.util.LinkedHashMap<>();

    static {
        STANDARD_LABELS.put("Entscheid offen", "d32f2f");
        STANDARD_LABELS.put("Entscheid gefallen", "2e7d32");
        STANDARD_LABELS.put("Blockiert", "f57c00");
        STANDARD_LABELS.put("Analyse", "1565c0");
        STANDARD_LABELS.put("Zu überprüfen", "00838f");
        STANDARD_LABELS.put("Retro", "6a1b9a");
    }

    /** Board im Mandat der Sitzung anlegen, mit Standard-Stapeln und -Labels (Karte 2841). */
    @Transactional
    public BoardDeckJson.BoardJson createBoardMitVorgaben(String title, String mandat) {
        BoardDeckJson.BoardJson b = createBoard(title, mandat);
        prozessService.vorgabeSpalten(mandat).forEach(t -> createStack(b.id, t, mandat));
        STANDARD_LABELS.forEach((t, c) -> createLabel(b.id, t, c, mandat));
        return board(b.id, mandat);
    }

    @Transactional
    public StackJson createStack(long boardId, String title, String mandat) {
        Board b = zugriff.board(boardId, mandat);
        int naechste = stackRepository.findByBoardId(b.getId()).stream().mapToInt(BoardStack::getSortIndex).max().orElse(-1) + 1;
        BoardStack s = new BoardStack();
        s.setBoard(b);
        s.setTitle(title);
        s.setSortIndex(naechste);
        return StackJson.of(stackRepository.save(s), List.of());
    }

    @Transactional
    public CardJson createCard(long boardId, long stackId, String title, String description, Integer order,
                               String duedate, String mandat) {
        zugriff.board(boardId, mandat);
        BoardStack s = zugriff.stack(boardId, stackId);
        BoardCard karte = new BoardCard();
        karte.setBoard(s.getBoard());
        karte.setStack(s);
        karte.setTitle(title);
        karte.setDescription(description == null ? "" : description);
        karte.setSortIndex(order == null ? 999 : order);
        karte.setDueDate(parseDueDate(duedate));
        BoardCard gespeichert = cardRepository.save(karte);
        gespeichert.setTitle(mitNummer(title, gespeichert.getId()));
        return CardJson.of(gespeichert);
    }

    /**
     * Karte 2859: jede neue Karte traegt ihre Nummer hinten im Titel («…-<id>», wie deck new).
     * Steht die Nummer schon als eigene Zahl drin, bleibt der Titel; endet er auf «-», kommt nur die Zahl dazu.
     */
    static String mitNummer(String titel, long id) {
        String t = titel == null ? "" : titel;
        if (java.util.regex.Pattern.compile("(?<!\\d)" + id + "(?!\\d)").matcher(t).find()) {
            return t;
        }
        return t.endsWith("-") ? t + id : t + "-" + id;
    }

    /** Eine Karte direkt im Stapel anlegen — der Stapel bestimmt das Board (MCP-Einstieg). */
    @Transactional
    public CardJson createCard(long stackId, String title, String description, Integer order, String duedate,
                               String mandat) {
        BoardStack s = zugriff.stack(stackId);
        return createCard(s.getBoard().getId(), stackId, title, description, order, duedate, mandat);
    }

    /**
     * Haengt Text an die Beschreibung an ("deck append"): bestehender Text, Leerzeile, neuer Text.
     * Letzter Schreibende gewinnt wie im Deck — Reihenfolge ist Sache des Aufrufers (Slot 413).
     */
    @Transactional
    public CardJson appendDescription(long cardId, String text, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        String alt = karte.getDescription() == null ? "" : karte.getDescription();
        karte.setDescription(alt.isBlank() ? text : alt + "\n\n" + text);
        entscheidNachziehen(karte, alt, mandat);
        return CardJson.of(karte);
    }

    /**
     * Karte 2969: Kommt der Entscheid nicht ueber die Seite «Entscheide», sondern als Abschnitt
     * per deck append oder MCP (Chat, Widget), wechselt das Label trotzdem auf «Entscheid gefallen» —
     * nur wenn genau diese Aenderung die letzte offene Rückfrage beantwortet. Sonst wuerde jeder
     * Nachtrag das Label einer Frage in freiem Format abraeumen (Fall 2886).
     */
    private void entscheidNachziehen(BoardCard karte, String alt, String mandat) {
        boolean offen = karte.getLabels().stream()
                .anyMatch(l -> BoardFrageService.LABEL_OFFEN.equalsIgnoreCase(l.getTitle()));
        if (!offen || BoardFrageService.offeneKoepfe(alt).isEmpty()
                || !BoardFrageService.alleBeantwortet(karte.getDescription())) {
            return;
        }
        removeLabelByTitel(karte.getId(), BoardFrageService.LABEL_OFFEN, mandat);
        setLabel(karte.getId(), BoardFrageService.LABEL_GEFALLEN, BoardFrageService.FARBE_GEFALLEN, mandat);
    }

    /**
     * Weist der Karte ein Label zu — nach Titel gesucht, auf dem Karten-Board angelegt, wenn es
     * noch fehlt ({@code farbe} nur beim Anlegen relevant, Deck-Hex ohne '#', Vorgabe grau).
     */
    @Transactional
    public CardJson setLabel(long cardId, String titel, String farbe, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        BoardLabel label = labelRepository.findByBoardId(karte.getBoard().getId()).stream()
                .filter(l -> l.getTitle() != null && l.getTitle().equalsIgnoreCase(titel))
                .findFirst()
                .orElseGet(() -> {
                    BoardLabel neu = new BoardLabel();
                    neu.setBoard(karte.getBoard());
                    neu.setTitle(titel);
                    neu.setColor(farbe == null || farbe.isBlank() ? "999999" : farbe);
                    return labelRepository.save(neu);
                });
        boolean schon = karte.getLabels().stream().anyMatch(l -> l.getId().equals(label.getId()));
        if (!schon) {
            karte.getLabels().add(label);
        }
        return CardJson.of(karte);
    }

    @Transactional
    public CardJson updateCard(long boardId, long stackId, long cardId, String title, String description,
                               Integer order, String duedate, String mandat) {
        BoardCard karte = karteAufBoard(boardId, cardId, mandat);
        if (title != null) {
            karte.setTitle(title);
        }
        if (description != null) {
            String alt = karte.getDescription();
            karte.setDescription(description);
            entscheidNachziehen(karte, alt, mandat);
        }
        if (order != null) {
            karte.setSortIndex(order);
        }
        if (duedate != null) {
            karte.setDueDate(parseDueDate(duedate));
        }
        return CardJson.of(karte);
    }

    /**
     * Titel und/oder Faelligkeit einer Karte aendern — ohne Board-/Stapel-Kontext (MCP
     * {@code board_update_card}, Karte 2824). {@code null} laesst das Feld unveraendert;
     * eine leere Faelligkeit loescht sie.
     */
    @Transactional
    public CardJson updateCard(long cardId, String title, String duedate, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        if (title != null) {
            karte.setTitle(title);
        }
        if (duedate != null) {
            karte.setDueDate(parseDueDate(duedate));
        }
        return CardJson.of(karte);
    }

    /** Faelligkeit setzen oder loeschen (Kartendialog, Karte 2824); leer/null loescht. */
    @Transactional
    public CardJson setDueDate(long cardId, String duedate, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        karte.setDueDate(parseDueDate(duedate));
        return CardJson.of(karte);
    }

    /** Entfernt ein Label von der Karte, gesucht per Titel (MCP {@code board_remove_label}, Karte 2824). */
    @Transactional
    public CardJson removeLabelByTitel(long cardId, String titel, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        karte.getLabels().removeIf(l -> l.getTitle() != null && l.getTitle().equalsIgnoreCase(titel));
        return CardJson.of(karte);
    }

    // ── Tags (Karte 2881): frei definierbar, on the fly, getrennt von den Status-Labels ──

    /** Alle Tags eines Boards (Filter-Auswahl, MCP {@code board_list_tags}). */
    @Transactional(readOnly = true)
    public List<BoardDeckJson.TagJson> tags(long boardId, String mandat) {
        Board b = zugriff.board(boardId, mandat);
        return tagRepository.findByBoardId(b.getId()).stream().map(BoardDeckJson.TagJson::of).toList();
    }

    /**
     * Weist der Karte ein Tag zu — nach Titel gesucht, auf dem Karten-Board angelegt, wenn es
     * noch fehlt (on the fly). Schreibweise egal; bereits gesetzte Tags bleiben.
     */
    @Transactional
    public CardJson setTag(long cardId, String titel, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        tagSetzen(karte, tagHolen(karte.getBoard(), titel.trim()));
        return CardJson.of(karte);
    }

    /** Tag des Boards nach Titel (Schreibweise egal), angelegt, wenn es noch fehlt. */
    private BoardTag tagHolen(Board board, String titel) {
        return tagRepository.findByBoardId(board.getId()).stream()
                .filter(t -> t.getTitle() != null && t.getTitle().equalsIgnoreCase(titel))
                .findFirst()
                .orElseGet(() -> {
                    BoardTag neu = new BoardTag();
                    neu.setBoard(board);
                    neu.setTitle(titel);
                    return tagRepository.save(neu);
                });
    }

    /** Tag an die Karte; das erste Tag einer Karte ohne Thema wird ihr Thema (Karte 2914). */
    private static void tagSetzen(BoardCard karte, BoardTag tag) {
        if (karte.getCardTags().stream().noneMatch(t -> t.getId().equals(tag.getId()))) {
            karte.getCardTags().add(tag);
        }
        if (karte.getThema() == null) {
            karte.setThema(tag);
        }
    }

    private static void tagEntfernen(BoardCard karte, java.util.function.Predicate<BoardTag> welches) {
        karte.getCardTags().removeIf(welches);
        if (karte.getThema() != null && welches.test(karte.getThema())) {
            karte.setThema(null);
        }
    }

    /**
     * Thema (Swimlane, Karte 2914) nach Titel setzen; das Tag entsteht bei Bedarf. Leer/null = «Ohne Thema».
     * Die uebrigen Tags der Karte bleiben, auch das bisherige Thema.
     */
    @Transactional
    public CardJson setThema(long cardId, String titel, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        karte.setThema(null);
        if (titel != null && !titel.isBlank()) {
            tagSetzen(karte, tagHolen(karte.getBoard(), titel.trim()));
        }
        return CardJson.of(karte);
    }

    /** Wie {@link #setThema}, mit der Tag-Id (Lane der Board-Seite); null = «Ohne Thema». */
    @Transactional
    public CardJson setThemaId(long cardId, Long tagId, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        BoardTag tag = tagId == null ? null : tagAufBoard(karte, tagId);
        karte.setThema(null);
        if (tag != null) {
            tagSetzen(karte, tag);
        }
        return CardJson.of(karte);
    }

    private BoardTag tagAufBoard(BoardCard karte, long tagId) {
        BoardTag tag = zugriff.tag(tagId);
        if (!karte.getBoard().getId().equals(tag.getBoard().getId())) {
            throw new NoSuchElementException("Tag " + tagId + " nicht auf dem Board");
        }
        return tag;
    }

    /** Entfernt ein Tag von der Karte, gesucht per Titel (MCP {@code board_remove_tag}). */
    @Transactional
    public CardJson removeTagByTitel(long cardId, String titel, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        tagEntfernen(karte, t -> t.getTitle() != null && t.getTitle().equalsIgnoreCase(titel));
        return CardJson.of(karte);
    }

    /** Tag per Id an der Karte setzen/entfernen (Label-Schalter im Kartendialog, UI). */
    @Transactional
    public void tagUmschalten(long boardId, long cardId, long tagId, boolean setzen, String mandat) {
        BoardCard karte = karteAufBoard(boardId, cardId, mandat);
        if (setzen) {
            tagSetzen(karte, tagAufBoard(karte, tagId));
        } else {
            tagEntfernen(karte, t -> t.getId().equals(tagId));
        }
    }

    @Transactional
    public void deleteCard(long boardId, long stackId, long cardId, String mandat) {
        BoardCard karte = karteAufBoard(boardId, cardId, mandat);
        commentRepository.findByCardIdOrderByCreatedDate(karte.getId()).forEach(commentRepository::delete);
        cardRepository.delete(karte);
    }

    /** Tabellen am Board, in Loeschreihenfolge (keine Fremdschluessel, darum von Hand, Karte 2920). */
    private static final List<String> LOESCHEN = List.of(
            "DELETE FROM board_card_labels WHERE board_card_id IN (SELECT id FROM board_card WHERE board_id = ?)",
            "DELETE FROM board_card_tags WHERE board_card_id IN (SELECT id FROM board_card WHERE board_id = ?)",
            "DELETE FROM board_card_assigned_user_ids WHERE board_card_id IN (SELECT id FROM board_card WHERE board_id = ?)",
            "DELETE FROM board_comment WHERE card_id IN (SELECT id FROM board_card WHERE board_id = ?)",
            "DELETE FROM board_prozess_regel WHERE prozess_id IN (SELECT id FROM board_prozess WHERE board_id = ?)",
            "DELETE FROM board_card WHERE board_id = ?",
            "DELETE FROM board_stack WHERE board_id = ?",
            "DELETE FROM board_label WHERE board_id = ?",
            "DELETE FROM board_tag WHERE board_id = ?",
            "DELETE FROM board_gruppe WHERE board_id = ?",
            "DELETE FROM board_landkarte WHERE board_id = ?",
            "DELETE FROM board_briefing WHERE board_id = ?",
            "DELETE FROM board_prozess WHERE board_id = ?",
            "DELETE FROM board WHERE id = ?");

    /** Loescht das Board mit allem, was daran haengt (Karte 2920). Nur Administrator in echter Anmeldung. */
    @Transactional
    public void deleteBoard(long boardId, String mandat) {
        if (!prozessService.darfEinrichten()) {
            throw new SecurityException("Ein Board loescht nur ein angemeldeter Administrator");
        }
        Board b = zugriff.board(boardId, mandat);
        log.info("Board {} «{}» im Mandat {} geloescht von {}", b.getId(), b.getTitle(), mandat, security.getUser());
        LOESCHEN.forEach(sql -> jdbc.update(sql, b.getId()));
    }

    /** Wechselt die Spalte; ein aktiver Prozess kann das sperren ({@link BoardRegelVerletzung}, Karte 2914). */
    @Transactional
    public void moveCard(long cardId, long zielStackId, int order, String mandat) {
        wechseln(cardId, zielStackId, order, true, mandat);
    }

    /**
     * Wechsel trotz unerfuellter Regeln (Karte 2914): nur fuer Daniel in einer echten Anmeldung, nie mit API-Token,
     * und nur mit Begruendung. Beides prueft der Server; Gruende und Begruendung stehen danach als Kommentar da.
     */
    @Transactional
    public void einreihenMitAusnahme(long cardId, long zielStackId, Long vorKarteId, String begruendung,
                                     String mandat) {
        if (!prozessService.darfAusnahme()) {
            throw new SecurityException("Eine Ausnahme vom Prozess macht nur Daniel auf der Board-Seite");
        }
        if (begruendung == null || begruendung.isBlank()) {
            throw new IllegalArgumentException("Begründung fehlt");
        }
        BoardCard karte = cardById(cardId, mandat);
        String von = karte.getStack().getTitle();
        BoardStack ziel = zugriff.stack(karte.getBoard().getId(), zielStackId);
        String gruende = String.join("; ", prozessService.fehlend(karte, ziel));
        einreihen(cardId, zielStackId, vorKarteId, false, mandat);
        addComment(cardId, "Ausnahme vom Prozess, " + von + " → " + ziel.getTitle() + ". Nicht erfüllt: " + gruende
                + ". Begründung: " + begruendung.trim(), String.valueOf(security.getId()), security.getUser(), mandat);
    }

    private void wechseln(long cardId, long zielStackId, int order, boolean mitRegeln, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        BoardStack ziel = zugriff.stack(zielStackId);
        if (!karte.getBoard().getId().equals(ziel.getBoard().getId())) {
            throw new NoSuchElementException("Ziel-Stapel " + zielStackId + " nicht auf dem Board");
        }
        if (mitRegeln) {
            prozessService.pruefen(karte, ziel);
        }
        karte.setStack(ziel);
        karte.setSortIndex(order);
    }

    /**
     * Karte 2859, Priorisieren per Ziehen: legt die Karte im Zielstapel VOR die Karte {@code vorKarteId}
     * (null = ans Ende) und nummeriert den Stapel neu (0, 1, 2 …) — die Reihenfolge bleibt gespeichert,
     * auch wenn die Ansicht gefiltert war (Bezug ist die Nachbarkarte, nicht ein Index).
     */
    @Transactional
    public void einreihen(long cardId, long zielStackId, Long vorKarteId, String mandat) {
        einreihen(cardId, zielStackId, vorKarteId, true, mandat);
    }

    private void einreihen(long cardId, long zielStackId, Long vorKarteId, boolean mitRegeln, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        wechseln(cardId, zielStackId, 0, mitRegeln, mandat);
        List<BoardCard> reihe = new java.util.ArrayList<>(cardRepository.findByStackIdOrderBySortIndex(zielStackId));
        reihe.removeIf(k -> k.getId().equals(karte.getId()));
        int pos = reihe.size();
        for (int i = 0; vorKarteId != null && i < reihe.size(); i++) {
            if (reihe.get(i).getId().equals(vorKarteId)) {
                pos = i;
                break;
            }
        }
        reihe.add(pos, karte);
        for (int i = 0; i < reihe.size(); i++) {
            reihe.get(i).setSortIndex(i);
        }
    }

    @Transactional
    public void assignLabel(long boardId, long stackId, long cardId, long labelId, String mandat) {
        BoardCard karte = karteAufBoard(boardId, cardId, mandat);
        BoardLabel label = zugriff.label(labelId);
        if (!karte.getBoard().getId().equals(label.getBoard().getId())) {
            throw new NoSuchElementException("Label " + labelId + " nicht auf dem Board");
        }
        karte.getLabels().add(label);
    }

    @Transactional
    public void removeLabel(long boardId, long stackId, long cardId, long labelId, String mandat) {
        BoardCard karte = karteAufBoard(boardId, cardId, mandat);
        karte.getLabels().removeIf(l -> l.getId() == labelId);
    }

    @Transactional
    public LabelJson createLabel(long boardId, String title, String color, String mandat) {
        Board b = zugriff.board(boardId, mandat);
        BoardLabel l = new BoardLabel();
        l.setBoard(b);
        l.setTitle(title);
        l.setColor(color);
        return LabelJson.of(labelRepository.save(l));
    }

    @Transactional
    public CommentJson addComment(long cardId, String message, String actorId, String actorDisplayName,
                                  String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        BoardComment c = new BoardComment();
        c.setCard(karte);
        c.setMessage(message);
        c.setActorId(actorId);
        c.setActorDisplayName(actorDisplayName);
        return CommentJson.of(commentRepository.save(c));
    }

    @Transactional
    public void deleteComment(long cardId, long commentId, String mandat) {
        BoardCard karte = cardById(cardId, mandat);
        BoardComment c = zugriff.comment(commentId);
        if (!karte.getId().equals(c.getCard().getId())) {
            throw new NoSuchElementException("Kommentar " + commentId + " nicht an Karte " + cardId);
        }
        commentRepository.delete(c);
    }

    // ── Helfer ─────────────────────────────────────────────

    /** Karte im Board-Kontext (Deck: Stack-Id im Pfad ignorieren, Schutz = Board). */
    private BoardCard karteAufBoard(long boardId, long cardId, String mandat) {
        zugriff.board(boardId, mandat);
        return zugriff.cardAufBoard(boardId, cardId);
    }

    /** Karte per Id, sichtbar nur ueber das Board-Mandat. */
    private BoardCard cardById(long cardId, String mandat) {
        BoardCard karte = zugriff.card(cardId);
        zugriff.board(karte.getBoard().getId(), mandat);
        return karte;
    }

    private BoardDeckJson.BoardJson boardJsonMitLabels(Board b) {
        BoardDeckJson.BoardJson j = BoardDeckJson.BoardJson.of(b);
        labelRepository.findByBoardId(b.getId()).forEach(l -> j.labels.add(LabelJson.of(l)));
        tagRepository.findByBoardId(b.getId()).forEach(t -> j.tags.add(BoardDeckJson.TagJson.of(t)));
        return j;
    }

    private void kommentarzahlFuellen(List<CardJson> karten) {
        karten.forEach(k -> k.commentsCount = commentRepository.countByCardId(k.id));
    }

    /**
     * Faelligkeit aus ISO-Instant ({@code 2026-12-10T00:00:00Z}) oder Datum ({@code 2026-12-10},
     * dann 00:00 Europe/Zurich — Karte 2824, Eingabe im Kartendialog). Leer loescht (null).
     */
    private Date parseDueDate(String duedate) {
        if (duedate == null || duedate.isBlank()) {
            return null;
        }
        try {
            return Date.from(Instant.parse(duedate));
        } catch (java.time.format.DateTimeParseException e) {
            try {
                return Date.from(java.time.LocalDate.parse(duedate.trim())
                        .atStartOfDay(BoardFrageService.ZONE).toInstant());
            } catch (java.time.format.DateTimeParseException e2) {
                throw new IllegalArgumentException(
                        "Faelligkeit ungueltig (ISO-Instant oder JJJJ-MM-TT): " + duedate);
            }
        }
    }
}
