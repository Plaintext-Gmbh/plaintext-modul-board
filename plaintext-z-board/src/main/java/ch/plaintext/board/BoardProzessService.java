/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.settings.ISettingsService;
import org.springframework.ai.mcp.annotation.McpToolParam;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Spalten einrichten und Prozesse mit Wechselregeln (Karte 2914). Einrichten duerfen ADMIN und ROOT in einer echten
 * Anmeldung; die Ausnahme von einer Regel nur ROOT. Aufrufe mit API-Token (MCP, REST) duerfen beides nie: die
 * Agenten-Tokens laufen unter Daniels Benutzer, deshalb zaehlt der Anmeldeweg und nicht nur die Rolle.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BoardProzessService {

    /** Spalten neuer Boards je Mandat, getrennt mit «|»; leer = {@link BoardDeckService#STANDARD_STAPEL}. */
    static final String SETTING_SPALTEN = "board.spalten";

    private final BoardStackRepository stackRepository;
    private final BoardCardRepository cardRepository;
    private final BoardProzessRepository prozessRepository;
    private final BoardProzessRegelRepository regelRepository;
    private final BoardGruppeRepository gruppeRepository;
    private final BoardZugriff zugriff;
    private final PlaintextSecurity security;

    /** Optional: ohne das Settings-Modul (Modul-Tests) gelten die Standard-Spalten. */
    @Autowired(required = false)
    private ISettingsService settings;

    public record RegelInfo(long id, long stackId, String spalte, BoardKriterium kriterium, String wert)
            implements Serializable {

        public String text() {
            return kriterium.getTitel() + (wert == null || wert.isBlank() ? "" : ": " + wert);
        }
    }

    public record ProzessInfo(long id, String titel, boolean aktiv, List<RegelInfo> regeln) implements Serializable {
    }

    /** Neue Regel mit der Spalte als Titel oder Id (MCP). */
    public record RegelNeu(String spalte, String kriterium, @McpToolParam(required = false) String wert) {
    }

    // ── Rechte ─────────────────────────────────────────────

    /** Echte Anmeldung an der App: kein API-Token (SCOPE_*), keine uebernommene Identitaet. */
    private boolean echteAnmeldung() {
        Authentication a = security.getAuthentication();
        return a != null && a.isAuthenticated() && !security.isImpersonating()
                && a.getAuthorities().stream().noneMatch(g -> String.valueOf(g.getAuthority()).startsWith("SCOPE_"));
    }

    public boolean darfEinrichten() {
        return echteAnmeldung() && (security.ifGranted("ADMIN") || security.ifGranted("ROOT"));
    }

    public boolean darfAusnahme() {
        return echteAnmeldung() && security.ifGranted("ROOT");
    }

    private void nurEinrichter() {
        if (!darfEinrichten()) {
            throw new SecurityException("Spalten und Prozesse richtet nur ein angemeldeter Administrator ein");
        }
    }

    // ── Wechsel pruefen ────────────────────────────────────

    /**
     * Prueft die aktiven Regeln fuer den Wechsel der Karte nach {@code ziel}: alle Spalten, die der Wechsel
     * vorwaerts betritt oder ueberspringt. Rueckwaerts und innerhalb der Spalte gilt keine Regel. Kommt die Karte
     * von einem anderen Board, gelten alle Spalten bis zum Ziel.
     *
     * @throws BoardRegelVerletzung wenn etwas fehlt
     */
    public void pruefen(BoardCard karte, BoardStack ziel) {
        List<String> gruende = fehlend(karte, ziel);
        if (!gruende.isEmpty()) {
            throw new BoardRegelVerletzung(ziel.getTitle(), gruende);
        }
    }

    /** Was fuer den Wechsel noch fehlt; leer = frei. */
    public List<String> fehlend(BoardCard karte, BoardStack ziel) {
        long boardId = ziel.getBoard().getId();
        List<BoardProzessRegel> regeln = regelRepository.findByProzessBoardIdAndProzessAktivTrueOrderById(boardId);
        if (regeln.isEmpty()) {
            return List.of();
        }
        List<Long> folge = folge(boardId).stream().map(BoardStack::getId).toList();
        int von = karte.getStack() == null ? -1 : folge.indexOf(karte.getStack().getId());
        int nach = folge.indexOf(ziel.getId());
        return regeln.stream()
                .filter(r -> {
                    int i = folge.indexOf(r.getStack().getId());
                    return i > von && i <= nach;
                })
                .map(r -> r.getKriterium().fehlt(karte, r.getWert()))
                .filter(java.util.Objects::nonNull).distinct().toList();
    }

    private List<BoardStack> folge(long boardId) {
        return stackRepository.findByBoardIdOrderBySortIndex(boardId);
    }

    // ── Spalten ────────────────────────────────────────────

    @Transactional
    public void spalteAnlegen(long boardId, String titel, String mandat) {
        nurEinrichter();
        List<BoardStack> folge = folge(zugriff.board(boardId, mandat).getId());
        BoardStack s = new BoardStack();
        s.setBoard(zugriff.board(boardId, mandat));
        s.setTitle(spaltenTitel(titel));
        s.setSortIndex(folge.stream().mapToInt(BoardStack::getSortIndex).max().orElse(-1) + 1);
        stackRepository.save(s);
    }

    /** Titel und WIP-Limit; die Id bleibt, darum laufen deck-CLI und Agenten nach dem Umbenennen weiter. */
    @Transactional
    public void spalteAendern(long boardId, long stackId, String titel, Integer wipLimit, String mandat) {
        nurEinrichter();
        BoardStack s = spalte(boardId, stackId, mandat);
        s.setTitle(spaltenTitel(titel));
        s.setWipLimit(wipLimit == null || wipLimit < 1 ? null : wipLimit);
    }

    /** Titel und WIP-Limit mehrerer Spalten, alle oder keine (Karte 3406). */
    @Transactional
    public void spaltenAendern(long boardId, List<SpalteNeu> spalten, String mandat) {
        nurEinrichter();
        spalten.forEach(s -> spalteAendern(boardId, s.id(), s.titel(), s.wip(), mandat));
    }

    public record SpalteNeu(long id, String titel, Integer wip) {
    }

    /** Eine Position nach links ({@code -1}) oder rechts ({@code 1}); am Rand passiert nichts. */
    @Transactional
    public void spalteSchieben(long boardId, long stackId, int richtung, String mandat) {
        nurEinrichter();
        BoardStack s = spalte(boardId, stackId, mandat);
        List<BoardStack> folge = new ArrayList<>(folge(boardId));
        int von = folge.indexOf(s);
        int nach = von + Integer.signum(richtung);
        if (nach < 0 || nach >= folge.size()) {
            return;
        }
        Collections.swap(folge, von, nach);
        for (int i = 0; i < folge.size(); i++) {
            folge.get(i).setSortIndex(i);
        }
    }

    /** Nur eine leere Spalte ohne Regeln, damit keine Karte und keine Regel verloren geht. */
    @Transactional
    public void spalteLoeschen(long boardId, long stackId, String mandat) {
        nurEinrichter();
        BoardStack s = spalte(boardId, stackId, mandat);
        int karten = cardRepository.findByStackIdOrderBySortIndex(stackId).size();
        if (karten > 0) {
            throw new IllegalArgumentException("Spalte «" + s.getTitle() + "» enthält noch " + karten + " Karten");
        }
        if (!regelRepository.findByStackId(stackId).isEmpty()) {
            throw new IllegalArgumentException("Spalte «" + s.getTitle() + "» wird in einem Prozess verwendet");
        }
        // Karte 2913: Gruppen der Spalte gehen mit; Karten, die inzwischen woanders liegen, verlieren nur den Verweis
        List<BoardGruppe> gruppen = gruppeRepository.findByStackId(stackId);
        cardRepository.findByBoardId(boardId).stream().filter(k -> gruppen.contains(k.getGruppe()))
                .forEach(k -> k.setGruppe(null));
        gruppeRepository.deleteAll(gruppen);
        stackRepository.delete(s);
    }

    /** Merkt die Spalten dieses Boards als Vorgabe fuer neue Boards des Mandats. */
    @Transactional
    public void alsVorgabeMerken(long boardId, String mandat) {
        nurEinrichter();
        zugriff.board(boardId, mandat);
        if (settings == null) {
            throw new IllegalStateException("Einstellungen nicht verfügbar");
        }
        settings.setSetting(SETTING_SPALTEN, mandat,
                String.join("|", folge(boardId).stream().map(BoardStack::getTitle).toList()), "STRING",
                "Board: Spalten neuer Boards, getrennt mit | (Karte 2914)");
    }

    /** Spalten fuer ein neues Board im Mandat. */
    public List<String> vorgabeSpalten(String mandat) {
        String wert = settings == null ? null : settings.getString(SETTING_SPALTEN, mandat);
        List<String> titel = wert == null ? List.of()
                : Arrays.stream(wert.split("\\|")).map(String::trim).filter(t -> !t.isEmpty()).toList();
        return titel.isEmpty() ? BoardDeckService.STANDARD_STAPEL : titel;
    }

    private BoardStack spalte(long boardId, long stackId, String mandat) {
        zugriff.board(boardId, mandat);
        return zugriff.stack(boardId, stackId);
    }

    private static String spaltenTitel(String titel) {
        String t = titel == null ? "" : titel.trim();
        if (t.isEmpty() || t.length() > 100 || t.contains("|")) {
            throw new IllegalArgumentException("Spaltentitel: 1 bis 100 Zeichen, ohne «|»");
        }
        return t;
    }

    // ── Prozesse ───────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ProzessInfo> prozesse(long boardId, String mandat) {
        zugriff.board(boardId, mandat);
        return prozessRepository.findByBoardIdOrderById(boardId).stream().map(this::info).toList();
    }

    private ProzessInfo info(BoardProzess p) {
        return new ProzessInfo(p.getId(), p.getTitle(), p.isAktiv(),
                regelRepository.findByProzessIdOrderById(p.getId()).stream()
                        .sorted(java.util.Comparator.comparingInt(r -> r.getStack().getSortIndex()))
                        .map(r -> new RegelInfo(r.getId(), r.getStack().getId(), r.getStack().getTitle(),
                                r.getKriterium(), r.getWert()))
                        .toList());
    }

    /**
     * Legt einen Prozess mit Regeln an, auch fuer Agenten (MCP). Das kann nur verschaerfen: aendern, ausschalten und
     * loeschen gehen ausschliesslich auf der Board-Seite.
     */
    @Transactional
    public ProzessInfo prozessAnlegen(long boardId, String titel, List<RegelNeu> regeln, boolean aktiv,
                                      String mandat) {
        Board board = zugriff.board(boardId, mandat);
        if (titel == null || titel.isBlank()) {
            throw new IllegalArgumentException("titel darf nicht leer sein");
        }
        BoardProzess p = new BoardProzess();
        p.setBoard(board);
        p.setTitle(titel.trim());
        p.setAktiv(aktiv);
        prozessRepository.save(p);
        List<BoardStack> folge = folge(boardId);
        for (RegelNeu r : regeln == null ? List.<RegelNeu>of() : regeln) {
            BoardStack s = folge.stream()
                    .filter(x -> x.getTitle().equalsIgnoreCase(r.spalte()) || x.getId().toString().equals(r.spalte()))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Spalte '" + r.spalte()
                            + "' gibt es nicht auf Board " + boardId));
            regelSpeichern(p, s, kriterium(r.kriterium()), r.wert());
        }
        return info(p);
    }

    private static BoardKriterium kriterium(String name) {
        try {
            return BoardKriterium.valueOf(String.valueOf(name).trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("kriterium '" + name + "' unbekannt, erlaubt: "
                    + BoardKriterium.namen());
        }
    }

    private void regelSpeichern(BoardProzess p, BoardStack s, BoardKriterium kriterium, String wert) {
        String v = wert == null || wert.isBlank() ? null : wert.trim();
        if (v == null && kriterium.isWertNoetig()) {
            throw new IllegalArgumentException("«" + kriterium.getTitel() + "» braucht einen Wert");
        }
        BoardProzessRegel r = new BoardProzessRegel();
        r.setProzess(p);
        r.setStack(s);
        r.setKriterium(kriterium);
        r.setWert(v);
        regelRepository.save(r);
    }

    @Transactional
    public void regelAnlegen(long prozessId, long stackId, BoardKriterium kriterium, String wert, String mandat) {
        nurEinrichter();
        BoardProzess p = prozess(prozessId, mandat);
        regelSpeichern(p, zugriff.stack(p.getBoard().getId(), stackId), kriterium, wert);
    }

    @Transactional
    public void regelLoeschen(long regelId, String mandat) {
        nurEinrichter();
        BoardProzessRegel r = zugriff.regel(regelId);
        prozess(r.getProzess().getId(), mandat);
        regelRepository.delete(r);
    }

    @Transactional
    public void prozessSchalten(long prozessId, boolean aktiv, String mandat) {
        nurEinrichter();
        BoardProzess p = prozess(prozessId, mandat);
        p.setAktiv(aktiv);
        log.info("Board-Prozess {} «{}» {} durch {}", p.getId(), p.getTitle(), aktiv ? "ein" : "aus",
                security.getId());
    }

    @Transactional
    public void prozessLoeschen(long prozessId, String mandat) {
        nurEinrichter();
        BoardProzess p = prozess(prozessId, mandat);
        regelRepository.deleteAll(regelRepository.findByProzessIdOrderById(prozessId));
        prozessRepository.delete(p);
    }

    private BoardProzess prozess(long prozessId, String mandat) {
        BoardProzess p = zugriff.prozess(prozessId);
        zugriff.board(p.getBoard().getId(), mandat);
        return p;
    }
}
