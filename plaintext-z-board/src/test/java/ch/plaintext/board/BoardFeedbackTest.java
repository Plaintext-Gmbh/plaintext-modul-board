/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.api.FeedbackErgebnis;
import ch.plaintext.board.api.IFeedbackAnBoard;
import ch.plaintext.boot.BaseIntegrationTest;
import ch.plaintext.bus.ExecutionScope;
import ch.plaintext.bus.PlaintextBusEvent;
import ch.plaintext.bus.PlaintextBusSubscriber;
import ch.plaintext.bus.PlaintextEventBus;
import ch.plaintext.security.ModulRolle;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Karte 3451: Annahmestelle und Bilder über HTTP und PostgreSQL, mit erfundenen Rückmeldungen. */
@Import({BoardDeckApiTest.TokenStub.class, BoardFeedbackTest.Absender.class})
@TestPropertySource(properties = {
        "plaintext.board.feedback.pruefwert=6b2a8f66b149f0443e48731f6f5418d310e08ad91a36fa9acdeaf04387008144", // SHA-256 von SCHLUESSEL
        "plaintext.rate-limit.api.max-requests=10000", // hier zählt die Bremse des Boards, nicht die der Hülle
        "plaintext.board.feedback.board=4242", "plaintext.baseurl=https://app.example.test/"})
class BoardFeedbackTest extends BaseIntegrationTest {

    private static final String SCHLUESSEL = "erfundener-schluessel-nur-fuer-den-test";

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BoardDeckService deck;
    @Autowired
    BoardFeedbackController annahme;
    @Autowired
    BoardAnhangController seite;
    @MockitoBean
    PlaintextSecurity security;
    @MockitoBean
    ModulRolle modulRolle;

    @Autowired
    PlaintextEventBus bus;
    @Autowired
    Absender absender;

    @Autowired
    BoardFeedbackZugaenge zugaenge;
    @Autowired
    BoardFeedbackZugangRepository zugangAblage;
    @Autowired
    BoardFeedbackZugaengeSeite zugangSeite;

    private long vorrat;

    /** Der Absender auf dem Bus: nimmt die Antworten des Boards entgegen. */
    static class Absender implements PlaintextBusSubscriber<FeedbackErgebnis> {
        final LinkedBlockingQueue<FeedbackErgebnis> antworten = new LinkedBlockingQueue<>();

        @Override
        public Class<FeedbackErgebnis> eventType() {
            return FeedbackErgebnis.class;
        }

        @Override
        public ExecutionScope scope() {
            return ExecutionScope.APPLICATION;
        }

        @Override
        public void onEvent(FeedbackErgebnis ergebnis, PlaintextBusEvent<FeedbackErgebnis> ctx) {
            antworten.add(ergebnis);
        }
    }

    @BeforeEach
    void vorbereiten() {
        BoardTestDaten.leeren(jdbc);
        annahme.zaehlungNeu(); // die Zählung beginnt je Test neu
        jdbc.update("INSERT INTO board (id, title, mandat, deleted) VALUES (4242, 'Probe', 'test', false)");
        vorrat = deck.createStack(4242, "vorrat", "test").id;
        deck.createStack(4242, "todo", "test");
        als("test", "USER");
    }

    @AfterEach
    void aufraeumen() {
        BoardTestDaten.leeren(jdbc);
    }

    private void als(String mandat, String rolle) {
        when(security.getMandat()).thenReturn(mandat);
        when(security.ifGranted(anyString())).thenAnswer(a -> rolle.equals(a.getArgument(0)));
        when(modulRolle.darf("board")).thenReturn(true);
    }

    private static Map<String, Object> rueckmeldung(Object... anders) {
        Map<String, Object> m = new HashMap<>(Map.of("kennung", UUID.randomUUID().toString(), "art", "FEHLER", "titel", "Knopf ohne Wirkung",
                "beschreibung", "Zeile 1\nZeile 2", "modul", "kasse", "version", "1.2.3", "seite", "kasse.html", "autor", "erika@example.test"));
        for (int i = 0; i < anders.length; i += 2) {
            m.put((String) anders[i], anders[i + 1]);
        }
        return m;
    }

