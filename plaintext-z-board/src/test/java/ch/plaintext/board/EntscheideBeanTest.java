/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardFrageService.Frage;
import ch.plaintext.board.BoardFrageService.OffeneFrage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit-Tests fuer {@link EntscheideBean} (Seite «Entscheide», Karte 2824): Laden, Fokus ueber
 * ?karte=, Vorgabe der Empfehlung und das Senden — reine Mocks.
 */
@ExtendWith(MockitoExtension.class)
class EntscheideBeanTest {

    @Mock private BoardFrageService frageService;
    @Mock private BoardDeckService deckService;
    @Mock private PlaintextSecurity security;

    @InjectMocks private EntscheideBean bean;

    private OffeneFrage frageEins;
    private OffeneFrage frageZwei;
    private OffeneFrage unlesbar;

    @BeforeEach
    void setUp() {
        lenient().when(security.getMandat()).thenReturn("m1");
        BoardJson board = new BoardJson();
        board.id = 1;
        board.title = "Backlog";
        lenient().when(deckService.boards("m1")).thenReturn(List.of(board));

        frageEins = new OffeneFrage(10, "Karte eins", "inprogress",
                new Frage("kimi-0261", LocalDateTime.of(2026, 12, 8, 19, 45), "Weg A oder B?",
                        List.of("Weg A", "Weg B"), 2));
        frageZwei = new OffeneFrage(11, "Karte zwei", "todo",
                new Frage("clau-0269", LocalDateTime.of(2026, 12, 8, 20, 5), "Ja oder Nein?",
                        List.of("Ja", "Nein"), 1));
        unlesbar = new OffeneFrage(12, "Karte alt", "todo", null);
    }

    @Test
    void laden_fuelltEintraegeMitEmpfehlungAlsVorgabe() {
        when(frageService.offeneFragenAlleBoards("m1")).thenReturn(List.of(frageEins, frageZwei, unlesbar));

        bean.laden();

        assertThat(bean.getBoardTitel()).isEqualTo("Entscheide");
        assertThat(bean.getEintraege()).hasSize(3);
        EntscheideBean.Eintrag e = bean.getEintraege().get(0);
        assertThat(e.getKarteId()).isEqualTo(10L);
        assertThat(e.getOption()).isEqualTo(2);
        assertThat(e.getFrageText()).isEqualTo("Weg A oder B?");
        assertThat(e.getEmpfehlung()).isEqualTo(2);
        assertThat(e.getZeitText()).isEqualTo("08.12.2026 19:45");
        assertThat(e.getOptionenAlsItems()).extracting(i -> i.getLabel())
                .containsExactly("1. Weg A", "2. Weg B");
        assertThat(bean.getEintraege().get(2).isHatFrage()).isFalse();
    }

    @Test
    void laden_fokusKarteKommtZuerst() {
        when(frageService.offeneFragenAlleBoards("m1")).thenReturn(List.of(frageEins, frageZwei));
        bean.setKarte(11L);

        bean.laden();

        assertThat(bean.getEintraege().get(0).getKarteId()).isEqualTo(11L);
        assertThat(bean.getEintraege().get(1).getKarteId()).isEqualTo(10L);
    }

    @Test
    void laden_ohneBoard_bleibtLeer() {
        when(deckService.boards("m1")).thenReturn(List.of());

        bean.laden();

        assertThat(bean.getBoardTitel()).isNull();
        assertThat(bean.getEintraege()).isEmpty();
    }

    @Test
    void senden_delegiertUndLaedtNeu() {
        when(frageService.offeneFragenAlleBoards("m1")).thenReturn(List.of(frageEins));
        bean.laden();
        EntscheideBean.Eintrag e = bean.getEintraege().get(0);
        e.setOption(1);
        e.setDetail("A ist schneller");

        bean.senden(e);

        verify(frageService).entscheiden(10L, 1, "A ist schneller", "m1");
        verify(frageService, org.mockito.Mockito.times(2)).offeneFragenAlleBoards("m1");
    }

    @Test
    void senden_ohneWahl_tutNichts() {
        when(frageService.offeneFragenAlleBoards("m1")).thenReturn(List.of(unlesbar));
        bean.laden();
        EntscheideBean.Eintrag e = bean.getEintraege().get(0);
        assertThat(e.getOption()).isEqualTo(0);

        bean.senden(e);

        org.mockito.Mockito.verify(frageService, org.mockito.Mockito.never())
                .entscheiden(org.mockito.ArgumentMatchers.anyLong(),
                        org.mockito.ArgumentMatchers.anyInt(),
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
    }
}