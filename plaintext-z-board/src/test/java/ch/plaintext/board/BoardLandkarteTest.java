/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardLandkarteService.GruppeNeu;
import ch.plaintext.board.BoardLandkarteService.KarteNeu;
import ch.plaintext.boot.BaseIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** Karte 2913: Ebenen, Okay fuer Umbauten, Versionen, done nur aus der Sitzung, Briefing-Doku, Live-Anzeige. */
class BoardLandkarteTest extends BaseIntegrationTest {

    @Autowired
    BoardDeckService service;
    @Autowired
    BoardLandkarteService landkarte;
    @Autowired
    BoardLiveService live;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    BoardStackRepository stackRepository;
    @Autowired
    BoardCardRepository cardRepository;
    @Autowired
    BoardGruppeRepository gruppeRepository;
    @Autowired
    BoardLandkarteRepository landkarteRepository;
    @Autowired
    BoardBriefingRepository briefingRepository;
    @MockitoBean
    PlaintextSecurity security;

    long boardId;
    long vorrat;
    long done;
    long a;
    long b;

    @BeforeEach
    void setup() {
        leeren();
        when(security.getMandat()).thenReturn("TEST");
        boardId = service.createBoard("B", "TEST").id;
        vorrat = service.createStack(boardId, "vorrat", "TEST").id;
        done = service.createStack(boardId, "done", "TEST").id;
        a = service.createCard(vorrat, "infra-lang-a", "", null, null, "TEST").id;
        b = service.createCard(vorrat, "infra-lang-b", "", null, null, "TEST").id;
    }

    @AfterEach
    void leeren() {
        briefingRepository.deleteAll();
        landkarteRepository.deleteAll();
        cardRepository.deleteAll();
        gruppeRepository.deleteAll();
        stackRepository.deleteAll();
        boardRepository.deleteAll();
    }

    private GruppeNeu gruppe(String name, KarteNeu... karten) {
        return new GruppeNeu("vorrat", name, null, null, List.of(karten));
    }

    @Test
    void gruppenBrauchenOkay_einordnenNicht_jedeAenderungIstEineVersion() {
        assertThatThrownBy(() -> landkarte.aendern(boardId, List.of(gruppe("Infrastruktur")), "x", false, "TEST"))
                .hasMessageContaining("Okay");
        assertThat(gruppeRepository.count()).isZero();

        landkarte.aendern(boardId, List.of(gruppe("Infrastruktur", new KarteNeu(a, "Netz trennen"))), "Start", true,
                "TEST");
        var l = landkarte.aendern(boardId, List.of(gruppe("infrastruktur", new KarteNeu(b, null))), "b dazu", false,
                "TEST");
        assertThat(l.version()).isEqualTo(2);
        var g = l.spalten().get(0).gruppen().get(0);
        assertThat(g.name()).isEqualTo("Infrastruktur");
        assertThat(g.karten()).extracting(BoardLandkarteService.Karte::name)
                .containsExactly("Netz trennen", "infra-lang-b");
        assertThat(landkarteRepository.findByBoardIdOrderByVersionNrDesc(boardId).get(1).getInhalt())
                .contains("Netz trennen (" + a + ")");
        assertThat(service.card(a, "TEST").gruppe).isEqualTo("Infrastruktur");
    }

    @Test
    void ebeneZweiOhneKarten_doneNurAusDerSitzung() {
        service.moveCard(a, done, 0, "TEST");
        var l = landkarte.landkarte(boardId, 2, null, null, "TEST");
        assertThat(l.spalten().get(0).gruppen()).singleElement()
                .satisfies(g -> assertThat(g.karten()).isNull());
        assertThat(l.spalten().get(1).anzahl()).isZero();
        assertThat(landkarte.landkarte(boardId, 2, "done", Instant.now().minusSeconds(600), "TEST").spalten())
                .singleElement().satisfies(s -> assertThat(s.anzahl()).isEqualTo(1));
        assertThat(landkarte.landkarte(boardId, 2, "done", Instant.now().plusSeconds(600), "TEST").spalten().get(0)
                .anzahl()).isZero();
    }

    @Test
    void gruppeZaehltNurInIhrerSpalte_undLaesstSichAufloesen() {
        landkarte.aendern(boardId, List.of(gruppe("G", new KarteNeu(a, null))), "Start", true, "TEST");
        service.moveCard(a, done, 0, "TEST");
        assertThat(service.card(a, "TEST").gruppe).isNull();
        assertThatThrownBy(() -> landkarte.aendern(boardId, List.of(gruppe("G", new KarteNeu(a, null))), "x", false,
                "TEST")).hasMessageContaining("done");
        landkarte.aendern(boardId, List.of(new GruppeNeu("vorrat", "G", null, true, null)), "weg", true, "TEST");
        assertThat(gruppeRepository.count()).isZero();
    }

    @Test
    void briefingUndLive_bleibenImMandat() {
        landkarte.briefingAblegen(boardId, "Refinement", "## Entscheide\n- x", 5, 8, 3, "TEST");
        assertThat(landkarte.briefings(boardId, "TEST")).singleElement()
                .satisfies(x -> assertThat(x.verschoben()).isEqualTo(8));
        assertThatThrownBy(() -> landkarte.briefings(boardId, "FREMD"))
                .isInstanceOf(java.util.NoSuchElementException.class);
        assertThatThrownBy(() -> live.zeigen(boardId, null, null, a, true, null, "FREMD"))
                .isInstanceOf(java.util.NoSuchElementException.class);
        assertThat(live.zeigen(boardId, null, null, a, false, "Netz", "TEST").oeffnen()).isTrue();
        assertThat(live.zeigen(boardId, "vorrat", null, null, false, null, "TEST").nr()).isEqualTo(2);
        // Karte 2920: vollbild, abschnitt und scrollen wirken in der Karte, oeffnen sie also
        assertThatThrownBy(() -> live.zeigen(boardId, new BoardLiveService.Zeige(0, null, null, null, false, null,
                null, false, true, null, null), "TEST")).hasMessageContaining("karteId");
        assertThatThrownBy(() -> live.zeigen(boardId, new BoardLiveService.Zeige(0, null, null, a, false, null,
                null, false, false, null, 5000), "TEST")).hasMessageContaining("scrollen");
        var z = live.zeigen(boardId, new BoardLiveService.Zeige(0, null, null, a, false, null, "Netz", true, false,
                "Entscheid Daniel", 30), "TEST");
        assertThat(z.oeffnen()).isTrue();
        assertThat(z.nr()).isEqualTo(3);
        assertThat(z.lane()).isEqualTo("Netz");
    }
}
