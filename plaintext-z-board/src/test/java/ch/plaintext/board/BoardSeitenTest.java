/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.BaseIntegrationTest;
import ch.plaintext.boot.table.TableState;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.projekt.api.ProjektInfo;
import ch.plaintext.projekt.api.VorgangPaare;
import ch.plaintext.skripte.LangsameMaschine;
import ch.plaintext.skripte.SkriptFehler;
import ch.plaintext.skripte.SkriptLaufzeit;
import ch.plaintext.skripte.SkriptTexte;
import ch.plaintext.skripte.SkriptVorlagen;
import ch.plaintext.skripte.api.SkriptSeite;
import ch.plaintext.verbindung.Verbindungen;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Karte 3406: Die ausgelieferten Skripte und Vorlagen laufen in der echten Laufzeit über den echten Diensten und PostgreSQL, mit
 * erfundenen Karten. Ersetzt die Tests der JSF-Beans, ihrer Seiten und der Menüklassen.
 */
class BoardSeitenTest extends BaseIntegrationTest {

    private static final SkriptLaufzeit LAUFZEIT = LangsameMaschine.laufzeit();
    private static final SkriptVorlagen VORLAGEN = new SkriptVorlagen();
    private static final String GIBT_ES_NICHT = "Den Eintrag gibt es nicht mehr. Bitte die Seite neu laden.";

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BoardDeckService deck;
    @Autowired
    BoardFrageService fragen;
    @Autowired
    BoardLandkarteService landkarte;
    @Autowired
    BoardLiveService live;
    @Autowired
    BoardProzessService prozesse;
    @Autowired
    BoardSeiten modul;
    @MockitoBean
    PlaintextSecurity security;
    @MockitoBean
    TableStateStore ablage;
    @MockitoBean
    VorgangPaare paare;
    @MockitoBean
    Verbindungen verbindungen;

    private final Set<String> gefragt = new TreeSet<>();
    private final Map<String, TableState> gemerkt = new HashMap<>();
    private long board;
    private long todo;
    private long arbeit;
    private long done;
    private long fremdBoard;
    private long fremdSpalte;
    private long fremdKarte;

    @BeforeEach
    void vorbereiten() {
        BoardTestDaten.leeren(jdbc);
        when(ablage.load(anyString())).thenAnswer(a -> gemerkt.getOrDefault(a.<String>getArgument(0), new TableState()));
        doAnswer(a -> gemerkt.put(a.getArgument(0), a.getArgument(1))).when(ablage).save(anyString(), any());
        als("ROLE_USER");
        board = deck.createBoard("Probe", "TEST").id;
        todo = deck.createStack(board, "todo", "TEST").id;
        arbeit = deck.createStack(board, "inprogress", "TEST").id;
        done = deck.createStack(board, "done", "TEST").id;
        fremdBoard = deck.createBoard("Fremd", "ANDERS").id;
        fremdSpalte = deck.createStack(fremdBoard, "todo", "ANDERS").id;
        fremdKarte = deck.createCard(fremdSpalte, "Geheimplan", "streng", null, null, "ANDERS").id;
    }

    /** Jeder Text, den eine Seite brauchte, steht in drei Sprachen in der CSV des Moduls oder der Hülle. */
    @AfterEach
    void aufraeumenUndTextePruefen() {
        BoardTestDaten.leeren(jdbc);
        String csv = lies("/i18n/plaintext-board.csv") + lies("/i18n/plaintext-root-template.csv");
        assertThat(gefragt).allSatisfy(t -> assertThat(csv).contains("\n" + t + ";en;", "\n" + t + ";fr;", "\n" + t + ";it;"));
    }

    // ---- Werkzeug ----

    private void als(String... rollen) {
        when(security.getMandat()).thenReturn("TEST");
        when(security.getId()).thenReturn(1L);
        when(security.getUser()).thenReturn("daniel");
        when(security.getAuthentication()).thenReturn(new UsernamePasswordAuthenticationToken("daniel", null, AuthorityUtils.createAuthorityList(rollen)));
        when(security.ifGranted(anyString())).thenAnswer(a -> List.of(rollen).contains("ROLE_" + a.getArgument(0)));
    }

    private long karte(long spalte, String titel, String text) {
        return deck.createCard(spalte, titel, text, null, null, "TEST").id;
    }

