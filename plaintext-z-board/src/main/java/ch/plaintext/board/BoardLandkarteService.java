/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import org.springframework.ai.mcp.annotation.McpToolParam;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Landkarte des Boards fuer das Refinement per Stimme (Karte 2913): Spalte, Gruppe, Karte, mit kurzen Namen. Nur die
 * KI schreibt sie (MCP). Karten einordnen und Kurznamen gelten als kleine Anpassung; Gruppen anlegen, umbenennen oder
 * entfernen aendert Daniels Kopfbild und braucht sein Okay. Jede Aenderung legt eine Version mit Grund ab.
 */
@Service
@RequiredArgsConstructor
public class BoardLandkarteService {

    static final String OHNE_GRUPPE = "ohne Gruppe";

    private final BoardStackRepository stackRepository;
    private final BoardCardRepository cardRepository;
    private final BoardGruppeRepository gruppeRepository;
    private final BoardLandkarteRepository landkarteRepository;
    private final BoardBriefingRepository briefingRepository;
    private final BoardZugriff zugriff;

    public record Karte(long id, String name) implements Serializable {
    }

    /** {@code karten} nur auf Ebene 3, sonst null. */
    public record Gruppe(String name, int anzahl, List<Karte> karten) implements Serializable {
    }

    public record Spalte(String name, int anzahl, List<Gruppe> gruppen) implements Serializable {
    }

    public record Landkarte(int version, List<Spalte> spalten) implements Serializable {
    }

    /** {@code required = false}: sonst macht das MCP-Schema jedes Feld zur Pflicht. */
    public record KarteNeu(Long id, @McpToolParam(required = false) String kurzname) {
    }

    /** Aenderung an einer Gruppe; {@code neuerName} benennt um, {@code entfernen} loest sie auf. */
    public record GruppeNeu(String spalte, String gruppe, @McpToolParam(required = false) String neuerName,
                            @McpToolParam(required = false) Boolean entfernen,
                            @McpToolParam(required = false) List<KarteNeu> karten) {
    }

    public record Briefing(long id, String titel, Date datum, String inhalt, int besprochen, int verschoben, int neu)
            implements Serializable {
    }

    // ── Lesen ──────────────────────────────────────────────

    /**
     * @param ebene 1 = Spalten, 2 = mit Gruppen, 3 = mit Karten
     * @param seit  Beginn der Sitzung; die Spalte «done» zeigt nur seither geaenderte Karten, ohne Angabe
     *              ist sie leer
     */
    @Transactional(readOnly = true)
    public Landkarte landkarte(long boardId, int ebene, String spalte, Instant seit, String mandat) {
        zugriff.board(boardId, mandat);
        List<BoardStack> folge = stackRepository.findByBoardIdOrderBySortIndex(boardId);
        List<BoardGruppe> gruppen = gruppeRepository.findByBoardIdOrderBySortIndexAscIdAsc(boardId);
        List<Spalte> spalten = new ArrayList<>();
        for (BoardStack s : folge) {
            if (spalte != null && !spalte.isBlank() && !s.getTitle().equalsIgnoreCase(spalte.trim())) {
                continue;
            }
            boolean erledigt = "done".equalsIgnoreCase(s.getTitle());
            List<BoardCard> karten = cardRepository.findByStackIdOrderBySortIndex(s.getId()).stream()
                    .filter(k -> !k.isArchived())
                    // ponytail: letzte Aenderung statt Zeitpunkt des Wechsels; genauer erst mit einem Wechselprotokoll
                    .filter(k -> !erledigt || seit != null && k.getLastModifiedDate() != null
                            && !k.getLastModifiedDate().toInstant().isBefore(seit))
                    .toList();
            spalten.add(new Spalte(s.getTitle(), karten.size(),
                    ebene < 2 ? null : gruppen(s, gruppen, karten, ebene > 2)));
        }
        return new Landkarte(version(boardId), spalten);
    }

