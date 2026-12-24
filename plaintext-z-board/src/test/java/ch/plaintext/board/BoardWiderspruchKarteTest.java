/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.BaseIntegrationTest;
import ch.plaintext.bus.ExecutionScope;
import ch.plaintext.bus.PlaintextBusEvent;
import ch.plaintext.i18n.seeds.I18nSeedsRead;
import ch.plaintext.i18n.seeds.I18nSeedsRead.Contradiction;
import ch.plaintext.i18n.seeds.I18nSeedsRead.Source;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 3190: höchstens eine offene Karte, kein Doppel, auch nicht gleichzeitig, Vermerk bei Auflösung. Gegen PostgreSQL. */
class BoardWiderspruchKarteTest extends BaseIntegrationTest {

    private static final Contradiction ANSICHT = new Contradiction("Ansicht", "fr", List.of(
            new Source("plaintext-z-board", "board.csv", "Aperçu"), new Source("plaintext-z-drawio", "drawio.csv", "Afficher")));
    private static final Contradiction NEU = new Contradiction("Neu", "en", List.of(
            new Source("", "plaintext-root.csv", "New"), new Source("plaintext-z-shorts", "shorts.csv", "Start\n`over`")));

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BoardDeckService deck;
    @Autowired
    BoardCardRepository karten;
    @Autowired
    BoardStackRepository stapel;
    @Autowired
    PlatformTransactionManager transaktionen;

    long boardId;
    long vorrat;
    long done;

    @BeforeEach
    void setup() {
        BoardTestDaten.leeren(jdbc);
        boardId = deck.createBoard("Backlog", "TEST").id;
        vorrat = deck.createStack(boardId, "vorrat", "TEST").id;
        done = deck.createStack(boardId, "Done", "TEST").id;
    }

    @AfterEach
    void aufraeumen() {
        BoardTestDaten.leeren(jdbc);
    }

    private void start(Contradiction... widersprueche) {
        start(vorrat, widersprueche);
    }

    private void start(long stapelId, Contradiction... widersprueche) {
        I18nSeedsRead gelesen = new I18nSeedsRead(List.of(widersprueche));
        new BoardWiderspruchKarte(deck, karten, stapel, transaktionen, stapelId)
                .onEvent(gelesen, new PlaintextBusEvent<>(gelesen, ExecutionScope.APPLICATION, null, null, Instant.now()));
    }

    private List<BoardCard> alle() {
        return karten.findByStackIdOrderBySortIndex(vorrat);
    }

    @Test
    void buendeltAlleNeuenInEinerKarteGanzUnten() {
        start(ANSICHT, NEU);

        assertThat(alle()).singleElement().satisfies(k -> {
            assertThat(k.getTitle()).startsWith(BoardWiderspruchKarte.TITEL);
            assertThat(k.getSortIndex()).isEqualTo(999);
            assertThat(k.getDescription()).contains(
                    "`" + BoardWiderspruchKarte.kennung(ANSICHT) + "` «Ansicht» (fr)",
                    "gilt heute: «Aperçu» aus `board.csv`, Modul `plaintext-z-board`",
                    "auch in: «Afficher» aus `drawio.csv`, Modul `plaintext-z-drawio`",
                    "gilt heute: «New» aus `plaintext-root.csv`\n",
                    "«Start 'over'»");
        });
    }

    @Test
    void neueKommenAufDieOffeneKarteUndKeinerDoppelt() {
        start(ANSICHT);
        String vorher = alle().get(0).getDescription();
        start(ANSICHT);
        assertThat(alle()).singleElement().satisfies(k -> assertThat(k.getDescription()).isEqualTo(vorher));

        start(ANSICHT, NEU);
        assertThat(alle()).singleElement().satisfies(k -> assertThat(k.getDescription())
                .startsWith(vorher).contains("## Neue Widersprüche", "` «Neu» (en)").containsOnlyOnce("` «Ansicht»"));
    }

    @Test
    void vermerktDieAufloesungGenauEinmalUndTraegtEinenRueckfallNeuEin() {
        start(ANSICHT, NEU);
        start(NEU);
        start(NEU);
        assertThat(alle()).singleElement().satisfies(k -> assertThat(k.getDescription())
                .containsOnlyOnce(BoardWiderspruchKarte.kennung(ANSICHT) + " aufgelöst")
                .doesNotContain(BoardWiderspruchKarte.kennung(NEU) + " aufgelöst"));

        start(ANSICHT, NEU);
        start(ANSICHT, NEU);
        assertThat(alle()).singleElement().satisfies(k -> assertThat(k.getDescription())
                .containsOnlyOnce("## Neue Widersprüche").containsOnlyOnce("## Aufgelöst"));
    }

    @Test
    void gleichzeitigeMeldungenErgebenEineKarte() throws Exception {
        int slots = 6;
        CyclicBarrier los = new CyclicBarrier(slots);
        try (ExecutorService pool = Executors.newFixedThreadPool(slots)) {
            List<Future<?>> laeufe = new ArrayList<>();
            for (int i = 0; i < slots; i++) {
                laeufe.add(pool.submit(() -> {
                    los.await(10, TimeUnit.SECONDS);
                    start(ANSICHT, NEU);
                    return null;
                }));
            }
            for (Future<?> f : laeufe) {
                f.get(30, TimeUnit.SECONDS);
            }
        }
        assertThat(alle()).singleElement().satisfies(k -> assertThat(k.getDescription())
                .containsOnlyOnce("` «Ansicht»").containsOnlyOnce("` «Neu»"));
    }

    @Test
    void erledigteKarteZaehltNicht() {
        start(ANSICHT);
        jdbc.update("UPDATE board_card SET stack_id = ?", done);

        start(ANSICHT);

        assertThat(alle()).hasSize(1);
    }

    @Test
    void ohneEinstellungOderOhneWiderspruchGeschiehtNichts() {
        start(0, ANSICHT);
        start();
        assertThat(alle()).isEmpty();
    }
}