    private static String lies(String pfad) {
        try (InputStream in = BoardSeitenTest.class.getResourceAsStream(pfad)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Function<String, String> lade(String endung) {
        return name -> lies("/META-INF/plaintext/skripte/board/" + name + endung);
    }

    private SkriptTexte texte() {
        return new SkriptTexte(t -> {
            gefragt.add(t);
            return t;
        });
    }

    /** Wie SkriptSeiten: Adresse und Felder zu Werten, schreibende Funktionen nur in einer Aktion. */
    private Map<String, Object> rufe(String skript, String funktion, String adresse, Object... felder) {
        Map<String, Object> werte = new HashMap<>();
        for (int i = 0; i < felder.length; i += 2) {
            werte.put(String.valueOf(felder[i]), String.valueOf(felder[i + 1]));
        }
        if (adresse.contains("?")) {
            for (String teil : adresse.replaceFirst(".*\\?", "").split("&")) {
                werte.put(teil.replaceFirst("=.*", ""), java.net.URLDecoder.decode(teil.replaceFirst("[^=]*=", ""), StandardCharsets.UTF_8));
            }
        }
        boolean schreiben = !"anzeigen".equals(funktion);
        return LAUFZEIT.rufe(lade(".js"), skript, funktion, Map.of("werte", werte, "heute", "2026-12-30", "dateien", List.of()),
                new SkriptLaufzeit.Umgebung(List.copyOf(modul.funktionen().keySet()), (name, w) -> {
                    assertThat(modul.funktionen().get(name).schreibt() && !schreiben).as("%s schreibt beim Anzeigen", name).isFalse();
                    return modul.funktionen().get(name).aufruf().rufe(w, List.of());
                }, texte(), z -> {
                }));
    }

    private Document setze(String skript, Map<String, Object> ergebnis) {
        assertThat(ergebnis).as("Seite statt Weiterleitung").doesNotContainKey("weiter");
        Map<String, Object> daten = new HashMap<>();
        ((Map<?, ?>) ergebnis.get("daten")).forEach((k, v) -> daten.put(String.valueOf(k), v));
        daten.put("csrf", "marke");
        daten.putIfAbsent("titel", ergebnis.getOrDefault("titel", ""));
        String html = VORLAGEN.setze(lade(".html"), String.valueOf(ergebnis.getOrDefault("vorlage", skript)), daten, texte(), "/app");
        Document d = Jsoup.parse(html);
        assertThat(d.select("form[method=post]")).allSatisfy(f -> assertThat(f.select("input[name=_csrf]").attr("value")).isEqualTo("marke"));
        assertThat(d.select("[id]").eachAttr("id")).doesNotHaveDuplicates();
        assertThat(html).doesNotContain("Geheimplan", " th:");
        return d;
    }

    private Document seite(String adresse) {
        return setze("board", rufe("board", "anzeigen", adresse));
    }

    private Map<String, Object> tue(String aktion, String adresse, Object... felder) {
        return rufe("board", aktion, adresse, felder);
    }

    /** Kartentitel je Spalte über alle offenen Lanes. */
    private static Map<String, List<String>> spalten(Document d) {
        Map<String, List<String>> r = new TreeMap<>();
        d.select(".bd-spalte").forEach(s -> r.computeIfAbsent(s.attr("data-bd-spalte"), k -> new java.util.ArrayList<>())
                .addAll(s.select(".bd-kartentitel").eachText().stream().map(t -> t.replaceFirst("-\\d+$", "")).toList()));
        return r;
    }

    private Object java(String funktion, Object... werte) {
        Map<String, Object> w = new HashMap<>();
        for (int i = 0; i < werte.length; i += 2) {
            w.put((String) werte[i], werte[i + 1]);
        }
        return modul.funktionen().get(funktion).aufruf().rufe(w, List.of());
    }

    // ---- Modul ----

    @Test
    void seitenMenueUndSchreibendeFunktionen() {
        assertThat(modul.modul()).isEqualTo("board");
        assertThat(modul.menue()).isEqualTo("Board");
        assertThat(modul.seiten()).extracting(SkriptSeite::adresse).containsExactly("board.html", "entscheide.html", "briefings.html");
        assertThat(modul.seiten()).allSatisfy(s -> {
            assertThat(s.rollen()).containsExactly("USER", "ADMIN", "ROOT");
            assertThat(s.titel()).isNotEqualTo(modul.menue());
        });
        assertThat(modul.funktionen().entrySet().stream().filter(f -> f.getValue().schreibt()).map(Map.Entry::getKey)).containsExactlyInAnyOrder(
                "karteAnlegen", "karteSpeichern", "karteLoeschen", "einreihen", "einreihenMitAusnahme", "schieben", "labelSetzen", "tagSetzen",
                "tagAnlegen", "themaSetzen", "kommentieren", "entscheiden", "einplanen", "boardAnlegen", "boardLoeschen", "erledigteAusblenden",
                "laneModus", "laneKlappen", "spaltenSpeichern", "spalteAnlegen", "spalteSchieben", "spalteLoeschen", "alsVorgabe",
                "prozessAnlegen", "prozessSchalten", "prozessLoeschen", "regelAnlegen", "regelLoeschen");
        assertThat(lies("/META-INF/resources/board.xhtml")).isNull();
        assertThat(lies("/META-INF/resources/entscheide.xhtml")).isNull();
        assertThat(lies("/META-INF/resources/briefings.xhtml")).isNull();
    }

    @Test
    void seitentitelHeissenNieWieDasMenue() {
        for (String s : List.of("board", "entscheide", "briefings")) {
            assertThat(setze(s, rufe(s, "anzeigen", "")).select("h1").text()).isNotBlank().isNotEqualTo(modul.menue());
        }
    }

    // ---- Board zeigen ----

    @Test
    void ohneBoardLaesstSichEinesAnlegen_doppelklickLegtNurEinesAn() {
        jdbc.update("update board set mandat = 'ANDERS'");
        Document d = seite("/board.html");
        assertThat(d.text()).contains("Kein Board vorhanden.");
        String kennung = d.select("input[name=kennung]").attr("value");

        Map<String, Object> erst = tue("boardAnlegen", "/board.html", "titel", " Neu ", "kennung", kennung);
        assertThat(tue("boardAnlegen", "/board.html", "titel", " Neu ", "kennung", kennung)).isEqualTo(erst);
        assertThat(jdbc.queryForObject("select count(*) from board where mandat = 'TEST'", Integer.class)).isOne();
        assertThat(seite((String) erst.get("weiter")).select(".pt-seitenkopf-untertitel").text()).isEqualTo("Neu");
        assertThat(tue("boardAnlegen", "/board.html", "titel", " ", "kennung", "x")).containsEntry("fehler", "Der Titel fehlt oder ist zu lang.");
        assertThat(tue("boardAnlegen", "/board.html", "titel", "Ohne Kennung")).containsEntry("fehler", GIBT_ES_NICHT);
    }

    @Test
    void zeigtKartenMitAllemUndZaehltDasWipLimitOhneFilter() {
        long k = karte(todo, "Erste", "Text");
        karte(todo, "Zweite", "Text");
        long label = deck.createLabel(board, "dringend", "E53935", "TEST").id;
        deck.assignLabel(board, todo, k, label, "TEST");
        deck.setDueDate(k, "2027-01-05", "TEST");
        jdbc.update("update board_stack set wip_limit = 1 where id = ?", todo);

        Document d = seite("/board.html?label=" + label);

        assertThat(spalten(d)).containsEntry("todo", List.of("Erste")).containsEntry("done", List.of());
        assertThat(d.select(".bd-label").text()).isEqualTo("dringend");
        assertThat(d.select(".bd-label").attr("style")).containsIgnoringCase("#E53935");
        assertThat(d.select(".bd-datum").text()).isEqualTo("05.01.2027");
        assertThat(d.select(".bd-spalte.bd-wip").eachAttr("data-bd-spalte")).containsExactly("todo");
        assertThat(d.select(".bd-spaltenkopf").first().text()).isEqualTo("todo 1 / 1");
        assertThat(d.select(".bd-lane-kopf")).isEmpty();
    }

    @Test
    void filterTreffenTitelTextTagBildUndMaskierenPlatzhalter() {
        long a = karte(todo, "Apfel", "rund und 100% reif");
        karte(todo, "Birne", "gelb {drawio:12}");
        karte(todo, "Code", "`{drawio:<id>}` nur Platzhalter");
        deck.setTag(a, "obst", "TEST");
        long tag = jdbc.queryForObject("select id from board_tag", Long.class);

        assertThat(spalten(seite("/board.html?suche=ROT%20"))).containsEntry("todo", List.of());
        assertThat(spalten(seite("/board.html?suche=%20gElB%20"))).containsEntry("todo", List.of("Birne"));
        assertThat(spalten(seite("/board.html?suche=100%25"))).containsEntry("todo", List.of("Apfel"));
        assertThat(spalten(seite("/board.html?suche=_"))).containsEntry("todo", List.of());
        assertThat(spalten(seite("/board.html?tag=" + tag))).containsEntry("todo", List.of("Apfel"));
        assertThat(spalten(seite("/board.html?bild=ja"))).containsEntry("todo", List.of("Birne"));
    }

    @Test
    void unbrauchbarerFilterZeigtNichtsNieAlles() {
        karte(todo, "Apfel", "rund");
        for (String f : List.of("label=abc", "label=999999", "tag=-1", "tag=1e3", "gruppe=Unbekannt")) {
            assertThat(spalten(seite("/board.html?" + f)).values()).as(f).allMatch(List::isEmpty);
        }
    }

    @Test
    void suchtextReistVerschluesseltInDenAdressenMit() {
        String suche = "Größe & 50% _a=b_ «x» 日本";
        long k = karte(todo, "Treffer", "vorne " + suche + " hinten");
        Document d = seite("/board.html?suche=" + java.net.URLEncoder.encode(suche, StandardCharsets.UTF_8));
        String url = d.select(".bd-kartentitel").attr("href");
        assertThat(url).matches("/app/board\\.html\\?[A-Za-z0-9=&_.-]*").endsWith("karte=" + k);
        Document wieder = seite(url);
        assertThat(wieder.select("#bd-suche").attr("value")).isEqualTo(suche);
        assertThat(spalten(wieder)).containsEntry("todo", List.of("Treffer"));
        assertThat(seite("/board.html?s=_ZZ").select("#bd-suche").attr("value")).isEqualTo("_ZZ");
    }

    @Test
    void erledigteAusblendenGiltJePersonUndZaehltTreffer() {
        karte(done, "Fertig", "alt");
        karte(todo, "Offen", "alt");
        assertThat(spalten(seite("/board.html"))).containsKey("done");

        assertThat(tue("erledigte", "/board.html?s=alt", "an", "true")).containsEntry("weiter", "/board.html?s=alt");

        assertThat(spalten(seite("/board.html"))).doesNotContainKey("done");
        assertThat(seite("/board.html").select(".bd-treffer")).isEmpty();
        assertThat(seite("/board.html?suche=alt").select(".bd-treffer").text()).isEqualTo("1 Treffer in done");
        assertThat(tue("erledigte", "/board.html", "an", "vielleicht")).containsKey("fehler");
        assertThat(spalten(seite("/board.html"))).doesNotContainKey("done");
    }

    @Test
    void swimlanesNachThemaMitUmschalter() {
        long a = karte(todo, "A", "x");
        long b = karte(todo, "B", "x");
        karte(todo, "C", "x");
        deck.setTag(a, "Zebra", "TEST");
        deck.setTag(b, "affe", "TEST");
        long zebra = jdbc.queryForObject("select id from board_tag where title = 'Zebra'", Long.class);
        long affe = jdbc.queryForObject("select id from board_tag where title = 'affe'", Long.class);
        deck.setThemaId(a, zebra, "TEST");
        deck.setThemaId(b, affe, "TEST");

        Document d = seite("/board.html");
        assertThat(d.select(".bd-lane-kopf").eachText()).containsExactly("affe 1", "Zebra 1", "Ohne Thema 1");
        assertThat(d.select("[data-bd-lane]").eachAttr("data-bd-lane")).containsExactly("" + affe, "" + zebra, "0");

        tue("laneKlappen", "/board.html", "boardId", board, "laneId", zebra, "an", "false");
        assertThat(seite("/board.html").select("[data-bd-lane]").eachAttr("data-bd-lane")).containsExactly("" + affe, "0");
        tue("laneModus", "/board.html", "boardId", board, "modus", "EINE", "erste", affe);
        assertThat(seite("/board.html").select("[data-bd-lane]").eachAttr("data-bd-lane")).containsExactly("" + affe);
        tue("laneKlappen", "/board.html", "boardId", board, "laneId", "0", "an", "true");
        assertThat(seite("/board.html").select("[data-bd-lane]").eachAttr("data-bd-lane")).containsExactly("0");
        assertThat(seite("/board.html?live=ja").select("[data-bd-lane]")).as("live: alle offen").hasSize(3);
        tue("laneModus", "/board.html", "boardId", board, "modus", "AUS", "erste", "0");
        assertThat(seite("/board.html").select(".bd-lane-kopf")).isEmpty();
        assertThat(tue("laneModus", "/board.html", "boardId", board, "modus", "QUER", "erste", "0")).containsKey("fehler");
        assertThat(tue("laneKlappen", "/board.html", "boardId", board, "laneId", "x,y", "an", "true")).containsKey("fehler");
        assertThat(tue("laneModus", "/board.html", "boardId", fremdBoard, "modus", "AUS", "erste", "0")).containsEntry("fehler", GIBT_ES_NICHT);
    }

    @Test
    void mobilOeffnetEineSpalteUndMehrereBoardsHabenEineAuswahl() {
        karte(arbeit, "A", "x");
        long zweites = deck.createBoard("Zweites", "TEST").id;
        Document d = seite("/board.html");
        assertThat(d.select("#bd-board option").eachText()).containsExactly("Probe", "Zweites");
        assertThat(d.select(".bd-uebersicht-zeile").eachText()).containsExactly("todo 0", "inprogress 1", "done 0");
        Document offen = seite(d.select(".bd-uebersicht-zeile").get(1).attr("href"));
        assertThat(offen.select("#bd-spalten.bd-m-spalte .bd-m-offen").eachAttr("data-bd-spalte")).containsExactly("inprogress");
        assertThat(seite("/board.html?board=" + zweites).select(".pt-seitenkopf-untertitel").text()).isEqualTo("Zweites");
    }

    @Test
    void fremdesOderFalschesBoardZeigtDasAeltesteOhneFilter() {
        karte(todo, "Meine", "x");
        for (String id : List.of("" + fremdBoard, "999999", "abc")) {
            Document d = seite("/board.html?board=" + id + "&label=5&suche=zzz");
            assertThat(d.select(".pt-seitenkopf-untertitel").text()).isEqualTo("Probe");
            assertThat(spalten(d)).containsEntry("todo", List.of("Meine"));
        }
    }

    // ---- Kartendialog ----

    @Test
    void kartendialogZeigtAllesUndDerDirektlinkFindetDasBoard() {
        long zweites = deck.createBoard("Zweites", "TEST").id;
        long spalte = deck.createStack(zweites, "todo", "TEST").id;
        long k = karte(spalte, "Karte <b>", "## Auftrag (daniel, 30.12.2026 08:00)\n**fett** <script>x</script> {drawio:12}");
        deck.addComment(k, "Hallo <i>du</i>", "1", "anna", "TEST");
        deck.setTag(k, "obst", "TEST");
        long bild = jdbc.queryForObject("INSERT INTO board_anhang (card_id, typ, daten) VALUES (?, 'image/png', '\\x00') RETURNING id", Long.class, k);

        Document d = seite("/board.html?karte=" + k);

        assertThat(d.select(".pt-seitenkopf-untertitel").text()).isEqualTo("Zweites");
        Element dialog = d.selectFirst("dialog[data-pt-dialog]");
        assertThat(dialog.select("#bd-titel").attr("value")).isEqualTo("Karte <b>-" + k);
        assertThat(dialog.select(".bd-vorschau").attr("data-bd-html")).contains("<strong>fett</strong>", "drawio/api/diagramme/12/bild").doesNotContain("<script");
        assertThat(dialog.select(".bd-kontext").attr("data-drawio-kontext")).isEqualTo("12");
        assertThat(dialog.select("dialog.bd-bilder img").attr("src")).isEqualTo("/app/drawio/api/diagramme/12/bild");
        assertThat(dialog.select(".bd-kopieren input").attr("value")).isEqualTo("Zu Karte " + k + " («Karte <b>»): ");
        assertThat(dialog.select(".bd-verlauf li").eachText()).anyMatch(t -> t.contains("Auftrag")).anyMatch(t -> t.contains("Kommentar"));
        assertThat(dialog.select(".bd-kommentar p").text()).isEqualTo("Hallo <i>du</i>");
        assertThat(dialog.select(".bd-schild-tag[aria-pressed=true]").text()).isEqualTo("#obst");
        assertThat(dialog.select("img[alt=Bild 1]").attr("src")).isEqualTo("/app/board/api/anhaenge/" + bild);
        assertThat(seite("/board.html?karte=" + karte(spalte, "Ohne", "x")).select(".bd-anhang")).isEmpty();
        assertThat(dialog.select("#bd-text").hasAttr("hidden")).isTrue();
        assertThat(dialog.select(".bd-entscheid")).isEmpty();
        assertThat(dialog.select("a[data-pt-schliessen]").attr("href")).isEqualTo("/app/board.html?board=" + zweites);
    }

    @Test
    void derDialogKommtAuchOhneDasBoard() {
        long k = karte(todo, "A", "x");
        Document d = seite("/board.html?board=" + board + "&karte=" + k + "&teil=dialog");
        assertThat(d.select("#bd-dialog dialog")).hasSize(1);
        assertThat(d.select("#bd-spalten")).isEmpty();
        assertThat(d.select("#bd-formular").attr("action")).doesNotContain("teil=");
    }

    @Test
    void karteDieEsNichtGibtOderFremdIst() {
        for (String id : List.of("" + fremdKarte, "999999", "abc")) {
            assertThat(seite("/board.html?karte=" + id).select("dialog").text()).as(id).contains("Karte nicht gefunden");
        }
        for (String id : List.of("" + fremdSpalte, "999999", "abc")) {
            assertThat(seite("/board.html?board=" + board + "&neu=" + id).select("dialog").text()).contains("Diese Spalte nimmt keine neuen Karten an.");
        }
    }

    @Test
    void neueKarteMitThemaDerLaneUndNurEinmal() {
        long a = karte(todo, "A", "x");
        deck.setTag(a, "obst", "TEST");
        long tag = jdbc.queryForObject("select id from board_tag", Long.class);
        String adresse = "/board.html?board=" + board + "&neu=" + todo + "&lane=" + tag;
        Document d = seite(adresse);
        assertThat(d.select("#bd-text").hasAttr("hidden")).isFalse();
        Object[] felder = {"titel", " Neue ", "text", "Inhalt", "faellig", "5.1.2027", "kennung", d.select("#bd-formular input[name=kennung]").attr("value")};

        assertThat(tue("speichern", adresse, felder)).containsEntry("weiter", "/board.html?board=" + board).doesNotContainKey("fehler");
        tue("speichern", adresse, felder);

        assertThat(jdbc.queryForObject("select count(*) from board_card where board_id = ? and title like 'Neue%'", Integer.class, board)).isOne();
        long neu = jdbc.queryForObject("select id from board_card where title like 'Neue%'", Long.class);
        assertThat((Long) deck.card(neu, "TEST").thema.id).isEqualTo(tag);
        assertThat(seite("/board.html?karte=" + neu).select("#bd-faellig").attr("value")).isEqualTo("05.01.2027");
    }

    @Test
    void ablehnungBeimAnlegenBehaeltGetipptes() {
        String adresse = "/board.html?board=" + board + "&neu=" + todo;
        Document d = setze("board", tue("speichern", adresse, "titel", " ", "text", "lange getippt", "faellig", "31.02.2027", "kennung", "k1"));
        assertThat(d.select(".pt-feldfehler").text()).isNotBlank();
        assertThat(d.select("#bd-text").text()).isEqualTo("lange getippt");
        assertThat(d.select("#bd-faellig").attr("value")).isEqualTo("31.02.2027");
        assertThat(tue("speichern", "/board.html?board=" + board + "&neu=" + fremdSpalte, "titel", "X", "kennung", "k2").toString())
                .contains("Diese Spalte nimmt keine neuen Karten an.");
        assertThat(tue("speichern", adresse + "&lane=quatsch", "titel", "X", "kennung", "k3").toString()).contains(GIBT_ES_NICHT);
        assertThat(jdbc.queryForObject("select count(*) from board_card", Integer.class)).isOne();
    }

    @Test
    void textBleibtZeichenFuerZeichenGleich() {
        String text = "\n\nZeile <b> & \"ä\"  \n\tTab\n";
        long k = karte(todo, "A", text);
        String adresse = "/board.html?board=" + board + "&karte=" + k;
        Document d = seite(adresse);
        String imFeld = d.selectFirst("#bd-text").wholeText();
        assertThat(imFeld).as("ein Umbruch mehr, den der Browser verschluckt").isIn(text, "\n" + text);
        assertThat(d.selectFirst("#bd-text").outerHtml()).contains(">\n\n\nZeile");
        tue("speichern", adresse, "titel", "A", "text", text.replace("\n", "\r\n"), "basis", d.select("input[name=basis]").attr("value"), "faellig", "");
        assertThat(jdbc.queryForObject("select description from board_card where id = " + k, String.class)).isEqualTo(text);

        // unverändert schickt der Browser den Text nicht mit, leer geschrieben schon
        assertThat(d.select("#bd-text").attr("data-bd-gleich")).isEqualTo("true");
        String basis = d.select("input[name=basis]").attr("value");
        deck.appendDescription(k, "## Agent", "TEST");
        assertThat(setze("board", tue("bearbeiten", adresse, "titel", "A", "basis", basis)).select("#bd-text").text()).contains("Zeile", "## Agent");
        assertThat(setze("board", tue("bearbeiten", adresse, "titel", "A", "text", "neu", "basis", basis)).select("#bd-text").attr("data-bd-gleich")).isNotEqualTo("true");
        assertThat(tue("speichern", adresse, "titel", "B", "basis", basis, "faellig", "")).containsOnlyKeys("weiter");
        assertThat(jdbc.queryForObject("select title || description from board_card where id = " + k, String.class)).startsWith("B" + text).endsWith("## Agent");
        basis = seite(adresse).select("input[name=basis]").attr("value");
        tue("speichern", adresse, "titel", "B", "text", "", "basis", basis, "faellig", "");
        assertThat(jdbc.queryForObject("select description from board_card where id = " + k, String.class)).isEmpty();
    }

    @Test
    void speichernUebernimmtAnhaengeUndMeldetKonflikte() {
        long k = karte(todo, "A", "Anfang\r\nZeile");
        String adresse = "/board.html?board=" + board + "&karte=" + k;
        String basis = seite(adresse).select("input[name=basis]").attr("value");
        deck.appendDescription(k, "## Agent\nneu", "TEST");

        Map<String, Object> r = tue("speichern", adresse, "titel", "B", "text", "Anfang\r\nZeile geändert", "basis", basis, "faellig", "");
        assertThat(r).containsEntry("meldung", "Inzwischen angehängte Abschnitte wurden übernommen.");
        assertThat(deck.card(k, "TEST").description).startsWith("Anfang\nZeile geändert\n").contains("## Agent\nneu");
        assertThat(deck.card(k, "TEST").title).isEqualTo("B");

        Document d = setze("board", tue("speichern", adresse, "titel", "C", "text", "Ganz anderes", "basis", basis, "faellig", ""));
        assertThat(d.select(".pt-feldfehler").text()).startsWith("Die Beschreibung wurde inzwischen anderswo geändert.");
        assertThat(d.select("#bd-text").text()).isEqualTo("Ganz anderes");
        assertThat(d.select("input[name=basis]").attr("value")).as("sonst überschriebe das zweite Speichern").isEqualTo(basis);
        assertThat(deck.card(k, "TEST").title).isEqualTo("B");
    }

    @Test
    void knoepfeImDialogBehaltenGetipptesUndZeigenDenNeustenStand() {
        long k = karte(todo, "A", "alt");
        long label = deck.createLabel(board, "rot", "FF0000", "TEST").id;
        String adresse = "/board.html?board=" + board + "&karte=" + k;
        String basis = seite(adresse).select("input[name=basis]").attr("value");

        Document d = setze("board", tue("label", adresse, "labelId", label, "an", "true", "titel", "getippt", "text", "**neu**", "basis", basis,
                "faellig", "1.2.2027", "kommentar", "halb"));
        assertThat(d.select("#bd-spalten")).isEmpty();
        assertThat(d.select("#bd-label-" + label).attr("aria-pressed")).isEqualTo("true");
        assertThat(d.select("#bd-titel").attr("value")).isEqualTo("getippt");
        assertThat(d.select("#bd-text").text()).isEqualTo("**neu**");
        assertThat(d.select(".bd-vorschau").attr("data-bd-html")).contains("<strong>neu</strong>");
        assertThat(d.select("#bd-kommentar").text()).isEqualTo("halb");
        assertThat(deck.card(k, "TEST").title).as("erst Speichern speichert").startsWith("A");
        tue("label", adresse, "labelId", label, "an", "false");
        assertThat(deck.card(k, "TEST").labels).isEmpty();

        deck.appendDescription(k, "Nachtrag", "TEST");
        Document frisch = setze("board", tue("bearbeiten", adresse, "text", "alt", "basis", basis));
        assertThat(frisch.select("#bd-text").text()).contains("Nachtrag");
        assertThat(frisch.select("#bd-text").hasAttr("hidden")).isFalse();
    }

    @Test
    void tagsThemaUndKommentar() {
        long k = karte(todo, "A", "x");
        String adresse = "/board.html?board=" + board + "&karte=" + k;
        Document d = setze("board", tue("tagNeu", adresse, "neuesTag", " obst "));
        assertThat(d.select("#bd-neues-tag").attr("value")).isEmpty();
        long tag = jdbc.queryForObject("select id from board_tag where title = 'obst'", Long.class);
        tue("thema", adresse, "themaId", tag);
        assertThat((Long) deck.card(k, "TEST").thema.id).isEqualTo(tag);
        assertThat(setze("board", tue("thema", adresse, "themaId", "abc")).select(".pt-feldfehler").text()).isEqualTo(GIBT_ES_NICHT);
        assertThat((Long) deck.card(k, "TEST").thema.id).as("unbrauchbar heisst nicht «ohne»").isEqualTo(tag);
        tue("thema", adresse, "themaId", "");
        assertThat(deck.card(k, "TEST").thema).isNull();
        tue("tag", adresse, "tagId", tag, "an", "false");
        assertThat(deck.card(k, "TEST").tags).isEmpty();

        String kennung = d.select("input[name=kennung]").attr("value");
        tue("kommentar", adresse, "kommentar", "Hallo", "kennung", kennung);
        Document nach = setze("board", tue("kommentar", adresse, "kommentar", "Hallo", "kennung", kennung));
        assertThat(nach.select(".bd-kommentar p").eachText()).containsExactly("Hallo");
        assertThat(nach.select("#bd-kommentar").text()).isEmpty();
        assertThat(setze("board", tue("kommentar", adresse, "kommentar", " ", "kennung", "z")).select(".pt-feldfehler").text()).isEqualTo("Bitte einen Text eingeben.");
    }

    @Test
    void loeschenNurDieEigeneKarte() {
        long k = karte(todo, "A", "x");
        assertThat(tue("karteLoeschen", "/board.html?board=" + board + "&s=x&karte=" + k)).containsEntry("weiter", "/board.html?board=" + board + "&s=x");
        assertThat(tue("karteLoeschen", "/board.html?karte=" + k)).containsEntry("fehler", GIBT_ES_NICHT);
        assertThat(tue("karteLoeschen", "/board.html?karte=" + fremdKarte)).containsEntry("fehler", GIBT_ES_NICHT);
        assertThat(jdbc.queryForList("select id from board_card", Long.class)).containsExactly(fremdKarte);
    }

    // ---- Verschieben ----

    @Test
    void ziehenReihtEinUndGibtDasThemaDerLane() {
        long a = karte(todo, "A", "x");
        long b = karte(arbeit, "B", "x");
        long c = karte(arbeit, "C", "x");
        deck.setTag(b, "obst", "TEST");
        long tag = jdbc.queryForObject("select id from board_tag", Long.class);

        assertThat(tue("verschieben", "/board.html?s=x", "karteId", a, "ziel", arbeit, "vor", c, "laneId", tag)).containsEntry("weiter", "/board.html?s=x")
                .doesNotContainKey("fehler");
        tue("laneModus", "/board.html", "boardId", board, "modus", "AUS", "erste", "0");
        assertThat(spalten(seite("/board.html"))).containsEntry("inprogress", List.of("B", "A", "C"));
        assertThat((Long) deck.card(a, "TEST").thema.id).isEqualTo(tag);

        tue("verschieben", "/board.html", "karteId", a, "ziel", arbeit, "vor", "", "laneId", "");
        assertThat(spalten(seite("/board.html"))).containsEntry("inprogress", List.of("B", "C", "A"));
        assertThat((Long) deck.card(a, "TEST").thema.id).as("ohne Lanes bleibt das Thema").isEqualTo(tag);
        tue("verschieben", "/board.html", "karteId", a, "ziel", arbeit, "vor", "", "laneId", "0");
        assertThat(deck.card(a, "TEST").thema).isNull();
    }

    @Test
    void falscheAngabenVerschiebenNichts() {
        long a = karte(todo, "A", "x");
        karte(todo, "B", "x");
        Object[][] zuege = {{fremdKarte, todo, "", ""}, {a, fremdSpalte, "", ""}, {a, "abc", "", ""}, {"", arbeit, "", ""}, {a, arbeit, "abc", ""},
                {a, arbeit, "", "abc"}, {a, arbeit, "", 999999}};
        for (Object[] z : zuege) {
            assertThat(tue("verschieben", "/board.html", "karteId", z[0], "ziel", z[1], "vor", z[2], "laneId", z[3])).as(Arrays.toString(z)).containsKey("fehler");
        }
        assertThat(spalten(seite("/board.html"))).containsEntry("todo", List.of("A", "B")).containsEntry("inprogress", List.of());
    }

    @Test
    void knoepfeFuerTastaturUndTelefon() {
        long a = karte(todo, "A", "x");
        karte(todo, "B", "x");
        karte(todo, "C", "x");
        String adresse = "/board.html?board=" + board + "&karte=" + a;
        assertThat(setze("board", tue("schritt", adresse, "richtung", "1")).select("[role=status]").text()).contains("Platz 2 von 3");
        tue("schritt", adresse, "richtung", "1");
        tue("schritt", adresse, "richtung", "1");
        assertThat(spalten(seite("/board.html"))).containsEntry("todo", List.of("B", "C", "A"));
        tue("schritt", adresse, "richtung", "-1");
        assertThat(spalten(seite("/board.html"))).containsEntry("todo", List.of("B", "A", "C"));
        assertThat(java("schieben", "karte", a, "richtung", "9")).asString().contains("fehler");

        assertThat(setze("board", tue("nachSpalte", adresse, "ziel", done)).select("dialog")).isNotEmpty();
        assertThat(spalten(seite("/board.html"))).containsEntry("done", List.of("A"));
    }

    @Test
    void prozessSperrtUndNurRootMachtEineAusnahme() {
        long a = karte(todo, "A", "x");
        als("ROLE_USER", "ROLE_ROOT");
        prozesse.prozessAnlegen(board, "Regeln", List.of(new BoardProzessService.RegelNeu("inprogress", "ABSCHNITT", "Auftrag")), true, "TEST");
        als("ROLE_USER");
        Document d = setze("board", tue("verschieben", "/board.html", "karteId", a, "ziel", arbeit, "vor", "", "laneId", ""));
        assertThat(d.select("dialog").text()).contains("Wechsel gesperrt", "→ inprogress.", "Auftrag");
        assertThat(d.select("#bd-grund")).isEmpty();
        assertThatThrownBy(() -> tue("ausnahme", "/board.html", "karteId", a, "ziel", arbeit, "vor", "", "laneId", "", "grund", "eilt"))
                .isInstanceOf(SecurityException.class);
        assertThat(spalten(seite("/board.html"))).containsEntry("todo", List.of("A"));

        als("ROLE_USER", "ROLE_ROOT");
        String adresse = "/board.html?board=" + board + "&karte=" + a;
        Document imDialog = setze("board", tue("nachSpalte", adresse, "ziel", arbeit, "titel", "getippt"));
        assertThat(imDialog.select("#bd-titel").attr("value")).isEqualTo("getippt");
        assertThat(imDialog.select("#bd-grund")).hasSize(1);
        Document ohneGrund = setze("board", tue("ausnahme", "/board.html", "karteId", a, "ziel", arbeit, "vor", "", "laneId", "", "grund", " ",
                "sperrSpalte", "inprogress", "sperrGruende", "eins\nzwei"));
        assertThat(ohneGrund.select("dialog .pt-feldfehler").text()).isEqualTo("Bitte eine Begründung angeben.");
        assertThat(ohneGrund.select(".bd-sperre li").eachText()).containsExactly("eins", "zwei");
        assertThat(tue("ausnahme", "/board.html", "karteId", a, "ziel", arbeit, "vor", "", "laneId", "", "grund", "eilt")).containsKey("weiter");
        assertThat(spalten(seite("/board.html"))).containsEntry("inprogress", List.of("A"));
        assertThat(deck.comments(a, "TEST")).anySatisfy(c -> assertThat(c.message).contains("Begründung: eilt"));
    }

    // ---- Rückfragen ----

    @Test
    void entscheideStehenAufDerSeiteUndImKartendialog() {
        long a = karte(todo, "A", "x");
        long b = karte(todo, "B", "x");
        fragen.frageStellen(a, "Rot oder blau?", List.of("rot", "blau"), 2, "agent-1", "TEST");
        fragen.frageStellen(b, "Zwei?", List.of("ja", "nein"), 1, "agent-1", "TEST");
        fragen.frageStellen(fremdKarte, "Geheimplan?", List.of("ja", "nein"), 1, "agent-2", "ANDERS");

        Document d = setze("entscheide", rufe("entscheide", "anzeigen", "/entscheide.html?karte=" + b));
        assertThat(d.select(".bd-entscheid h2").eachText()).hasSize(2).first().asString().startsWith("B");
        Element zuA = d.select(".bd-entscheid").get(1);
        assertThat(zuA.select("input[name=option][checked]").attr("value")).isEqualTo("2");
        String zeit = zuA.select("input[name=zeit]").attr("value");

        Map<String, Object> falsch = rufe("entscheide", "entscheiden", "/entscheide.html", "karteId", a, "zeit", "01.01.2020 00:00", "option", "1", "detail", "mein Detail");
        assertThat(setze("entscheide", falsch).text()).contains("Diese Rückfrage ist nicht mehr offen.", "mein Detail");
        for (String option : List.of("", "0", "-1", "abc")) {
            assertThat(rufe("entscheide", "entscheiden", "/entscheide.html", "karteId", a, "zeit", zeit, "option", option).toString()).contains("Bitte eine Option wählen.");
        }
        assertThat(rufe("entscheide", "entscheiden", "/entscheide.html", "karteId", a, "zeit", zeit, "option", "1", "detail", "hell"))
                .containsEntry("meldung", "Entscheid gesendet");
        assertThat(deck.card(a, "TEST").description).contains("hell");
        assertThat(rufe("entscheide", "entscheiden", "/entscheide.html", "karteId", a, "zeit", zeit, "option", "2").toString()).as("zweiter Klick")
                .contains("Diese Rückfrage ist nicht mehr offen.");

        String adresse = "/board.html?karte=" + b;
        String zeitB = seite(adresse).select(".bd-entscheid input[name=zeit]").attr("value");
        Document nach = setze("board", tue("entscheiden", adresse, "zeit", zeitB, "option", "2"));
        assertThat(nach.select(".bd-entscheid")).isEmpty();
        assertThat(setze("entscheide", rufe("entscheide", "anzeigen", "")).text()).contains("Keine offenen Entscheide.");
        assertThat(rufe("entscheide", "entscheiden", "/entscheide.html", "karteId", fremdKarte, "zeit", zeit, "option", "1").toString()).contains(GIBT_ES_NICHT);
    }

    @Test
    void briefingsNurDesEigenenMandats() {
        assertThat(setze("briefings", rufe("briefings", "anzeigen", "")).text()).contains("Noch kein Briefing abgelegt.");
        landkarte.briefingAblegen(board, "Montag", "**wichtig** <script>x</script>", 3, 2, 1, "TEST");
        landkarte.briefingAblegen(fremdBoard, "Geheimplan", "x", 1, 1, 1, "ANDERS");
        Document d = setze("briefings", rufe("briefings", "anzeigen", ""));
        assertThat(d.select(".bd-briefing h2").eachText()).containsExactly("Montag");
        assertThat(d.select("[data-bd-html]").attr("data-bd-html")).contains("<strong>wichtig</strong>").doesNotContain("<script");
        assertThat(d.select(".bd-briefing strong").eachText()).containsExactly("3", "2", "1");
    }

    // ---- Live-Anzeige ----

    @Test
    void liveZeigtNurNeuesUndHebtVerdeckendeFilterAuf() {
        long a = karte(todo, "A", "x");
        Document d = seite("/board.html?live=ja&s=gibtesnicht");
        Element takt = d.selectFirst(".bd-takt");
        assertThat(takt.attr("hx-get")).contains("teil=live", "seit=0");
        Document ruhig = seite(takt.attr("hx-get"));
        assertThat(ruhig.selectFirst(".bd-takt").hasAttr("data-laden")).isFalse();

        live.zeigen(board, null, null, a, true, null, "TEST");
        Element neu = seite(takt.attr("hx-get")).selectFirst("#bd-live .bd-takt");
        assertThat(neu.attr("data-karte")).isEqualTo("" + a);
        assertThat(neu.attr("data-oeffnen")).isEqualTo("true");
        assertThat(neu.attr("data-laden")).contains("karte=" + a, "live=ja").doesNotContain("s=", "teil=");
        assertThat(seite(neu.attr("hx-get")).selectFirst(".bd-takt").hasAttr("data-laden")).as("jede Meldung nur einmal").isFalse();
        assertThat(seite(neu.attr("data-laden")).selectFirst(".bd-takt").attr("hx-get")).isEqualTo(neu.attr("hx-get").replaceFirst("&s=[^&]*", ""));
        assertThat(seite("/board.html").select(".bd-takt")).isEmpty();
        assertThat(java("live", "board", fremdBoard)).isNull();
    }

    // ---- Nachbarn: Projektplanung und Verbindungen ----

    @Test
    void projektZeigtPaareUndPlantNurDieGezeigteKarteEin() {
        long a = karte(todo, "A", "x");
        assertThat(seite("/board.html?karte=" + a).select("#bd-projekt, #bd-einplanen")).as("weder Paare noch Projekte").isEmpty();
        ProjektInfo umbau = new ProjektInfo(7, "Umbau", null);
        when(paare.projekte()).thenReturn(List.of(umbau));
        when(paare.zu("board", "" + a)).thenReturn(List.of(new VorgangPaare.Paar(5, "Dach", "Umbau", "projekt.html?vorgang=5")));
        Document d = seite("/board.html?karte=" + a);
        assertThat(d.select("#bd-dialog a[href='projekt.html?vorgang=5']").text()).isEqualTo("Umbau: Dach");
        assertThat(d.select("#bd-projekt option").eachText()).contains("Umbau");

        for (String falsch : List.of("", "abc")) {
            assertThat(setze("board", tue("einplanen", "/board.html?karte=" + a, "projektId", falsch)).select(".pt-feldfehler").text()).isNotEmpty();
        }
        tue("einplanen", "/board.html?karte=" + fremdKarte, "projektId", "7");
        verify(paare, never()).einplanen(anyLong(), any(), any());
        assertThat(setze("board", tue("einplanen", "/board.html?karte=" + a, "projektId", "7")).select("[role=status]").text()).contains("Eingeplant");
        verify(paare).einplanen(7L, "board", "" + a);

        doThrow(new SecurityException("Kein Zugriff auf das Projekt")).when(paare).einplanen(anyLong(), any(), any());
        assertThat(java("einplanen", "karte", a, "projekt", "7").toString()).contains("fehler", "Kein Zugriff auf das Projekt");
    }

    @Test
    void verbindungenHabenEinenKnopf() {
        assertThat(seite("/board.html").select("#bd-kopf a[href=/app/verbindungen.html]")).hasSize(1);
    }

    // ---- Einrichten ----

    @Test
    void einrichtenNurFuerAdministratoren() {
        assertThat(seite("/board.html?einrichten=ja").select("dialog")).isEmpty();
        assertThat(seite("/board.html").select("input[value=boardLoeschen]")).isEmpty();
        assertThat(seite("/board.html").text()).doesNotContain("Board einrichten");
        for (String f : List.of("spalteAnlegen", "prozessAnlegen")) {
            assertThatThrownBy(() -> java(f, "board", board, "titel", "X", "kennung", f)).as(f).isInstanceOf(SecurityException.class);
        }
        assertThatThrownBy(() -> java("spaltenSpeichern", "board", board, "spalten", List.of())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> java("spalteLoeschen", "board", board, "spalte", done)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> java("alsVorgabe", "board", board)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> java("boardLoeschen", "board", board)).isInstanceOf(SecurityException.class);
    }

    @Test
    void spaltenUndProzesseEinrichten() {
        als("ROLE_USER", "ROLE_ADMIN");
        String adresse = "/board.html?board=" + board + "&einrichten=ja";
        Document d = seite(adresse);
        assertThat(d.select("dialog .bd-zeile input[name^=titel-]").eachAttr("value")).containsExactly("todo", "inprogress", "done");

        Document nach = setze("board", tue("spaltenSpeichern", adresse, "titel-" + todo, "offen", "wip-" + todo, "4", "titel-" + arbeit, "läuft", "wip-" + arbeit, ""));
        assertThat(nach.select("[role=status]").text()).contains("Gespeichert");
        Document nichts = setze("board", tue("spaltenSpeichern", adresse, "titel-" + todo, "halb", "wip-" + todo, "4", "titel-" + arbeit, "läuft", "wip-" + arbeit, "viel"));
        assertThat(nichts.select(".pt-feldfehler").text()).isEqualTo("WIP-Limit: eine ganze Zahl oder leer.");
        assertThat(nichts.select("input[name=titel-" + todo + "]").attr("value")).as("Getipptes bleibt").isEqualTo("halb");
        assertThat(jdbc.queryForObject("select title from board_stack where id = ?", String.class, todo)).as("alle oder keine").isEqualTo("offen");

        tue("spalteAnlegen", adresse, "neueSpalte", "Prüfen", "kennung", "k1");
        tue("spalteAnlegen", adresse, "neueSpalte", "Prüfen", "kennung", "k1");
        long neu = jdbc.queryForObject("select id from board_stack where title = 'Prüfen'", Long.class);
        tue("spalteSchieben", adresse, "spalte", neu, "richtung", "-1");
        assertThat(seite(adresse).select("dialog input[name^=titel-]").eachAttr("value")).containsExactly("offen", "läuft", "Prüfen", "done");
        tue("spalteLoeschen", adresse, "spalte", neu);
        tue("spalteLoeschen", adresse, "spalte", fremdSpalte);
        assertThat(jdbc.queryForList("select id from board_stack", Long.class)).contains(fremdSpalte).doesNotContain(neu);

        tue("prozessAnlegen", adresse, "neuerProzess", "Ablauf", "kennung", "k2");
        long prozess = jdbc.queryForObject("select id from board_prozess", Long.class);
        assertThat(setze("board", tue("regelAnlegen", adresse, "regelProzess", prozess, "regelSpalte", "", "regelKriterium", "ABSCHNITT", "regelWert", "Beleg",
                "kennung", "k3")).select(".pt-feldfehler").text()).isEqualTo("Prozess, Spalte und Kriterium wählen.");
        Document mitRegel = setze("board", tue("regelAnlegen", adresse, "regelProzess", prozess, "regelSpalte", done, "regelKriterium", "ABSCHNITT",
                "regelWert", "Beleg", "kennung", "k4"));
        assertThat(mitRegel.select(".bd-prozess").text()).contains("Ablauf", "ausgeschaltet", "→ done:", "Beleg");
        tue("prozessSchalten", adresse, "prozess", prozess, "an", "true");
        assertThat(seite(adresse).select(".bd-prozess").text()).contains("eingeschaltet");
        tue("regelLoeschen", adresse, "regel", jdbc.queryForObject("select id from board_prozess_regel", Long.class));
        tue("prozessLoeschen", adresse, "prozess", prozess);
        assertThat(jdbc.queryForObject("select count(*) from board_prozess", Integer.class)).isZero();
        assertThat(setze("board", tue("alsVorgabe", adresse)).select("[role=status]").text()).contains("Neue Boards dieses Mandats");
        assertThat(tue("boardLoeschen", "/board.html", "boardId", fremdBoard)).containsEntry("fehler", GIBT_ES_NICHT);
        assertThat(tue("boardLoeschen", "/board.html", "boardId", board)).containsEntry("weiter", "/board.html").doesNotContainKey("fehler");
        assertThat(jdbc.queryForList("select id from board", Long.class)).containsExactly(fremdBoard);
    }

    // ---- Schutz ----

    /** Jede Funktion, die eine Karte bekommt, lässt die Finger von fremden, fehlenden und unbrauchbaren. */
    @Test
    void fremdeUndUnbrauchbareIdsWirkenNirgends() {
        als("ROLE_USER", "ROLE_ADMIN", "ROLE_ROOT");
        long fremdLabel = deck.createLabel(fremdBoard, "rot", "FF0000", "ANDERS").id;
        deck.setTag(fremdKarte, "obst", "ANDERS");
        long fremdTag = jdbc.queryForObject("select id from board_tag", Long.class);
        long fremdProzess = prozesse.prozessAnlegen(fremdBoard, "Fremd", List.of(new BoardProzessService.RegelNeu("todo", "BEARBEITER", null)), false, "ANDERS").id();
        long fremdRegel = jdbc.queryForObject("select id from board_prozess_regel", Long.class);
        String vorher = jdbc.queryForList("select * from board_card order by id").toString() + jdbc.queryForList("select * from board order by id")
                + jdbc.queryForList("select * from board_stack order by id") + jdbc.queryForList("select * from board_comment");
        Map<String, Object> fremd = new HashMap<>(Map.of("karte", fremdKarte, "board", fremdBoard, "spalte", fremdSpalte, "ziel", fremdSpalte,
                "label", fremdLabel, "tag", fremdTag, "prozess", fremdProzess, "regel", fremdRegel));
        wirktNirgends(fremd);
        for (Object id : Arrays.asList(999999L, "abc", "", null, "-1", "1 or 1=1")) {
            fremd.replaceAll((k, v) -> id);
            wirktNirgends(fremd);
        }
        assertThat(jdbc.queryForList("select * from board_card order by id").toString() + jdbc.queryForList("select * from board order by id")
                + jdbc.queryForList("select * from board_stack order by id") + jdbc.queryForList("select * from board_comment")).isEqualTo(vorher);
    }

    private void wirktNirgends(Map<String, Object> ids) {
        modul.funktionen().entrySet().stream().filter(f -> f.getValue().schreibt() && !Set.of("boardAnlegen", "erledigteAusblenden").contains(f.getKey())).forEach(f -> {
            Map<String, Object> w = new HashMap<>(Map.of("titel", "X", "text", "X", "an", "true", "richtung", "1", "grund", "X", "option", "1", "modus", "AUS",
                    "erste", "0", "kriterium", "ABSCHNITT", "wert", "X"));
            w.put("kennung", f.getKey());
            w.putAll(ids);
            Map<String, Object> spalte = new HashMap<>(Map.of("titel", "X", "wip", ""));
            spalte.put("id", ids.get("spalte"));
            w.put("spalten", List.of(spalte));
            assertThat(f.getValue().aufruf().rufe(w, List.of())).as("%s(%s)", f.getKey(), ids).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                    .containsKey("fehler");
        });
    }

    @Test
    void schreibendesLaeuftNieBeimAnzeigen() {
        assertThatThrownBy(() -> LAUFZEIT.rufe(n -> "exports.anzeigen = () => java.karteLoeschen({karte: 1});", "x", "anzeigen", Map.of(),
                new SkriptLaufzeit.Umgebung(List.of(), (n, w) -> null, texte(), z -> {
                }))).isInstanceOf(SkriptFehler.class);
    }

    // ---- Grosser Bestand ----

    /** Karte 3406: mehrere hundert Karten mit langen Texten. Die Grenze ist grosszügig, sie fängt nur einen Rückfall je Karte eine Abfrage. */
    @Test
    void grosserBestandLaedtFluessig() {
        String lang = "Beschreibung ".repeat(1500);
        jdbc.update("insert into board_card (id, board_id, stack_id, title, description, sort_index, archived, mandat) select 100000 + n, ?,"
                + " (array[?, ?, ?])[1 + n % 3], 'Karte ' || n, ?, n, false, 'TEST' from generate_series(1, 800) n", board, todo, arbeit, done, lang);
        long label = deck.createLabel(board, "rot", "FF0000", "TEST").id;
        jdbc.update("insert into board_card_labels (board_card_id, labels_id) select id, ? from board_card where board_id = ?", label, board);
        seite("/board.html"); // Aufwärmen

        long t = System.nanoTime();
        Document d = seite("/board.html");
        Duration dauer = Duration.ofNanos(System.nanoTime() - t);
        assertThat(d.select(".bd-karte")).hasSize(800);
        assertThat(d.select(".bd-label")).hasSize(800);
        assertThat(d.outerHtml()).as("die langen Texte bleiben im Server").doesNotContain("Beschreibung Beschreibung");
        assertThat(dauer).isLessThan(Duration.ofSeconds(8));
    }
}
