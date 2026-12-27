/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardDeckJson.LabelJson;
import ch.plaintext.board.BoardDeckJson.StackJson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit-Tests fuer {@link BoardBean} (Kanban, Karte 2193 Phase 4): Filter, WIP-Zaehlung auf
 * ungefiltertem Bestand, Verschieben, Kartendetail und Neukarten — reine Mocks.
 */
@ExtendWith(MockitoExtension.class)
class BoardBeanTest {

    @Mock private BoardDeckService service;
    @Mock private BoardLabelRepository labelRepository;
    @Mock private BoardTagRepository tagRepository;
    @Mock private BoardMarkdownService markdown;
    @Mock private BoardFrageService frageService;
    @Mock private PlaintextSecurity security;
    @Mock private BoardProzessService prozessService;
    @Mock private BoardLandkarteService landkarteService;
    @Mock private BoardLiveService liveService;

    @InjectMocks private BoardBean bean;

    private StackJson vorrat;
    private StackJson inprogress;

    @BeforeEach
    void setUp() {
        lenient().when(security.getMandat()).thenReturn("m1");
        lenient().when(security.getId()).thenReturn(7L);
        lenient().when(security.getUser()).thenReturn("kimi@example.test");

        BoardJson board = new BoardJson();
        board.id = 1;
        board.title = "Backlog";
        lenient().when(service.boards("m1")).thenReturn(List.of(board));
        lenient().when(service.board(1L, "m1")).thenReturn(board);

        vorrat = stapel(1, "vorrat", null, karte(10, "Alpha", 1), karte(11, "Beta", 1));
        inprogress = stapel(2, "inprogress", 2, karte(20, "Gamma mit Label", 2), karte(21, "Delta", 2));
        LabelJson label = new LabelJson();
        label.id = 5;
        label.title = "kimi";
        inprogress.cards.get(0).labels.add(label);
        lenient().when(service.stacks(1L, "m1")).thenReturn(List.of(vorrat, inprogress));
        lenient().when(service.stacksOhneErledigte(1L, "m1")).thenReturn(List.of(vorrat, inprogress));
        lenient().when(service.cards(eq(1L), anyLong(), eq("m1")))
                .thenAnswer(inv -> inv.getArgument(1).equals(1L) ? vorrat.cards : inprogress.cards);
        lenient().when(labelRepository.findByBoardId(1L)).thenReturn(List.of());
        lenient().when(tagRepository.findByBoardId(1L)).thenReturn(List.of());
        lenient().when(frageService.istOffen(any())).thenReturn(false);
    }

    private static StackJson stapel(long id, String titel, Integer wip, CardJson... karten) {
        StackJson s = new StackJson();
        s.id = id;
        s.title = titel;
        s.wipLimit = wip;
        s.cards = new java.util.ArrayList<>(List.of(karten));
        return s;
    }

    private static CardJson karte(long id, String titel, long stackId) {
        CardJson k = new CardJson();
        k.id = id;
        k.title = titel;
        k.stackId = stackId;
        k.description = "";
        return k;
    }

    @Test
    void ladenMitEinemBoard_loestBoardIdAuf() {
        bean.laden();
        assertThat(bean.getBoardTitel()).isEqualTo("Backlog");
        assertThat(bean.getStapel()).hasSize(2);
        assertThat(bean.getStapel().get(0).cards).hasSize(2);
    }

    @Test
    void ohneBoard_bleibtLeer() {
        when(service.boards("m1")).thenReturn(List.of());
        bean.laden();
        assertThat(bean.getBoardTitel()).isNull();
        assertThat(bean.getStapel()).isEmpty();
    }

    @Test
    void zweiBoards_ohneParameter_nimmtDasAelteste() {
        // Karte 2824: seit der Migration gibt es Backlog (id 1) + System (id 2) — ohne ?board=
        // gilt das aelteste, nicht «Kein Board vorhanden».
        BoardJson system = new BoardJson();
        system.id = 2;
        system.title = "System";
        when(service.boards("m1")).thenReturn(List.of(system, board1()));
        bean.laden();
        assertThat(bean.getBoardTitel()).isEqualTo("Backlog");
    }

