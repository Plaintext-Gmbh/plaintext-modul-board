/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardDeckJson.CommentJson;
import ch.plaintext.board.BoardDeckJson.StackJson;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.table.TableState;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.verbindung.Verbindungen;
import jakarta.faces.context.FacesContext;
import lombok.Getter;
import lombok.Setter;
import org.primefaces.PrimeFaces;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Backing Bean der Kanban-Seite (Karte 2193, Phase 4): Stapel-Spalten mit Drag and Drop
 * (board.js meldet Ziel/Karte per remoteCommand), Kartendetail mit Markdown-Vorschau und
 * Kommentaren, Filter nach Label und Text, WIP-Warnung je Stapel. Session-scoped wie die
 * anderen Seiten-Beans (kein @ViewScoped); alles laeuft ueber den {@link BoardDeckService}
 * im Mandat des angemeldeten Benutzers.
 */
@Component("boardBean")
@Scope("session")
public class BoardBean implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Feldinjektion mit transient (KEIN final): nach Session-Deserialisierung setzt Spring nach. */
    @Autowired
    private transient BoardDeckService service;
    @Autowired
    private transient BoardLabelRepository labelRepository;
    @Autowired
    private transient BoardTagRepository tagRepository;
    @Autowired
    private transient BoardMarkdownService markdown;
    @Autowired
    private transient BoardFrageService frageService;
    @Autowired
    private transient PlaintextSecurity security;
    @Autowired
    private transient BoardProzessService prozessService;
    @Autowired
    private transient BoardLandkarteService landkarteService;
    @Autowired
    private transient BoardLiveService liveService;
    @Autowired
    private transient BoardZugriff zugriff;
    @Autowired
    private transient ObjectProvider<Verbindungen> verbindungen;
    /** Ablage je Benutzer und Mandat aus root (Karte 2914: Zustand der Swimlanes); in Modul-Tests optional. */
    @Autowired(required = false)
    private transient TableStateStore ablage;

    /** Board-Auswahl per ?board=<id> oder Auswahlliste — ohne beides das aelteste Board des Mandats. */
    @Getter @Setter
    private Long boardId;

    @Getter
    private String boardTitel;

    /** Boards des aktiven Mandats fuer die Auswahl in der Kopfzeile (Karte 2841). */
    @Getter
    private List<BoardJson> boards = List.of();

    /** Titel fuer «Board anlegen» (Karte 2841). */
    @Getter @Setter
    private String neuesBoardTitel;

    @Getter
    private List<StackJson> stapel = List.of();

    /** Swimlanes (Karte 2914); ohne Themen oder im Modus AUS genau eine ohne Titel. */
    @Getter
    private List<Lane> lanes = List.of();

    @Getter @Setter
    private LaneModus laneModus = LaneModus.ALLE;

    /** Modus ALLE: zugeklappte Lanes. Modus EINE: hoechstens eine offene. Schluessel = {@link Lane#schluessel()}. */
    private java.util.Set<String> lanesZu = new java.util.LinkedHashSet<>();
    private String laneOffen;

    /** Board, fuer das der Lane-Zustand geladen ist. */
    private Long lanesVonBoard;

    /** AUS = Board ohne Lanes, EINE = Akkordeon mit einer offenen Lane, ALLE = alle offen, einzeln zuklappbar. */
    public enum LaneModus { AUS, EINE, ALLE }

    /** Eine Swimlane: Thema (Tag) mit allen Spalten; {@code titel == null} = Board ohne Lanes. */
    public record Lane(Long tagId, String titel, boolean offen, int anzahl, List<StackJson> stapel)
            implements Serializable {

        static final String OHNE_THEMA = "0";

        /** Wert von data-pt-lane: Tag-Id, 0 = «Ohne Thema», leer = Board ohne Lanes. */
        public String schluessel() {
            if (titel == null) {
                return "";
            }
            return tagId == null ? OHNE_THEMA : tagId.toString();
        }
    }

    /** Ungefilterte Kartenanzahl je Stapel (WIP-Pruefung darf der Filter nicht verstecken). */
    private Map<Long, Integer> anzahlUngefiltert = Map.of();

    @Getter
    private List<BoardLabel> labels = List.of();

    /** Alle Tags des Boards (Karte 2881) — Auswahl fuer Filter und Kartendialog. */
    @Getter
    private List<BoardTag> tags = List.of();

    @Getter @Setter
    private String filterText = "";

    /** null = alle Labels. */
    @Getter @Setter
    private Long filterLabelId;

    /** Karte 2881: null = alle Tags. */
    @Getter @Setter
    private Long filterTagId;

    /** Karte 2859: nur Karten mit Diagramm ({drawio:<id>}). */
    @Getter @Setter
    private boolean filterBild;

    /** Hauptgruppen der Landkarte (Karte 2913), nur zum Filtern und Anzeigen. */
    @Getter
    private List<String> gruppen = List.of();

    @Getter @Setter
    private String filterGruppe;

    /** Karte 3374: Spalte «done» samt Karten ausblenden; Vorgabe aus, Wahl je Person gemerkt. */
    @Getter @Setter
    private boolean erledigteAusblenden;

    /** Karte 3374: Treffer im Filter, die nur in der ausgeblendeten Spalte «done» liegen. */
    @Getter
    private int trefferInDone;

    /** Karte 3374: ob der gemerkte Stand schon gelesen wurde (pro Sitzung einmal). */
    private boolean erledigteGeladen;

    /** «Briefing live»: die Seite folgt dem, was die KI zeigt. */
    @Getter @Setter
    private boolean live;
    private long liveNr;

    /** Karte 2859, nur Handy: offene Spalte; null = Spaltenuebersicht mit Fuellstand (am PC ohne Wirkung, CSS). */
    @Getter
    private Long mobilStackId;

    // ── Kartendetail ───────────────────────────────────────

    @Getter
    private Long detailKarteId;

    private static final int CLAUDE_TITEL_MAX = 80;

    @Getter @Setter
    private String detailTitel;

    @Getter @Setter
    private String detailBeschreibung;

    @Getter
    private String detailHtml = "";

    @Getter
    private List<CommentJson> detailKommentare = List.of();

    /** Karte 2840: Beschreibung an Ort bearbeiten — false = gerendert, true = Markdown-Rohtext. */
    @Getter
    private boolean detailRoh;

    /** Karte 2840: Beschreibung beim Oeffnen — Grundlage der Konfliktpruefung beim Speichern. */
    private String detailBasis;

    /** Karte 2840: Verlauf (Entscheide, Rückfragen, Aufträge, Kommentare) als Zeitleiste. */
    @Getter
    private List<BoardVerlauf.Eintrag> detailVerlauf = List.of();

    @Getter @Setter
    private String neuerKommentar;

    /** Faelligkeit der Karte als JJJJ-MM-TT (Eingabefeld im Dialog, Karte 2824); leer = keine. */
    @Getter @Setter
    private String detailDueDatum = "";

    /** Ids der an der geoefneten Karte gesetzten Labels (Karte 2824). */
    @Getter
    private java.util.Set<Long> detailLabelIds = java.util.Set.of();

    /** Ids der an der geoefneten Karte gesetzten Tags (Karte 2881). */
    @Getter
    private java.util.Set<Long> detailTagIds = java.util.Set.of();

    /** Eingabefeld fuer ein neues Tag on the fly (Karte 2881). */
    @Getter @Setter
    private String neuesTag = "";

    /** Offene Rückfrage der geoefneten Karte — nur wenn das Label «Entscheid offen» gesetzt ist. */
    @Getter
    private BoardFrageService.Frage detailFrage;

    /** Gewaehlte Antwort-Option im Dialog (1-basiert), Vorgabe Empfehlung. */
    @Getter @Setter
    private int antwortOption;

    @Getter @Setter
    private String antwortDetail;

    private long detailStackId;

    public BoardBean() {
    }

    // ── Laden und Filter ───────────────────────────────────

    public void laden() {
        String mandat = security.getMandat();
        boards = service.boards(mandat);
        if (boards.isEmpty()) {
            boardId = null;
            boardTitel = null;
            stapel = List.of();
            lanes = List.of();
            labels = List.of();
            tags = List.of();
            return;
        }
        if (boardId == null || boards.stream().noneMatch(b -> b.id == boardId)) {
            // Karte 2824: ohne ?board= gilt das aelteste Board (das Backlog). Karte 2841: die Bean
            // lebt in der Session — nach einem Mandatswechsel gehoert die alte boardId einem
            // fremden Mandat (BoardZugriff wuerde werfen), also ebenfalls aufs aelteste zurueck.
            if (boardId != null) {
                filterLabelId = null; // Labels gehoerten zum alten Board
                filterTagId = null; // Tags ebenso (Karte 2881)
                filterGruppe = null;
                detailZu();
            }
            boardId = boards.stream().mapToLong(b -> b.id).min().orElseThrow();
        }
        BoardJson b = service.board(boardId, mandat);
        boardTitel = b.title;
        labels = labelRepository.findByBoardId(boardId);
        tags = tagRepository.findByBoardId(boardId);
        gruppen = landkarteService.gruppenTitel(boardId, mandat);
        erledigteZustandLaden();
        List<StackJson> roh;
        trefferInDone = 0;
        if (erledigteAusblenden && !filterAktiv()) {
            // Karte 3374: «done» gar nicht erst laden — bei hunderten erledigten Karten bleibt es schnell
            roh = service.stacksOhneErledigte(boardId, mandat);
        } else {
            roh = service.stacks(boardId, mandat);
        }
        if (erledigteAusblenden) {
            if (filterAktiv()) {
                // Treffer nur in «done» duerfen nicht still fehlen — die Spalte bleibt versteckt,
                // stattdessen zaehlt der Hinweis «n Treffer in done».
                trefferInDone = roh.stream().filter(s -> istDone(s.title))
                        .flatMap(s -> s.cards.stream()).filter(this::passtFilter)
                        .mapToInt(k -> 1).sum();
            }
            roh = roh.stream().filter(s -> !istDone(s.title)).toList();
        }
        anzahlUngefiltert = new HashMap<>();
        for (StackJson s : roh) {
            anzahlUngefiltert.put(s.id, s.cards.size());
        }
        stapel = auszug(roh, this::passtFilter);
        lanesAufbauen();
    }

    private static List<StackJson> auszug(List<StackJson> quelle, java.util.function.Predicate<CardJson> welche) {
        return quelle.stream()
                .map(s -> {
                    StackJson j = new StackJson();
                    j.id = s.id;
                    j.title = s.title;
                    j.order = s.order;
                    j.wipLimit = s.wipLimit;
                    j.cards = s.cards.stream().filter(welche).toList();
                    return j;
                })
                .toList();
    }

    // ── Swimlanes (Karte 2914) ─────────────────────────────

    /** Gibt es auf dem Board Themen? Sonst bleibt es das Board ohne Lanes und ohne Umschalter. */
    public boolean isThemenVorhanden() {
        return !tags.isEmpty();
    }

    /** Lanes aus dem gefilterten Bestand: Themen nach Titel, «Ohne Thema» zuletzt, leere Lanes entfallen. */
    private void lanesAufbauen() {
        if (!Objects.equals(lanesVonBoard, boardId)) {
            laneZustandLaden();
        }
        if (laneModus == LaneModus.AUS || !isThemenVorhanden()) {
            lanes = List.of(new Lane(null, null, true, anzahl(stapel), stapel));
            return;
        }
        java.util.SortedMap<String, Long> themen = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        stapel.stream().flatMap(s -> s.cards.stream()).filter(k -> k.thema != null)
                .forEach(k -> themen.put(k.thema.title, k.thema.id));
        List<Lane> neu = new java.util.ArrayList<>();
        themen.forEach((titel, id) -> neu.add(lane(id, titel)));
        Lane ohne = lane(null, "Ohne Thema");
        if (ohne.anzahl() > 0 || neu.isEmpty()) {
            neu.add(ohne);
        }
        lanes = neu;
    }

    private Lane lane(Long tagId, String titel) {
        List<StackJson> spalten = auszug(stapel,
                k -> Objects.equals(k.thema == null ? null : (Long) k.thema.id, tagId));
        String schluessel = tagId == null ? Lane.OHNE_THEMA : tagId.toString();
        boolean offen = live || (laneModus == LaneModus.EINE ? schluessel.equals(laneOffen)
                : !lanesZu.contains(schluessel));
        return new Lane(tagId, titel, offen, anzahl(spalten), spalten);
    }

    private static int anzahl(List<StackJson> spalten) {
        return spalten.stream().mapToInt(s -> s.cards.size()).sum();
    }

    /** Kopf einer Lane angetippt: auf- oder zuklappen; im Modus EINE schliesst das die bisher offene. */
    public void laneUmschalten(String schluessel) {
        if (laneModus == LaneModus.EINE) {
            laneOffen = schluessel.equals(laneOffen) ? null : schluessel;
        } else if (!lanesZu.remove(schluessel)) {
            lanesZu.add(schluessel);
        }
        laneZustandSpeichern();
        lanesAufbauen();
    }

    /** Umschalter «Ohne Lanes / Eine offen / Alle offen»; «Alle offen» klappt wieder alles auf. */
    public void laneModusGewechselt() {
        lanesZu.clear();
        if (laneModus == LaneModus.EINE && laneOffen == null && !lanes.isEmpty()) {
            laneOffen = lanes.get(0).schluessel();
        }
        laneZustandSpeichern();
        laden();
    }

    private void laneZustandLaden() {
        lanesVonBoard = boardId;
        laneModus = LaneModus.ALLE;
        lanesZu = new java.util.LinkedHashSet<>();
        laneOffen = null;
        if (ablage == null) {
            return;
        }
        Map<String, String> z = ablage.load(ablageSchluessel()).getPageState();
        for (LaneModus m : LaneModus.values()) {
            if (m.name().equals(z.get("modus"))) {
                laneModus = m;
            }
        }
        laneOffen = z.get("offen");
        String zu = z.get("zu");
        if (zu != null && !zu.isBlank()) {
            lanesZu.addAll(List.of(zu.split(",")));
        }
    }

    private void laneZustandSpeichern() {
        if (ablage == null) {
            return;
        }
        TableState s = new TableState();
        s.getPageState().put("modus", laneModus.name());
        s.getPageState().put("zu", String.join(",", lanesZu));
        if (laneOffen != null) {
            s.getPageState().put("offen", laneOffen);
        }
        ablage.save(ablageSchluessel(), s);
    }

    private String ablageSchluessel() {
        return "board-lanes-" + boardId;
    }

    // ── «Erledigte ausblenden» (Karte 3374) ────────────────

    /** Erkennung der Erledigt-Spalte wie im Modul ({@code BoardLandkarteService}). */
    static boolean istDone(String titel) {
        return "done".equalsIgnoreCase(titel);
    }

    /** Laedt den gemerkten Stand genau einmal pro Sitzung (Vorgabe: aus, wie bisher). */
    private void erledigteZustandLaden() {
        if (erledigteGeladen) {
            return;
        }
        erledigteGeladen = true;
        if (ablage == null) {
            return;
        }
        erledigteAusblenden = "an".equals(ablage.load("board-erledigte").getPageState().get("an"));
    }

    /** Haekchen gesetzt/entfernt: merken (je Person und Mandat, wie die Lanes) und neu laden. */
    public void erledigteGewechselt() {
        if (ablage != null) {
            TableState s = new TableState();
            s.getPageState().put("an", erledigteAusblenden ? "an" : "aus");
            ablage.save("board-erledigte", s);
        }
        laden();
    }

    /** Ist ein Filter aktiv? Dann muss auch «done» durchsucht werden koennen (nur gezaehlt). */
    private boolean filterAktiv() {
        return filterBild || filterLabelId != null || filterTagId != null
                || (filterGruppe != null && !filterGruppe.isBlank())
                || (filterText != null && !filterText.isBlank());
    }

    /** Thema der geoeffneten Karte als Tag-Id; null = «Ohne Thema» (Auswahl im Kartendialog). */
    @Getter @Setter
    private Long detailThemaId;

    public void themaSetzen() {
        if (detailKarteId == null) {
            return;
        }
        service.setThemaId(detailKarteId, detailThemaId, security.getMandat());
        tagsNachladen();
        laden();
    }

    /** Tags und Thema der geoeffneten Karte frisch lesen (beide haengen zusammen). */
    private void tagsNachladen() {
        CardJson karte = service.card(detailKarteId, security.getMandat());
        detailTagIds = karte.tags.stream().map(t -> t.id).collect(java.util.stream.Collectors.toSet());
        detailThemaId = karte.thema == null ? null : karte.thema.id;
    }

    private boolean passtFilter(CardJson karte) {
        if (filterBild && bildIds(karte.description).isEmpty()) {
            return false;
        }
        if (filterLabelId != null
                && karte.labels.stream().noneMatch(l -> Objects.equals(l.id, filterLabelId))) {
            return false;
        }
        if (filterTagId != null
                && karte.tags.stream().noneMatch(t -> Objects.equals(t.id, filterTagId))) {
            return false;
        }
        if (filterGruppe != null && !filterGruppe.isBlank() && !filterGruppe.equals(karte.gruppe)) {
            return false;
        }
        if (filterText != null && !filterText.isBlank()) {
            String nadel = filterText.trim().toLowerCase(Locale.ROOT);
            String heuhaufen = (karte.title + "\n" + karte.description).toLowerCase(Locale.ROOT);
            if (!heuhaufen.contains(nadel)) {
                return false;
            }
        }
        return true;
    }

    /** Diagramm-Ids einer Beschreibung in Reihenfolge, ohne Doppel (Karte 2859: Filter und Knopf «Bild»). */
    static List<String> bildIds(String beschreibung) {
        if (beschreibung == null) {
            return List.of();
        }
        return BoardMarkdownService.DRAWIO.matcher(beschreibung).results()
                .map(m -> m.group(1)).distinct().toList();
    }

    /** Diagramme der geoeffneten Karte fuer den Knopf «Bild». */
    public List<String> getDetailBildIds() {
        return bildIds(detailBeschreibung);
    }

    /** Filter geaendert: auf dem Handy zur Uebersicht, die dann die Treffer je Spalte zeigt (Karte 2859). */
    public void filtern() {
        mobilStackId = null;
        laden();
    }

    /** Handy: Spalte aus der Uebersicht oeffnen (Karte 2859). */
    public void mobilOeffnen(long stackId) {
        mobilStackId = stackId;
    }

    public void mobilZurueck() {
        mobilStackId = null;
    }

    /** Groesste Kartenzahl einer Spalte — Massstab fuer die Fuellstandsbalken der Handy-Uebersicht. */
    public int getMaxAnzahl() {
        return stapel.stream().mapToInt(s -> s.cards.size()).max().orElse(0);
    }

    /** Kartenzahl der Spalte ohne Filter. */
    int anzahlGesamt(long stackId) {
        return anzahlUngefiltert.getOrDefault(stackId, 0);
    }

    /** WIP-Pruefung auf dem UNgefilterten Bestand: Ueberschreitung darf der Filter nicht verstecken. */
    public boolean wipUeberschritten(StackJson stapel) {
        return stapel.wipLimit != null
                && anzahlUngefiltert.getOrDefault(stapel.id, 0) > stapel.wipLimit;
    }

    // ── Briefing live (Karte 2913) ─────────────────────────

    /** Ein- oder ausgeschaltet: ab jetzt zaehlt nur Neues, nicht das letzte Briefing. */
    public void liveGewechselt() {
        BoardLiveService.Zeige z = liveService.stand(boardId);
        liveNr = z == null ? 0 : z.nr();
        lanesAufbauen();
    }

    /** Takt der Seite: gibt Neues als Callback-Parameter an board.js und oeffnet auf Wunsch die Karte. */
    public void liveLesen() {
        BoardLiveService.Zeige z = liveService.stand(boardId);
        if (!live || z == null || z.nr() == liveNr) {
            return;
        }
        liveNr = z.nr();
        laden();
        if (!sichtbar(z)) {
            // Karte 2920: ein Filter von Hand darf nicht verstecken, was die KI zeigt
            filterText = "";
            filterLabelId = null;
            filterTagId = null;
            filterGruppe = null;
            filterBild = false;
            laden();
        }
        // eine Beschreibung in Bearbeitung nie ueberschreiben
        boolean oeffnen = z.oeffnen() && !detailRoh;
        if (oeffnen) {
            detailOeffnen(z.karte());
        }
        if (FacesContext.getCurrentInstance() == null) {
            return;
        }
        org.primefaces.PrimeFaces.Ajax ajax = org.primefaces.PrimeFaces.current().ajax();
        ajax.update(":bf:spalten");
        if (oeffnen) {
            ajax.update(":bf:karteDetail");
        }
        ajax.addCallbackParam("zeige", true);
        ajax.addCallbackParam("oeffnen", oeffnen);
        // nur gesetzte Werte: bei null schreibt PrimeFaces ungueltiges JSON («,,») und der Browser verwirft alles
        Map<String, Object> ziel = new HashMap<>();
        ziel.put("spalte", z.spalte());
        ziel.put("gruppe", z.gruppe());
        ziel.put("karte", z.karte());
        ziel.put("element", z.element());
        ziel.put("lane", z.lane());
        ziel.put("abschnitt", z.abschnitt());
        ziel.put("scrollen", z.scrollen());
        ajax.addCallbackParam("nurDas", z.nurDas());
        ajax.addCallbackParam("vollbild", z.vollbild() && oeffnen);
        ziel.values().removeIf(Objects::isNull);
        ziel.forEach(ajax::addCallbackParam);
    }

    /** Steht die gezeigte Karte oder Gruppe nach dem Filter noch auf der Seite? */
    private boolean sichtbar(BoardLiveService.Zeige z) {
        if (z.karte() == null && z.gruppe() == null) {
            return true;
        }
        return stapel.stream().flatMap(s -> s.cards.stream())
                .anyMatch(k -> z.karte() != null ? z.karte() == k.id : z.gruppe().equals(k.gruppe));
    }

    // ── Aktionen ───────────────────────────────────────────

    /** Board-Auswahl in der Kopfzeile (Karte 2841): Label-Filter gilt nur fuer das alte Board. */
    public void boardWechseln() {
        filterGruppe = null;
        liveNr = 0;
        filterLabelId = null;
        filterTagId = null;
        detailZu();
        mobilStackId = null;
        laden();
    }

    /** Legt im aktiven Mandat ein Board mit Standard-Stapeln und -Labels an und zeigt es (Karte 2841). */
    public void boardAnlegen() {
        if (neuesBoardTitel == null || neuesBoardTitel.isBlank()) {
            return;
        }
        boardId = service.createBoardMitVorgaben(neuesBoardTitel.trim(), security.getMandat()).id;
        neuesBoardTitel = null;
        boardWechseln();
    }

    /** Knopf «Board löschen» nur fuer Administratoren; die Regel selbst prueft der Dienst (Karte 2920). */
    public boolean isDarfBoardLoeschen() {
        return prozessService.darfEinrichten();
    }

    /** Karte 3173: Das Ziel steht in der Sitzung, ein zweiter Tab kann es gewechselt haben. Gelöscht wird nur, was der Knopf zeigte. */
    public void boardLoeschenBySchluessel() {
        if (ZeilenSchluessel.ist(boardId)) {
            boardLoeschen();
        } else {
            ZeilenSchluessel.fehltMeldung();
        }
    }

    /** Loescht das gezeigte Board (nach Rueckfrage im Browser) und zeigt danach das aelteste (Karte 2920). */
    public void boardLoeschen() {
        if (boardId == null) {
            return;
        }
        service.deleteBoard(boardId, security.getMandat());
        boardId = null;
        boardWechseln();
    }

    /** Vom Prozess gesperrter Wechsel (Karte 2914): was fehlt und wohin die Karte sollte. */
    public record Sperre(long karteId, long ziel, Long vor, String lane, String spalte, List<String> gruende)
            implements Serializable {
    }

    @Getter
    private Sperre sperre;

    @Getter @Setter
    private String ausnahmeGrund;

    /** Nur fuer die Anzeige; die Regel selbst prueft der Dienst. */
    public boolean isDarfAusnahme() {
        return prozessService.darfAusnahme();
    }

    private void sperren(Sperre s) {
        sperre = s;
        ausnahmeGrund = null;
        if (FacesContext.getCurrentInstance() != null) {
            org.primefaces.PrimeFaces.current().ajax().addCallbackParam("gesperrt", true);
        }
        laden();
    }

    /** Karte 3173: Das Ziel steht in der Sitzung, ein zweiter Tab kann es gewechselt haben. Es gilt nur, was der Knopf zeigte. */
    public void ausnahmeMachenBySchluessel() {
        if (ZeilenSchluessel.ist(getSperreSchluessel())) {
            ausnahmeMachen();
        } else {
            ausnahmeGrund = null;
            ZeilenSchluessel.fehltMeldung();
        }
    }

    public String getSperreSchluessel() {
        return sperre == null ? "" : sperre.karteId() + "|" + sperre.ziel();
    }

    /** «Trotzdem verschieben» im Sperr-Dialog. */
    public void ausnahmeMachen() {
        if (sperre == null) {
            return;
        }
        if (ausnahmeGrund == null || ausnahmeGrund.isBlank()) {
            ch.plaintext.boot.plugins.jsf.FacesMessages.error("Bitte eine Begründung angeben.");
            FacesContext ctx = FacesContext.getCurrentInstance();
            if (ctx != null) {
                ctx.validationFailed();
            }
            return;
        }
        Sperre s = sperre;
        service.einreihenMitAusnahme(s.karteId(), s.ziel(), s.vor(), ausnahmeGrund, security.getMandat());
        themaAusLane(s.karteId(), s.lane());
        sperre = null;
        if (detailKarteId != null && detailKarteId == s.karteId()) {
            // nicht neu oeffnen: getippter Text im Dialog bliebe nicht stehen (Karte 3354)
            detailStackId = s.ziel();
            detailKommentare = service.comments(detailKarteId, security.getMandat());
            detailVerlauf = BoardVerlauf.aus(detailBasis, detailKommentare);
            tagsNachladen();
        }
        laden();
    }

    /** Verschieben-Buttons im Kartendetail. */
    public void verschieben(long karteId, long zielStackId) {
        String mandat = security.getMandat();
        int ende = service.cards(boardId, zielStackId, mandat).size();
        try {
            service.moveCard(karteId, zielStackId, ende, mandat);
        } catch (BoardRegelVerletzung e) {
            sperren(new Sperre(karteId, zielStackId, null, "", e.getSpalte(), e.getGruende()));
            return;
        }
        if (detailKarteId != null && detailKarteId == karteId) {
            detailKommentare = service.comments(karteId, mandat);
        }
        laden();
    }

    /**
     * Einstieg fuer den remoteCommand: Parameter 'karte', 'ziel' und (Karte 2859) 'vor' = Karte, vor die
     * sie kommt; leer = ans Ende. So sortiert Ziehen auch innerhalb der Spalte (Priorisieren).
     * Karte 2914: 'lane' = Ziel-Lane ({@link Lane#schluessel()}); in einer anderen Lane wechselt das Thema.
     */
    public void verschiebenParam() {
        FacesContext ctx = FacesContext.getCurrentInstance();
        if (ctx == null) {
            return;
        }
        Map<String, String> params = ctx.getExternalContext().getRequestParameterMap();
        String vor = params.get("vor");
        long karteId = Long.parseLong(params.get("karte"));
        long ziel = Long.parseLong(params.get("ziel"));
        Long vorKarte = vor == null || vor.isBlank() ? null : Long.valueOf(vor);
        try {
            service.einreihen(karteId, ziel, vorKarte, security.getMandat());
        } catch (BoardRegelVerletzung e) {
            sperren(new Sperre(karteId, ziel, vorKarte, params.get("lane"), e.getSpalte(), e.getGruende()));
            return;
        }
        themaAusLane(karteId, params.get("lane"));
        laden();
    }

    /** Setzt das Thema der Ziel-Lane; leer = Board ohne Lanes, dann bleibt das Thema. */
    private void themaAusLane(long karteId, String lane) {
        if (lane == null || lane.isBlank()) {
            return;
        }
        Long tagId = Lane.OHNE_THEMA.equals(lane) ? null : Long.valueOf(lane);
        BoardDeckJson.TagJson bisher = service.card(karteId, security.getMandat()).thema;
        if (!Objects.equals(bisher == null ? null : (Long) bisher.id, tagId)) {
            service.setThemaId(karteId, tagId, security.getMandat());
        }
    }

    /** Ohne plaintext-modul-freigabe gibt es keine Verbindungen und keinen Knopf dorthin (Karte 3196). */
    public boolean isVerbindungenMoeglich() {
        return verbindungen.getIfAvailable() != null;
    }

    /** Direktlink aus Kalender und Erinnerung ({@link KarteDeepLinkTarget}): wählt das Board und öffnet die Karte. */
    public void direktlinkOeffnen() {
        String id = FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap()
                .get(KarteDeepLinkTarget.PARAMETER);
        if (id == null) {
            return;
        }
        try {
            long karteId = Long.parseLong(id);
            service.card(karteId, security.getMandat()); // prüft das Mandat
            Long board = zugriff.card(karteId).getBoard().getId();
            if (!board.equals(boardId)) {
                boardId = board;
                boardWechseln();
            }
            detailOeffnen(karteId);
            PrimeFaces.current().executeScript("PF('karteDlg').show()");
        } catch (NumberFormatException | java.util.NoSuchElementException e) {
            ch.plaintext.boot.plugins.jsf.FacesMessages.error("Karte nicht gefunden");
        }
    }

    public void detailOeffnen(long karteId) {
        String mandat = security.getMandat();
        CardJson karte = service.card(karteId, mandat);
        detailKarteId = karte.id;
        detailStackId = karte.stackId;
        detailTitel = karte.title;
        detailBeschreibung = karte.description;
        detailBasis = karte.description;
        detailRoh = false;
        detailHtml = markdown.render(karte.description);
        detailKommentare = service.comments(karteId, mandat);
        detailVerlauf = BoardVerlauf.aus(karte.description, detailKommentare);
        neuerKommentar = null;
        detailDueDatum = karte.duedate == null ? ""
                : java.time.Instant.parse(karte.duedate).atZone(BoardFrageService.ZONE)
                        .toLocalDate().toString();
        detailLabelIds = karte.labels.stream().map(l -> l.id)
                .collect(java.util.stream.Collectors.toSet());
        detailTagIds = karte.tags.stream().map(t -> t.id)
                .collect(java.util.stream.Collectors.toSet());
        detailThemaId = karte.thema == null ? null : karte.thema.id;
        neuesTag = null;
        // Antwort-Block nur bei offener Rückfrage (Label), sonst stuende er an jeder alten Frage.
        detailFrage = frageService.istOffen(karte)
                ? BoardFrageService.offeneFrage(karte.description).orElse(null)
                : null;
        antwortOption = detailFrage == null ? 0 : detailFrage.empfehlung();
        antwortDetail = null;
    }

    /** Neumodus: der zu fuellende Stapel (Kartendetail als Anlage-Dialog genutzt). */
    private long neuStackId;

    /** Karte 3173: haelt zwei Tabs mit einer neuen Karte auseinander. */
    private String neuKennung;

    /** Lane, in der «+» gedrueckt wurde (Karte 2914): die neue Karte bekommt deren Thema. */
    private String neuLane;

    /** Legt eine Karte im Stapel neu an (Detail-Dialog im Neumodus, Karte 2193 Phase 4). */
    /** Karte 3173: was der Kartendialog zeigt. Eine neue Karte hat noch keine Id, dort zaehlt die Kennung. */
    public String getDetailSchluessel() {
        // Bearbeiten-Modus und Stand der Beschreibung gehoeren dazu: Oeffnet ein zweiter Tab dieselbe Karte, laese JSF
        // den getippten Text sonst nicht mehr, oder er ueberschriebe inzwischen angehaengte Abschnitte.
        return detailKarteId == null ? "neu|" + neuKennung
                : detailKarteId + "|" + detailRoh + "|" + Objects.hashCode(detailBasis);
    }

    /** Karte 3343: Anfang einer Nachricht an Claude zur offenen Karte, geschrieben wird direkt dahinter weiter. */
    public String getDetailClaudeText() {
        String titel = BoardLandkarteService.name(detailKarteId, null, Objects.toString(detailTitel, ""))
                .replaceAll("\\s+", " ").strip();
        if (titel.codePointCount(0, titel.length()) > CLAUDE_TITEL_MAX) {
            titel = titel.substring(0, titel.offsetByCodePoints(0, CLAUDE_TITEL_MAX)).strip() + "…";
        }
        return "Zu Karte " + detailKarteId + (titel.isEmpty() ? ": " : " («" + titel + "»): ");
    }

    public void neuOeffnen(long stackId) {
        neuOeffnen(stackId, "");
    }

    public void neuOeffnen(long stackId, String lane) {
        neuKennung = java.util.UUID.randomUUID().toString();
        neuStackId = stackId;
        neuLane = lane;
        detailThemaId = null;
        detailKarteId = null;
        detailTitel = "";
        detailBeschreibung = "";
        detailBasis = "";
        detailRoh = true;
        detailHtml = "";
        detailKommentare = List.of();
        detailVerlauf = List.of();
        detailStackId = stackId;
        neuerKommentar = null;
        detailDueDatum = "";
        detailLabelIds = java.util.Set.of();
        detailTagIds = java.util.Set.of();
        neuesTag = null;
        detailFrage = null;
        antwortOption = 0;
        antwortDetail = null;
    }

    public void detailSpeichern() {
        String mandat = security.getMandat();
        if (detailKarteId == null) {
            if (detailTitel == null || detailTitel.isBlank()) {
                return;
            }
            CardJson neu = service.createCard(neuStackId, detailTitel.trim(),
                    detailBeschreibung == null || detailBeschreibung.isBlank() ? null
                            : detailBeschreibung.trim(),
                    null, null, mandat);
            if (neuLane != null && !neuLane.isEmpty()) {
                themaAusLane(neu.id, neuLane);
            }
        } else {
            String aktuell = service.card(detailKarteId, mandat).description;
            String neu = zusammenfuehren(detailBasis, detailBeschreibung, aktuell);
            if (neu == null) {
                ch.plaintext.boot.plugins.jsf.FacesMessages.error(
                        "Die Beschreibung wurde inzwischen anderswo geändert. Text kopieren, Karte neu öffnen und erneut einfügen.");
                FacesContext ctx = FacesContext.getCurrentInstance();
                if (ctx != null) {
                    ctx.validationFailed(); // Dialog bleibt offen, der Text geht nicht verloren
                }
                return;
            }
            if (!Objects.equals(aktuell, detailBasis) && !Objects.equals(detailBeschreibung, detailBasis)) {
                ch.plaintext.boot.plugins.jsf.FacesMessages.info(
                        "Inzwischen angehängte Abschnitte wurden übernommen.");
            }
            service.updateCard(boardId, detailStackId, detailKarteId, detailTitel, neu, null, null, mandat);
            service.setDueDate(detailKarteId,
                    detailDueDatum == null || detailDueDatum.isBlank() ? null : detailDueDatum.trim(),
                    mandat);
            detailBeschreibung = neu;
            detailBasis = neu;
            detailRoh = false;
            detailHtml = markdown.render(neu);
            detailVerlauf = BoardVerlauf.aus(neu, detailKommentare);
        }
        laden();
    }

    /**
     * Karte 2840, Konfliktregel beim Speichern der Beschreibung: {@code basis} = Stand beim Oeffnen,
     * {@code bearbeitet} = Text im Formular, {@code aktuell} = Stand in der Datenbank.
     * Unveraendert → aktuell (ein Agenten-Anhang bleibt). Datenbank unveraendert → bearbeitet.
     * Datenbank nur hinten ergaenzt (Agenten haengen nur an) → bearbeitet + Anhang.
     * Sonst {@code null}: echter Konflikt, nichts speichern.
     */
    static String zusammenfuehren(String basis, String bearbeitet, String aktuell) {
        String b = basis == null ? "" : basis;
        String a = aktuell == null ? "" : aktuell;
        String e = bearbeitet == null ? "" : bearbeitet;
        if (e.equals(b) || e.equals(a)) {
            return a;
        }
        if (a.equals(b)) {
            return e;
        }
        if (a.startsWith(b)) {
            String anhang = a.substring(b.length());
            return e.endsWith("\n") || anhang.startsWith("\n") ? e + anhang : e + "\n" + anhang;
        }
        return null;
    }

    /** Karte 2840: zwischen gerenderter Ansicht und Markdown-Rohtext umschalten (an Ort, kein Dialog). */
    public void rohUmschalten() {
        detailRoh = !detailRoh;
        if (!detailRoh) {
            detailHtml = markdown.render(detailBeschreibung);
        }
    }

    /** Label an der geoefneten Karte setzen/entfernen (Dialog, Karte 2824). */
    public void labelUmschalten(long labelId) {
        if (detailKarteId == null) {
            return;
        }
        String mandat = security.getMandat();
        if (detailLabelIds.contains(labelId)) {
            service.removeLabel(boardId, detailStackId, detailKarteId, labelId, mandat);
        } else {
            service.assignLabel(boardId, detailStackId, detailKarteId, labelId, mandat);
        }
        detailLabelIds = service.card(detailKarteId, mandat).labels.stream().map(l -> l.id)
                .collect(java.util.stream.Collectors.toSet());
        laden();
    }

    /** Tag an der geoefneten Karte setzen/entfernen (Dialog-Schalter, Karte 2881). */
    public void tagUmschalten(long tagId) {
        if (detailKarteId == null) {
            return;
        }
        String mandat = security.getMandat();
        service.tagUmschalten(boardId, detailKarteId, tagId, !detailTagIds.contains(tagId), mandat);
        tagsNachladen();
        laden();
    }

    /** Neues Tag on the fly anlegen und an der geoefneten Karte setzen (Dialog, Karte 2881). */
    public void tagNeuAnlegen() {
        if (detailKarteId == null || neuesTag == null || neuesTag.isBlank()) {
            return;
        }
        String mandat = security.getMandat();
        service.setTag(detailKarteId, neuesTag.trim(), mandat);
        neuesTag = null;
        tagsNachladen();
        laden();
    }

    /** Karte 3173: Das Ziel steht in der Sitzung, ein zweiter Tab kann es gewechselt haben. Es gilt nur, was der Knopf zeigte. */
    public void entscheidSendenBySchluessel() {
        if (ZeilenSchluessel.ist(getEntscheidSchluessel())) {
            entscheidSenden();
        } else {
            if (detailKarteId != null) {
                detailOeffnen(detailKarteId);   // die Eingaben gehören zur anderen Karte
            }
            ZeilenSchluessel.fehltMeldung();
        }
    }

    /** Mit Zeit der Frage: Eine neue Frage derselben Karte bekommt nicht die Antwort auf die alte. */
    public String getEntscheidSchluessel() {
        return detailFrage == null ? "" : detailKarteId + "|" + detailFrage.zeit();
    }

    /** Antwort auf die offene Rückfrage aus dem Dialog (Karte 2824): wie die Seite «Entscheide». */
    public void entscheidSenden() {
        if (detailKarteId == null || detailFrage == null || antwortOption < 1) {
            return;
        }
        frageService.entscheiden(detailKarteId, antwortOption, antwortDetail, security.getMandat());
        detailOeffnen(detailKarteId);
        laden();
    }

    /** Nummerierte Antwort-Optionen der offenen Rückfrage als Radio-Items («1. Text»). */
    public java.util.List<jakarta.faces.model.SelectItem> getAntwortOptionenAlsItems() {
        java.util.List<jakarta.faces.model.SelectItem> items = new java.util.ArrayList<>();
        if (detailFrage != null) {
            for (int i = 0; i < detailFrage.optionen().size(); i++) {
                items.add(new jakarta.faces.model.SelectItem(i + 1,
                        (i + 1) + ". " + detailFrage.optionen().get(i)));
            }
        }
        return items;
    }

    public void kommentarSpeichern() {
        if (detailKarteId == null || neuerKommentar == null || neuerKommentar.isBlank()) {
            return;
        }
        service.addComment(detailKarteId, neuerKommentar.trim(), String.valueOf(security.getId()),
                security.getUser(), security.getMandat());
        neuerKommentar = null;
        detailKommentare = service.comments(detailKarteId, security.getMandat());
        detailVerlauf = BoardVerlauf.aus(detailBasis, detailKommentare);
    }

    /** Karte 3173: Das Ziel steht in der Sitzung, ein zweiter Tab kann es gewechselt haben. Gelöscht wird nur, was der Knopf zeigte. */
    public void detailLoeschenBySchluessel() {
        if (ZeilenSchluessel.ist(detailKarteId)) {
            detailLoeschen();
        } else {
            ZeilenSchluessel.fehltMeldung();
        }
    }

    public void detailLoeschen() {
        if (detailKarteId == null) {
            return;
        }
        service.deleteCard(boardId, detailStackId, detailKarteId, security.getMandat());
        detailZu();
        laden();
    }

    public void schliessen() {
        detailZu();
    }

    /** Karte 3173: Mit der Kennung, sonst passte der Schluessel einer neuen Karte in einem anderen Tab wieder. */
    private void detailZu() {
        detailKarteId = null;
        neuKennung = null;
    }

    /** Faelligkeit an der Karte als TT.MM.JJJJ in Zuercher Zeit (Karte 2920: vorher roh in UTC, ein Tag zu frueh). */
    public String datumText(String iso) {
        return iso == null || iso.isBlank() ? "" : java.time.Instant.parse(iso).atZone(BoardFrageService.ZONE)
                .toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
    }

    /** Stack der geoefneten Karte — die Verschieben-Buttons blenden den aktuellen Stapel ab. */
    public long getDetailStackId() {
        return detailStackId;
    }

    // ── Karte 3173: Klicks treffen den angeklickten Eintrag ─
    // Der Knopf schickt seinen Schlüssel mit, gesucht wird nur in dem, was die Seite gerade zeigt. Im Kartendialog
    // gehört die Karte zum Schlüssel, weil ein zweiter Tab inzwischen eine andere geöffnet haben kann.

    public void mobilOeffnenBySchluessel() {
        stapel.stream().filter(s -> ZeilenSchluessel.ist(s.id)).findFirst()
                .ifPresentOrElse(s -> mobilOeffnen(s.id), ZeilenSchluessel::fehltMeldung);
    }

    /** Schlüssel «lane|ziel»: auf- oder zugeklappt, wie der Knopf es zeigte. */
    public void laneUmschaltenBySchluessel() {
        schalten(lanes.stream().map(l -> l.schluessel()).toList(), "",
                s -> lanes.stream().anyMatch(l -> l.offen() && l.schluessel().equals(s)), this::laneUmschalten);
    }

    public void detailOeffnenBySchluessel() {
        stapel.stream().flatMap(s -> s.cards.stream()).filter(k -> ZeilenSchluessel.ist(k.id)).findFirst()
                .ifPresentOrElse(k -> detailOeffnen(k.id), ZeilenSchluessel::fehltMeldung);
    }

    /** Schlüssel «spalte|lane». */
    public void neuOeffnenBySchluessel() {
        for (Lane l : lanes) {
            for (StackJson s : l.stapel()) {
                if (ZeilenSchluessel.ist(s.id + "|" + l.schluessel())) {
                    neuOeffnen(s.id, l.schluessel());
                    return;
                }
            }
        }
        ZeilenSchluessel.fehltMeldung();
    }

    /** Schlüssel «karte|label|ziel». */
    public void labelUmschaltenBySchluessel() {
        schalten(labels.stream().map(BoardLabel::getId).toList(), detailKarteId + "|", detailLabelIds::contains,
                this::labelUmschalten);
    }

    /** Schlüssel «karte|tag|ziel». */
    public void tagUmschaltenBySchluessel() {
        schalten(tags.stream().map(BoardTag::getId).toList(), detailKarteId + "|", detailTagIds::contains,
                this::tagUmschalten);
    }

    /** Schlüssel «karte|spalte». */
    public void verschiebenBySchluessel() {
        stapel.stream().filter(s -> detailKarteId != null && ZeilenSchluessel.ist(detailKarteId + "|" + s.id)).findFirst()
                .ifPresentOrElse(s -> verschieben(detailKarteId, s.id), ZeilenSchluessel::fehltMeldung);
    }

    /** Der Knopf nennt den Zustand, den er setzt. Gilt der schon, bleibt alles, wie es ist. */
    private static <T> void schalten(List<T> sichtbar, String vorne, java.util.function.Predicate<T> ein,
                                     java.util.function.Consumer<T> umschalten) {
        for (T t : sichtbar) {
            if (ZeilenSchluessel.ist(vorne + t + "|" + !ein.test(t))) {
                umschalten.accept(t);
                return;
            }
            if (ZeilenSchluessel.ist(vorne + t + "|" + ein.test(t))) {
                return;
            }
        }
        ZeilenSchluessel.fehltMeldung();
    }
}