    private static List<Gruppe> gruppen(BoardStack s, List<BoardGruppe> alle, List<BoardCard> karten, boolean mitKarten) {
        List<Gruppe> ergebnis = new ArrayList<>();
        List<BoardCard> rest = new ArrayList<>(karten);
        for (BoardGruppe g : alle) {
            if (g.getStack().getId().equals(s.getId())) {
                List<BoardCard> drin = karten.stream().filter(k -> k.getGruppe() != null
                        && k.getGruppe().getId().equals(g.getId())).toList();
                rest.removeAll(drin);
                ergebnis.add(gruppe(g.getTitle(), drin, mitKarten));
            }
        }
        if (!rest.isEmpty()) {
            ergebnis.add(gruppe(OHNE_GRUPPE, rest, mitKarten));
        }
        return ergebnis;
    }

    private static Gruppe gruppe(String name, List<BoardCard> karten, boolean mitKarten) {
        return new Gruppe(name, karten.size(), !mitKarten ? null
                : karten.stream().map(k -> new Karte(k.getId(), name(k))).toList());
    }

    /** Kurzname, sonst der Titel ohne die angehaengte Nummer. */
    private static String name(BoardCard k) {
        return name(k.getId(), k.getKurzname(), k.getTitle());
    }

    static String name(Long id, String kurzname, String titel) {
        return kurzname != null ? kurzname : String.valueOf(titel).replaceFirst("-" + id + "$", "");
    }

    private int version(long boardId) {
        return landkarteRepository.findByBoardIdOrderByVersionNrDesc(boardId).stream().findFirst()
                .map(BoardLandkarte::getVersionNr).orElse(0);
    }

    /** Gruppentitel des Boards fuer den Filter, in der Reihenfolge der Landkarte, ohne Doppel. */
    @Transactional(readOnly = true)
    public List<String> gruppenTitel(long boardId, String mandat) {
        zugriff.board(boardId, mandat);
        return gruppeRepository.findByBoardIdOrderBySortIndexAscIdAsc(boardId).stream().map(BoardGruppe::getTitle)
                .distinct().toList();
    }

    // ── Schreiben (nur MCP) ────────────────────────────────

    @Transactional
    public Landkarte aendern(long boardId, List<GruppeNeu> aenderungen, String grund, boolean okDaniel, String mandat) {
        Board board = zugriff.board(boardId, mandat);
        if (aenderungen == null || aenderungen.isEmpty() || grund == null || grund.isBlank()) {
            throw new IllegalArgumentException("gruppen und grund sind Pflicht");
        }
        for (GruppeNeu a : aenderungen) {
            aendern(board, a, okDaniel, mandat);
        }
        Landkarte neu = landkarte(boardId, 3, null, null, mandat);
        BoardLandkarte v = new BoardLandkarte();
        v.setBoard(board);
        v.setVersionNr(neu.version() + 1);
        v.setGrund(grund.trim());
        v.setInhalt(text(neu));
        landkarteRepository.save(v);
        return new Landkarte(v.getVersionNr(), neu.spalten());
    }

