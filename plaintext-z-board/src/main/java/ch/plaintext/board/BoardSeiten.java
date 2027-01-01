/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardAnsichtService.Filter;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardProzessService.ProzessInfo;
import ch.plaintext.board.BoardProzessService.SpalteNeu;
import ch.plaintext.skripte.api.SkriptFunktion;
import ch.plaintext.skripte.api.SkriptModul;
import ch.plaintext.skripte.api.SkriptSeite;
import ch.plaintext.verbindung.Verbindungen;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Supplier;

import static ch.plaintext.skripte.api.SkriptFunktion.liest;
import static ch.plaintext.skripte.api.SkriptFunktion.schreibt;

/**
 * Karte 3406: «Kanban», «Entscheide» und «Briefings» als Skripte unter {@code META-INF/plaintext/skripte/board}. Hier stehen die Seiten
 * und die Funktionen, die die Skripte rufen dürfen. Was ein Skript mitgibt, ist eine Eingabe von aussen: jede Id wird auf Mandat und
 * Bestand geprüft, eine unbrauchbare trifft nichts und gilt nie als «alle» oder «neu». Eine erwartbare Ablehnung kommt als {fehler}.
 */
@Component
@RequiredArgsConstructor
public class BoardSeiten implements SkriptModul {

    static final List<String> ROLLEN = List.of("USER", "ADMIN", "ROOT");
    private static final List<String> BETRACHTER = List.of("/nosec/drawio/betrachter.js"); // fehlt drawio, bleibt alles benutzbar
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final int KENNUNGEN_MAX = 500;

    private final BoardAnsichtService ansichten;
    private final BoardSeitenService seiten;
    private final BoardDeckService deck;
    private final BoardAnhangService anhaenge;
    private final BoardFrageService fragen;
    private final BoardLandkarteService landkarte;
    private final BoardLiveService live;
    private final BoardMarkdownService markdown;
    private final BoardProzessService prozesse;
    private final BoardZugriff zugriff;
    private final PlaintextSecurity security;
    private final ObjectProvider<Verbindungen> verbindungen;
    private final ObjectProvider<BoardProjekt> projekt;

