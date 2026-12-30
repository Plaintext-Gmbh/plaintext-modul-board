/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.table.TableState;
import ch.plaintext.boot.table.TableStateStore;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Karte 3406: Was die Seite «Kanban» zeigt, in wenigen Abfragen ohne die langen Beschreibungen, und was sie sich je Person und
 * Mandat merkt (Swimlanes, «Erledigte ausblenden»). Die Spalte «done» wird ausgeblendet gar nicht erst gelesen (Karte 3374).
 */
@Service
@RequiredArgsConstructor
public class BoardAnsichtService {

    private static final String ERLEDIGTE = "board-erledigte";
    private static final Set<String> LANE_MODI = Set.of("AUS", "EINE", "ALLE");

    private final BoardRepository boards;
    private final BoardStackRepository spalten;
    private final BoardCardRepository karten;
    private final BoardLabelRepository labels;
    private final BoardTagRepository tags;
    private final BoardLandkarteService landkarte;
    private final BoardZugriff zugriff;
    private final ObjectProvider<TableStateStore> ablage;

    /** Leerer Wert = kein Filter. Ein Label oder Tag, das es nicht gibt, trifft nichts, nie alles. */
    public record Filter(String suche, String label, String tag, String gruppe, boolean bild) {

        boolean aktiv() {
            return bild || !suche.isBlank() || !label.isBlank() || !tag.isBlank() || !gruppe.isBlank();
        }
    }

    public record Eintrag(long id, String titel) {
    }

    /** {@code farbe}: Hexziffern ohne «#», geprüft, die Seite setzt sie als Stil. */
    public record Etikett(long id, String titel, String farbe) {

        static Etikett of(BoardLabel l) {
            return new Etikett(l.getId(), l.getTitle(), l.getColor() != null && l.getColor().matches("[0-9a-fA-F]{3,8}") ? l.getColor() : "999999");
        }
    }

    /** {@code gesamt}: Karten ohne Filter, daran misst sich das WIP-Limit. */
    public record Spalte(long id, String titel, Integer wip, long gesamt) {
    }

    public record Karte(long id, String titel, long spalte, String gruppe, List<Long> labels, List<Long> tags, Long thema, String faellig) {
    }

    /** {@code modus} AUS, EINE oder ALLE; {@code zu}: zugeklappte Lanes bei ALLE; {@code offen}: die offene bei EINE. */
    public record Lanes(String modus, Set<String> zu, String offen) {
    }

    public record Ansicht(long id, String titel, List<Eintrag> boards, List<Etikett> labels, List<Eintrag> tags, List<String> gruppen,
                          List<Spalte> spalten, List<Karte> karten, long trefferInDone, boolean ohneErledigte, Lanes lanes) {
    }

    // ---- Lesen ----

    /** Das gewünschte Board, sonst das älteste des Mandats (Karte 2824, 2841); null, wenn das Mandat keines hat. */
    @Transactional(readOnly = true)
    public Ansicht ansicht(Long wunsch, Filter f, String mandat) {
        List<Board> alle = boards.findByMandat(mandat).stream().sorted(Comparator.comparing(Board::getId)).toList();
        if (alle.isEmpty()) {
            return null;
        }
        Board b = alle.stream().filter(x -> x.getId().equals(wunsch)).findFirst().orElse(alle.getFirst());
        long id = b.getId();
        boolean ohneErledigte = "an".equals(stand(ERLEDIGTE).get("an"));
        List<BoardStack> folge = spalten.findByBoardIdOrderBySortIndex(id);
        Set<Long> versteckt = folge.stream().filter(s -> ohneErledigte && BoardKartenText.istDone(s.getTitle())).map(BoardStack::getId)
                .collect(Collectors.toSet());
        List<Long> gelesen = folge.stream().map(BoardStack::getId).filter(s -> f.aktiv() || !versteckt.contains(s)).toList();
        List<Karte> treffer = karten(id, gelesen, f);
        Map<Long, Long> gesamt = gesamt(id);
        return new Ansicht(id, b.getTitle(), alle.stream().map(x -> new Eintrag(x.getId(), x.getTitle())).toList(), labels(id), tags(id),
                landkarte.gruppenTitel(id, mandat),
                folge.stream().filter(s -> !versteckt.contains(s.getId()))
                        .map(s -> new Spalte(s.getId(), s.getTitle(), s.getWipLimit(), gesamt.getOrDefault(s.getId(), 0L))).toList(),
                treffer.stream().filter(k -> !versteckt.contains(k.spalte())).toList(),
                treffer.stream().filter(k -> versteckt.contains(k.spalte())).count(), ohneErledigte, lanes(id));
    }

