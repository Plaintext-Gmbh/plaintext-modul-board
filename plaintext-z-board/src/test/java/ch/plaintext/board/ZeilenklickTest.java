/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardDeckJson.StackJson;
import ch.plaintext.board.BoardFrageService.Frage;
import ch.plaintext.board.BoardFrageService.OffeneFrage;
import ch.plaintext.board.BoardProzessService.ProzessInfo;
import ch.plaintext.board.BoardProzessService.RegelInfo;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Karte 3173: Klicks treffen den angeklickten Eintrag, auch wenn ein zweiter Tab die Liste geändert hat. */
class ZeilenklickTest {

    /** Führt die Aktion mit dem Schlüssel des Knopfs aus und prüft, ob «Eintrag nicht gefunden» gemeldet wurde. */
    private static void klick(Object schluessel, boolean gefunden, Runnable aktion) {
        try (MockedStatic<ZeilenSchluessel> z = mockStatic(ZeilenSchluessel.class)) {
            z.when(() -> ZeilenSchluessel.ist(any()))
                    .thenAnswer(i -> String.valueOf(schluessel).equals(Objects.toString(i.getArgument(0))));
            aktion.run();
            z.verify(ZeilenSchluessel::fehltMeldung, times(gefunden ? 0 : 1));
        }
    }