    private void aendern(Board board, GruppeNeu a, boolean okDaniel, String mandat) {
        BoardStack s = stackRepository.findByBoardIdOrderBySortIndex(board.getId()).stream()
                .filter(x -> x.getTitle().equalsIgnoreCase(a.spalte())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Spalte '" + a.spalte() + "' gibt es nicht"));
        List<BoardGruppe> inSpalte = gruppeRepository.findByStackId(s.getId());
        String titel = titel(a.gruppe());
        BoardGruppe g = inSpalte.stream().filter(x -> x.getTitle().equalsIgnoreCase(titel)).findFirst().orElse(null);
        boolean umbau = g == null || Boolean.TRUE.equals(a.entfernen()) || a.neuerName() != null && !a.neuerName().isBlank();
        if (umbau && !okDaniel) {
            throw new IllegalArgumentException("Gruppe «" + titel + "» in «" + s.getTitle() + "» anlegen, umbenennen "
                    + "oder entfernen braucht Daniels Okay: erst fragen, dann mit okDaniel=true. Nichts geändert.");
        }
        if (Boolean.TRUE.equals(a.entfernen())) {
            if (g != null) {
                BoardGruppe weg = g;
                cardRepository.findByBoardId(board.getId()).stream()
                        .filter(k -> k.getGruppe() != null && Objects.equals(k.getGruppe().getId(), weg.getId()))
                        .forEach(k -> k.setGruppe(null));
                gruppeRepository.delete(g);
            }
            return;
        }
        if (g == null) {
            g = new BoardGruppe();
            g.setBoard(board);
            g.setStack(s);
            g.setTitle(titel);
            g.setSortIndex(inSpalte.stream().mapToInt(BoardGruppe::getSortIndex).max().orElse(-1) + 1);
            gruppeRepository.save(g);
        }
        if (a.neuerName() != null && !a.neuerName().isBlank()) {
            g.setTitle(titel(a.neuerName()));
        }
        for (KarteNeu k : a.karten() == null ? List.<KarteNeu>of() : a.karten()) {
            einordnen(board, s, g, k);
        }
    }

    private void einordnen(Board board, BoardStack s, BoardGruppe g, KarteNeu k) {
        if (k.id() == null) {
            throw new IllegalArgumentException("Karte ohne id");
        }
        BoardCard karte = zugriff.cardAufBoard(board.getId(), k.id());
        if (!karte.getStack().getId().equals(s.getId())) {
            throw new IllegalArgumentException("Karte " + k.id() + " liegt in «" + karte.getStack().getTitle()
                    + "», nicht in «" + s.getTitle() + "»");
        }
        karte.setGruppe(g);
        if (k.kurzname() != null && !k.kurzname().isBlank()) {
            karte.setKurzname(titel(k.kurzname()));
        }
    }

    private static String titel(String t) {
        String v = t == null ? "" : t.trim();
        if (v.isEmpty() || v.length() > 60) {
            throw new IllegalArgumentException("Namen der Landkarte: 1 bis 60 Zeichen, kurz und sprechbar");
        }
        return v;
    }

    private static String text(Landkarte l) {
        return l.spalten().stream().filter(s -> s.anzahl() > 0).map(s -> "## " + s.name() + "\n"
                + s.gruppen().stream().map(g -> "- " + g.name() + ": " + g.karten().stream()
                        .map(k -> k.name() + " (" + k.id() + ")").collect(Collectors.joining(", ")))
                .collect(Collectors.joining("\n"))).collect(Collectors.joining("\n\n"));
    }

    // ── Briefing-Doku ──────────────────────────────────────

    @Transactional
    public Briefing briefingAblegen(long boardId, String titel, String inhalt, int besprochen, int verschoben, int neu,
                                    String mandat) {
        if (titel == null || titel.isBlank() || inhalt == null || inhalt.isBlank()) {
            throw new IllegalArgumentException("titel und inhalt sind Pflicht");
        }
        BoardBriefing b = new BoardBriefing();
        b.setBoard(zugriff.board(boardId, mandat));
        b.setTitle(titel.trim());
        b.setInhalt(inhalt.trim());
        b.setBesprochen(besprochen);
        b.setVerschoben(verschoben);
        b.setNeu(neu);
        return briefing(briefingRepository.save(b));
    }

    /** Neueste zuerst. */
    @Transactional(readOnly = true)
    public List<Briefing> briefings(long boardId, String mandat) {
        zugriff.board(boardId, mandat);
        return briefingRepository.findByBoardIdOrderByIdDesc(boardId).stream()
                .map(BoardLandkarteService::briefing).toList();
    }

    private static Briefing briefing(BoardBriefing b) {
        return new Briefing(b.getId(), b.getTitle(), b.getCreatedDate(), b.getInhalt(), b.getBesprochen(),
                b.getVerschoben(), b.getNeu());
    }
}
