/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.board.BoardListeService.Filter;
import ch.plaintext.board.BoardListeService.Karte;
import ch.plaintext.board.BoardListeService.Liste;
import ch.plaintext.boot.BaseIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Karte 3082: kompakte Liste, seitenweise ohne Luecke und Doppel, Filter und Textsuche gegen PostgreSQL. */
class BoardListeServiceTest extends BaseIntegrationTest {

    private static final Filter ALLE = new Filter(null, null, false, null, null, false);

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BoardDeckService service;
    @Autowired
    BoardListeService liste;

    long boardId;
    long todo;
    long done;

    @BeforeEach
    void setup() {
        aufraeumen();
        boardId = service.createBoard("Backlog", "TEST").id;
        todo = service.createStack(boardId, "todo", "TEST").id;
        done = service.createStack(boardId, "done", "TEST").id;
    }

    @AfterEach
    void aufraeumen() {
        jdbc.execute("TRUNCATE board CASCADE");
    }

    @Test
    void seiten_ohneLueckeUndDoppel_auchBeiGleicherPrioritaet() {
        List<Long> angelegt = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            angelegt.add(karte(todo, "k" + i, "", 5));
        }

        assertThat(blaettern(ALLE, 3, () -> { })).containsExactlyElementsOf(angelegt);
        assertThat(liste.liste(boardId, ALLE, null, 7, "TEST").naechsteSeite()).isNull();
        assertThat(liste.liste(boardId, ALLE, null, 3, "TEST").gesamt()).isEqualTo(7);
    }

    @Test
    void seiten_karteWandertWaehrendDesBlaetternsWeg_keineAndereFehlt() {
        List<Long> angelegt = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            angelegt.add(karte(todo, "k" + i, "", i));
        }

        List<Long> gelesen = blaettern(ALLE, 2, () -> jdbc.update("UPDATE board_card SET stack_id = ? WHERE id = ?",
                done, angelegt.get(0)));

        assertThat(gelesen).containsExactlyElementsOf(angelegt);
    }

    @Test
    void done_nurAufWunsch_trefferStehenTrotzdemImKopf() {
        long offen = karte(todo, "offen", "", 0);
        long fertig = karte(done, "fertig", "", 0);

        Liste vorgabe = liste.liste(boardId, ALLE, null, null, "TEST");

        assertThat(ids(vorgabe)).containsExactly(offen);
        assertThat(vorgabe.spalten()).extracting(s -> s.titel() + "=" + s.treffer()).containsExactly("todo=1", "done=1");
        assertThat(ids(suche(new Filter(null, null, false, null, null, true)))).containsExactly(offen, fertig);
        assertThat(ids(suche(new Filter("DONE", null, false, null, null, false)))).containsExactly(fertig);
    }

    @Test
    void tags_alleOderEines_zusammenMitTextUndSeiten() {
        long beide = karte(todo, "MCP eins", "", 0);
        long nurA = karte(todo, "x", "steht nur im Text: mcp", 1);
        long nurB = karte(todo, "mcp drei", "", 2);
        long ohneText = karte(todo, "anderes", "", 3);
        karte(todo, "mcp ohne Tag", "", 4);
        for (long k : List.of(beide, nurA, ohneText)) {
            service.setTag(k, "Rizenbach", "TEST");
        }
        for (long k : List.of(beide, nurB)) {
            service.setTag(k, "App und Module", "TEST");
        }
        List<String> tags = List.of("rizenbach", "APP und Module");

        assertThat(ids(suche(new Filter(null, List.of("RIZENBACH"), false, null, null, false))))
                .containsExactly(beide, nurA, ohneText);
        assertThat(ids(suche(new Filter(null, tags, false, null, null, false)))).containsExactly(beide);
        assertThat(blaettern(new Filter(null, tags, true, null, "mcp", false), 1, () -> { }))
                .containsExactly(beide, nurA, nurB);
        assertThat(suche(new Filter(null, List.of("gibt es nicht"), true, null, null, false)).gesamt()).isZero();
    }

    @Test
    void label_undSucheMitUmlautUndPlatzhalter() {
        long a = karte(todo, "a", "ÜBERSICHT bei 100% fertig", 0);
        long b = karte(todo, "b", "100 fertig", 1);
        service.setLabel(b, "Blockiert", null, "TEST");

        assertThat(ids(suche(new Filter(null, null, false, "blockiert", null, false)))).containsExactly(b);
        assertThat(ids(suche(new Filter(null, null, false, null, "übersicht", false)))).containsExactly(a);
        assertThat(ids(suche(new Filter(null, null, false, null, "100% f", false)))).containsExactly(a);
        assertThat(ids(suche(new Filter(null, null, false, null, "a_b", false)))).isEmpty();
    }

    @Test
    void ohneBeschreibung_undArchivierteFehlen() {
        long a = karte(todo, "a", "x".repeat(200_000), 0);
        long weg = karte(todo, "weg", "", 1);
        jdbc.update("UPDATE board_card SET archived = true WHERE id = ?", weg);

        Karte k = suche(ALLE).karten().get(0);

        assertThat(ids(suche(ALLE))).containsExactly(a);
        assertThat(k.kurzstand()).hasSize(160).endsWith("…");
        assertThat(k.spalte()).isEqualTo("todo");
    }

    @Test
    void fremdesMandat_undFremdesBoard_bleibenUnsichtbar() {
        long fremd = service.createBoard("Fremd", "ANDERES").id;
        service.createCard(service.createStack(fremd, "todo", "ANDERES").id, "geheim", null, null, null, "ANDERES");

        assertThat(suche(new Filter(null, null, false, null, "geheim", true)).gesamt()).isZero();
        assertThatThrownBy(() -> liste.liste(fremd, ALLE, null, null, "TEST")).isInstanceOf(RuntimeException.class);
    }

    @Test
    void falscheAngaben_sagenWasGeht() {
        assertThatThrownBy(() -> suche(new Filter("review", null, false, null, null, false)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("todo, done");
        assertThatThrownBy(() -> liste.liste(boardId, ALLE, "2", null, "TEST"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("naechsteSeite");
    }

    @Test
    void kurzstand_istDerLetzteAbschnittMitAussage() {
        assertThat(BoardListeService.kurzstand(null)).isEmpty();
        assertThat(BoardListeService.kurzstand("Nur  ein\nText")).isEqualTo("Nur ein: Text");
        assertThat(BoardListeService.kurzstand("Auftrag\n\n## Analyse\n\nalt\n\n## PR offen (x, 23.12.)\n\n- Tests grün\n"
                + "- wartet\n\n## Messung (x)\n\n1\n\n## Kontext-Diagramm (x)\n\n{drawio:1}"))
                .isEqualTo("PR offen (x, 23.12.): - Tests grün - wartet");
        assertThat(BoardListeService.kurzstand("x".repeat(158) + "😀😀")).isEqualTo("x".repeat(158) + "…");
    }

    private Liste suche(Filter f) {
        return liste.liste(boardId, f, null, null, "TEST");
    }

    private List<Long> blaettern(Filter f, int limit, Runnable nachErsterSeite) {
        Liste l = liste.liste(boardId, f, null, limit, "TEST");
        List<Long> alle = new ArrayList<>(ids(l));
        nachErsterSeite.run();
        while (l.naechsteSeite() != null) {
            l = liste.liste(boardId, f, l.naechsteSeite(), limit, "TEST");
            alle.addAll(ids(l));
        }
        return alle;
    }

    private long karte(long stapel, String titel, String text, int order) {
        return service.createCard(stapel, titel, text, order, null, "TEST").id;
    }

    private static List<Long> ids(Liste l) {
        return l.karten().stream().map(Karte::id).toList();
    }
}