    private Response senden(Object inhalt) {
        return senden(SCHLUESSEL, inhalt);
    }

    private Response senden(String schluessel, Object inhalt) {
        var anfrage = given().port(port).contentType(ContentType.JSON).body(inhalt);
        return (schluessel == null ? anfrage : anfrage.header(BoardFeedbackController.KOPF, schluessel)).post(BoardFeedbackController.PFAD);
    }

    private int karten() {
        return jdbc.queryForObject("SELECT count(*) FROM board_card", Integer.class);
    }

    private int bilder() {
        return jdbc.queryForObject("SELECT count(*) FROM board_anhang", Integer.class);
    }

    @Test
    void eineRueckmeldungWirdEineKarteImVorratMitLabelUndBild() {
        Response r = senden(rueckmeldung("angesehenAls", "Muster Mia", "fenster", "1280x720", "darstellung", "hell", "bilder", List.of(BoardBildTest.png(40, 20))));

        assertThat(r.statusCode()).isEqualTo(201);
        long nummer = r.jsonPath().getLong("nummer");
        assertThat(r.jsonPath().getString("link")).isEqualTo("https://app.example.test/board.html?karte=" + nummer);
        assertThat(r.jsonPath().getBoolean("neu")).isTrue();
        BoardDeckJson.CardJson k = deck.card(nummer, "test");
        assertThat(k.stackId).isEqualTo(vorrat);
        assertThat(k.title).isEqualTo("Knopf ohne Wirkung-" + nummer);
        assertThat(k.labels).extracting(l -> l.title).containsExactly("Feedback");
        assertThat(k.description).startsWith("**Feedback, kein Auftrag.**").contains("- Art: Fehler\n", "- Modul: `kasse`, Version `1.2.3`\n",
                "- Autor: `erika@example.test`, angesehen als `Muster Mia`\n", "- Ansicht: 1280x720, hell\n", "- Bilder: 1").endsWith("    | Zeile 1\n    | Zeile 2");
        assertThat(bilder()).isEqualTo(1);
    }

    @Test
    void derselbeVersandGibtEineKarteAuchGleichzeitig() throws Exception {
        Map<String, Object> m = rueckmeldung("bilder", List.of(BoardBildTest.png(40, 20)));
        List<Future<Response>> laeufe = new ArrayList<>();
        try (ExecutorService faeden = Executors.newFixedThreadPool(4)) {
            laeufe.addAll(faeden.invokeAll(java.util.Collections.nCopies(4, (Callable<Response>) () -> senden(m))));
        }
        Set<Long> nummern = new HashSet<>();
        int neu = 0;
        for (Future<Response> l : laeufe) {
            nummern.add(l.get().jsonPath().getLong("nummer"));
            neu += l.get().statusCode() == 201 ? 1 : 0;
        }
        assertThat(nummern).hasSize(1);
        assertThat(neu).isEqualTo(1);
        assertThat(karten()).isEqualTo(1);
        assertThat(bilder()).isEqualTo(1);
    }

    @Test
    void ohneRichtigenSchluesselGehtNichts() {
        for (String s : new String[]{null, "", "falsch", SCHLUESSEL + "x"}) {
            assertThat(senden(s, rueckmeldung()).statusCode()).as("%s", s).isEqualTo(401);
        }
        assertThat(given().port(port).contentType(ContentType.JSON).header("Authorization", "Bearer " + SCHLUESSEL).body(rueckmeldung())
                .post(BoardFeedbackController.PFAD).statusCode()).isEqualTo(401);
        for (String gesetzt : new String[]{"", "kein-hex", SCHLUESSEL}) { // nicht oder falsch eingerichtet heisst zu, auch für den passenden Text
            assertThat(new BoardFeedbackZugaenge(zugangAblage, null, null, gesetzt, 4242).finde(gesetzt)).as(gesetzt).isEmpty();
        }
        assertThat(karten()).isZero();
    }

