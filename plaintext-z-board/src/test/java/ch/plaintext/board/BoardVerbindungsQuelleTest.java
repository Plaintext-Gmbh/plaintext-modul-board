/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.BaseIntegrationTest;
import ch.plaintext.boot.menu.ModuleRoleProperties;
import ch.plaintext.security.ModulRolle;
import ch.plaintext.verbindung.AenderungAbgelehnt;
import ch.plaintext.verbindung.ElementAenderung;
import ch.plaintext.verbindung.VerbindungsAngebot;
import ch.plaintext.verbindung.VerbindungsKontext;
import ch.plaintext.verbindung.VerbindungsQuelle;
import ch.plaintext.verbindung.VerbundenesElement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Karte 3196: Welche Karten ein Board an Abonnenten liefert, und dass Rolle und Mandat gelten. */
class BoardVerbindungsQuelleTest extends BaseIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BoardDeckService service;
    @Autowired
    BoardCardRepository cardRepository;
    @Autowired
    BoardVerbindungsQuelle quelle;
    @Autowired
    KarteDeepLinkTarget link;
    @MockitoBean
    PlaintextSecurity security;
    @MockitoBean
    ModulRolle modulRolle;

    private final LocalDate heute = LocalDate.now(BoardFrageService.ZONE);
    long board;
    long todo;
    long done;

    @BeforeEach
    void setup() {
        leeren();
        when(modulRolle.darf("board")).thenReturn(true);
        board = service.createBoard("Backlog", "test").id;
        todo = service.createStack(board, "todo", "test").id;
        done = service.createStack(board, "Done", "test").id;
    }

    @AfterEach
    void leeren() {
        BoardTestDaten.leeren(jdbc);
    }

    private long karte(long spalte, String titel, String faellig) {
        return service.createCard(spalte, titel, "## Auftrag\ngeheime Einzelheit\n\n## Stand\nwartet", null, faellig, "test").id;
    }

    private List<VerbundenesElement> lies(String ref, String mandat) {
        return quelle.elemente(ref, new VerbindungsKontext(mandat, "anna", mandat, null));
    }

    private List<String> refs(String ref) {
        return lies(ref, "test").stream().map(VerbundenesElement::ref).toList();
    }

    @Test
    void bietetBoardSpaltenUndLabelsNurMitModulrolleAn() {
        long label = service.createLabel(board, "Wartet auf Daniel", "d32f2f", "test").id;
        assertThat(quelle.angebote("test", "anna")).extracting(VerbindungsAngebot::ref, VerbindungsAngebot::name, VerbindungsAngebot::gehoertZu).containsExactly(
                tuple("" + board, "Backlog", null),
                tuple(board + ":spalte:" + todo, "Backlog, Spalte todo", "" + board),
                tuple(board + ":spalte:" + done, "Backlog, Spalte Done", "" + board),
                tuple(board + ":label:" + label, "Backlog, Label Wartet auf Daniel", "" + board));
        assertThat(quelle.angebote("anderes", "eva")).isEmpty();
        when(modulRolle.darf("board")).thenReturn(false);
        assertThat(quelle.angebote("test", "anna")).isEmpty();
    }

    @Test
    void liefertKartenMitFaelligkeitAlsGanzenTagOhneBeschreibung() {
        long k = karte(todo, "Vertrag prüfen", "2027-03-28"); // Umstellung auf Sommerzeit: der Tag hat 23 Stunden
        karte(todo, "ohne Datum", null);
        service.setLabel(k, "Zu überprüfen", null, "test");
        assertThat(lies("" + board, "test")).singleElement().satisfies(e -> {
            assertThat(e.ref()).isEqualTo("" + k);
            assertThat(e.titel()).isEqualTo("Vertrag prüfen-" + k);
            assertThat(e.start()).isEqualTo(Instant.parse("2027-03-27T23:00:00Z"));
            assertThat(e.ende()).isEqualTo(Instant.parse("2027-03-28T22:00:00Z"));
            assertThat(e.ganztags()).isTrue();
            assertThat(e.erledigt()).isFalse();
            assertThat(e.beschreibung()).contains("Board: Backlog", "Spalte: todo", "Labels: Zu überprüfen", "Stand: Stand: wartet",
                    "Mandat: test").doesNotContain("geheime Einzelheit");
            assertThat(e.link()).contains("boardkarte", "" + k);
        });
    }

    @Test
    void uhrzeitDerFaelligkeitZaehltAlsDerTagInZuerich() {
        karte(todo, "spät", "2027-01-10T23:30:00Z");
        assertThat(lies("" + board, "test").getFirst().start()).isEqualTo(Instant.parse("2027-01-10T23:00:00Z"));
    }

    @Test
    void doneUndArchiviertSindErledigtUndVerschwindenNach90Tagen() {
        long fertig = karte(done, "fertig", heute.minusDays(BoardVerbindungsQuelle.ERLEDIGT_TAGE).toString());
        karte(done, "lange fertig", heute.minusDays(BoardVerbindungsQuelle.ERLEDIGT_TAGE + 1).toString());
        long offen = karte(todo, "lange offen", heute.minusDays(400).toString());
        long weg = karte(todo, "archiviert", heute.toString());
        BoardCard archiviert = cardRepository.findById(weg).orElseThrow();
        archiviert.setArchived(true);
        cardRepository.save(archiviert);
        assertThat(lies("" + board, "test")).extracting(VerbundenesElement::ref, VerbundenesElement::erledigt).containsExactly(
                tuple("" + fertig, true), tuple("" + offen, false),
                tuple("" + weg, true));
    }

    @Test
    void spalteUndLabelSchraenkenEin() {
        long a = karte(todo, "a", "2027-03-01");
        long b = karte(done, "b", "2027-03-01");
        service.setLabel(b, "Wartet auf Daniel", null, "test");
        long label = service.board(board, "test").labels.getFirst().id;
        assertThat(refs("" + board)).containsExactly("" + a, "" + b);
        assertThat(refs(board + ":spalte:" + todo)).containsExactly("" + a);
        assertThat(refs(board + ":label:" + label)).containsExactly("" + b);
        service.moveCard(a, done, 0, "test");
        assertThat(refs(board + ":spalte:" + todo)).isEmpty();
        assertThat(refs(board + ":label:99999")).isEmpty();
        assertThat(refs(board + ":unsinn")).isEmpty();
        assertThat(refs("unsinn")).isEmpty();
    }

    @Test
    void fremdesMandatLiefertNichtsUndDasLesenBrauchtKeineAnmeldung() {
        long k = karte(todo, "geheim", "2027-03-01");
        long fremd = service.createBoard("Fremd", "anderes").id;
        clearInvocations(security);
        assertThat(lies("" + board, "anderes")).isEmpty();
        assertThat(lies(board + ":spalte:" + todo, "anderes")).isEmpty();
        assertThat(lies("" + fremd, "test")).isEmpty();
        assertThat(refs("" + board)).containsExactly("" + k);
        verifyNoInteractions(security);
    }

    /** Karte 3197: Name und Link verrieten sonst das Mandat der veröffentlichenden Person. */
    @Test
    void einAnderesMandatErfaehrtDenNamenDesMandatsNicht() {
        karte(todo, "Vertrag prüfen", "2027-03-01");
        assertThat(quelle.elemente("" + board, new VerbindungsKontext("test", "anna", "anderes", null))).singleElement().satisfies(e -> {
            assertThat(e.link()).isNull();
            assertThat(e.beschreibung()).contains("Board: Backlog").doesNotContain("Mandat", "test");
        });
    }

    @Test
    void derStandWechseltNurMitEinerAenderung() {
        long k = karte(todo, "a", "2027-03-01");
        String vorher = lies("" + board, "test").getFirst().stand();
        assertThat(lies("" + board, "test").getFirst().stand()).isEqualTo(vorher);
        service.setDueDate(k, "2027-03-02", "test");
        assertThat(lies("" + board, "test").getFirst().stand()).isNotEqualTo(vorher);
    }

    // ------------------------------------------------------------------ Rückweg

    private void aendere(String ref, long karte, ElementAenderung neu, String stand, String mandat) {
        quelle.aendere(ref, "" + karte, neu, stand, new VerbindungsKontext(mandat, "anna", mandat, "beat"));
    }

    private void aendere(long karte, ElementAenderung neu) {
        aendere("" + board, karte, neu, element(karte).stand(), "test");
    }

    private VerbundenesElement element(long karte) {
        return lies("" + board, "test").stream().filter(e -> e.ref().equals("" + karte)).findFirst().orElseThrow();
    }

    private void lehntAb(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOf(AenderungAbgelehnt.class);
    }

    private static Instant tag(String tag) {
        return LocalDate.parse(tag).atStartOfDay(BoardFrageService.ZONE).toInstant();
    }

    @Test
    void titelUndTagKommenZurueckUndStehenMitPersonAnDerKarte() {
        long k = karte(todo, "alt", "2027-03-01");
        aendere(k, new ElementAenderung("neu", tag("2027-03-28"), tag("2027-03-29"), false)); // 23-Stunden-Tag
        assertThat(element(k).titel()).isEqualTo("neu-" + k);
        assertThat(element(k).start()).isEqualTo(tag("2027-03-28"));
        assertThat(service.comments(k, "test")).singleElement().satisfies(c -> {
            assertThat(c.actorDisplayName).isEqualTo("beat");
            assertThat(c.message).contains("«alt-" + k + "» → «neu-" + k + "»", "01.03.2027 → 28.03.2027").doesNotContain("Label");
        });
        VerbundenesElement e = element(k);
        aendere(k, new ElementAenderung(e.titel(), e.start(), e.ende(), e.erledigt()));
        assertThat(service.comments(k, "test")).as("ohne Unterschied kein Eintrag, sonst dreht sich der Abgleich im Kreis").hasSize(1);
    }

    @Test
    void abhakenSetztNurDasLabelUndLaesstSichZuruecknehmen() {
        long k = karte(todo, "a", "2027-03-01");
        aendere(k, new ElementAenderung(null, null, null, true));
        assertThat(element(k).erledigt()).isTrue();
        assertThat(service.card(k, "test").stackId).as("bleibt in ihrer Spalte").isEqualTo(todo);
        assertThat(service.card(k, "test").labels).extracting(l -> l.title).containsExactly("Teil erledigt");
        aendere(k, new ElementAenderung(null, null, null, false));
        assertThat(element(k).erledigt()).isFalse();
        assertThat(service.comments(k, "test")).hasSize(2);

        long fertig = karte(done, "b", heute.toString());
        lehntAb(() -> aendere(fertig, new ElementAenderung(null, null, null, false)));
    }

    @Test
    void lehntAbOhneTeilaenderung() {
        long k = karte(todo, "a", "2027-03-01");
        String stand = element(k).stand();
        ElementAenderung neu = new ElementAenderung("neu", null, null, null);
        lehntAb(() -> aendere("" + board, k, neu, "veraltet", "test"));
        lehntAb(() -> aendere("" + board, k, neu, stand, "anderes"));
        lehntAb(() -> aendere(board + ":spalte:" + done, k, neu, stand, "test")); // Karte ist nicht in diesem Angebot
        lehntAb(() -> aendere(k, new ElementAenderung("neu", tag("2027-03-01"), tag("2027-03-04"), null)));
        lehntAb(() -> aendere(k, new ElementAenderung(" ", null, null, true)));
        lehntAb(() -> aendere(k, new ElementAenderung("x".repeat(256), null, null, true)));
        assertThat(element(k).stand()).isEqualTo(stand);
        assertThat(service.comments(k, "test")).isEmpty();
    }

    @Test
    void direktlinkBrauchtRolleUndMandat() {
        String k = "" + karte(todo, "a", null);
        assertThat(link.isAccessible("test", k)).isTrue();
        assertThat(link.isAccessible("anderes", k)).isFalse();
        assertThat(link.isAccessible("test", "99999999")).isFalse();
        assertThat(link.isAccessible("test", "x")).isFalse();
        when(modulRolle.darf("board")).thenReturn(false);
        assertThat(link.isAccessible("test", k)).isFalse();
    }

    @Test
    void nenntDieRollenDerInstanzFuerJedesLesen() {
        @SuppressWarnings("unchecked")
        ObjectProvider<ModuleRoleProperties> provider = mock(ObjectProvider.class);
        BoardVerbindungsQuelle q = new BoardVerbindungsQuelle(null, null, null, null, null, null, null, null, provider);
        assertThat(q.rollen()).as("ohne Konfiguration frei").isEmpty();
        ModuleRoleProperties p = new ModuleRoleProperties();
        when(provider.getIfAvailable()).thenReturn(p);
        assertThat(q.rollen()).as("ohne Zuordnung frei").isEmpty();
        p.setModuleRoles(Map.of("board", "kanban"));
        assertThat(q.rollen()).containsExactlyInAnyOrder("KANBAN", "ADMIN");
        p.setOhneAdminUmgehung(List.of("board"));
        assertThat(q.rollen()).containsExactly("KANBAN");
    }

    // ---- Neue Karten (Karte 3196, Schritt 3)

    private String anlegen(String ref, long spalte, ElementAenderung neu, String schluessel, String mandat) {
        return quelle.anlegen(ref, "" + spalte, neu, schluessel, new VerbindungsKontext(mandat, "anna", mandat, "beat"));
    }

    private ElementAenderung termin(String titel) {
        return new ElementAenderung(titel, tag("2027-03-28").plusSeconds(36000), tag("2027-03-28").plusSeconds(39600), null);
    }

    private List<String> orte(String ref) {
        return quelle.orteFuerNeue(ref, "test").stream().map(VerbindungsQuelle.Ort::name).toList();
    }

    private int anzahl() {
        return jdbc.queryForObject("SELECT count(*) FROM board_card", Integer.class);
    }

    @Test
    void neueKartenNurNachBacklogOhneBacklogNieNachTodoOderInprogress() {
        service.createStack(board, "In Progress", "test");
        long vorrat = service.createStack(board, "vorrat", "test").id;
        assertThat(orte("" + board)).containsExactly("vorrat");
        assertThat(orte(board + ":spalte:" + todo)).isEmpty();
        assertThat(orte(board + ":spalte:" + vorrat)).containsExactly("vorrat");
        service.createStack(board, "Backlog", "test");
        assertThat(orte("" + board)).containsExactly("Backlog");
        assertThat(orte(board + ":spalte:" + vorrat)).isEmpty();
        assertThat(quelle.orteFuerNeue("" + board, "anderes")).isEmpty();
        lehntAb(() -> anlegen("" + board, todo, termin("x"), "uid", "test"));
        lehntAb(() -> anlegen("" + board, vorrat, termin("x"), "uid", "test"));
        assertThat(anzahl()).isZero();
    }

    @Test
    void eintragWirdEineKarteAuchWennErNochmalsKommt() {
        long backlog = service.createStack(board, "backlog", "test").id;
        String id = anlegen("" + board, backlog, termin(" Zahnarzt "), "uid-1", "test");
        assertThat(anlegen("" + board, backlog, termin("Zahnarzt"), "uid-1", "test")).isEqualTo(id);
        assertThat(anzahl()).isOne();
        assertThat(lies("" + board, "test")).singleElement().satisfies(e -> {
            assertThat(e.ref()).isEqualTo(id);
            assertThat(e.titel()).isEqualTo("Zahnarzt-" + id);
            assertThat(e.start()).isEqualTo(tag("2027-03-28"));
        });
        assertThat(service.comments(Long.parseLong(id), "test")).singleElement().satisfies(c -> {
            assertThat(c.actorDisplayName).isEqualTo("beat");
            assertThat(c.message).contains("Verbindung angelegt");
        });
        assertThat(anlegen("" + board, backlog, termin("Zahnarzt"), "uid-2", "test")).isNotEqualTo(id);
    }

    @Test
    void einLabelAngebotGibtDerNeuenKarteSeinLabel() {
        long backlog = service.createStack(board, "backlog", "test").id;
        String ref = board + ":label:" + service.createLabel(board, "Privat", "d32f2f", "test").id;
        String id = anlegen(ref, backlog, termin("a"), "uid", "test");
        assertThat(refs(ref)).containsExactly(id);
    }

    @Test
    void legtNichtsAnWasNichtPasst() {
        long backlog = service.createStack(board, "backlog", "test").id;
        lehntAb(() -> anlegen("" + board, backlog, termin("x"), "uid", "anderes"));
        lehntAb(() -> anlegen("" + board, backlog, termin(" "), "uid", "test"));
        lehntAb(() -> anlegen("" + board, backlog, termin("x".repeat(240)), "uid", "test"));
        lehntAb(() -> anlegen("" + board, backlog, new ElementAenderung("ohne Datum", null, null, null), "uid", "test"));
        lehntAb(() -> anlegen("" + board, backlog, new ElementAenderung("x", tag("2027-03-01"), tag("2027-03-04"), null), "uid", "test"));
        lehntAb(() -> anlegen(board + ":label:999999", backlog, termin("x"), "uid", "test"));
        assertThat(anzahl()).isZero();
    }
}