    private static BoardJson board1() {
        BoardJson b = new BoardJson();
        b.id = 1;
        b.title = "Backlog";
        return b;
    }

    @Test
    void filterText_filtertTitelUndBeschreibung() {
        bean.setFilterText("gamma");
        bean.laden();
        assertThat(bean.getStapel().get(1).cards).extracting(k -> k.id).containsExactly(20L);
        assertThat(bean.getStapel().get(0).cards).isEmpty();
    }

    @Test
    void filterLabel_zeigtNurKartenMitLabel() {
        bean.setFilterLabelId(5L);
        bean.laden();
        assertThat(bean.getStapel().get(1).cards).extracting(k -> k.id).containsExactly(20L);
    }

    @Test
    void wipPruefungNutztUngefiltertenBestand() {
        bean.setFilterText("nix-matcht");
        bean.laden();
        // sichtbar sind null Karten, trotzdem zaehlt der volle Bestand (2 > wipLimit 2? nein)
        assertThat(bean.wipUeberschritten(inprogress)).isFalse();
        inprogress.cards.add(karte(22, "Epsilon", 2));
        bean.laden();
        assertThat(bean.wipUeberschritten(inprogress)).isTrue();
    }

    @Test
    void filterMitBild_zeigtNurKartenMitDiagramm_undHandyGehtZurUebersicht() {
        vorrat.cards.get(1).description = "Kontext {drawio:77}";
        bean.mobilOeffnen(2L);
        bean.setFilterBild(true);
        bean.filtern();
        assertThat(bean.getMobilStackId()).isNull(); // Treffer je Spalte in der Uebersicht
        assertThat(bean.getStapel().get(0).cards).extracting(k -> k.id).containsExactly(11L);
        assertThat(bean.getStapel().get(1).cards).isEmpty();
        assertThat(bean.getMaxAnzahl()).isEqualTo(1);
    }

    @Test
    void mobilOeffnenUndZurueck() {
        bean.mobilOeffnen(2L);
        assertThat(bean.getMobilStackId()).isEqualTo(2L);
        bean.mobilZurueck();
        assertThat(bean.getMobilStackId()).isNull();
    }

        @Test
    void verschieben_setztEndpositionUndLaedtNeu() {
        bean.laden();
        bean.verschieben(10L, 2L);
        // Endposition = aktuelle Zielanzahl; die Datenbewegung selbst macht der Service.
        verify(service).moveCard(10L, 2L, 2, "m1");
        verify(service, org.mockito.Mockito.atLeastOnce()).stacks(1L, "m1");
    }

    @Test
    void detailOeffnen_befuelltFelderUndRendertMarkdown() {
        when(service.card(20L, "m1")).thenReturn(inprogress.cards.get(0));
        when(service.comments(20L, "m1")).thenReturn(List.of());
        when(markdown.render(anyString())).thenReturn("<p>x</p>");
        bean.laden();
        bean.detailOeffnen(20L);
        assertThat(bean.getDetailKarteId()).isEqualTo(20L);
        assertThat(bean.getDetailTitel()).isEqualTo("Gamma mit Label");
        assertThat(bean.getDetailHtml()).isEqualTo("<p>x</p>");
        assertThat(bean.getDetailStackId()).isEqualTo(2L);
    }

    @Test
    void claudeText_nenntNummerUndTitelInEinerZeile() {
        ReflectionTestUtils.setField(bean, "detailKarteId", 3342L);
        bean.setDetailTitel("deck: Etikett\n «Prüfen & \"läuft\"»-3342");
        assertThat(bean.getDetailClaudeText()).isEqualTo("Zu Karte 3342 («deck: Etikett «Prüfen & \"läuft\"»»): ");
        bean.setDetailTitel("ä".repeat(80) + "-3342");
        assertThat(bean.getDetailClaudeText()).isEqualTo("Zu Karte 3342 («" + "ä".repeat(80) + "»): ");
        bean.setDetailTitel("😀".repeat(81));
        assertThat(bean.getDetailClaudeText()).isEqualTo("Zu Karte 3342 («" + "😀".repeat(80) + "…»): ");
        bean.setDetailTitel(null);
        assertThat(bean.getDetailClaudeText()).isEqualTo("Zu Karte 3342: ");
    }