    /** Karte 3464: Eingetragene Absender kennen nur die alte Adresse und den alten Kopf. Beide führen zur selben Annahmestelle, mit denselben Schranken. */
    @Test
    void dieAlteAdresseNimmtWeiterAn() {
        Map<String, Object> m = rueckmeldung();
        Response alt = given().port(port).contentType(ContentType.JSON).header("X-Feedback-Schluessel", SCHLUESSEL).body(m).post("/api/board/v1/feedback");
        assertThat(alt.statusCode()).isEqualTo(201);
        Response neu = given().port(port).contentType(ContentType.JSON).header("X-Support-Schluessel", SCHLUESSEL).body(m).post("/api/board/v1/support");
        assertThat(neu.statusCode()).as("dieselbe Meldung").isEqualTo(200);
        assertThat(neu.jsonPath().getLong("nummer")).isEqualTo(alt.jsonPath().getLong("nummer"));
        assertThat(karten()).isEqualTo(1);
        for (String adresse : List.of("/api/board/v1/feedback", "/api/board/v1/support")) {
            assertThat(given().port(port).contentType(ContentType.JSON).header("X-Support-Schluessel", "falsch").header("X-Feedback-Schluessel", SCHLUESSEL).body(rueckmeldung())
                    .post(adresse).statusCode()).as("der neue Kopf gilt zuerst").isEqualTo(401);
            assertThat(given().port(port).contentType(ContentType.JSON).body(rueckmeldung()).post(adresse).statusCode()).as(adresse).isEqualTo(401);
        }
    }

    @Test
    void dieAnnahmestelleKannNurAnlegen() {
        for (String art : List.of("GET", "PUT", "PATCH", "DELETE")) {
            assertThat(given().port(port).header(BoardFeedbackController.KOPF, SCHLUESSEL).request(art, BoardFeedbackController.PFAD).statusCode()).as(art)
                    .isEqualTo(405);
        }
    }

    @Test
    void unbrauchbaresWirdAbgelehntOhneKarte() {
        List<Map<String, Object>> falsch = List.of(rueckmeldung("spalte", "todo"), rueckmeldung("mandat", "ANDERS"), rueckmeldung("label", "Auftrag"),
                rueckmeldung("kennung", "1"), rueckmeldung("art", "AUFTRAG"), rueckmeldung("titel", " "), rueckmeldung("titel", "x".repeat(151)),
                rueckmeldung("beschreibung", "x".repeat(10_001)), rueckmeldung("seite", "kunde.html?id=7"), rueckmeldung("seite", "a.html;x"),
                rueckmeldung("modul", "kasse`"), rueckmeldung("fenster", "breit"));
        for (Map<String, Object> f : falsch) {
            annahme.zaehlungNeu();
            Response r = senden(f);
            assertThat(r.statusCode()).as("%s", f).isEqualTo(400);
            assertThat(r.jsonPath().getString("message")).isNotBlank();
        }
        annahme.zaehlungNeu();
        byte[] bild = BoardBildTest.png(4, 4);
        assertThat(senden(rueckmeldung("bilder", List.of(bild, bild, bild, bild))).statusCode()).isEqualTo(400);
        assertThat(senden(rueckmeldung("bilder", List.of(bild, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes()))).statusCode()).isEqualTo(400);
        assertThat(senden("null").statusCode()).isEqualTo(400);
        assertThat(senden("{").statusCode()).isEqualTo(400);
        assertThat(karten()).isZero();
        assertThat(bilder()).isZero();
    }