    private List<Karte> karten(long board, List<Long> gelesen, Filter f) {
        if (gelesen.isEmpty()) {
            return List.of();
        }
        Map<Long, List<Long>> labelsJe = jeKarte(karten.labelsJeKarte(board));
        Map<Long, List<Long>> tagsJe = jeKarte(karten.tagsJeKarte(board));
        Predicate<BoardCardRepository.Kurz> passt = k -> true;
        if (!f.label().isBlank()) {
            passt = passt.and(k -> labelsJe.getOrDefault(k.getId(), List.of()).contains(id(f.label())));
        }
        if (!f.tag().isBlank()) {
            passt = passt.and(k -> tagsJe.getOrDefault(k.getId(), List.of()).contains(id(f.tag())));
        }
        if (!f.gruppe().isBlank()) {
            passt = passt.and(k -> f.gruppe().equals(gruppe(k)));
        }
        if (f.bild()) {
            Set<Long> mitBild = karten.findMitBildverweis(board).stream().filter(k -> !BoardKartenText.bildIds(k.getDescription()).isEmpty())
                    .map(BoardCardRepository.MitDiagramm::getId).collect(Collectors.toCollection(HashSet::new));
            passt = passt.and(k -> mitBild.contains(k.getId()));
        }
        return karten.findKurz(gelesen, BoardListeService.muster(f.suche())).stream().filter(passt)
                .map(k -> new Karte(k.getId(), k.getTitle(), k.getStackId(), gruppe(k), labelsJe.getOrDefault(k.getId(), List.of()),
                        tagsJe.getOrDefault(k.getId(), List.of()), k.getThemaId(), BoardKartenText.tag(k.getDueDate())))
                .toList();
    }

    /** Die Gruppe der Landkarte zählt nur, solange die Karte in deren Spalte liegt (Karte 2913). */
    private static String gruppe(BoardCardRepository.Kurz k) {
        return Objects.equals(k.getGruppeStackId(), k.getStackId()) ? k.getGruppe() : null;
    }

    /** Eine Id aus der Adresse; was keine ist, trifft nichts. */
    private static Long id(String wert) {
        return wert.strip().matches("\\d{1,18}") ? Long.valueOf(wert.strip()) : Long.valueOf(-1);
    }

    private static java.util.stream.Stream<long[]> paare(List<Object[]> zeilen) {
        return zeilen.stream().map(z -> new long[]{((Number) z[0]).longValue(), ((Number) z[1]).longValue()});
    }

    private static Map<Long, List<Long>> jeKarte(List<Object[]> zeilen) {
        Map<Long, List<Long>> r = new HashMap<>();
        paare(zeilen).forEach(p -> r.computeIfAbsent(p[0], k -> new ArrayList<>()).add(p[1]));
        return r;
    }

    /** Alle Labels des Boards; der Aufrufer hat das Board im Mandat geprüft. */
    List<Etikett> labels(long board) {
        return labels.findByBoardId(board).stream().map(Etikett::of).toList();
    }

    List<Eintrag> tags(long board) {
        return tags.findByBoardId(board).stream().map(t -> new Eintrag(t.getId(), t.getTitle())).toList();
    }

    @Transactional(readOnly = true)
    public List<Long> boardIds(String mandat) {
        return boards.findByMandat(mandat).stream().map(Board::getId).toList();
    }