    /** Bereits ausgeführte Anlagen: Benutzer und Kennung des Formulars zum Ergebnis. */
    private final Map<String, Map<String, Object>> angelegt = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Map<String, Object>> aeltester) {
            return size() > KENNUNGEN_MAX;
        }
    };

    @Override
    public String modul() {
        return "board";
    }

    @Override
    public String menue() {
        return "Board";
    }

    @Override
    public String symbol() {
        return "pi pi-th-large";
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public List<SkriptSeite> seiten() {
        return List.of(new SkriptSeite("board.html", "board", "Kanban", "pi pi-th-large", 10, ROLLEN, BETRACHTER),
                new SkriptSeite("entscheide.html", "entscheide", "Entscheide", "pi pi-check-square", 11, ROLLEN, List.of()),
                new SkriptSeite("briefings.html", "briefings", "Briefings", "pi pi-book", 12, ROLLEN, List.of()));
    }

    @Override
    public Map<String, SkriptFunktion> funktionen() {
        Map<String, SkriptFunktion> f = new HashMap<>();
        lesende(f);
        kartenFunktionen(f);
        boardFunktionen(f);
        einrichtenFunktionen(f);
        return f;
    }

    // ---- Funktionen für die Skripte ----

    private void lesende(Map<String, SkriptFunktion> f) {
        f.put("board", liest("{board, suche, label, tag, gruppe, bild: true oder leer} -> das Board, ohne gültige Id das älteste des Mandats: "
                + "{id, titel, boards, labels, tags, gruppen, spalten [{id, titel, wip, gesamt}], karten [{id, titel, spalte, gruppe, labels: ids, "
                + "tags: ids, thema: id, faellig}], trefferInDone, ohneErledigte, lanes {modus, zu, offen}}. null, wenn es keines gibt.",
                (w, d) -> ansichten.ansicht(zahl(w.get("board")), new Filter(text(w, "suche"), text(w, "label"), text(w, "tag"), text(w, "gruppe"),
                        "true".equals(text(w, "bild"))), mandat())));
        f.put("darf", liest("{} -> {einrichten, verbindungen}: welche Knöpfe die Seite zeigt. Die Regel selbst prüft jede Funktion.",
                (w, d) -> Map.of("einrichten", prozesse.darfEinrichten(), "verbindungen", verbindungen.getIfAvailable() != null)));
        f.put("karte", liest("{karte} -> alles für den Kartendialog, null wenn es sie im Mandat nicht gibt.", (w, d) -> karte(zahl(w.get("karte")))));
        f.put("neueKarte", liest("{board, spalte} -> {spalte, titel der Spalte, kennung}, null wenn es die Spalte dort nicht gibt.",
                (w, d) -> neueKarte(zahl(w.get("board")), zahl(w.get("spalte")))));
        f.put("ansichtVon", liest("{text: Markdown} -> bereinigtes HTML.", (w, d) -> markdown.render(text(w, "text"))));
        f.put("unveraendert", liest("{text, basis: Stand beim Öffnen} -> ob der Text noch derselbe ist.",
                (w, d) -> BoardKartenText.stand(text(w, "text")).equals(text(w, "basis"))));
        f.put("live", liest("{board} -> was die KI zuletzt zeigte: {nr, spalte, gruppe, karte, oeffnen, element, lane, nurDas, vollbild, "
                + "abschnitt, scrollen} oder null.", (w, d) -> live(zahl(w.get("board")))));
        f.put("einrichten", liest("{board} -> {spalten, prozesse, kriterien, kennung}. null ohne das Recht oder ohne Board.",
                (w, d) -> einrichten(zahl(w.get("board")))));
        f.put("kennung", liest("{} -> einmalige Kennung für ein Formular, das etwas anlegt.", (w, d) -> UUID.randomUUID().toString()));
        f.put("fragen", liest("{} -> offene Rückfragen aller Boards: [{karte, titel, spalte, frage: null oder {agent, zeit, text, optionen, empfehlung}}].",
                (w, d) -> fragen.offeneFragenAlleBoards(mandat()).stream().map(this::offeneFrage).toList()));
        f.put("briefings", liest("{} -> Briefings aller Boards, neuste zuerst: [{titel, zeit, html, besprochen, verschoben, neu}].", (w, d) -> briefings()));
    }

    private void kartenFunktionen(Map<String, SkriptFunktion> f) {
        f.put("karteAnlegen", schreibt("{board, spalte, lane, titel, text, faellig, kennung} -> {id} oder {fehler}. Dieselbe Kennung legt nur einmal an.",
                (w, d) -> einmal(w, () -> Map.of("id", seiten.anlegen(id(w, "board"), id(w, "spalte"), text(w, "lane"), text(w, "titel"),
                        text(w, "text"), datum(w), mandat())))));
        f.put("karteSpeichern", schreibt("{karte, titel, text: ohne bleibt die Beschreibung, basis: Stand beim Öffnen, faellig: TT.MM.JJJJ oder leer} -> {ergaenzt} oder {fehler}.",
                (w, d) -> versuche(() -> {
                    Boolean ergaenzt = seiten.speichern(id(w, "karte"), text(w, "titel"), w.get("text") == null ? null : text(w, "text"), text(w, "basis"), datum(w), mandat());
                    return ergaenzt == null
                            ? fehler("Die Beschreibung wurde inzwischen anderswo geändert. Text kopieren, Karte neu öffnen und erneut einfügen.")
                            : Map.of("ergaenzt", ergaenzt);
                })));
        f.put("karteLoeschen", schreibt("{karte} -> {} oder {fehler}.", (w, d) -> tun(() -> {
            BoardCard k = kartePruefen(id(w, "karte"));
            deck.deleteCard(k.getBoard().getId(), k.getStack().getId(), k.getId(), mandat());
        })));
        f.put("einreihen", schreibt("{karte, ziel: Spalte, vor: Karte oder leer = ans Ende, lane: leer, 0 = ohne Thema oder Tag-Id} -> {}, {fehler} "
                + "oder {gesperrt: {spalte, gruende, darfAusnahme}}.", (w, d) -> versuche(() -> {
                    seiten.einreihen(id(w, "karte"), id(w, "ziel"), idOderLeer(w, "vor"), text(w, "lane"), mandat());
                    return Map.of();
                })));
        f.put("einreihenMitAusnahme", schreibt("Wie einreihen, dazu {grund}: Pflicht. Nur ROOT in echter Anmeldung.", (w, d) -> tun(() -> {
            if (text(w, "grund").isBlank()) {
                throw new IllegalArgumentException("Bitte eine Begründung angeben.");
            }
            seiten.einreihenMitAusnahme(id(w, "karte"), id(w, "ziel"), idOderLeer(w, "vor"), text(w, "lane"), text(w, "grund"), mandat());
        })));
        f.put("schieben", schreibt("{karte, richtung: -1 hoch oder 1 runter} -> {platz, von} in Spalte und Swimlane oder {fehler}.",
                (w, d) -> versuche(() -> {
                    long board = kartePruefen(id(w, "karte")).getBoard().getId();
                    BoardSeitenService.Platz p = seiten.schieben(id(w, "karte"), richtung(w), ansichten.jeThema(board), mandat());
                    return Map.of("platz", p.platz(), "von", p.von());
                })));
        f.put("labelSetzen", schreibt("{karte, label, an: true oder false} -> {} oder {fehler}.", (w, d) -> tun(() -> {
            BoardCard k = kartePruefen(id(w, "karte"));
            if (an(w)) {
                deck.assignLabel(k.getBoard().getId(), k.getStack().getId(), k.getId(), id(w, "label"), mandat());
            } else {
                deck.removeLabel(k.getBoard().getId(), k.getStack().getId(), k.getId(), id(w, "label"), mandat());
            }
        })));
        f.put("tagSetzen", schreibt("{karte, tag, an: true oder false} -> {} oder {fehler}.", (w, d) -> tun(() -> {
            BoardCard k = kartePruefen(id(w, "karte"));
            deck.tagUmschalten(k.getBoard().getId(), k.getId(), id(w, "tag"), an(w), mandat());
        })));
        f.put("tagAnlegen", schreibt("{karte, titel} -> legt das Tag bei Bedarf an und setzt es. {} oder {fehler}.", (w, d) -> tun(() -> {
            String titel = text(w, "titel").strip();
            if (titel.isEmpty() || titel.length() > 100) {
                throw new IllegalArgumentException("Der Titel fehlt oder ist zu lang.");
            }
            deck.setTag(id(w, "karte"), titel, mandat());
        })));
        f.put("themaSetzen", schreibt("{karte, tag: Id oder leer = ohne Thema} -> {} oder {fehler}.",
                (w, d) -> tun(() -> deck.setThemaId(id(w, "karte"), idOderLeer(w, "tag"), mandat()))));
        f.put("kommentieren", schreibt("{karte, text, kennung} -> {} oder {fehler}. Dieselbe Kennung schreibt nur einmal.", (w, d) -> einmal(w, () -> {
            if (text(w, "text").isBlank()) {
                throw new IllegalArgumentException("Bitte einen Text eingeben.");
            }
            deck.addComment(id(w, "karte"), text(w, "text").strip(), String.valueOf(security.getId()), security.getUser(), mandat());
            return Map.of();
        })));
        f.put("entscheiden", schreibt("{karte, zeit: der gezeigten Rückfrage, option: ab 1, detail} -> {} oder {fehler}.", (w, d) -> tun(() -> {
            Long option = zahl(w.get("option"));
            if (option == null || option < 1 || option > 99) {
                throw new IllegalArgumentException("Bitte eine Option wählen.");
            }
            seiten.entscheiden(id(w, "karte"), text(w, "zeit"), option.intValue(), text(w, "detail"), mandat());
        })));
        f.put("einplanen", schreibt("{karte, projekt} -> Vorgang aus der Karte. {} oder {fehler}.", (w, d) -> tun(() -> {
            BoardCard k = kartePruefen(id(w, "karte"));
            BoardProjekt p = projekt.getIfAvailable();
            if (p == null) {
                throw new IllegalArgumentException("Bitte ein Projekt wählen");
            }
            try {
                p.einplanen(zahl(w.get("projekt")), k.getId());
            } catch (SecurityException e) { // Ablehnung des Projektmoduls, ein Satz für die Benutzer
                throw new IllegalArgumentException(e.getMessage(), e);
            }
        })));
    }

    private void boardFunktionen(Map<String, SkriptFunktion> f) {
        f.put("boardAnlegen", schreibt("{titel, kennung} -> Board mit Vorgabe-Spalten und -Labels. {id} oder {fehler}.", (w, d) -> einmal(w, () -> {
            String titel = text(w, "titel").strip();
            if (titel.isEmpty() || titel.length() > 255) {
                throw new IllegalArgumentException("Der Titel fehlt oder ist zu lang.");
            }
            return Map.of("id", deck.createBoardMitVorgaben(titel, mandat()).id);
        })));
        f.put("boardLoeschen", schreibt("{board} -> löscht das Board mit allen Karten. {} oder {fehler}. Nur ADMIN und ROOT in echter Anmeldung.",
                (w, d) -> tun(() -> deck.deleteBoard(id(w, "board"), mandat()))));
        f.put("erledigteAusblenden", schreibt("{an: true oder false} -> gemerkt für diese Person.", (w, d) -> tun(() -> ansichten.merkeErledigte(an(w)))));
        f.put("laneModus", schreibt("{board, modus: AUS, EINE oder ALLE, erste: Schlüssel der obersten Lane} -> gemerkt für diese Person.",
                (w, d) -> tun(() -> ansichten.merkeLaneModus(id(w, "board"), text(w, "modus"), text(w, "erste"), mandat()))));
        f.put("laneKlappen", schreibt("{board, lane, an: true = offen} -> gemerkt für diese Person.",
                (w, d) -> tun(() -> ansichten.merkeLane(id(w, "board"), text(w, "lane"), an(w), mandat()))));
    }

    /** Alle nur für ADMIN und ROOT in echter Anmeldung, das prüft {@link BoardProzessService} bei jedem Aufruf. */
    private void einrichtenFunktionen(Map<String, SkriptFunktion> f) {
        f.put("spaltenSpeichern", schreibt("{board, spalten: [{id, titel, wip}]} -> alle oder keine. {} oder {fehler}.",
                (w, d) -> tun(() -> prozesse.spaltenAendern(id(w, "board"), spalten(w.get("spalten")), mandat()))));
        f.put("spalteAnlegen", schreibt("{board, titel, kennung} -> {} oder {fehler}.", (w, d) -> einmal(w, () -> {
            prozesse.spalteAnlegen(id(w, "board"), text(w, "titel"), mandat());
            return Map.of();
        })));
        f.put("spalteSchieben", schreibt("{board, spalte, richtung: -1 oder 1} -> {} oder {fehler}.",
                (w, d) -> tun(() -> prozesse.spalteSchieben(id(w, "board"), id(w, "spalte"), richtung(w), mandat()))));
        f.put("spalteLoeschen", schreibt("{board, spalte} -> nur eine leere ohne Regel. {} oder {fehler}.",
                (w, d) -> tun(() -> prozesse.spalteLoeschen(id(w, "board"), id(w, "spalte"), mandat()))));
        f.put("alsVorgabe", schreibt("{board} -> neue Boards des Mandats bekommen diese Spalten. {} oder {fehler}.",
                (w, d) -> tun(() -> prozesse.alsVorgabeMerken(id(w, "board"), mandat()))));
        f.put("prozessAnlegen", schreibt("{board, titel, kennung} -> ausgeschalteter Prozess ohne Regeln. {id} oder {fehler}.", (w, d) -> einmal(w, () -> {
            if (!prozesse.darfEinrichten()) { // der Dienst lässt Agenten Prozesse anlegen, diese Seite nur Einrichter
                throw new SecurityException("Spalten und Prozesse richtet nur ein angemeldeter Administrator ein");
            }
            if (text(w, "titel").isBlank() || text(w, "titel").strip().length() > 100) {
                throw new IllegalArgumentException("Der Titel fehlt oder ist zu lang.");
            }
            return Map.of("id", prozesse.prozessAnlegen(id(w, "board"), text(w, "titel"), List.of(), false, mandat()).id());
        })));
        f.put("prozessSchalten", schreibt("{prozess, an: true oder false} -> {} oder {fehler}.",
                (w, d) -> tun(() -> prozesse.prozessSchalten(id(w, "prozess"), an(w), mandat()))));
        f.put("prozessLoeschen", schreibt("{prozess} -> samt Regeln. {} oder {fehler}.",
                (w, d) -> tun(() -> prozesse.prozessLoeschen(id(w, "prozess"), mandat()))));
        f.put("regelAnlegen", schreibt("{prozess, spalte, kriterium: Name, wert, kennung} -> {} oder {fehler}.", (w, d) -> einmal(w, () -> {
            BoardKriterium kriterium = Arrays.stream(BoardKriterium.values()).filter(k -> k.name().equals(text(w, "kriterium"))).findFirst().orElse(null);
            Long prozess = zahl(w.get("prozess"));
            Long spalte = zahl(w.get("spalte"));
            if (kriterium == null || prozess == null || spalte == null) {
                throw new IllegalArgumentException("Prozess, Spalte und Kriterium wählen.");
            }
            prozesse.regelAnlegen(prozess, spalte, kriterium, text(w, "wert"), mandat());
            return Map.of();
        })));
        f.put("regelLoeschen", schreibt("{regel} -> {} oder {fehler}.", (w, d) -> tun(() -> prozesse.regelLoeschen(id(w, "regel"), mandat()))));
    }

    // ---- Lesen ----

    private Map<String, Object> karte(Long id) {
        if (id == null) {
            return null;
        }
        CardJson k;
        long board;
        try {
            board = kartePruefen(id).getBoard().getId();
            k = deck.card(id, mandat());
        } catch (NoSuchElementException e) {
            return null;
        }
        List<BoardDeckJson.CommentJson> kommentare = deck.comments(id, mandat());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", k.id);
        m.put("board", board);
        m.put("titel", k.title);
        m.put("text", k.description);
        m.put("basis", BoardKartenText.stand(k.description));
        m.put("html", markdown.render(k.description));
        m.put("faellig", k.duedate == null ? "" : BoardKartenText.tag(Date.from(Instant.parse(k.duedate))));
        m.put("spalte", k.stackId);
        m.put("ziele", spaltenVon(board).stream().filter(s -> s.id() != k.stackId).toList());
        List<Long> labels = k.labels.stream().map(l -> l.id).toList();
        m.put("labels", ansichten.labels(board).stream().map(l -> Map.of("id", l.id(), "titel", l.titel(), "farbe", l.farbe(), "an", labels.contains(l.id())))
                .toList());
        List<Long> tags = k.tags.stream().map(t -> t.id).toList();
        m.put("tags", ansichten.tags(board).stream().map(t -> Map.of("id", t.id(), "titel", t.titel(), "an", tags.contains(t.id()))).toList());
        m.put("thema", k.thema == null ? null : k.thema.id);
        m.put("anhaenge", anhaenge.liste(id, mandat()).stream().map(BoardAnhangService.Kopf::id).toList());
        m.put("bilder", BoardKartenText.bildIds(k.description));
        m.put("claude", BoardKartenText.fuerClaude(k.id, k.title));
        m.put("verlauf", BoardVerlauf.aus(k.description, kommentare).stream().map(v -> Map.of("zeit", v.zeitText(), "art", v.art(), "titel", v.titel(),
                "wer", v.wer() == null ? "" : v.wer())).toList());
        m.put("kommentare", kommentare.stream().map(c -> Map.of("wer", c.actorDisplayName == null ? "" : c.actorDisplayName, "zeit",
                BoardFrageService.ZEIT.format(Instant.parse(c.creationDateTime).atZone(BoardFrageService.ZONE)), "text", c.message == null ? "" : c.message))
                .toList());
        // Antwort-Block nur bei offener Rückfrage (Label), sonst stünde er an jeder alten Frage.
        m.put("frage", fragen.istOffen(k) ? BoardFrageService.offeneFrage(k.description).map(BoardSeiten::frage).orElse(null) : null);
        BoardProjekt p = projekt.getIfAvailable();
        m.put("projekt", p == null ? null : p.zu(id));
        return m;
    }

    private Map<String, Object> neueKarte(Long board, Long spalte) {
        if (board == null || spalte == null) {
            return null;
        }
        try {
            return spaltenVon(board).stream().filter(s -> s.id() == spalte).findFirst()
                    .map(s -> Map.<String, Object>of("spalte", s.id(), "titel", s.titel(), "kennung", UUID.randomUUID().toString())).orElse(null);
        } catch (NoSuchElementException e) {
            return null;
        }
    }

    private List<BoardAnsichtService.Eintrag> spaltenVon(long board) {
        return ansichten.spalten(board, mandat());
    }

    private BoardLiveService.Zeige live(Long board) {
        try {
            return board == null ? null : live.stand(zugriff.board(board, mandat()).getId());
        } catch (NoSuchElementException e) {
            return null;
        }
    }

    private Map<String, Object> einrichten(Long board) {
        if (board == null || !prozesse.darfEinrichten()) {
            return null;
        }
        try {
            return Map.of("spalten", ansichten.spaltenMitAnzahl(board, mandat()),
                    "prozesse", prozesse.prozesse(board, mandat()).stream().map(BoardSeiten::prozess).toList(),
                    "kriterien", Arrays.stream(BoardKriterium.values()).map(k -> Map.of("name", k.name(), "titel", k.getTitel())).toList(),
                    "kennung", UUID.randomUUID().toString());
        } catch (NoSuchElementException e) {
            return null;
        }
    }

    private static Map<String, Object> prozess(ProzessInfo p) {
        return Map.of("id", p.id(), "titel", p.titel(), "aktiv", p.aktiv(),
                "regeln", p.regeln().stream().map(r -> Map.of("id", r.id(), "spalte", r.spalte(), "text", r.text())).toList());
    }

    private Map<String, Object> offeneFrage(BoardFrageService.OffeneFrage o) {
        Map<String, Object> m = new HashMap<>();
        m.put("karte", o.karteId());
        m.put("titel", o.karteTitel());
        m.put("spalte", o.stapelTitel());
        m.put("frage", o.frage() == null ? null : frage(o.frage()));
        return m;
    }

    private static Map<String, Object> frage(BoardFrageService.Frage f) {
        return Map.of("agent", f.agent(), "zeit", BoardFrageService.ZEIT.format(f.zeit()), "text", f.frage(), "optionen", f.optionen(),
                "empfehlung", f.empfehlung());
    }

    private List<Map<String, Object>> briefings() {
        return ansichten.boardIds(mandat()).stream().flatMap(b -> landkarte.briefings(b, mandat()).stream())
                .sorted(java.util.Comparator.comparingLong(BoardLandkarteService.Briefing::id).reversed())
                .map(b -> Map.<String, Object>of("titel", b.titel(), "zeit", b.datum() == null ? ""
                                : BoardFrageService.ZEIT.format(Instant.ofEpochMilli(b.datum().getTime()).atZone(BoardFrageService.ZONE)),
                        "html", markdown.render(b.inhalt()), "besprochen", b.besprochen(), "verschoben", b.verschoben(), "neu", b.neu())).toList();
    }

    // ---- Schreiben ----

    private Map<String, Object> tun(Runnable aktion) {
        return versuche(() -> {
            aktion.run();
            return Map.of();
        });
    }

    /** Ablehnungen der Dienste sind Sätze für die Benutzer; fehlende Rechte und alles Unerwartete bleiben Fehler. */
    private Map<String, Object> versuche(Supplier<Map<String, Object>> aktion) {
        try {
            return aktion.get();
        } catch (BoardRegelVerletzung e) {
            return Map.of("gesperrt", Map.of("spalte", e.getSpalte(), "gruende", e.getGruende(), "darfAusnahme", prozesse.darfAusnahme()));
        } catch (NoSuchElementException e) {
            return fehler("Den Eintrag gibt es nicht mehr. Bitte die Seite neu laden.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return fehler(e.getMessage());
        }
    }

    /**
     * Legt je Formular nur einmal an: ein Doppelklick oder das zweite Senden derselben Seite bekommt das Ergebnis des ersten.
     * shortcut: gilt je laufender Instanz und legt nacheinander an; bei mehreren gleichzeitig die Kennung in die Datenbank legen
     */
    private Map<String, Object> einmal(Map<String, Object> w, Supplier<Map<String, Object>> anlegen) {
        String kennung = text(w, "kennung");
        if (kennung.isBlank()) {
            return fehler("Den Eintrag gibt es nicht mehr. Bitte die Seite neu laden.");
        }
        synchronized (angelegt) {
            String schluessel = security.getUser() + "|" + mandat() + "|" + kennung;
            Map<String, Object> ergebnis = angelegt.get(schluessel);
            if (ergebnis == null) {
                ergebnis = versuche(anlegen);
                if (!ergebnis.containsKey("fehler")) {
                    angelegt.put(schluessel, ergebnis);
                }
            }
            return ergebnis;
        }
    }

    private static Map<String, Object> fehler(String text) {
        return Map.of("fehler", String.valueOf(text));
    }

    // ---- Eingaben ----

    private String mandat() {
        return security.getMandat();
    }

    private BoardCard kartePruefen(long id) {
        BoardCard k = zugriff.card(id);
        zugriff.board(k.getBoard().getId(), mandat());
        return k;
    }

    private static List<SpalteNeu> spalten(Object liste) {
        if (!(liste instanceof List<?> l)) {
            throw new NoSuchElementException("spalten");
        }
        return l.stream().map(o -> {
            Map<?, ?> s = (Map<?, ?>) o;
            String wip = s.get("wip") == null ? "" : String.valueOf(s.get("wip")).strip();
            if (!wip.matches("\\d{0,4}")) {
                throw new IllegalArgumentException("WIP-Limit: eine ganze Zahl oder leer.");
            }
            Long id = zahl(s.get("id"));
            if (id == null) {
                throw new NoSuchElementException("Spalte");
            }
            return new SpalteNeu(id, String.valueOf(s.get("titel")), wip.isEmpty() ? null : Integer.valueOf(wip));
        }).toList();
    }

    private static int richtung(Map<String, Object> w) {
        return switch (text(w, "richtung")) {
            case "-1" -> -1;
            case "1" -> 1;
            default -> throw new NoSuchElementException("richtung");
        };
    }

    private static boolean an(Map<String, Object> w) {
        return switch (text(w, "an")) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new NoSuchElementException("an");
        };
    }

    private static LocalDate datum(Map<String, Object> w) {
        String t = text(w, "faellig").strip();
        try {
            return t.isEmpty() ? null : LocalDate.parse(t, DATUM);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Bitte die Fälligkeit als TT.MM.JJJJ eingeben.", e);
        }
    }

    /** Pflicht-Id: was keine Zahl ist, gibt es nicht. */
    private static long id(Map<String, Object> w, String name) {
        Long id = zahl(w.get(name));
        if (id == null) {
            throw new NoSuchElementException(name);
        }
        return id;
    }

    /** Leer ist eine Angabe, etwas Unbrauchbares nicht. */
    private static Long idOderLeer(Map<String, Object> w, String name) {
        return text(w, name).isBlank() ? null : Long.valueOf(id(w, name));
    }

    private static Long zahl(Object o) {
        String t = o == null ? "" : String.valueOf(o).strip();
        return t.matches("\\d{1,18}") ? Long.valueOf(t) : null;
    }

    private static String text(Map<String, Object> w, String name) {
        return w.get(name) == null ? "" : String.valueOf(w.get(name));
    }
}