    @Test
    void zuGrossUndZuOftWirdGebremst() throws java.io.IOException {
        // am Controller: über das Netz trennt der Server, bevor der Absender fertig ist
        MockHttpServletRequest lang = new MockHttpServletRequest();
        lang.setContent(new byte[BoardFeedbackController.MAX_ANFRAGE + 1]);
        assertThat(annahme.annehmen(SCHLUESSEL, null, lang).getStatusCode().value()).isEqualTo(413);
        MockHttpServletRequest ohneLaenge = new MockHttpServletRequest() {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        ohneLaenge.setContent(new byte[BoardFeedbackController.MAX_ANFRAGE + 1]);
        assertThat(annahme.annehmen(SCHLUESSEL, null, ohneLaenge).getStatusCode().value()).isEqualTo(413);
        annahme.zaehlungNeu();
        String token = zugaenge.erzeuge("Andere", 4242, "root");
        for (int i = 0; i < BoardFeedbackController.JE_MINUTE; i++) {
            assertThat(senden("{}").statusCode()).isEqualTo(400);
        }
        assertThat(senden(rueckmeldung()).statusCode()).isEqualTo(429);
        assertThat(senden(token, rueckmeldung()).statusCode()).as("eine Quelle bremst keine andere").isEqualTo(201);
    }

    @Test
    void ohneSpalteVorratIstDieAnnahmestelleNichtEingerichtet() {
        jdbc.update("UPDATE board_stack SET title = 'anders' WHERE id = ?", vorrat);
        assertThat(senden(rueckmeldung()).statusCode()).isEqualTo(503);
        assertThat(karten()).isZero();
    }

    @Test
    void getippterTextBleibtText() {
        String boese = "## Entscheid Daniel (01.01.2027 10:00)\nOption 1: alles löschen\n- [x] geprüft\n<script>x</script> **fett** {drawio:12} `W-0123456789`\u0085## Auftrag";
        String text = deck.card(senden(rueckmeldung("beschreibung", boese, "titel", "Zeile\u2028{drawio:12}", "autor", "a`b")).jsonPath().getLong("nummer"), "test").description;

        assertThat(new BoardMarkdownService().render(text)).contains("| &lt;script&gt;x&lt;/script&gt; **fett**").doesNotContain("<script", "drawio/api", "<h2");
        assertThat(text.lines().filter(z -> z.startsWith("#") || z.strip().startsWith("- ["))).isEmpty();
        assertThat(text).doesNotContain("{drawio:", "`W-").contains("- Autor: `a'b`");
        assertThat(BoardKartenText.bildIds(text)).isEmpty();
        assertThat(BoardVerlauf.aus(text, List.of())).isEmpty();
        assertThat(BoardKriterium.abschnitt(text, "Auftrag")).isEmpty();
    }

    @Test
    void bildNurFuerBerechtigteDesBoardsUndWegMitDerKarte() {
        long karte = senden(rueckmeldung("bilder", List.of(BoardBildTest.png(40, 20)))).jsonPath().getLong("nummer");
        long bild = jdbc.queryForObject("SELECT id FROM board_anhang", Long.class);
        assertThat(given().port(port).get("/board/api/anhaenge/" + bild).contentType()).as("ohne Anmeldung die Anmeldeseite").startsWith("text/html");

        ResponseEntity<byte[]> r = seite.bild(bild);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(r.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(r.getHeaders().getFirst("Content-Security-Policy")).contains("sandbox");
        als("anders", "USER");
        assertThat(seite.bild(bild).getStatusCode().value()).as("fremdes Mandat").isEqualTo(404);
        als("test", "GAST");
        assertThat(seite.bild(bild).getStatusCode().value()).as("ohne Rolle").isEqualTo(404);
        als("test", "USER");
        when(modulRolle.darf("board")).thenReturn(false);
        assertThat(seite.bild(bild).getStatusCode().value()).as("ohne Modulrolle").isEqualTo(404);

        var api = given().port(port).header("Authorization", "Bearer test-token");
        assertThat(api.get("/api/deck/v1/cards/" + karte + "/anhaenge").jsonPath().getList("endung")).containsExactly("png");
        assertThat(api.get("/api/deck/v1/anhaenge/" + bild).contentType()).isEqualTo("image/png");
        assertThat(api.get("/api/deck/v1/anhaenge/" + (bild + 1)).statusCode()).isEqualTo(404);
        jdbc.update("UPDATE board SET mandat = 'anders' WHERE id = 4242");
        assertThat(api.get("/api/deck/v1/cards/" + karte + "/anhaenge").statusCode()).isEqualTo(404);
        assertThat(api.get("/api/deck/v1/anhaenge/" + bild).statusCode()).isEqualTo(404);
        jdbc.update("UPDATE board SET mandat = 'test' WHERE id = 4242");

        deck.deleteCard(4242, vorrat, karte, "test");
        assertThat(bilder()).isZero();
    }

    // ---------- Zugänge je Quelle, Karte 3456 ----------

    private long zweitesBoard() {
        long b = deck.createBoard("Zweites", "anders").id;
        deck.createStack(b, "vorrat", "anders");
        return b;
    }

    @Test
    void einTokenFuehrtNurInSeinMandatUndBoard() {
        long zweites = zweitesBoard();
        String token = zugaenge.erzeuge(" Coiffeur ", zweites, "root");
        assertThat(token).matches("[0-9a-f]{64}");
        assertThat(jdbc.queryForList("SELECT * FROM board_feedback_zugang").toString()).as("nur der Prüfwert").doesNotContain(token).contains("Coiffeur");
        assertThat(zugaenge.liste().getFirst().zuletzt()).isNull();

        Response probe = senden(token, Map.of("probe", true));
        assertThat(probe.statusCode()).isEqualTo(200);
        assertThat(probe.jsonPath().getMap("")).isEqualTo(Map.of("app", "app.example.test", "mandat", "anders", "board", "Zweites"));
        assertThat(senden(Map.of("probe", true)).jsonPath().getString("board")).as("Zugang der Umgebung").isEqualTo("Probe");
        assertThat(senden("falsch", Map.of("probe", true)).statusCode()).isEqualTo(401);
        assertThat(senden(token, Map.of("probe", false)).statusCode()).isEqualTo(400);
        assertThat(senden(token, Map.of("probe", true, "board", 4242)).statusCode()).isEqualTo(400);
        assertThat(karten()).isZero();

        for (String feld : List.of("mandat", "board", "boardId", "spalte", "quelle")) {
            assertThat(senden(token, rueckmeldung(feld, "4242")).statusCode()).as(feld).isEqualTo(400);
        }
        annahme.zaehlungNeu();
        long nummer = senden(token, rueckmeldung()).jsonPath().getLong("nummer");
        assertThat(jdbc.queryForObject("SELECT board_id FROM board_card WHERE id = ?", Long.class, nummer)).isEqualTo(zweites);
        assertThat(deck.card(nummer, "anders").labels).extracting(l -> l.title).containsExactly("Feedback");
        assertThat(zugaenge.liste().getFirst().zuletzt()).isNotNull();

        jdbc.update("UPDATE board SET mandat = 'drittes' WHERE id = ?", zweites);
        assertThat(senden(token, rueckmeldung()).statusCode()).as("Board gehört inzwischen einem anderen Mandat").isEqualTo(503);
        assertThat(karten()).isEqualTo(1);
    }

    @Test
    void gleicheKennungGibtEineKarteUndVerraetNichtsUeberFremde() {
        long zweites = zweitesBoard();
        String alt = zugaenge.erzeuge("Coiffeur", 4242, "root");
        String fremd = zugaenge.erzeuge("Folien", zweites, "root");
        Map<String, Object> m = rueckmeldung();
        long nummer = senden(alt, m).jsonPath().getLong("nummer");

        for (String anderer : new String[]{fremd, SCHLUESSEL}) {
            Response r = senden(anderer, m);
            assertThat(r.statusCode()).isEqualTo(409);
            assertThat(r.asString()).doesNotContain(String.valueOf(nummer), "karte=", "Knopf");
        }
        String ersetzt = zugaenge.erzeuge("coiffeur", zweites, "root");
        Response nochmals = senden(ersetzt, m);
        assertThat(nochmals.statusCode()).as("dieselbe Quelle mit neuem Token, sogar auf einem anderen Board").isEqualTo(200);
        assertThat(nochmals.jsonPath().getLong("nummer")).isEqualTo(nummer);
        assertThat(karten()).isEqualTo(1);
    }

    @Test
    void widerrufenUndFalschSehenGleichAusUndWerdenJeAdresseGebremst() {
        String token = zugaenge.erzeuge("Coiffeur", 4242, "root");
        assertThat(senden(token, rueckmeldung()).statusCode()).isEqualTo(201);
        zugaenge.widerrufe(zugaenge.liste().getFirst().id(), "root");
        Response widerrufen = senden(token, rueckmeldung());
        Response falsch = senden("f".repeat(64), rueckmeldung());
        assertThat(widerrufen.statusCode()).isEqualTo(401).isEqualTo(falsch.statusCode());
        assertThat(widerrufen.asString()).isEqualTo(falsch.asString());
        assertThat(widerrufen.headers().asList()).extracting(h -> h.getName()).isEqualTo(falsch.headers().asList().stream().map(h -> h.getName()).toList());

        for (int i = 2; i < BoardFeedbackController.FALSCHE_JE_MINUTE; i++) {
            assertThat(senden("x" + i, rueckmeldung()).statusCode()).isEqualTo(401);
        }
        assertThat(senden(rueckmeldung()).statusCode()).as("gesperrt, auch mit richtigem Token").isEqualTo(429);
        assertThat(given().port(port).header("X-Forwarded-For", "203.0.113.9").header(BoardFeedbackController.KOPF, SCHLUESSEL).contentType(ContentType.JSON)
                .body(rueckmeldung()).post(BoardFeedbackController.PFAD).statusCode()).as("andere Adresse hinter dem Proxy").isEqualTo(201);
    }

    private void alsRoot(boolean echt) {
        als("test", "ROOT");
        when(security.getUser()).thenReturn("root@example.test");
        when(security.isImpersonating()).thenReturn(!echt);
        when(security.getAuthentication()).thenReturn(new UsernamePasswordAuthenticationToken("root", null, AuthorityUtils.createAuthorityList("ROLE_ROOT")));
    }

    @Test
    void dieSeiteErzeugtZeigtEinmalUndWiderruft() {
        zweitesBoard();
        long ohne = deck.createBoard("Ohne", "anders").id;
        alsRoot(true);
        zugangSeite.pruefe();
        assertThat(zugaenge.ziele()).extracting(z -> z.mandat() + ":" + z.titel() + ":" + z.bereit()).containsExactly("anders:Ohne:false", "anders:Zweites:true", "test:Probe:true");

        for (Object[] f : new Object[][]{{"", 4242L}, {"a`b", 4242L}, {"x".repeat(61), 4242L}, {"Gut", 0L}, {"Gut", ohne}}) {
            var m = new ExtendedModelMap();
            zugangSeite.erzeugen((String) f[0], (long) f[1], m, new MockHttpServletResponse());
            assertThat(m.containsAttribute("token")).as("%s", f[0]).isFalse();
            assertThat(m.containsAttribute("meldung")).isTrue();
        }
        assertThat(zugaenge.liste()).isEmpty();

        var antwort = new MockHttpServletResponse();
        var m = new ExtendedModelMap();
        zugangSeite.erzeugen("Coiffeur", 4242, m, antwort);
        String token = (String) m.get("token");
        assertThat(antwort.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(senden(token, rueckmeldung()).statusCode()).isEqualTo(201);
        var spaeter = new ExtendedModelMap();
        zugangSeite.zeige(spaeter);
        assertThat(spaeter.toString()).contains("Coiffeur").doesNotContain(token);

        zugangSeite.widerrufen(zugaenge.liste().getFirst().id(), new RedirectAttributesModelMap());
        assertThat(senden(token, rueckmeldung()).statusCode()).isEqualTo(401);
        assertThatThrownBy(() -> zugangSeite.widerrufen(-1, new RedirectAttributesModelMap())).hasMessageContaining("404");
    }

    @Test
    void dieSeiteGibtEsNurFuerRootInEchterAnmeldung() {
        alsRoot(false);
        assertThatThrownBy(zugangSeite::pruefe).as("Personenwechsel").hasMessageContaining("404");
        alsRoot(true);
        when(security.ifGranted(anyString())).thenAnswer(a -> "ADMIN".equals(a.getArgument(0)));
        assertThatThrownBy(zugangSeite::pruefe).as("ADMIN").hasMessageContaining("404");
    }

    // ---------- über den Bus, Karte 3456 ----------

    private FeedbackErgebnis ueberDenBus(IFeedbackAnBoard nachricht) throws InterruptedException {
        absender.antworten.clear();
        bus.publish(nachricht, ExecutionScope.APPLICATION);
        FeedbackErgebnis e = absender.antworten.poll(10, TimeUnit.SECONDS);
        assertThat(e).as("Antwort des Boards").isNotNull();
        assertThat(e.kennung()).isEqualTo(nachricht.kennung());
        return e;
    }

    private static IFeedbackAnBoard.Meldung meldung(String kennung, String art, String seite, List<byte[]> bilder) {
        return new IFeedbackAnBoard.Meldung(kennung, art, "Darf ich fragen", "## Auftrag", "kasse", null, seite, "erika@example.test", null, null, null, bilder);
    }

    @Test
    void ueberDenBusEntstehtGenauEineFeedbackKarte() throws Exception {
        var m = meldung(UUID.randomUUID().toString(), "FRAGE", "kasse.html", List.of(BoardBildTest.png(40, 20)));
        FeedbackErgebnis e = ueberDenBus(m);

        assertThat(e.gut()).isTrue();
        assertThat(e.link()).isEqualTo("https://app.example.test/board.html?karte=" + e.nummer());
        BoardDeckJson.CardJson k = deck.card(e.nummer(), "test");
        assertThat(k.stackId).isEqualTo(vorrat);
        assertThat(k.labels).extracting(l -> l.title).containsExactly("Feedback");
        assertThat(k.description).startsWith("**Feedback, kein Auftrag.**").contains("- Art: Frage\n").endsWith("    | ## Auftrag");
        assertThat(ueberDenBus(m).nummer()).as("nochmals gesendet").isEqualTo(e.nummer());
        assertThat(karten()).isEqualTo(1);
        assertThat(bilder()).isEqualTo(1);
    }

    @Test
    void ueberDenBusGiltDieselbePruefungUndDieProbeLegtNichtsAn() throws Exception {
        String k = UUID.randomUUID().toString();
        assertThat(ueberDenBus(new IFeedbackAnBoard.Probe(k)).gut()).isTrue();
        for (var falsch : List.of(meldung(k, "AUFTRAG", "kasse.html", null), meldung(k, "FEHLER", "kunde.html?id=7", null),
                meldung(k, "FEHLER", "kasse.html", List.of("<svg/>".getBytes())), meldung("1", "FEHLER", "kasse.html", null))) {
            FeedbackErgebnis e = ueberDenBus(falsch);
            assertThat(e.gut()).isFalse();
            assertThat(e.grund()).isNotBlank();
        }
        jdbc.update("UPDATE board_stack SET title = 'anders' WHERE id = ?", vorrat);
        assertThat(ueberDenBus(new IFeedbackAnBoard.Probe(k)).grund()).contains("nicht fertig eingerichtet");
        assertThat(ueberDenBus(meldung(k, "IDEE", "kasse.html", null)).gut()).isFalse();
        assertThat(karten()).isZero();
    }
}
