/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.boot.deeplink.DeepLinkService;
import ch.plaintext.bus.ExecutionScope;
import ch.plaintext.bus.PlaintextBusEvent;
import ch.plaintext.projekt.api.ExterneVorgangQuelle;
import ch.plaintext.projekt.api.ExternesElement;
import ch.plaintext.projekt.api.VorgangArt;
import ch.plaintext.projekt.api.VorgangTermineGeaendert;
import ch.plaintext.security.ModulRolle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Karte 2926 (Board-POC der Projektplanung): Karten und Themen des Mandats werden angeboten; der Rückfluss der Termine
 * in die Fälligkeit schreibt nur mit Schalter und nur für Board-Karten. Beleg «Schreiben lokal» laut Entscheid im
 * Auftrag Daniels 17.12.2026.
 */
class BoardProjektQuelleTest {

    private BoardRepository boards;
    private BoardCardRepository karten;
    private BoardTagRepository tags;
    private BoardZugriff zugriff;
    private BoardDeckService deck;
    private PlaintextSecurity security;
    private Board board;
    private final BoardStackRepository spalten = mock(BoardStackRepository.class);
    private final ModulRolle modulRolle = mock(ModulRolle.class);
    private final DeepLinkService links = mock(DeepLinkService.class);

    @BeforeEach
    void aufbau() {
        boards = mock(BoardRepository.class);
        karten = mock(BoardCardRepository.class);
        tags = mock(BoardTagRepository.class);
        zugriff = mock(BoardZugriff.class);
        deck = mock(BoardDeckService.class);
        security = mock(PlaintextSecurity.class);
        when(security.getMandat()).thenReturn("m1");
        board = new Board();
        board.setId(1L);
        board.setMandat("m1");
        when(boards.findByMandat("m1")).thenReturn(List.of(board));
        when(modulRolle.darf("board")).thenReturn(true);
    }

    private BoardProjektQuelle quelle(boolean rueckfluss) {
        return new BoardProjektQuelle(boards, karten, tags, zugriff, deck, security, spalten, modulRolle, links, rueckfluss);
    }

    private BoardCard karte(long id, String titel, boolean archiviert, Date faellig) {
        BoardCard k = new BoardCard();
        k.setId(id);
        k.setTitle(titel);
        k.setArchived(archiviert);
        k.setDueDate(faellig);
        k.setBoard(board);
        return k;
    }

