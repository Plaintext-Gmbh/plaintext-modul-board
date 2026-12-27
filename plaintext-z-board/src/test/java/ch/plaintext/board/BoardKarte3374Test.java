/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.BaseIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 3374: «Erledigte ausblenden» — die Karten der Spalte «done» werden beim Laden gar
 * nicht erst gelesen. Misst Ladezeit vorher/nachher mit 600 erledigten Karten.
 */
class BoardKarte3374Test extends BaseIntegrationTest {

    @Autowired
    BoardDeckService service;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    BoardStackRepository stackRepository;
    @Autowired
    BoardCardRepository cardRepository;
    @Autowired
    BoardLabelRepository labelRepository;
    @Autowired
    BoardCommentRepository commentRepository;

    long boardId;
    long todo;
    long done;
    long doneGross; // «DONE» — Erkennung darf die Schreibung nicht unterscheiden

    @BeforeEach
    void setup() {
        commentRepository.deleteAll();
        cardRepository.deleteAll();
        labelRepository.deleteAll();
        stackRepository.deleteAll();
        boardRepository.deleteAll();
        boardId = service.createBoard("Backlog", "TEST").id;
        todo = service.createStack(boardId, "todo", "TEST").id;
        done = service.createStack(boardId, "done", "TEST").id;
        doneGross = service.createStack(boardId, "DONE", "TEST").id;
        service.createCard(todo, "offen", null, null, null, "TEST");
        for (int i = 0; i < 600; i++) {
            service.createCard(done, "erledigt " + i, null, null, null, "TEST");
        }
        service.createCard(doneGross, "ERLEDIGT-GROSS", null, null, null, "TEST");
    }

    @Test
    void doneSpaltenLadenGarNichtErst_undMessung() {
        long t0 = System.nanoTime();
        List<BoardDeckJson.StackJson> voll = service.stacks(boardId, "TEST");
        long vollMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        List<BoardDeckJson.StackJson> reduziert = service.stacksOhneErledigte(boardId, "TEST");
        long reduziertMs = (System.nanoTime() - t0) / 1_000_000;

        System.out.printf("Karte 3374 Ladezeit: voll=%d ms, ohne done=%d ms (600+1 erledigte Karten)%n",
                vollMs, reduziertMs);

        BoardDeckJson.StackJson todoR = reduziert.stream().filter(s -> s.id == todo).findFirst().orElseThrow();
        assertThat(todoR.cards).hasSize(1);
        assertThat(reduziert.stream().filter(s -> s.id == done)).singleElement()
                .satisfies(s -> assertThat(s.cards).isEmpty());
        assertThat(reduziert.stream().filter(s -> s.id == doneGross)).singleElement()
                .satisfies(s -> assertThat(s.cards).isEmpty());
        // alles bleibt lesbar, wenn nichts ausgeblendet wird
        assertThat(voll.stream().filter(s -> s.id == done).findFirst().orElseThrow().cards).hasSize(600);
    }
}
