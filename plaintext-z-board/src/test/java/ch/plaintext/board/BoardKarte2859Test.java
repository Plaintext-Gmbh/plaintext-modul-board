/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.BaseIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Karte 2859: Nummer im Titel neuer Karten, Umsortieren per Ziehen (einreihen), Diagramm-Erkennung
 * fuer Filter «mit Bild» und Knopf «Bild».
 */
class BoardKarte2859Test extends BaseIntegrationTest {

    @Autowired
    BoardDeckService service;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    BoardStackRepository stackRepository;
    @Autowired
    BoardCardRepository cardRepository;
    @Autowired
    BoardCommentRepository commentRepository;
    @Autowired
    BoardLabelRepository labelRepository;

    long boardId;
    long todo;
    long done;

    @BeforeEach
    void setup() {
        commentRepository.deleteAll();
        cardRepository.deleteAll();
        stackRepository.deleteAll();
        labelRepository.deleteAll();
        boardRepository.deleteAll();
        boardId = service.createBoard("Backlog", "TEST").id;
        todo = service.createStack(boardId, "todo", "TEST").id;
        done = service.createStack(boardId, "done", "TEST").id;
    }

    @Test
    void mitNummer_haengtIdAn_ohneDoppelung() {
        assertEquals("app-x-42", BoardDeckService.mitNummer("app-x", 42));
        assertEquals("app-x-42", BoardDeckService.mitNummer("app-x-", 42)); // deck new «…-»
        assertEquals("app-x-42", BoardDeckService.mitNummer("app-x-42", 42));
        assertEquals("42 zuerst", BoardDeckService.mitNummer("42 zuerst", 42));
        assertEquals("Teil von 420-42", BoardDeckService.mitNummer("Teil von 420", 42));
    }

    @Test
    void neueKarte_traegtNummer_auchUeberMcpEinstieg() {
        long id = service.createCard(todo, "board-neu", null, null, null, "TEST").id;
        assertEquals("board-neu-" + id, service.card(id, "TEST").title);
        long id2 = service.createCard(boardId, todo, "schon-da-", null, 0, null, "TEST").id;
        assertEquals("schon-da-" + id2, service.card(id2, "TEST").title);
    }

    @Test
    void einreihen_sortiertInnerhalbUndUeberSpalten() {
        long a = service.createCard(todo, "a", null, 500, null, "TEST").id;
        long b = service.createCard(todo, "b", null, 500, null, "TEST").id;
        long c = service.createCard(todo, "c", null, 500, null, "TEST").id;
        long d = service.createCard(done, "d", null, 0, null, "TEST").id;

        service.einreihen(c, todo, a, "TEST"); // c ganz nach oben
        assertEquals(List.of(c, a, b), ids(todo));
        service.einreihen(c, todo, null, "TEST"); // ans Ende
        assertEquals(List.of(a, b, c), ids(todo));
        service.einreihen(d, todo, b, "TEST"); // aus anderer Spalte vor b
        assertEquals(List.of(a, d, b, c), ids(todo));
        assertEquals(List.of(), ids(done));
        assertEquals(List.of(0, 1, 2, 3), service.cards(boardId, todo, "TEST").stream().map(k -> k.order).toList());
    }

    @Test
    void bildIds_findetDiagrammeOhneDoppel() {
        assertEquals(List.of("12", "7"), BoardBean.bildIds("x {drawio:12} y {drawio:7} {drawio:12}"));
        assertEquals(List.of(), BoardBean.bildIds("{drawio:<id>} nur Platzhalter"));
        assertEquals(List.of(), BoardBean.bildIds(null));
    }

    private List<Long> ids(long stapel) {
        return service.cards(boardId, stapel, "TEST").stream().map(k -> k.id).toList();
    }
}
