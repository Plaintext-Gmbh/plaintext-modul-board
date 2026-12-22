/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardFrageService.Frage;
import ch.plaintext.board.BoardFrageService.OffeneFrage;
import ch.plaintext.boot.BaseIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 2824: der Entscheidungs-Fluss gegen die echte Datenbank — Rückfrage als Abschnitt plus
 * Label «Entscheid offen», Antwort als Abschnitt «Entscheid Daniel» plus Labelwechsel, dazu der
 * Parser des Abschnitts-Formats (die Seite «Entscheide» und der Pushover-Sammler lesen ihn).
 */
class BoardFrageServiceTest extends BaseIntegrationTest {

    @Autowired
    BoardFrageService frageService;
    @Autowired
    BoardDeckService deckService;
    @Autowired
    BoardRepository boardRepository;
    @Autowired
    BoardStackRepository stackRepository;
    @Autowired
    BoardCardRepository cardRepository;
    @Autowired
    BoardCommentRepository commentRepository;
    @Autowired
    BoardLabelRepository labelRepository;

    long boardId;
    long stapelId;

    @BeforeEach
    void setup() {
        commentRepository.deleteAll();
        cardRepository.deleteAll();
        stackRepository.deleteAll();
        labelRepository.deleteAll();
        boardRepository.deleteAll();

        Board b = new Board();
        b.setTitle("Plaintext-Backlog");
        b.setMandat("TEST");
        b = boardRepository.save(b);
        boardId = b.getId();
        BoardStack s = new BoardStack();
        s.setBoard(b);
        s.setTitle("inprogress");
        s.setSortIndex(0);
        stapelId = stackRepository.save(s).getId();
    }

    private long karte(String titel) {
        return deckService.createCard(boardId, stapelId, titel, "Beschreibung", 0, null, "TEST").id;
    }

    @Test
    void frageStellen_abschnittUndLabel() {
        long cid = karte("Frage-Karte");

        frageService.frageStellen(cid, "Weg A oder B?", List.of("Weg A", "Weg B"), 2, "kimi-0261", "TEST");

        CardJson karte = deckService.card(cid, "TEST");
        assertTrue(karte.description.contains("## Rückfrage (kimi-0261, "), karte.description);
        assertTrue(karte.description.contains("Weg A oder B?"), karte.description);
        assertTrue(karte.description.contains("1. Weg A"), karte.description);
        assertTrue(karte.description.contains("2. Weg B"), karte.description);
        assertTrue(karte.description.contains("Empfehlung: 2"), karte.description);
        assertTrue(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_OFFEN.equals(l.title)
                && BoardFrageService.FARBE_OFFEN.equals(l.color)), karte.labels.toString());

