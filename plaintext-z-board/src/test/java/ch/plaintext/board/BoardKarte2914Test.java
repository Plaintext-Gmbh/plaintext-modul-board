/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.BaseIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 2914: Thema (Swimlane) einer Karte = eines ihrer Tags. */
class BoardKarte2914Test extends BaseIntegrationTest {

    @Autowired
    BoardDeckService service;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    BoardStackRepository stackRepository;
    @Autowired
    BoardCardRepository cardRepository;
    @Autowired
    BoardTagRepository tagRepository;

    long boardId;
    long todo;
    long done;
    long karte;

    @Autowired
    BoardLabelRepository labelRepository;

    @BeforeEach
    void setup() {
        cardRepository.deleteAll();
        tagRepository.deleteAll();
        stackRepository.deleteAll();
        labelRepository.deleteAll();
        boardRepository.deleteAll();
        boardId = service.createBoard("Backlog", "TEST").id;
        todo = service.createStack(boardId, "todo", "TEST").id;
        done = service.createStack(boardId, "done", "TEST").id;
        karte = service.createCard(todo, "a", null, null, null, "TEST").id;
    }

    private String thema() {
        BoardDeckJson.TagJson t = service.card(karte, "TEST").thema;
        return t == null ? null : t.title;
    }

    private List<String> tags() {
        return service.card(karte, "TEST").tags.stream().map(t -> t.title).sorted().toList();
    }

    @Test
    void erstesTagWirdThema_weitereNicht() {
        assertThat(thema()).isNull();
        service.setTag(karte, "Board", "TEST");
        service.setTag(karte, "Rizenbach", "TEST");
        assertThat(thema()).isEqualTo("Board");
    }

    @Test
    void themaWechseln_behaeltDieTags_undLeerHeisstOhneThema() {
        service.setThema(karte, "Board", "TEST");
        service.setThema(karte, "Infrastruktur", "TEST");
        assertThat(thema()).isEqualTo("Infrastruktur");
        assertThat(tags()).containsExactly("Board", "Infrastruktur");

        service.setThema(karte, " ", "TEST");
        assertThat(thema()).isNull();
        assertThat(tags()).containsExactly("Board", "Infrastruktur");
    }

    @Test
    void tagDesThemasEntfernt_karteIstOhneThema() {
        service.setThema(karte, "Board", "TEST");
        service.removeTagByTitel(karte, "board", "TEST");
        assertThat(thema()).isNull();

        long id = service.setThema(karte, "Board", "TEST").thema.id;
        service.tagUmschalten(boardId, karte, id, false, "TEST");
        assertThat(thema()).isNull();
    }

    @Test
    void themaVonFremdemBoard_wirdAbgelehnt() {
        long anderes = service.createBoard("Anderes", "TEST").id;
        long stapel = service.createStack(anderes, "todo", "TEST").id;
        long fremd = service.createCard(stapel, "b", null, null, null, "TEST").id;
        Long fremdesTag = service.setThema(fremd, "Fremd", "TEST").thema.id;
        assertThatThrownBy(() -> service.setThemaId(karte, fremdesTag, "TEST"))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> service.setThema(karte, "x", "ANDERES"))
                .isInstanceOf(NoSuchElementException.class);
    }
}
