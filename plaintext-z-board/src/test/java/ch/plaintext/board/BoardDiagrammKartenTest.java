/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.api.IBoardDiagrammKarten;
import ch.plaintext.board.api.IBoardDiagrammKarten.Karte;
import ch.plaintext.board.api.IBoardDiagrammKarten.Spalte;
import ch.plaintext.boot.BaseIntegrationTest;
import ch.plaintext.security.ModulRolle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Karte 3079: Karten zu Diagrammen nur mit Zugang zum Board, nur eigenes Mandat, nur angefragte Diagramme. */
class BoardDiagrammKartenTest extends BaseIntegrationTest {

    @Autowired
    BoardDeckService service;
    @Autowired
    IBoardDiagrammKarten quelle;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    BoardStackRepository stackRepository;
    @Autowired
    BoardCardRepository cardRepository;
    @MockitoBean
    PlaintextSecurity security;
    @MockitoBean
    ModulRolle modulRolle;

    long vorrat;
    long done;
    long zwei;

    @BeforeEach
    void setup() {
        leeren();
        when(security.getMandat()).thenReturn("TEST");
        when(security.ifGranted("USER")).thenReturn(true);
        when(modulRolle.darf("board")).thenReturn(true);
        long board = service.createBoard("Backlog", "TEST").id;
        vorrat = service.createStack(board, "vorrat", "TEST").id;
        done = service.createStack(board, "done", "TEST").id;
        zwei = service.createCard(vorrat, "a", "x {drawio:7} y {drawio:8} {drawio:7} {drawio:<id>}", null, null, "TEST").id;
        service.createCard(vorrat, "ohne Bild", "nur Text", null, null, "TEST");
        BoardCard archiviert = cardRepository.findById(
                service.createCard(done, "alt", "{drawio:7}", null, null, "TEST").id).orElseThrow();
        archiviert.setArchived(true);
        cardRepository.save(archiviert);
        long fremd = service.createStack(service.createBoard("Fremd", "ANDERES").id, "vorrat", "ANDERES").id;
        service.createCard(fremd, "geheim", "{drawio:7}", null, null, "ANDERES");
    }

    @AfterEach
    void leeren() {
        cardRepository.deleteAll();
        stackRepository.deleteAll();
        boardRepository.deleteAll();
    }

    @Test
    void nurAngefragteDiagrammeDesEigenenMandats() {
        assertThat(quelle.zuDiagrammen(Set.of(7L, 99L))).singleElement().satisfies(b -> {
            assertThat(b.titel()).isEqualTo("Backlog");
            assertThat(b.karten()).containsExactly(new Karte(zwei, "a", vorrat, List.of(7L)));
            assertThat(b.spalten()).containsExactly(new Spalte(vorrat, "vorrat", 2), new Spalte(done, "done", 0));
        });
        assertThat(quelle.zuDiagrammen(Set.of(99L))).isEmpty();
        assertThat(quelle.zuDiagrammen(Set.of())).isEmpty();
    }

    @Test
    void ohneZugangZumBoardLeer() {
        when(modulRolle.darf("board")).thenReturn(false);
        assertThat(quelle.zuDiagrammen(Set.of(7L))).isEmpty();
        when(modulRolle.darf("board")).thenReturn(true);
        when(security.ifGranted("USER")).thenReturn(false);
        assertThat(quelle.zuDiagrammen(Set.of(7L))).isEmpty();
    }
}