    @Transactional(readOnly = true)
    public List<Eintrag> spalten(long board, String mandat) {
        zugriff.board(board, mandat);
        return spalten.findByBoardIdOrderBySortIndex(board).stream().map(s -> new Eintrag(s.getId(), s.getTitle())).toList();
    }

    @Transactional(readOnly = true)
    public List<Spalte> spaltenMitAnzahl(long board, String mandat) {
        zugriff.board(board, mandat);
        Map<Long, Long> gesamt = gesamt(board);
        return spalten.findByBoardIdOrderBySortIndex(board).stream()
                .map(s -> new Spalte(s.getId(), s.getTitle(), s.getWipLimit(), gesamt.getOrDefault(s.getId(), 0L))).toList();
    }

    private Map<Long, Long> gesamt(long board) {
        return paare(karten.zaehleJeSpalte(board)).collect(Collectors.toMap(p -> p[0], p -> p[1]));
    }

    // ---- Je Person gemerkt ----

    private Map<String, String> stand(String seite) {
        TableStateStore a = ablage.getIfAvailable();
        return a == null ? Map.of() : a.load(seite).getPageState();
    }

    private void merke(String seite, Map<String, String> werte) {
        TableStateStore a = ablage.getIfAvailable();
        if (a != null) {
            TableState s = new TableState();
            s.getPageState().putAll(werte);
            a.save(seite, s);
        }
    }

    private Lanes lanes(long board) {
        Map<String, String> z = stand("board-lanes-" + board);
        String zu = Objects.toString(z.get("zu"), "");
        return new Lanes(LANE_MODI.contains(Objects.toString(z.get("modus"), "")) ? z.get("modus") : "ALLE",
                zu.isBlank() ? Set.of() : new LinkedHashSet<>(List.of(zu.split(","))), z.get("offen"));
    }

    /** Zeigt diese Person das Board mit Swimlanes? */
    boolean jeThema(long board) {
        return !"AUS".equals(lanes(board).modus());
    }

    public void merkeErledigte(boolean ausblenden) {
        merke(ERLEDIGTE, Map.of("an", ausblenden ? "an" : "aus"));
    }

    /** Umschalter «Ohne Lanes / Eine offen / Alle offen»; «Alle offen» klappt wieder alles auf. {@code erste}: die oberste Lane. */
    public void merkeLaneModus(long board, String modus, String erste, String mandat) {
        zugriff.board(board, mandat);
        if (!LANE_MODI.contains(modus)) {
            throw new NoSuchElementException("Modus");
        }
        String offen = lanes(board).offen();
        merkeLanes(board, new Lanes(modus, Set.of(), "EINE".equals(modus) && offen == null ? lane(erste) : offen));
    }

    /** Klappt eine Lane auf oder zu; im Modus EINE schliesst das Aufklappen die bisher offene. */
    public void merkeLane(long board, String schluessel, boolean auf, String mandat) {
        zugriff.board(board, mandat);
        String lane = lane(schluessel);
        Lanes l = lanes(board);
        if ("EINE".equals(l.modus())) {
            merkeLanes(board, new Lanes(l.modus(), l.zu(), auf ? lane : lane.equals(l.offen()) ? null : l.offen()));
            return;
        }
        Set<String> zu = new LinkedHashSet<>(l.zu());
        if (auf) {
            zu.remove(lane);
        } else {
            zu.add(lane);
        }
        merkeLanes(board, new Lanes(l.modus(), zu, l.offen()));
    }

    private void merkeLanes(long board, Lanes l) {
        Map<String, String> z = new HashMap<>(Map.of("modus", l.modus(), "zu", String.join(",", l.zu())));
        if (l.offen() != null) {
            z.put("offen", l.offen());
        }
        merke("board-lanes-" + board, z);
    }

    private static String lane(String schluessel) {
        if (schluessel == null || !schluessel.matches("\\d{1,18}")) {
            throw new NoSuchElementException("Swimlane");
        }
        return schluessel;
    }
}