    private final BoardDeckService service = mock(BoardDeckService.class);
    private final BoardProzessService prozesse = mock(BoardProzessService.class);
    private final BoardFrageService fragen = mock(BoardFrageService.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final BoardBean bean = new BoardBean();
    private final BoardEinrichtenBean einrichten = new BoardEinrichtenBean();

    @BeforeEach
    void bestand() {
        when(security.getMandat()).thenReturn("m1");
        setze(bean, "service", service);
        setze(bean, "security", security);
        setze(bean, "frageService", fragen);
        setze(bean, "markdown", mock(BoardMarkdownService.class));
        zeige();
        setze(einrichten, "dienst", prozesse);
        setze(einrichten, "security", security);
        BoardBean board = mock(BoardBean.class);
        when(board.getBoardId()).thenReturn(1L);
        setze(einrichten, "board", board);
        zeigeEinrichten();
    }

    private static void setze(Object ziel, String feld, Object wert) {
        ReflectionTestUtils.setField(ziel, feld, wert);
    }

    /** Karte 10 ist im Dialog offen, Label und Tag 5 sind gesetzt, 6 nicht. */
    private void zeige() {
        List<StackJson> stapel = List.of(stapel(2, karte(20)), stapel(1, karte(11), karte(10)));
        setze(bean, "stapel", stapel);
        setze(bean, "lanes", List.of(new BoardBean.Lane(7L, "Thema", true, 3, stapel),
                new BoardBean.Lane(null, "Ohne Thema", false, 0, stapel)));
        BoardLabel l5 = new BoardLabel();
        l5.setId(5L);
        BoardLabel l6 = new BoardLabel();
        l6.setId(6L);
        setze(bean, "labels", List.of(l6, l5));
        BoardTag t5 = new BoardTag();
        t5.setId(5L);
        BoardTag t6 = new BoardTag();
        t6.setId(6L);
        setze(bean, "tags", List.of(t6, t5));
        setze(bean, "boardId", 1L);
        setze(bean, "lanesVonBoard", 1L);
        setze(bean, "detailKarteId", 10L);
        setze(bean, "detailStackId", 1L);
        setze(bean, "detailLabelIds", Set.of(5L));
        setze(bean, "detailTagIds", Set.of(5L));
        CardJson zehn = karte(10);
        when(service.card(10L, "m1")).thenReturn(zehn);
    }

    private void zeigeEinrichten() {
        BoardEinrichtenBean.Spalte s2 = new BoardEinrichtenBean.Spalte();
        s2.setId(2);
        BoardEinrichtenBean.Spalte s1 = new BoardEinrichtenBean.Spalte();
        s1.setId(1);
        setze(einrichten, "spalten", List.of(s2, s1));
        setze(einrichten, "prozesse", List.of(new ProzessInfo(4, "P4", true, List.of()),
                new ProzessInfo(3, "P3", false, List.of(new RegelInfo(8, 1, "todo", BoardKriterium.ABSCHNITT, "x")))));
    }

    private static StackJson stapel(long id, CardJson... karten) {
        StackJson s = new StackJson();
        s.id = id;
        s.cards = List.of(karten);
        return s;
    }

    private static CardJson karte(long id) {
        CardJson k = new CardJson();
        k.id = id;
        k.description = "";
        return k;
    }

    @Test
    void oeffnetDieKarteDesKnopfs() {
        klick(10L, true, bean::detailOeffnenBySchluessel);
        assertThat(bean.getDetailKarteId()).isEqualTo(10L);
        klick(99L, false, bean::detailOeffnenBySchluessel);
        verify(service, never()).card(99L, "m1");
    }

    @Test
    void oeffnetSpalteUndNeueKarteDesKnopfs() {
        klick(1L, true, bean::mobilOeffnenBySchluessel);
        assertThat(bean.getMobilStackId()).isEqualTo(1L);
        klick("1|99", false, bean::neuOeffnenBySchluessel);
        assertThat(bean.getDetailKarteId()).as("Dialog unverändert").isEqualTo(10L);
        klick("1|7", true, bean::neuOeffnenBySchluessel);
        assertThat(bean.getDetailKarteId()).isNull();
        assertThat(bean.getDetailStackId()).isEqualTo(1L);
    }

    @Test
    void laneFolgtDemZielDesKnopfs() {
        klick("7|true", true, bean::laneUmschaltenBySchluessel);
        assertThat(ReflectionTestUtils.getField(bean, "lanesZu")).isEqualTo(Set.of());
        klick("99|false", false, bean::laneUmschaltenBySchluessel);
        klick("7|false", true, bean::laneUmschaltenBySchluessel);
        assertThat(ReflectionTestUtils.getField(bean, "lanesZu")).isEqualTo(Set.of("7"));
    }

    @Test
    void labelUndTagSetzenDasZielDesKnopfs() {
        klick("10|5|true", true, bean::labelUmschaltenBySchluessel);
        klick("10|5|true", true, bean::tagUmschaltenBySchluessel);
        klick("10|99|true", false, bean::labelUmschaltenBySchluessel);
        // der zweite Tab hat inzwischen eine andere Karte geöffnet
        klick("11|6|true", false, bean::labelUmschaltenBySchluessel);
        klick("11|6|true", false, bean::tagUmschaltenBySchluessel);
        verifyNoInteractions(service);

        klick("10|5|false", true, bean::labelUmschaltenBySchluessel);
        verify(service).removeLabel(1L, 1L, 10L, 5L, "m1");
        zeige();
        klick("10|6|true", true, bean::tagUmschaltenBySchluessel);
        verify(service).tagUmschalten(1L, 10L, 6L, true, "m1");
    }

    @Test
    void verschiebtNurDieKarteDesKnopfs() {
        klick("11|2", false, bean::verschiebenBySchluessel);
        klick("10|99", false, bean::verschiebenBySchluessel);
        verify(service, never()).moveCard(anyLong(), anyLong(), anyInt(), any());
        klick("10|2", true, bean::verschiebenBySchluessel);
        verify(service).moveCard(10L, 2L, 0, "m1");
    }

    @Test
    void einrichtenTrifftSpalteProzessUndRegelDesKnopfs() {
        klick("1|-1", true, einrichten::spalteSchiebenBySchluessel);
        verify(prozesse).spalteSchieben(1L, 1L, -1, "m1");
        zeigeEinrichten();
        klick(1L, true, einrichten::spalteLoeschenBySchluessel);
        verify(prozesse).spalteLoeschen(1L, 1L, "m1");
        zeigeEinrichten();
        klick("4|true", true, einrichten::prozessSchaltenBySchluessel);
        verify(prozesse).prozessSchalten(4L, true, "m1");
        zeigeEinrichten();
        klick(3L, true, einrichten::prozessLoeschenBySchluessel);
        verify(prozesse).prozessLoeschen(3L, "m1");
        zeigeEinrichten();
        klick(8L, true, einrichten::regelLoeschenBySchluessel);
        verify(prozesse).regelLoeschen(8L, "m1");
    }

    @Test
    void einrichtenMitFremdemSchluesselTutNichts() {
        klick("99|1", false, einrichten::spalteSchiebenBySchluessel);
        klick(99L, false, einrichten::spalteLoeschenBySchluessel);
        klick("99|true", false, einrichten::prozessSchaltenBySchluessel);
        klick(99L, false, einrichten::prozessLoeschenBySchluessel);
        klick(99L, false, einrichten::regelLoeschenBySchluessel);
        verifyNoInteractions(prozesse);
    }

    /** Antwort und Knopf gehören zur selben Zeile: Ist sie verrutscht, geht nichts weg und die Wahl ist verworfen. */
    @Test
    void entscheidGehtNurAnDieKarteDesKnopfs() {
        when(service.boards("m1")).thenReturn(List.of(new BoardJson()));
        when(fragen.offeneFragenAlleBoards("m1")).thenReturn(List.of(new OffeneFrage(10, "K", "todo",
                new Frage("a", LocalDateTime.of(2026, 12, 8, 19, 45), "A oder B?", List.of("A", "B"), 1))));
        EntscheideBean entscheide = new EntscheideBean();
        setze(entscheide, "deckService", service);
        setze(entscheide, "frageService", fragen);
        setze(entscheide, "security", security);
        entscheide.laden();
        entscheide.getEintraege().get(0).setOption(2);

        String schluessel = entscheide.getEintraege().get(0).getSchluessel();
        klick(schluessel.replace("10|", "11|"), false, () -> entscheide.sendenBySchluessel(entscheide.getEintraege().get(0)));
        klick(schluessel.replace("45", "44"), false, () -> entscheide.sendenBySchluessel(entscheide.getEintraege().get(0)));   // ältere Frage derselben Karte
        verify(fragen, never()).entscheiden(anyLong(), anyInt(), any(), any());
        assertThat(entscheide.getEintraege().get(0).getOption()).isEqualTo(1);

        entscheide.getEintraege().get(0).setOption(2);
        klick(schluessel, true, () -> entscheide.sendenBySchluessel(entscheide.getEintraege().get(0)));
        verify(fragen).entscheiden(10L, 2, null, "m1");
    }

    /** Ein zweiter Tab hat Board oder Karte gewechselt: Gelöscht wird nur, was der Knopf zeigte. */
    @Test
    void loeschtNurDasGezeigteBoardUndDieGezeigteKarte() {
        setze(bean, "boardId", 1L);
        setze(bean, "detailKarteId", 10L);
        klick(2L, false, bean::boardLoeschenBySchluessel);
        klick(11L, false, bean::detailLoeschenBySchluessel);
        verify(service, never()).deleteBoard(anyLong(), any());
        verify(service, never()).deleteCard(anyLong(), anyLong(), anyLong(), any());

        klick(10L, true, bean::detailLoeschenBySchluessel);
        verify(service).deleteCard(anyLong(), anyLong(), eq(10L), any());
        setze(bean, "boardId", 1L);
        klick(1L, true, bean::boardLoeschenBySchluessel);
        verify(service).deleteBoard(1L, "m1");
    }

    /** Ein zweiter Tab hat die Karte gewechselt oder eine neuere Frage geladen: Die Antwort geht nirgendwohin. */
    @Test
    void entscheidUndAusnahmeNurFuerDasGezeigte() {
        LocalDateTime zeit = LocalDateTime.of(2026, 12, 25, 8, 0);
        setze(bean, "detailFrage", new BoardFrageService.Frage("a", zeit, "Frage?", List.of("x", "y"), 1));
        setze(bean, "antwortOption", 2);
        klick("11|" + zeit, false, bean::entscheidSendenBySchluessel);
        setze(bean, "detailFrage", new BoardFrageService.Frage("a", zeit, "Frage?", List.of("x", "y"), 1));
        klick("10|" + zeit.minusHours(1), false, bean::entscheidSendenBySchluessel);
        verify(fragen, never()).entscheiden(anyLong(), anyInt(), any(), any());
        setze(bean, "detailFrage", new BoardFrageService.Frage("a", zeit, "Frage?", List.of("x", "y"), 1));
        setze(bean, "antwortOption", 2);
        klick("10|" + zeit, true, bean::entscheidSendenBySchluessel);
        verify(fragen).entscheiden(eq(10L), eq(2), any(), eq("m1"));

        setze(bean, "sperre", new BoardBean.Sperre(10L, 2L, null, null, "Fertig", List.of()));
        setze(bean, "ausnahmeGrund", "eilt");
        klick("11|2", false, bean::ausnahmeMachenBySchluessel);
        verify(service, never()).einreihenMitAusnahme(anyLong(), anyLong(), any(), any(), any());
        setze(bean, "ausnahmeGrund", "eilt");
        klick("10|2", true, bean::ausnahmeMachenBySchluessel);
        verify(service).einreihenMitAusnahme(10L, 2L, null, "eilt", "m1");
    }

    @Test
    void schluesselDerDialogeNennenKarteSpalteUndBoard() {
        String ansicht = bean.getDetailSchluessel();
        assertThat(ansicht).startsWith("10|");
        bean.rohUmschalten();
        assertThat(bean.getDetailSchluessel()).as("im Bearbeiten-Modus ist der Text ein Feld").isNotEqualTo(ansicht);
        bean.rohUmschalten();
        setze(bean, "detailBasis", "inzwischen angehaengt");
        assertThat(bean.getDetailSchluessel()).as("anderer Stand der Beschreibung").isNotEqualTo(ansicht);
        bean.neuOeffnen(1L, "7");
        String neu = bean.getDetailSchluessel();
        assertThat(neu).startsWith("neu|");
        bean.neuOeffnen(1L, "7");
        assertThat(bean.getDetailSchluessel()).as("zwei Tabs mit einer neuen Karte").isNotEqualTo(neu);
        neu = bean.getDetailSchluessel();
        bean.schliessen();
        assertThat(bean.getDetailSchluessel()).as("geschlossen ist nicht «Neu»").isNotEqualTo(neu);
        assertThat(einrichten.getSchluessel()).isEqualTo("1|2,1");
    }
}