    private static PlaintextBusEvent<VorgangTermineGeaendert> ereignis(String quelle, String ref, String mandant) {
        VorgangTermineGeaendert e = new VorgangTermineGeaendert(1, 2, quelle, ref, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 4));
        return new PlaintextBusEvent<>(e, ExecutionScope.MANDAT, mandant, null, Instant.now());
    }

    @Test
    void bietetKartenOhneArchivUndThemenDesMandatsAn() {
        BoardTag thema = new BoardTag();
        thema.setId(9L);
        thema.setTitle("Gantt");
        when(tags.findByBoardId(1L)).thenReturn(List.of(thema));
        Date faellig = Date.from(LocalDate.of(2027, 1, 15).atStartOfDay(BoardFrageService.ZONE).toInstant());
        when(karten.findByBoardId(1L)).thenReturn(List.of(karte(2926, "Gantt-Modul", false, faellig),
                karte(1, "Gantt alt", true, null), karte(2, "Anderes", false, null)));

        List<ExternesElement> l = quelle(false).elemente("gantt");

        assertThat(l).containsExactly(
                new ExternesElement("board", "thema:9", "Thema Gantt", VorgangArt.ABSCHNITT, null),
                new ExternesElement("board", "2926", "Gantt-Modul", VorgangArt.VORGANG, LocalDate.of(2027, 1, 15)));
        assertThat(quelle(false).elemente("2")).extracting(ExternesElement::ref).containsExactly("2");
    }

    @Test
    void elementFremdesMandatsIstUnbekannt() {
        when(zugriff.card(5L)).thenReturn(karte(5, "x", false, null));
        when(zugriff.board(1L, "m1")).thenThrow(new NoSuchElementException("fremd"));
        assertThat(quelle(false).element("5")).isNull();
        assertThat(quelle(false).element("abc")).isNull();
    }

    @Test
    void ohneRolleFuersBoardWederSucheNochElement() {
        when(modulRolle.darf("board")).thenReturn(false);
        when(karten.findByBoardId(1L)).thenReturn(List.of(karte(5, "Geheim", false, null)));
        when(zugriff.card(5L)).thenReturn(karte(5, "Geheim", false, null));
        assertThatThrownBy(() -> quelle(false).elemente("")).isInstanceOf(SecurityException.class).hasMessageContaining("Rolle");
        assertThatThrownBy(() -> quelle(false).element("5")).isInstanceOf(SecurityException.class).hasMessageNotContaining("Geheim");
    }

    private BoardStack spalte(long id, String titel) {
        BoardStack s = new BoardStack();
        s.setId(id);
        s.setTitle(titel);
        s.setBoard(board);
        when(spalten.findById(id)).thenReturn(Optional.of(s));
        return s;
    }

    private void backlogUndTodo() {
        board.setTitle("Werkstatt");
        List<BoardStack> beide = List.of(spalte(7, "Backlog"), spalte(8, "todo"));
        when(spalten.findByBoardIdOrderBySortIndex(1L)).thenReturn(beide);
        when(modulRolle.darfBearbeiten("board")).thenReturn(true);
    }

    @Test
    void neueKartenNurInsBacklogUndNurMitSchreibrecht() {
        backlogUndTodo();
        assertThat(quelle(false).orteFuerNeue()).containsExactly(new ExterneVorgangQuelle.Ort("7", "Werkstatt, Backlog"));
        LocalDate tag = LocalDate.of(2027, 3, 4);
        assertThatThrownBy(() -> quelle(false).anlegen("8", "X", tag, "k")).isInstanceOf(IllegalArgumentException.class);
        when(modulRolle.darfBearbeiten("board")).thenReturn(false);
        assertThat(quelle(false).orteFuerNeue()).isEmpty();
        assertThatThrownBy(() -> quelle(false).anlegen("7", "X", tag, "k")).isInstanceOf(IllegalArgumentException.class);
        verify(deck, never()).createCard(anyLong(), anyLong(), any(), any(), any(), any(), any());
    }

    @Test
    void derselbeVorgangErgibtNurEineKarte() {
        backlogUndTodo();
        BoardCard neu = karte(42, "Vermessen", false, null);
        neu.setStack(spalte(7, "Backlog"));
        CardJson antwort = CardJson.of(neu);
        when(security.getUser()).thenReturn("anna");
        when(karten.findById(42L)).thenReturn(Optional.of(neu));
        when(deck.createCard(1L, 7L, "Vermessen", "", null, "2027-03-04", "m1")).thenReturn(antwort);
        assertThat(quelle(false).anlegen("7", "Vermessen", LocalDate.of(2027, 3, 4), "projekt-vorgang:5")).isEqualTo("42");
        assertThat(neu.getExternKey()).isEqualTo("projekt-vorgang:5");

        when(karten.findByBoardIdAndExternKey(1L, "projekt-vorgang:5")).thenReturn(Optional.of(neu));
        assertThat(quelle(false).anlegen("7", "Vermessen", LocalDate.of(2027, 3, 4), "projekt-vorgang:5")).isEqualTo("42");
        verify(deck, times(1)).createCard(anyLong(), anyLong(), any(), any(), any(), any(), any());
    }

    @Test
    void linkNurMitRolleUndNurAufKartenDesMandats() {
        when(zugriff.card(5L)).thenReturn(karte(5, "x", false, null));
        when(links.buildRelativeLink("boardkarte", "m1", "5")).thenReturn("go");
        when(modulRolle.darf("board")).thenReturn(false);
        assertThat(quelle(false).link("5")).isNull();
        when(modulRolle.darf("board")).thenReturn(true);
        assertThat(quelle(false).link("5")).isEqualTo("go");
        assertThat(quelle(false).link("thema:9")).isNull();
        when(zugriff.board(1L, "m1")).thenThrow(new NoSuchElementException("fremd"));
        assertThat(quelle(false).link("5")).isNull();
    }

    @Test
    void ohneSchalterWirdNichtsGeschrieben() {
        quelle(false).onEvent(ereignis("board", "2926", "m1").payload(), ereignis("board", "2926", "m1"));
        verify(deck, never()).setDueDate(anyLong(), anyString(), anyString());
    }

    @Test
    void mitSchalterWirdDasEndeAlsFaelligkeitGeschrieben() {
        BoardProjektQuelle q = quelle(true);
        var e = ereignis("board", "2926", "m1");
        q.onEvent(e.payload(), e);
        verify(deck).setDueDate(2926L, "2027-03-04", "m1");
    }

    @Test
    void mitSchalterNurBoardKartenUndNurMitMandant() {
        BoardProjektQuelle q = quelle(true);
        for (var e : List.of(ereignis("wiki", "2926", "m1"), ereignis("board", "thema:9", "m1"),
                ereignis(null, null, "m1"), ereignis("board", "2926", null))) {
            q.onEvent(e.payload(), e);
        }
        verify(deck, never()).setDueDate(anyLong(), anyString(), anyString());
    }

    @Test
    void fehlerBeimSchreibenWirftNicht() {
        when(deck.setDueDate(7L, "2027-03-04", "m1")).thenThrow(new NoSuchElementException("weg"));
        var e = ereignis("board", "7", "m1");
        quelle(true).onEvent(e.payload(), e);
        verify(deck).setDueDate(7L, "2027-03-04", "m1");
    }
}
