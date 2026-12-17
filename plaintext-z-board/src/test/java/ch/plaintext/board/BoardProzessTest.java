/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardProzessService.RegelNeu;
import ch.plaintext.boot.BaseIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Karte 2914: Wechselregeln, Ausnahme nur fuer ROOT in echter Anmeldung, Spalten einrichten. */
class BoardProzessTest extends BaseIntegrationTest {

    @Autowired
    BoardDeckService service;
    @Autowired
    BoardProzessService prozesse;
    @Autowired
    BoardImportService importService;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    BoardStackRepository stackRepository;
    @Autowired
    BoardCardRepository cardRepository;
    @Autowired
    BoardCommentRepository commentRepository;
    @Autowired
    BoardTagRepository tagRepository;
    @Autowired
    BoardLabelRepository labelRepository;
    @Autowired
    BoardProzessRepository prozessRepository;
    @Autowired
    BoardProzessRegelRepository regelRepository;
    @MockitoBean
    PlaintextSecurity security;

    long boardId;
    long todo;
    long inprogress;
    long done;
    long karte;

    @BeforeEach
    void setup() {
        leeren();
        when(security.getMandat()).thenReturn("TEST");
        when(security.getId()).thenReturn(1L);
        when(security.getUser()).thenReturn("daniel");
        boardId = service.createBoard("Testboard", "TEST").id;
        todo = service.createStack(boardId, "todo", "TEST").id;
        inprogress = service.createStack(boardId, "inprogress", "TEST").id;
        done = service.createStack(boardId, "done", "TEST").id;
        karte = service.createCard(todo, "a", "", null, null, "TEST").id;
    }

    @org.junit.jupiter.api.AfterEach
    void leeren() {
        regelRepository.deleteAll();
        prozessRepository.deleteAll();
        commentRepository.deleteAll();
        cardRepository.deleteAll();
        tagRepository.deleteAll();
        labelRepository.deleteAll();
        stackRepository.deleteAll();
        boardRepository.deleteAll();
    }

    /** Anmeldung mit diesen Authorities; ROLE_* beantwortet ifGranted wie in der Huelle. */
    private void anmelden(String... authorities) {
        when(security.getAuthentication()).thenReturn(new UsernamePasswordAuthenticationToken("daniel", null,
                AuthorityUtils.createAuthorityList(authorities)));
        when(security.ifGranted(anyString()))
                .thenAnswer(i -> List.of(authorities).contains("ROLE_" + i.getArgument(0)));
    }

    private long prozess(boolean aktiv) {
        return prozesse.prozessAnlegen(boardId, "Entwicklung", List.of(
                new RegelNeu("inprogress", "ABSCHNITT", "Auftrag"),
                new RegelNeu("inprogress", "CHECKLISTE", null),
                new RegelNeu("inprogress", "BEARBEITER", null),
                new RegelNeu("done", "CHECKLISTE_ABGEHAKT", null),
                new RegelNeu("done", "ABSCHNITT", "Beleg"),
                new RegelNeu("done", "OHNE_LABEL", "Entscheid offen")), aktiv, "TEST").id();
    }

    private long stapel() {
        return service.card(karte, "TEST").stackId;
    }

    @Test
    void ohneAktivenProzess_aendertSichNichts() {
        prozess(false);
        service.moveCard(karte, done, 0, "TEST");
        assertThat(stapel()).isEqualTo(done);
    }

