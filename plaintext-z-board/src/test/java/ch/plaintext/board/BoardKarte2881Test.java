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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 2881: frei definierbare Tags — on the fly anlegen beim Setzen, je Board ein Namensraum,
 * getrennt von den Status-Labels. Filtern nach Tag: {@link BoardListeServiceTest}.
 */
class BoardKarte2881Test extends BaseIntegrationTest {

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
    BoardTagRepository tagRepository;

    long boardId;
    long todo;
    long done;

    @BeforeEach
    void setup() {
        cardRepository.deleteAll();
        tagRepository.deleteAll();
        labelRepository.deleteAll();
        stackRepository.deleteAll();
        boardRepository.deleteAll();
        boardId = service.createBoard("Backlog", "TEST").id;
        todo = service.createStack(boardId, "todo", "TEST").id;
        done = service.createStack(boardId, "done", "TEST").id;
    }

    @Test
    void setTag_legtOnTheFlyAn_undIstIdempotent() {
        long karte = service.createCard(todo, "a", null, null, null, "TEST").id;

        service.setTag(karte, "Rizenbach", "TEST");
        service.setTag(karte, "Rizenbach", "TEST");

        assertEquals(List.of("Rizenbach"), service.card(karte, "TEST").tags.stream().map(t -> t.title).toList());
        assertEquals(1, tagRepository.findByBoardId(boardId).size());
    }

    @Test
    void setTag_grossKleinEgal_wiederverwendetBestehendesTag() {
        long a = service.createCard(todo, "a", null, null, null, "TEST").id;
        long b = service.createCard(todo, "b", null, null, null, "TEST").id;

        service.setTag(a, "Rizenbach", "TEST");
        service.setTag(b, "rizenbach", "TEST");

        List<BoardDeckJson.TagJson> tags = service.tags(boardId, "TEST");
        assertEquals(1, tags.size());
        assertEquals(tags.get(0).id, service.card(b, "TEST").tags.get(0).id);
    }

    @Test
    void removeTag_entferntVonKarte_tagBleibtAmBoard() {
        long a = service.createCard(todo, "a", null, null, null, "TEST").id;
        long b = service.createCard(todo, "b", null, null, null, "TEST").id;
        service.setTag(a, "Rizenbach", "TEST");
        service.setTag(b, "Rizenbach", "TEST");

        service.removeTagByTitel(a, "rizenbach", "TEST");

        assertTrue(service.card(a, "TEST").tags.isEmpty());
        assertEquals(List.of("Rizenbach"), service.card(b, "TEST").tags.stream().map(t -> t.title).toList());
        assertEquals(1, service.tags(boardId, "TEST").size());
    }

    @Test
    void tagUmschalten_perId_setztUndEntfernt() {
        long a = service.createCard(todo, "a", null, null, null, "TEST").id;
        service.setTag(a, "Rizenbach", "TEST");
        long tagId = service.tags(boardId, "TEST").get(0).id;

        service.tagUmschalten(boardId, a, tagId, false, "TEST");
        assertTrue(service.card(a, "TEST").tags.isEmpty());

        service.tagUmschalten(boardId, a, tagId, true, "TEST");
        assertEquals(List.of("Rizenbach"), service.card(a, "TEST").tags.stream().map(t -> t.title).toList());
    }

    @Test
    void tags_sindGetrenntVonLabels_gleicherTitelMoeglich() {
        long a = service.createCard(todo, "a", null, null, null, "TEST").id;
        service.setLabel(a, "Rizenbach", null, "TEST");
        service.setTag(a, "Rizenbach", "TEST");

        BoardDeckJson.CardJson json = service.card(a, "TEST");
        assertEquals(List.of("Rizenbach"), json.labels.stream().map(l -> l.title).toList());
        assertEquals(List.of("Rizenbach"), json.tags.stream().map(t -> t.title).toList());
        assertEquals(1, service.tags(boardId, "TEST").size());
        assertEquals(1, labelRepository.findByBoardId(boardId).size());
    }
}