        // Parser liest, was der Dienst schrieb
        Frage f = BoardFrageService.letzteFrage(karte.description).orElseThrow();
        assertEquals("kimi-0261", f.agent());
        assertEquals("Weg A oder B?", f.frage());
        assertEquals(List.of("Weg A", "Weg B"), f.optionen());
        assertEquals(2, f.empfehlung());
    }

    @Test
    void entscheiden_abschnittLabelwechselUndListe() {
        long cid = karte("Frage-Karte");
        frageService.frageStellen(cid, "Weg A oder B?", List.of("Weg A", "Weg B"), 1, "kimi-0261", "TEST");
        assertEquals(1, frageService.offeneKarten(boardId, "TEST").size());

        frageService.entscheiden(cid, 2, "B ist sicherer", "TEST");

        CardJson karte = deckService.card(cid, "TEST");
        assertTrue(karte.description.contains("## Entscheid Daniel ("), karte.description);
        assertTrue(karte.description.contains("Option 2: Weg B"), karte.description);
        assertTrue(karte.description.contains("B ist sicherer"), karte.description);
        assertFalse(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_OFFEN.equals(l.title)),
                "Label offen muss weg sein");
        assertTrue(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_GEFALLEN.equals(l.title)
                && BoardFrageService.FARBE_GEFALLEN.equals(l.color)), karte.labels.toString());
        assertEquals(0, frageService.offeneKarten(boardId, "TEST").size());
    }

    @Test
    void zweiFragen_labelBleibtBisBeideBeantwortet() {
        long cid = karte("Frage-Karte");
        frageService.frageStellen(cid, "Erste?", List.of("a", "b"), 1, "claude-m1-21", "TEST");
        frageService.frageStellen(cid, "Zweite?", List.of("x", "y"), 2, "jumphost", "TEST");

        frageService.entscheiden(cid, 2, null, "TEST");

        CardJson karte = deckService.card(cid, "TEST");
        assertTrue(karte.description.contains("Zur Rückfrage (jumphost, "), karte.description);
        assertTrue(karte.description.contains("Option 2: y"), karte.description);
        assertTrue(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_OFFEN.equals(l.title)),
                "erste Frage noch offen: Label muss bleiben");
        List<OffeneFrage> offene = frageService.offeneFragen(boardId, "TEST");
        assertEquals(1, offene.size());
        assertEquals("Erste?", offene.get(0).frage().frage());

        frageService.entscheiden(cid, 1, null, "TEST");

        karte = deckService.card(cid, "TEST");
        assertTrue(karte.description.contains("Zur Rückfrage (claude-m1-21, "), karte.description);
        assertTrue(karte.description.strip().endsWith("Option 1: a"), karte.description);
        assertFalse(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_OFFEN.equals(l.title)),
                "beide beantwortet: Label offen muss weg sein");
        assertEquals(0, frageService.offeneKarten(boardId, "TEST").size());
        assertThrows(IllegalArgumentException.class, () -> frageService.entscheiden(cid, 1, null, "TEST"));
    }

    @Test
    void offeneFrage_antwortGiltDerJuengstenOffenen() {
        String q1 = BoardFrageService.frageAbschnitt("claude-m1-21",
                LocalDateTime.of(2026, 12, 18, 23, 55), "Erste?", List.of("a", "b"), 1);
        String q2 = BoardFrageService.frageAbschnitt("jumphost",
                LocalDateTime.of(2026, 12, 19, 0, 8), "Zweite?", List.of("x", "y"), 2);
        String e = "## Entscheid Daniel (19.12.2026 07:00)\n\nOption 1: x";

        assertEquals("Zweite?", BoardFrageService.offeneFrage(q1 + "\n\n" + q2).orElseThrow().frage());
        assertEquals("Erste?", BoardFrageService.offeneFrage(q1 + "\n\n" + q2 + "\n\n" + e).orElseThrow().frage());
        assertTrue(BoardFrageService.offeneFrage(q1 + "\n\n" + q2 + "\n\n" + e + "\n\n" + e).isEmpty());
        // alte, beantwortete Frage zaehlt nicht mit; Entscheid ohne Frage davor ist harmlos
        assertEquals(1, BoardFrageService.offeneKoepfe(e + "\n\n" + q1 + "\n\n" + e + "\n\n" + q2).size());
        assertEquals("Zweite?", BoardFrageService.offeneFrage(e + "\n\n" + q1 + "\n\n" + e + "\n\n" + q2).orElseThrow().frage());
    }

    @Test
    void entscheiden_ohneDetail_keinLeererAbsatz() {
        long cid = karte("Frage-Karte");
        frageService.frageStellen(cid, "Ja oder Nein?", List.of("Ja", "Nein"), 1, "kimi-0261", "TEST");

        frageService.entscheiden(cid, 1, "  ", "TEST");

        CardJson karte = deckService.card(cid, "TEST");
        assertTrue(karte.description.strip().endsWith("Option 1: Ja"), karte.description);
    }

    @Test
    void offeneFragen_nurKartenMitLabel() {
        long mitFrage = karte("mit Frage");
        karte("ohne Frage");
        frageService.frageStellen(mitFrage, "Frage?", List.of("a", "b"), 1, "kimi-0261", "TEST");

        List<OffeneFrage> offene = frageService.offeneFragen(boardId, "TEST");

        assertEquals(1, offene.size());
        assertEquals(mitFrage, offene.get(0).karteId());
        assertEquals("mit Frage-" + mitFrage, offene.get(0).karteTitel()); // Karte 2859: Nummer im Titel
        assertEquals("inprogress", offene.get(0).stapelTitel());
        assertEquals("Frage?", offene.get(0).frage().frage());
    }

    @Test
    void offeneFragenAlleBoards_sammeltUeberBoards() {
        // Zweites Board (seit der Migration 08.12.2026: Backlog + System) mit eigener Frage.
        Board b2 = new Board();
        b2.setTitle("System");
        b2.setMandat("TEST");
        b2 = boardRepository.save(b2);
        BoardStack s2 = new BoardStack();
        s2.setBoard(b2);
        s2.setTitle("Betrieb");
        s2.setSortIndex(0);
        s2 = stackRepository.save(s2);
        long k1 = karte("Frage Backlog");
        long k2 = deckService.createCard(b2.getId(), s2.getId(), "Frage System", null, 0, null, "TEST").id;
        frageService.frageStellen(k1, "Frage eins?", List.of("a", "b"), 1, "kimi-0261", "TEST");
        frageService.frageStellen(k2, "Frage zwei?", List.of("a", "b"), 1, "kimi-0261", "TEST");

        List<OffeneFrage> alle = frageService.offeneFragenAlleBoards("TEST");

        assertEquals(2, alle.size());
        assertTrue(alle.stream().anyMatch(o -> o.karteId() == k1));
        assertTrue(alle.stream().anyMatch(o -> o.karteId() == k2));
    }

    @Test
    void frageStellen_validierung() {
        long cid = karte("Frage-Karte");
        assertThrows(IllegalArgumentException.class,
                () -> frageService.frageStellen(cid, " ", List.of("a", "b"), 1, "kimi-0261", "TEST"));
        assertThrows(IllegalArgumentException.class,
                () -> frageService.frageStellen(cid, "Frage", List.of("nur eine"), 1, "kimi-0261", "TEST"));
        assertThrows(IllegalArgumentException.class,
                () -> frageService.frageStellen(cid, "Frage", List.of("a", "b"), 3, "kimi-0261", "TEST"));
        assertThrows(IllegalArgumentException.class,
                () -> frageService.frageStellen(cid, "Frage", List.of("a", "b"), 1, " ", "TEST"));
    }

    @Test
    void entscheiden_validierung() {
        long cid = karte("ohne Frage");
        assertThrows(IllegalArgumentException.class, () -> frageService.entscheiden(cid, 1, null, "TEST"));

        long cid2 = karte("mit Frage");
        frageService.frageStellen(cid2, "Frage?", List.of("a", "b"), 1, "kimi-0261", "TEST");
        assertThrows(IllegalArgumentException.class, () -> frageService.entscheiden(cid2, 3, null, "TEST"));
        assertThrows(IllegalArgumentException.class, () -> frageService.entscheiden(cid2, 0, null, "TEST"));
    }

    @Test
    void letzteFrage_nimmtDieJuengsteRueckfrage() {
        String alt = BoardFrageService.frageAbschnitt("clau-0269",
                LocalDateTime.of(2026, 12, 7, 23, 0), "Alte Frage?", List.of("x", "y"), 1);
        String beschluss = "## Entscheid Daniel (07.12.2026 23:30)\n\nOption 1: x";
        String neu = BoardFrageService.frageAbschnitt("kimi-0261",
                LocalDateTime.of(2026, 12, 8, 8, 15), "Neue Frage?", List.of("a", "b", "c"), 3);

        Optional<Frage> f = BoardFrageService.letzteFrage(alt + "\n\n" + beschluss + "\n\n" + neu);

        assertTrue(f.isPresent());
        assertEquals("kimi-0261", f.get().agent());
        assertEquals("Neue Frage?", f.get().frage());
        assertEquals(3, f.get().optionen().size());
        assertEquals(3, f.get().empfehlung());
        assertEquals(LocalDateTime.of(2026, 12, 8, 8, 15), f.get().zeit());
    }

    @Test
    void letzteFrage_unlesbaresFormat_istLeer() {
        assertTrue(BoardFrageService.letzteFrage(null).isEmpty());
        assertTrue(BoardFrageService.letzteFrage("").isEmpty());
        assertTrue(BoardFrageService.letzteFrage("irgend ein Text ohne Rueckfrage").isEmpty());
        assertTrue(BoardFrageService.letzteFrage("## Rückfrage (kimi, 08.12.2026 10:00)\n\nNur eine Option\n\n1. a")
                .isEmpty());
    }

    @Test
    void letzteFrage_zweiNummerierteListen_optionenSindDieLetzteListe() {
        // Karte 2909 / Befund aus 2892: der Fragetext enthält nummerierte Testschritte,
        // erst danach kommen die eigentlichen Optionen — Schritte dürfen nicht als Optionen gelten.
        String schritte = "Es fehlt der Gegentest:\n\n"
                + "1. iPhone, Kalender-App: Termin öffnen\n"
                + "2. Am iPhone die Uhrzeit ändern und sichern\n"
                + "3. Den Testtermin am iPhone löschen\n\n"
                + "Hat der Test geklappt?";
        String abschnitt = BoardFrageService.frageAbschnitt("clau-0251",
                LocalDateTime.of(2026, 12, 15, 7, 25), schritte,
                List.of("Ja, alle Schritte stimmen", "Grundsätzlich ja, mit Einschränkung", "Nein"), 1);

        Optional<Frage> f = BoardFrageService.letzteFrage(abschnitt);

        assertTrue(f.isPresent());
        assertEquals(List.of("Ja, alle Schritte stimmen", "Grundsätzlich ja, mit Einschränkung", "Nein"),
                f.get().optionen());
        assertEquals(1, f.get().empfehlung());
        // die nummerierten Schritte bleiben Frage-Text, sie werden nicht zu Optionen
        assertTrue(f.get().frage().contains("1. iPhone, Kalender-App: Termin öffnen"), f.get().frage());
        assertTrue(f.get().frage().contains("Hat der Test geklappt?"), f.get().frage());
        assertFalse(f.get().frage().contains("Ja, alle Schritte stimmen"), f.get().frage());
    }

    @Test
    void letzteFrage_eineNummerierteListe_optionenBleibenUnveraendert() {
        // Regelfall ohne nummerierte Schritte im Fragetext: die einzige Liste sind die Optionen.
        String abschnitt = BoardFrageService.frageAbschnitt("kimi-0265",
                LocalDateTime.of(2026, 12, 15, 12, 30), "Weg A oder B?",
                List.of("Weg A", "Weg B"), 2);

        Optional<Frage> f = BoardFrageService.letzteFrage(abschnitt);

        assertTrue(f.isPresent());
        assertEquals("Weg A oder B?", f.get().frage());
        assertEquals(List.of("Weg A", "Weg B"), f.get().optionen());
        assertEquals(2, f.get().empfehlung());
    }

    @Test
    void boardMitVorgaben_stapelUndLabelsImMandat() {
        // Karte 2841: «Board anlegen» im UI — eigenes Mandat, Standard-Stapel und -Labels
        long neu = deckService.createBoardMitVorgaben("Zweitmandat-Board", "ANDERES").id;
        assertEquals(List.of("vorrat", "backup", "todo", "inprogress", "done"),
                deckService.stacks(neu, "ANDERES").stream().map(st -> st.title).toList());
        assertEquals(List.copyOf(BoardDeckService.STANDARD_LABELS.keySet()),
                deckService.board(neu, "ANDERES").labels.stream().map(l -> l.title).toList());
        assertEquals(List.of("Zweitmandat-Board"),
                deckService.boards("ANDERES").stream().map(bd -> bd.title).toList());
        // Abschottung: im Mandat TEST nicht sichtbar
        assertFalse(deckService.boards("TEST").stream().anyMatch(bd -> bd.id == neu));
        assertThrows(RuntimeException.class, () -> deckService.board(neu, "TEST"));
    }

    // ── Karte 2969: Beschreibung von 2957 (Aufbau und Ueberschriften woertlich, Text gekuerzt) ──

    /** Bis und mit der Rückfrage — so stand 2957 am 20.12.2026 um 17:26. */
    static final String K2957_FRAGE = """
            ## Auftrag Daniel (20.12.2026, Voice, geglättet) – ASAP, muss heute noch laufen
            «Auftragstext.»

            ### Ziel
            - **Normalzustand:** Text.

            ### Fertig (DoD)
            1. Erster Punkt.
            2. Zweiter Punkt.

            ## arbeitet daran: claude-z1-12 (claude-z1-12, 20.12.2026)

            claude-z1-12 arbeitet daran.

            ## Nutzermessung Vault (claude-z1-12, 20.12.2026, 17:26)

            | Nutzer | Weg heute |
            |---|---|
            | app | öffentlich |

            **Nicht geprüft:** Text.


            ## Rückfrage (claude-z1-12, 20.12.2026 17:26)

            Hallo, ein längerer Absatz ohne Zeilenumbruch mit dem Hintergrund. Wie soll es heute laufen? Gilt für Vault und Paperless.

            1. Zuhause immer echt, alle anderen sehen die Attrappe bis du den Knopf drückst. Kein Neustart nötig.
            2. Überall Attrappe, auch zuhause.
            3. Heute Option 1 als Übergang, danach Umstellung (Option 2).

            Empfehlung: 3

            ## Umschalter und HA-Schalter vorbereitet (claude-z1-12, 20.12.2026, 17:30)

            - **Umschalter:** Text.

            **Wartet auf:** Entscheid Daniel zur Rückfrage an 2957.
            """;

    /** Der Entscheid, wie er am 20.12.2026 21:01 per deck append aus dem Chat kam. */
    static final String K2957_ENTSCHEID = """
            ## Daniel zum Test (Chat mit dem jumphost, 20.12.2026 21:00)
            Wortlaut: «Ich teste erst morgen».

            ## Entscheid Daniel (Chat mit dem jumphost, 20.12.2026 21:01)
            Wortlaut: «C ja». Weg C gilt.

            ## Weg C eingebaut und eingeschaltet, Umlegen vorbereitet (claude-z1-12, 20.12.2026, 21:10)

            **Wann gilt eine Anfrage als «zuhause»?** Nur wenn beides stimmt:
            1. Erste Bedingung.
            2. Zweite Bedingung.

            ## Entscheid Daniel (Widget beim jumphost, 20.12.2026 21:34)
            - Umlegen: «Jetzt gleich».
            """;

    @Test
    void karte2957_rueckfrageMitOptionenUndEmpfehlung() {
        Frage f = BoardFrageService.offeneFrage(K2957_FRAGE).orElseThrow();
        assertEquals("claude-z1-12", f.agent());
        assertEquals(LocalDateTime.of(2026, 12, 20, 17, 26), f.zeit());
        assertEquals(3, f.optionen().size(), f.optionen().toString());
        assertTrue(f.optionen().get(2).startsWith("Heute Option 1"), f.optionen().toString());
        assertEquals(3, f.empfehlung());
        assertTrue(f.frage().startsWith("Hallo,"), f.frage());
        assertFalse(BoardFrageService.alleBeantwortet(K2957_FRAGE));
    }

    /** Ursache 2969: Der Chat-Entscheid schliesst die Rückfrage, das Label «Entscheid offen» blieb. */
    @Test
    void karte2957_entscheidAusDemChat_istBeantwortet() {
        String alles = K2957_FRAGE + "\n" + K2957_ENTSCHEID;
        assertTrue(BoardFrageService.offeneFrage(alles).isEmpty());
        assertTrue(BoardFrageService.letzteFrage(alles).isPresent(), "das Format selbst ist lesbar");
        assertTrue(BoardFrageService.alleBeantwortet(alles));
        assertFalse(BoardFrageService.alleBeantwortet("## Entscheid Daniel (21.12.2026 08:00)\n\nohne Frage"));
        assertFalse(BoardFrageService.alleBeantwortet(null));
    }

    static final String Q_ALT = BoardFrageService.frageAbschnitt("claude-z2-07",
            LocalDateTime.of(2026, 12, 22, 7, 2), "Konten?", List.of("a", "b"), 1) + "\n\n";
    static final String Q_NEU = BoardFrageService.frageAbschnitt("claude-m1-50",
            LocalDateTime.of(2026, 12, 22, 7, 21), "Buchungen?", List.of("x", "y"), 1) + "\n\n";

    /** Karte 3015: Der jumphost trug in 2976 technische Entscheide ein, Daniels Frage verschwand. */
    @Test
    void karte3015_technischerEntscheidOhneBezug_schliesstNicht() {
        for (String kopf : List.of("## Entscheid im Auftrag Daniels: Dubletten (jumphost, 22.12.2026 07:04)",
                "## Entscheid jumphost zum Merge (claude-z2-07, 21.12.2026 15:52)",
                "## Entscheid umgesetzt (clau-052, 13.12.2026)")) {
            String text = Q_ALT + kopf + "\nArchivieren bleibt an.";
            assertEquals("Konten?", BoardFrageService.offeneFrage(text).orElseThrow().frage(), kopf);
            assertFalse(BoardFrageService.alleBeantwortet(text), kopf);
        }
    }

    @Test
    void karte3015_entscheidDaniel_schliesstAuchOhneBezug() {
        for (String kopf : List.of("## Entscheid Daniel (22.12.2026 07:33)",
                "## Entscheid Daniel 22.12.2026 07:33 (Widget)", "## Entscheide Daniel (22.12.2026, Voice)")) {
            assertTrue(BoardFrageService.alleBeantwortet(Q_ALT + kopf + "\n\nOption 1: a"), kopf);
        }
    }

    @Test
    void karte3015_bezug_schliesstGenauDieGenannteFrage() {
        for (String kopf : List.of("## Entscheid im Auftrag Daniels (jumphost, 22.12.2026 07:30)",
                "## Entscheid Daniel (22.12.2026 07:33)")) {
            String zuAlt = Q_ALT + Q_NEU + kopf + "\n\nZur Rückfrage (claude-z2-07, 22.12.2026 07:02): Option 1";
            assertEquals(1, BoardFrageService.offeneKoepfe(zuAlt).size(), kopf);
            assertEquals("Buchungen?", BoardFrageService.offeneFrage(zuAlt).orElseThrow().frage(), kopf);
            String unbekannt = Q_ALT + Q_NEU + kopf + "\n\nZur Rückfrage (claude-z2-07, 22.12.2026 07:03)";
            assertEquals(2, BoardFrageService.offeneKoepfe(unbekannt).size(), kopf);
        }
        // der Bezug zählt nur im eigenen Abschnitt
        assertEquals(1, BoardFrageService.offeneKoepfe(Q_ALT + "## Entscheid jumphost\n\nMerge.\n\n## Stand\n"
                + "Zur Rückfrage (claude-z2-07, 22.12.2026 07:02)").size());
    }

    @Test
    void karte3015_deckAppend_technischerEntscheidLaesstLabelStehen() {
        long cid = deckService.createCard(boardId, stapelId, "Postkonto-2976", Q_ALT, 0, null, "TEST").id;
        deckService.setLabel(cid, BoardFrageService.LABEL_OFFEN, BoardFrageService.FARBE_OFFEN, "TEST");

        deckService.appendDescription(cid, "## Entscheid im Auftrag Daniels: mailbox#17 (jumphost, 22.12.2026 07:12)", "TEST");
        assertEquals("Konten?", frageService.offeneFragen(boardId, "TEST").get(0).frage().frage());

        deckService.appendDescription(cid, "## Entscheid im Auftrag Daniels (jumphost, 22.12.2026 07:30)\n"
                + "Zur Rückfrage (claude-z2-07, 22.12.2026 07:02)", "TEST");
        assertTrue(frageService.offeneFragen(boardId, "TEST").isEmpty());
        assertTrue(deckService.card(cid, "TEST").labels.stream()
                .anyMatch(l -> BoardFrageService.LABEL_GEFALLEN.equals(l.title)));
    }

    @Test
    void karte2957_deckAppend_labelWechseltAufGefallen() {
        long cid = deckService.createCard(boardId, stapelId, "Vault-2957", K2957_FRAGE, 0, null, "TEST").id;
        deckService.setLabel(cid, BoardFrageService.LABEL_OFFEN, BoardFrageService.FARBE_OFFEN, "TEST");
        List<OffeneFrage> offene = frageService.offeneFragen(boardId, "TEST");
        assertEquals(1, offene.size());
        assertEquals(3, offene.get(0).frage().optionen().size());

        deckService.appendDescription(cid, K2957_ENTSCHEID, "TEST");

        CardJson karte = deckService.card(cid, "TEST");
        assertFalse(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_OFFEN.equals(l.title)),
                karte.labels.toString());
        assertTrue(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_GEFALLEN.equals(l.title)),
                karte.labels.toString());
        assertTrue(frageService.offeneFragen(boardId, "TEST").isEmpty());
    }

    /** deck append schreibt per PUT die ganze Beschreibung (updateCard) — derselbe Labelwechsel. */
    @Test
    void karte2957_updateCard_labelWechseltAufGefallen() {
        long cid = deckService.createCard(boardId, stapelId, "Vault-2957", K2957_FRAGE, 0, null, "TEST").id;
        deckService.setLabel(cid, BoardFrageService.LABEL_OFFEN, BoardFrageService.FARBE_OFFEN, "TEST");

        deckService.updateCard(boardId, stapelId, cid, null, K2957_FRAGE + "\nnur Nachtrag", null, null, "TEST");
        assertTrue(deckService.card(cid, "TEST").labels.stream()
                .anyMatch(l -> BoardFrageService.LABEL_OFFEN.equals(l.title)), "ohne Entscheid bleibt offen");

        deckService.updateCard(boardId, stapelId, cid, null, K2957_FRAGE + "\n" + K2957_ENTSCHEID, null, null, "TEST");
        CardJson karte = deckService.card(cid, "TEST");
        assertFalse(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_OFFEN.equals(l.title)));
        assertTrue(karte.labels.stream().anyMatch(l -> BoardFrageService.LABEL_GEFALLEN.equals(l.title)));
    }

    /**
     * Fall 2886: formelle Rückfrage beantwortet, danach eine Frage in freiem Format und das Label von
     * Hand. Ein Nachtrag ohne Entscheid darf das Label nicht abraeumen, die Karte bleibt auf der Seite.
     */
    @Test
    void karte2886_nachtragOhneEntscheid_labelBleibtUndKarteSichtbar() {
        String text = K2957_FRAGE + "\n" + K2957_ENTSCHEID + "\n## Korrektur und Frage an Daniel\n\n1. a\n2. b";
        long cid = deckService.createCard(boardId, stapelId, "NAS-2886", text, 0, null, "TEST").id;
        deckService.setLabel(cid, BoardFrageService.LABEL_OFFEN, BoardFrageService.FARBE_OFFEN, "TEST");

        deckService.appendDescription(cid, "## Geparkt (jumphost, 22.12.2026 11:58)\nFrage bleibt offen.", "TEST");
        nurOffen(cid);
        deckService.updateCard(boardId, stapelId, cid, null, text + "\n\nNachtrag", null, null, "TEST");
        nurOffen(cid);

        List<OffeneFrage> offene = frageService.offeneFragen(boardId, "TEST");
        assertEquals(1, offene.size());
        assertEquals(null, offene.get(0).frage(), "freies Format: Seite zeigt den Hinweis auf die Karte");
    }

    private void nurOffen(long cid) {
        assertEquals(List.of(BoardFrageService.LABEL_OFFEN),
                deckService.card(cid, "TEST").labels.stream().map(l -> l.title).toList());
    }
}