    @Test
    void kommentarSpeichern_leererTextWirdIgnoriert() {
        bean.setNeuerKommentar("  ");
        bean.kommentarSpeichern();
        verify(service, never()).addComment(anyLong(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void kommentarSpeichern_delegiertMitAktuellemBenutzer() {
        when(service.card(20L, "m1")).thenReturn(inprogress.cards.get(0));
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        bean.setNeuerKommentar(" Erledigt ");
        bean.kommentarSpeichern();
        verify(service).addComment(eq(20L), eq("Erledigt"), eq("7"), eq("kimi@example.test"), eq("m1"));
    }

    @Test
    void detailSpeichernImNeumodus_legtKarteAn() {
        bean.laden();
        bean.neuOeffnen(1L);
        bean.setDetailTitel(" Neue Karte ");
        bean.detailSpeichern();
        verify(service).createCard(1L, "Neue Karte", null, null, null, "m1");
    }

    @Test
    void detailSpeichernImNeumodus_leererTitelWirdIgnoriert() {
        bean.laden();
        bean.neuOeffnen(1L);
        bean.setDetailTitel("  ");
        bean.detailSpeichern();
        verify(service, never()).createCard(anyLong(), anyString(), any(), any(), any(), anyString());
    }

    // ---- Karte 2824: Faelligkeit, Labels und Entscheid-Block im Dialog ----

    @Test
    void detailSpeichern_bestehendeKarte_speichertAuchFaelligkeit() {
        when(service.card(20L, "m1")).thenReturn(inprogress.cards.get(0));
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        bean.setDetailDueDatum("2026-12-24");
        bean.detailSpeichern();
        verify(service).setDueDate(20L, "2026-12-24", "m1");
    }

    @Test
    void detailOeffnen_ohneFaelligkeit_leeresDatum() {
        when(service.card(20L, "m1")).thenReturn(inprogress.cards.get(0));
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        assertThat(bean.getDetailDueDatum()).isEmpty();
        assertThat(bean.getDetailLabelIds()).containsExactly(5L);
    }

    @Test
    void labelUmschalten_setztUndEntfernt() {
        when(service.card(20L, "m1")).thenReturn(inprogress.cards.get(0));
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        // Label 5 haengt an der Karte (siehe setUp) -> Umschalten entfernt es.
        bean.labelUmschalten(5L);
        verify(service).removeLabel(1L, 2L, 20L, 5L, "m1");
        // Label 7 haengt nicht an der Karte -> Umschalten setzt es.
        bean.labelUmschalten(7L);
        verify(service).assignLabel(1L, 2L, 20L, 7L, "m1");
    }

    @Test
    void detailOeffnen_mitOffenerRueckfrage_befuelltAntwortBlock() {
        CardJson karte = inprogress.cards.get(0);
        LabelJson offen = new LabelJson();
        offen.id = 9;
        offen.title = BoardFrageService.LABEL_OFFEN;
        karte.labels.add(offen);
        karte.description = BoardFrageService.frageAbschnitt("kimi-0261",
                java.time.LocalDateTime.of(2026, 12, 8, 19, 45), "Weg A oder B?",
                List.of("Weg A", "Weg B"), 2);
        when(service.card(20L, "m1")).thenReturn(karte);
        when(service.comments(20L, "m1")).thenReturn(List.of());
        when(frageService.istOffen(karte)).thenReturn(true);
        bean.laden();
        bean.detailOeffnen(20L);
        assertThat(bean.getDetailFrage()).isNotNull();
        assertThat(bean.getDetailFrage().optionen()).containsExactly("Weg A", "Weg B");
        assertThat(bean.getAntwortOption()).isEqualTo(2);
        assertThat(bean.getAntwortOptionenAlsItems()).hasSize(2);
    }

    @Test
    void entscheidSenden_delegiertUndLaedtNeu() {
        CardJson karte = inprogress.cards.get(0);
        karte.description = BoardFrageService.frageAbschnitt("kimi-0261",
                java.time.LocalDateTime.of(2026, 12, 8, 19, 45), "Weg A oder B?",
                List.of("Weg A", "Weg B"), 1);
        when(service.card(20L, "m1")).thenReturn(karte);
        when(service.comments(20L, "m1")).thenReturn(List.of());
        when(frageService.istOffen(karte)).thenReturn(true);
        bean.laden();
        bean.detailOeffnen(20L);
        bean.setAntwortOption(2);
        bean.setAntwortDetail(" mit Begruendung ");
        bean.entscheidSenden();
        verify(frageService).entscheiden(20L, 2, " mit Begruendung ", "m1");
    }

    @Test
    void entscheidSenden_ohneFrage_tutNichts() {
        when(service.card(20L, "m1")).thenReturn(inprogress.cards.get(0));
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        bean.entscheidSenden();
        verify(frageService, never()).entscheiden(anyLong(), org.mockito.ArgumentMatchers.anyInt(),
                any(), anyString());
    }

    @Test
    void mandatswechsel_fremdeBoardIdFaelltAufsBoardDesMandats() {
        // Karte 2841: Session-Bean behaelt boardId 1 aus Mandat m1; nach dem Wechsel auf m2 darf
        // laden() nicht Board 1 anfragen (BoardZugriff wuerfe), sondern nimmt das Board von m2.
        bean.laden();
        bean.setFilterLabelId(5L);
        BoardJson fremd = new BoardJson();
        fremd.id = 9;
        fremd.title = "Verein";
        when(security.getMandat()).thenReturn("m2");
        when(service.boards("m2")).thenReturn(List.of(fremd));
        when(service.board(9L, "m2")).thenReturn(fremd);
        when(service.stacks(9L, "m2")).thenReturn(List.of());
        bean.laden();
        assertThat(bean.getBoardId()).isEqualTo(9L);
        assertThat(bean.getBoardTitel()).isEqualTo("Verein");
        assertThat(bean.getFilterLabelId()).isNull();
        verify(service, never()).board(1L, "m2");
    }

    @Test
    void boardAnlegen_zeigtDasNeueBoard() {
        BoardJson neu = new BoardJson();
        neu.id = 3;
        neu.title = "Neu";
        when(service.boards("m1")).thenReturn(List.of());
        bean.laden();
        when(service.createBoardMitVorgaben("Neu", "m1")).thenReturn(neu);
        when(service.boards("m1")).thenReturn(List.of(neu));
        when(service.board(3L, "m1")).thenReturn(neu);
        when(service.stacks(3L, "m1")).thenReturn(List.of());
        bean.setNeuesBoardTitel("  Neu ");
        bean.boardAnlegen();
        assertThat(bean.getBoardTitel()).isEqualTo("Neu");
        assertThat(bean.getNeuesBoardTitel()).isNull();
    }

    @Test
    void boardAnlegen_ohneTitel_tutNichts() {
        bean.setNeuesBoardTitel(" ");
        bean.boardAnlegen();
        verify(service, never()).createBoardMitVorgaben(anyString(), anyString());
    }

    // ---- Karte 2840: Beschreibung an Ort, Konfliktregel ----

    @Test
    void zusammenfuehren_regeln() {
        assertThat(BoardBean.zusammenfuehren("A", "A", "A\n## neu")).isEqualTo("A\n## neu");
        assertThat(BoardBean.zusammenfuehren("A", "B", "A")).isEqualTo("B");
        assertThat(BoardBean.zusammenfuehren("A\n", "B\n", "A\n## Agent")).isEqualTo("B\n## Agent");
        assertThat(BoardBean.zusammenfuehren("A", "B", "A\n## Agent")).isEqualTo("B\n## Agent");
        assertThat(BoardBean.zusammenfuehren("A", "B", "C")).isNull();
        assertThat(BoardBean.zusammenfuehren(null, "B", null)).isEqualTo("B");
    }

    @Test
    void detailSpeichern_agentHatAngehaengt_anhangBleibt() {
        CardJson k = inprogress.cards.get(0);
        k.description = "Alt";
        when(service.card(20L, "m1")).thenReturn(k);
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        bean.rohUmschalten();
        bean.setDetailBeschreibung("Neu");
        CardJson spaeter = new CardJson();
        spaeter.description = "Alt\n## Beleg (clau-0290, 11.12.2026 23:00)";
        when(service.card(20L, "m1")).thenReturn(spaeter);
        bean.detailSpeichern();
        verify(service).updateCard(1L, 2L, 20L, "Gamma mit Label",
                "Neu\n## Beleg (clau-0290, 11.12.2026 23:00)", null, null, "m1");
        assertThat(bean.isDetailRoh()).isFalse();
        assertThat(bean.getDetailVerlauf()).hasSize(1);
    }

    @Test
    void detailSpeichern_echterKonflikt_speichertNicht() {
        CardJson k = inprogress.cards.get(0);
        k.description = "Alt";
        when(service.card(20L, "m1")).thenReturn(k);
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        bean.setDetailBeschreibung("Neu");
        CardJson spaeter = new CardJson();
        spaeter.description = "Ganz anders";
        when(service.card(20L, "m1")).thenReturn(spaeter);
        bean.detailSpeichern();
        verify(service, never()).updateCard(anyLong(), anyLong(), anyLong(), any(), any(), any(), any(), anyString());
        assertThat(bean.getDetailBeschreibung()).isEqualTo("Neu");
    }

    @Test
    void neueKarte_startetImRohtext_bestehendeGerendert() {
        bean.neuOeffnen(1L);
        assertThat(bean.isDetailRoh()).isTrue();
        when(service.card(20L, "m1")).thenReturn(inprogress.cards.get(0));
        when(service.comments(20L, "m1")).thenReturn(List.of());
        bean.laden();
        bean.detailOeffnen(20L);
        assertThat(bean.isDetailRoh()).isFalse();
    }

    // ---- Karte 2914: Swimlanes ----

    private void themen() {
        BoardTag b = new BoardTag();
        b.setId(7L);
        b.setTitle("Board");
        when(tagRepository.findByBoardId(1L)).thenReturn(List.of(b));
        BoardDeckJson.TagJson t = BoardDeckJson.TagJson.of(b);
        vorrat.cards.get(0).thema = t;
        inprogress.cards.get(0).thema = t;
    }

    private List<String> offene() {
        return bean.getLanes().stream().filter(BoardBean.Lane::offen).map(BoardBean.Lane::schluessel).toList();
    }

    @Test
    void ohneThemen_einBoardOhneLanes() {
        bean.laden();
        assertThat(bean.isThemenVorhanden()).isFalse();
        assertThat(bean.getLanes()).singleElement().satisfies(l -> {
            assertThat(l.titel()).isNull();
            assertThat(l.schluessel()).isEmpty();
            assertThat(l.stapel()).isEqualTo(bean.getStapel());
        });
    }

    @Test
    void lanes_jeThemaAlleSpalten_ohneThemaZuletzt() {
        themen();
        bean.laden();
        assertThat(bean.getLanes()).extracting(BoardBean.Lane::schluessel).containsExactly("7", "0");
        assertThat(bean.getLanes()).extracting(BoardBean.Lane::anzahl).containsExactly(2, 2);
        assertThat(bean.getLanes()).allSatisfy(l -> assertThat(l.stapel()).hasSize(2));
        assertThat(offene()).containsExactly("7", "0");
        bean.laneUmschalten("7");
        assertThat(offene()).containsExactly("0");
    }

    @Test
    void modusEine_haeltHoechstensEineOffen() {
        themen();
        bean.laden();
        bean.setLaneModus(BoardBean.LaneModus.EINE);
        bean.laneModusGewechselt();
        assertThat(offene()).containsExactly("7");
        bean.laneUmschalten("0");
        assertThat(offene()).containsExactly("0");
        bean.laneUmschalten("0");
        assertThat(offene()).isEmpty();

        bean.setLive(true); // Karte 2913: im Briefing sind alle Lanes offen, der Zustand bleibt
        bean.liveGewechselt();
        assertThat(bean.getLanes()).allMatch(BoardBean.Lane::offen);
    }

    @Test
    void laneZustand_bleibtUeberSitzungenErhalten() {
        ch.plaintext.boot.table.TableState[] ablage = {new ch.plaintext.boot.table.TableState()};
        ch.plaintext.boot.table.TableStateStore store = new ch.plaintext.boot.table.TableStateStore() {
            @Override
            public ch.plaintext.boot.table.TableState load(String page) {
                return ablage[0];
            }

            @Override
            public void save(String page, ch.plaintext.boot.table.TableState state) {
                ablage[0] = state;
            }
        };
        org.springframework.test.util.ReflectionTestUtils.setField(bean, "ablage", store);
        themen();
        bean.laden();
        bean.laneUmschalten("7");

        // neue Sitzung: Zustand muss aus der Ablage kommen
        org.springframework.test.util.ReflectionTestUtils.setField(bean, "lanesVonBoard", null);
        org.springframework.test.util.ReflectionTestUtils.setField(bean, "lanesZu", new java.util.HashSet<>());
        bean.laden();
        assertThat(offene()).containsExactly("0");
    }

    @Test
    void neueKarteInLane_bekommtDerenThema() {
        themen();
        CardJson neu = karte(99, "Neu", 1);
        when(service.createCard(1L, "Neu", null, null, null, "m1")).thenReturn(neu);
        when(service.card(99L, "m1")).thenReturn(neu);
        bean.laden();
        bean.neuOeffnen(1L, "7");
        bean.setDetailTitel("Neu");
        bean.detailSpeichern();
        verify(service).setThemaId(99L, 7L, "m1");
    }

    @Test
    void gesperrterWechsel_merktZielUndGruende_stattZuVerschieben() {
        org.mockito.Mockito.doThrow(new BoardRegelVerletzung("done", List.of("Beleg fehlt")))
                .when(service).moveCard(10L, 2L, 2, "m1");
        bean.laden();
        bean.verschieben(10L, 2L);
        assertThat(bean.getSperre().gruende()).containsExactly("Beleg fehlt");
        bean.setAusnahmeGrund("eilt");
        bean.ausnahmeMachen();
        verify(service).einreihenMitAusnahme(10L, 2L, null, "eilt", "m1");
        assertThat(bean.getSperre()).isNull();
    }

    /** Karte 3354 */
    @Test
    void trotzdemVerschieben_behaeltGetipptenText() {
        when(service.card(10L, "m1")).thenReturn(karte(10L, "a", 1L));
        org.mockito.Mockito.doThrow(new BoardRegelVerletzung("done", List.of("Beleg fehlt")))
                .when(service).moveCard(10L, 2L, 2, "m1");
        bean.laden();
        bean.detailOeffnen(10L);
        bean.rohUmschalten();
        bean.setDetailBeschreibung("getippt");
        bean.setNeuerKommentar("halb");
        bean.verschieben(10L, 2L);
        bean.setAusnahmeGrund("eilt");
        bean.ausnahmeMachen();
        assertThat(bean.getDetailBeschreibung()).isEqualTo("getippt");
        assertThat(bean.getNeuerKommentar()).isEqualTo("halb");
        assertThat(bean.isDetailRoh()).isTrue();
        assertThat(bean.getDetailStackId()).isEqualTo(2L);
    }

    /** Karte 3354: Wer den Kartendialog neu zeichnet, schickt ihn auch mit, sonst ist Getipptes weg. */
    @Test
    void knoepfeImKartendialog_schickenDenDialogMit() throws java.io.IOException {
        String seite;
        try (var in = getClass().getResourceAsStream("/META-INF/resources/board.xhtml")) {
            seite = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        int von = seite.indexOf("id=\"karteDetail\"");
        var knopf = java.util.regex.Pattern.compile("process=\"([^\"]*)\"\\s+update=\"([^\"]*karteDetail[^\"]*)\"")
                .matcher(seite.substring(von, seite.indexOf("</p:dialog>", von)));
        int anzahl = 0;
        while (knopf.find()) {
            anzahl++;
            assertThat(knopf.group(1)).as(knopf.group()).contains("karteDetail");
        }
        assertThat(anzahl).isEqualTo(9);
    }

    @Test
    void briefingLive_folgtNurNeuem_undOeffnetKarteNurEinmal() {
        when(service.card(10L, "m1")).thenReturn(karte(10L, "a", 1L));
        when(liveService.stand(1L)).thenReturn(new BoardLiveService.Zeige(5, null, null, 10L, true, null));
        bean.laden();
        bean.setLive(true);
        bean.liveGewechselt(); // altes Briefing zaehlt nicht
        bean.liveLesen();
        verify(service, never()).card(10L, "m1");

        when(liveService.stand(1L)).thenReturn(new BoardLiveService.Zeige(6, null, null, 10L, true, null));
        bean.liveLesen();
        bean.liveLesen();
        verify(service).card(10L, "m1");
    }

    @Test
    void briefingLive_hebtFilterAuf_wennErDieGezeigteKarteVersteckt() {
        bean.laden();
        bean.setFilterText("Gamma");
        bean.filtern();
        bean.setLive(true);
        bean.liveGewechselt();
        when(liveService.stand(1L)).thenReturn(new BoardLiveService.Zeige(1, null, null, 10L, false, null));
        bean.liveLesen();
        assertThat(bean.getFilterText()).isEmpty();
        assertThat(bean.getStapel().get(0).cards).extracting(c -> c.id).contains(10L);

        bean.setFilterText("Alpha");
        bean.filtern();
        when(liveService.stand(1L)).thenReturn(new BoardLiveService.Zeige(2, null, null, 10L, false, null));
        bean.liveLesen();
        assertThat(bean.getFilterText()).isEqualTo("Alpha"); // sichtbar, Filter bleibt
    }

    @Test
    void boardLoeschen_loeschtUndZeigtDasAeltesteBoard() {
        bean.laden();
        bean.boardLoeschen();
        verify(service).deleteBoard(1L, "m1");
    }

    @Test
    void erledigteAusblenden_verschwindetDoneSpalte_undLaedtSieNicht() {
        when(service.stacksOhneErledigte(1L, "m1")).thenReturn(List.of(vorrat, inprogress, stapel(3, "done", null)));
        bean.setErledigteAusblenden(true);
        bean.laden();

        assertThat(bean.getStapel()).extracting(s -> s.title).containsExactly("vorrat", "inprogress");
        assertThat(bean.getTrefferInDone()).isZero();
        verify(service, never()).stacks(1L, "m1");
        verify(service).stacksOhneErledigte(1L, "m1");
    }

    @Test
    void erledigteAusblenden_grossKleinSchreibungDoneEgal_undBoardOhneDoneKeinFehler() {
        // Board ohne «done» (wie im setUp): kein Fehler, nichts zu verstecken
        bean.setErledigteAusblenden(true);
        bean.laden();
        assertThat(bean.getStapel()).hasSize(2);

        when(service.stacksOhneErledigte(1L, "m1")).thenReturn(List.of(vorrat, inprogress, stapel(3, "DONE", null)));
        bean.laden();
        assertThat(bean.getStapel()).extracting(s -> s.title).containsExactly("vorrat", "inprogress");
    }

    @Test
    void erledigteAusblenden_suche_zaehltTrefferInDone_ohneSpalte() {
        StackJson done = stapel(3, "done", null, karte(30, "altes Archiv", 3), karte(31, "Beta", 3));
        when(service.stacks(1L, "m1")).thenReturn(List.of(vorrat, inprogress, done));
        bean.setErledigteAusblenden(true);
        bean.setFilterText("archiv");
        bean.filtern();

        assertThat(bean.getTrefferInDone()).isEqualTo(1);
        assertThat(bean.getStapel()).extracting(s -> s.title).containsExactly("vorrat", "inprogress");
        verify(service).stacks(1L, "m1");
        verify(service, never()).stacksOhneErledigte(1L, "m1");
    }

    @Test
    void erledigteAusblenden_karteInDoneLaesstSichTrotzdemOeffnen() {
        StackJson done = stapel(3, "done", null, karte(30, "Erfüllt", 3));
        when(service.stacksOhneErledigte(1L, "m1")).thenReturn(List.of(vorrat, inprogress, stapel(3, "done", null)));
        when(service.card(30L, "m1")).thenReturn(done.cards.get(0));
        lenient().when(service.comments(30L, "m1")).thenReturn(List.of());
        bean.setErledigteAusblenden(true);
        bean.laden();
        assertThat(bean.getStapel()).extracting(s -> s.title).containsExactly("vorrat", "inprogress");

        // direkter Weg zur Karte (Briefing, «Für Claude kopieren»): Detail oeffnet auch ohne sichtbare done-Spalte
        bean.detailOeffnen(30L);
        assertThat(bean.getDetailKarteId()).isEqualTo(30L);
        assertThat(bean.getDetailTitel()).isEqualTo("Erfüllt");
    }

    @Test
    void erledigteGewechselt_merktWahlJePerson() {
        ch.plaintext.boot.table.TableState[] ablage = {new ch.plaintext.boot.table.TableState()};
        ch.plaintext.boot.table.TableStateStore store = new ch.plaintext.boot.table.TableStateStore() {
            @Override
            public ch.plaintext.boot.table.TableState load(String page) {
                return ablage[0];
            }

            @Override
            public void save(String page, ch.plaintext.boot.table.TableState state) {
                ablage[0] = state;
            }
        };
        org.springframework.test.util.ReflectionTestUtils.setField(bean, "ablage", store);
        when(service.stacksOhneErledigte(1L, "m1"))
                .thenReturn(List.of(vorrat, inprogress));

        bean.setErledigteAusblenden(true);
        bean.erledigteGewechselt();
        assertThat(ablage[0].getPageState().get("an")).isEqualTo("an");

        // neue Sitzung: Zustand muss aus der Ablage kommen
        BoardBean neu = new BoardBean();
        org.springframework.test.util.ReflectionTestUtils.setField(neu, "service", service);
        org.springframework.test.util.ReflectionTestUtils.setField(neu, "labelRepository", labelRepository);
        org.springframework.test.util.ReflectionTestUtils.setField(neu, "tagRepository", tagRepository);
        org.springframework.test.util.ReflectionTestUtils.setField(neu, "landkarteService", landkarteService);
        org.springframework.test.util.ReflectionTestUtils.setField(neu, "security", security);
        org.springframework.test.util.ReflectionTestUtils.setField(neu, "frageService", frageService);
        org.springframework.test.util.ReflectionTestUtils.setField(neu, "ablage", store);
        neu.laden();
        assertThat(neu.isErledigteAusblenden()).isTrue();
        assertThat(neu.getStapel()).extracting(s -> s.title).containsExactly("vorrat", "inprogress");
    }

    @Test
    void datumText_zeigtFaelligkeitInZuercherZeit() {
        assertThat(bean.datumText("2026-12-23T23:00:00Z")).isEqualTo("24.12.2026");
        assertThat(bean.datumText(null)).isEmpty();
    }
}