    @Test
    void wechselGesperrt_nenntAllesWasFehlt_undGehtNachErfuellung() {
        prozess(true);
        assertThatThrownBy(() -> service.moveCard(karte, inprogress, 0, "TEST"))
                .isInstanceOfSatisfying(BoardRegelVerletzung.class, e -> assertThat(e.getGruende()).hasSize(3))
                .hasMessageContaining("Auftrag").hasMessageContaining("Checkliste").hasMessageContaining("Bearbeiter");
        assertThat(stapel()).isEqualTo(todo);

        service.appendDescription(karte, "## Auftrag Daniel\nBauen\n\n## Abnahme\n- [ ] geht\n\n"
                + "## arbeitet daran: claude-z2-01 (heute)", "TEST");
        service.einreihen(karte, inprogress, null, "TEST");
        assertThat(stapel()).isEqualTo(inprogress);

        service.setLabel(karte, "Entscheid offen", null, "TEST");
        assertThatThrownBy(() -> service.moveCard(karte, done, 0, "TEST"))
                .hasMessageContaining("1 von 1 offen").hasMessageContaining("Beleg")
                .hasMessageContaining("Entscheid offen");
        service.removeLabelByTitel(karte, "Entscheid offen", "TEST");
        // Agenten haengen nur an: derselbe Punkt, spaeter abgehakt, zaehlt als erledigt
        service.appendDescription(karte, "## Beleg\nTests 5/5\n\n- [x] geht", "TEST");
        service.moveCard(karte, done, 0, "TEST");
        assertThat(stapel()).isEqualTo(done);
    }

    @Test
    void umwegUeberspringtKeineRegel_rueckwaertsIstFrei() {
        service.moveCard(karte, inprogress, 0, "TEST");
        prozess(true);
        service.moveCard(karte, todo, 0, "TEST"); // rueckwaerts
        assertThatThrownBy(() -> service.moveCard(karte, done, 0, "TEST"))
                .hasMessageContaining("Auftrag").hasMessageContaining("Beleg");
    }

    @Test
    void importUmgehtDieRegelnNicht() {
        prozess(true);
        BoardDeckJson.CardImportJson j = new BoardDeckJson.CardImportJson();
        j.id = karte;
        j.stackId = done;
        j.title = "a";
        assertThatThrownBy(() -> importService.importCard(boardId, j, "TEST", "x"))
                .isInstanceOf(BoardRegelVerletzung.class);
    }

