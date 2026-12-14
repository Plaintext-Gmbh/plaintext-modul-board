/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardDeckJson.CardJson;
import ch.plaintext.board.BoardDeckJson.CommentJson;
import ch.plaintext.board.BoardDeckJson.StackJson;
import jakarta.faces.context.FacesContext;
import lombok.Getter;
import lombok.Setter;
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

    /** Karte 2859, nur Handy: offene Spalte; null = Spaltenuebersicht mit Fuellstand (am PC ohne Wirkung, CSS). */
    @Getter
    private Long mobilStackId;

    // ── Kartendetail ───────────────────────────────────────

    @Getter
    private Long detailKarteId;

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
                detailKarteId = null;
            }
            boardId = boards.stream().mapToLong(b -> b.id).min().orElseThrow();
        }
        BoardJson b = service.board(boardId, mandat);
        boardTitel = b.title;
        labels = labelRepository.findByBoardId(boardId);
        tags = tagRepository.findByBoardId(boardId);
        List<StackJson> roh = service.stacks(boardId, mandat);
        anzahlUngefiltert = new HashMap<>();
        for (StackJson s : roh) {
            anzahlUngefiltert.put(s.id, s.cards.size());
        }
        stapel = roh.stream()
                .map(s -> {
                    StackJson j = new StackJson();
                    j.id = s.id;
                    j.title = s.title;
                    j.order = s.order;
                    j.wipLimit = s.wipLimit;
                    j.cards = s.cards.stream().filter(this::passtFilter).toList();
                    return j;
                })
                .toList();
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

    /** WIP-Pruefung auf dem UNgefilterten Bestand: Ueberschreitung darf der Filter nicht verstecken. */
    public boolean wipUeberschritten(StackJson stapel) {
        return stapel.wipLimit != null
                && anzahlUngefiltert.getOrDefault(stapel.id, 0) > stapel.wipLimit;
    }

    // ── Aktionen ───────────────────────────────────────────

    /** Board-Auswahl in der Kopfzeile (Karte 2841): Label-Filter gilt nur fuer das alte Board. */
    public void boardWechseln() {
        filterLabelId = null;
        filterTagId = null;
        detailKarteId = null;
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

    /** Drag and Drop (board.js) und Verschieben-Buttons im Kartendetail. */
    public void verschieben(long karteId, long zielStackId) {
        String mandat = security.getMandat();
        int ende = service.cards(boardId, zielStackId, mandat).size();
        service.moveCard(karteId, zielStackId, ende, mandat);
        if (detailKarteId != null && detailKarteId == karteId) {
            detailKommentare = service.comments(karteId, mandat);
        }
        laden();
    }

    /**
     * Einstieg fuer den remoteCommand: Parameter 'karte', 'ziel' und (Karte 2859) 'vor' = Karte, vor die
     * sie kommt; leer = ans Ende. So sortiert Ziehen auch innerhalb der Spalte (Priorisieren).
     */
    public void verschiebenParam() {
        FacesContext ctx = FacesContext.getCurrentInstance();
        if (ctx == null) {
            return;
        }
        Map<String, String> params = ctx.getExternalContext().getRequestParameterMap();
        String vor = params.get("vor");
        service.einreihen(Long.parseLong(params.get("karte")), Long.parseLong(params.get("ziel")),
                vor == null || vor.isBlank() ? null : Long.valueOf(vor), security.getMandat());
        laden();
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
        neuesTag = null;
        // Antwort-Block nur bei offener Rückfrage (Label), sonst stuende er an jeder alten Frage.
        detailFrage = frageService.istOffen(karte)
                ? BoardFrageService.letzteFrage(karte.description).orElse(null)
                : null;
        antwortOption = detailFrage == null ? 0 : detailFrage.empfehlung();
        antwortDetail = null;
    }

    /** Neumodus: der zu fuellende Stapel (Kartendetail als Anlage-Dialog genutzt). */
    private long neuStackId;

    /** Legt eine Karte im Stapel neu an (Detail-Dialog im Neumodus, Karte 2193 Phase 4). */
    public void neuOeffnen(long stackId) {
        neuStackId = stackId;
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
            service.createCard(neuStackId, detailTitel.trim(),
                    detailBeschreibung == null || detailBeschreibung.isBlank() ? null
                            : detailBeschreibung.trim(),
                    null, null, mandat);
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
        detailTagIds = service.card(detailKarteId, mandat).tags.stream().map(t -> t.id)
                .collect(java.util.stream.Collectors.toSet());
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
        detailTagIds = service.card(detailKarteId, mandat).tags.stream().map(t -> t.id)
                .collect(java.util.stream.Collectors.toSet());
        laden();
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

    public void detailLoeschen() {
        if (detailKarteId == null) {
            return;
        }
        service.deleteCard(boardId, detailStackId, detailKarteId, security.getMandat());
        detailKarteId = null;
        laden();
    }

    public void schliessen() {
        detailKarteId = null;
    }

    /** Stack der geoefneten Karte — die Verschieben-Buttons blenden den aktuellen Stapel ab. */
    public long getDetailStackId() {
        return detailStackId;
    }
}