    @Test
    void ausnahme_nurRootInEchterAnmeldung_mitBegruendung() {
        prozess(true);
        // Agent per MCP: Token unter Daniels Benutzer, also samt Rolle ROOT
        anmelden("ROLE_ROOT", "SCOPE_READ", "SCOPE_WRITE", "SCOPE_ADMIN");
        assertThatThrownBy(() -> service.einreihenMitAusnahme(karte, done, null, "eilt", "TEST"))
                .isInstanceOf(SecurityException.class);
        anmelden("ROLE_ADMIN");
        assertThatThrownBy(() -> service.einreihenMitAusnahme(karte, done, null, "eilt", "TEST"))
                .isInstanceOf(SecurityException.class);
        anmelden("ROLE_ROOT");
        when(security.isImpersonating()).thenReturn(true);
        assertThatThrownBy(() -> service.einreihenMitAusnahme(karte, done, null, "eilt", "TEST"))
                .isInstanceOf(SecurityException.class);
        when(security.isImpersonating()).thenReturn(false);
        assertThatThrownBy(() -> service.einreihenMitAusnahme(karte, done, null, " ", "TEST"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(stapel()).isEqualTo(todo);

        service.einreihenMitAusnahme(karte, done, null, "eilt", "TEST");
        assertThat(stapel()).isEqualTo(done);
        assertThat(service.comments(karte, "TEST")).singleElement()
                .satisfies(c -> assertThat(c.message).contains("todo → done", "Beleg", "Begründung: eilt"));
    }

    @Test
    void agentKannProzessNichtAusschaltenOderLoeschen() {
        long p = prozess(true);
        anmelden("ROLE_ROOT", "SCOPE_ADMIN");
        assertThatThrownBy(() -> prozesse.prozessSchalten(p, false, "TEST")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> prozesse.prozessLoeschen(p, "TEST")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> prozesse.spalteSchieben(boardId, done, -1, "TEST"))
                .isInstanceOf(SecurityException.class);

        anmelden("ROLE_ADMIN");
        prozesse.prozessSchalten(p, false, "TEST");
        assertThat(prozesse.prozesse(boardId, "TEST").get(0).aktiv()).isFalse();
        prozesse.prozessLoeschen(p, "TEST");
        assertThat(regelRepository.count()).isZero();
    }

    @Test
    void spalten_anlegenUmbenennenOrdnenLoeschen() {
        anmelden("ROLE_ADMIN");
        prozesse.spalteAnlegen(boardId, " review ", "TEST");
        long review = service.stacks(boardId, "TEST").get(3).id;
        prozesse.spalteSchieben(boardId, review, -1, "TEST");
        prozesse.spalteAendern(boardId, inprogress, "in Arbeit", 5, "TEST");
        assertThat(service.stacks(boardId, "TEST")).extracting(s -> s.title)
                .containsExactly("todo", "in Arbeit", "review", "done");
        assertThat(service.stacks(boardId, "TEST").get(1).id).isEqualTo(inprogress);

        assertThatThrownBy(() -> prozesse.spalteLoeschen(boardId, todo, "TEST")).hasMessageContaining("1 Karten");
        prozess2(review);
        assertThatThrownBy(() -> prozesse.spalteLoeschen(boardId, review, "TEST")).hasMessageContaining("Prozess");
        assertThatThrownBy(() -> prozesse.spalteAnlegen(boardId, "a|b", "TEST"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> prozesse.spalteAnlegen(boardId, "x", "FREMD"))
                .isInstanceOf(java.util.NoSuchElementException.class);
        regelRepository.deleteAll();
        assertThatCode(() -> prozesse.spalteLoeschen(boardId, review, "TEST")).doesNotThrowAnyException();
    }

    private void prozess2(long spalte) {
        prozesse.prozessAnlegen(boardId, "P", List.of(new RegelNeu(String.valueOf(spalte), "BEARBEITER", null)),
                false, "TEST");
    }

    @Test
    void ungueltigeRegel_wirdAbgelehnt() {
        assertThatThrownBy(() -> prozesse.prozessAnlegen(boardId, "P",
                List.of(new RegelNeu("done", "ABSCHNITT", " ")), false, "TEST")).hasMessageContaining("Wert");
        assertThatThrownBy(() -> prozesse.prozessAnlegen(boardId, "P",
                List.of(new RegelNeu("done", "quatsch", null)), false, "TEST")).hasMessageContaining("CHECKLISTE");
        assertThat(prozessRepository.count()).isZero();
    }

    @Test
    void abschnitt_ignoriertCodeUndFremdeWoerter() {
        String text = "## Auftraggeber\nx\n```\n# Beleg\ny\n```\n## Mein Beleg\n\n### Detail\nz\n## Rest\nq";
        assertThat(BoardKriterium.abschnitt(text, "Beleg").trim()).isEqualTo("z");
        assertThat(BoardKriterium.abschnitt(text, "trag")).isEmpty();
    }

    @Test
    void boardLoeschen_nurAdmin_undRaeumtAllesWeg() {
        long anderes = service.createBoard("Bleibt", "TEST").id;
        long bleibt = service.createCard(service.createStack(anderes, "todo", "TEST").id, "b", "", null, null, "TEST").id;
        service.addComment(karte, "hallo", "1", "daniel", "TEST");
        service.setTag(karte, "Thema", "TEST");
        prozess(true);
        anmelden("ROLE_USER");
        assertThatThrownBy(() -> service.deleteBoard(boardId, "TEST")).isInstanceOf(SecurityException.class);

        anmelden("ROLE_ADMIN");
        assertThatThrownBy(() -> service.deleteBoard(boardId, "FREMD"))
                .isInstanceOf(java.util.NoSuchElementException.class);
        service.deleteBoard(boardId, "TEST");
        assertThat(boardRepository.findAll()).extracting(Board::getId).containsExactly(anderes);
        assertThat(cardRepository.findAll()).extracting(BoardCard::getId).containsExactly(bleibt);
        assertThat(stackRepository.findByBoardId(boardId)).isEmpty();
        assertThat(commentRepository.count()).isZero();
        assertThat(tagRepository.findByBoardId(boardId)).isEmpty();
        assertThat(prozessRepository.count()).isZero();
        assertThat(regelRepository.count()).isZero();
    }
}
