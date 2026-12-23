/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Kompakte Kartenliste fuer die KI (Karte 3082): seitenweise, gefiltert, mit Kurzstand statt Beschreibung. Die ganze
 * Liste mit allen Texten war ueber 5 Mio. Zeichen lang und kam nie an.
 */
@Service
@RequiredArgsConstructor
public class BoardListeService {

    static final int LIMIT_VORGABE = 50;
    static final int LIMIT_MAX = 100;
    private static final int KURZSTAND_MAX = 160;
    /** Diese Abschnitte stehen oft zuletzt, sagen aber nichts ueber den Stand der Karte. */
    private static final Pattern KEIN_STAND = Pattern.compile("(?i)(Messung|Kontext-?Diagramm)\\b.*", Pattern.DOTALL);

    private final BoardStackRepository stackRepository;
    private final BoardCardRepository cardRepository;
    private final BoardZugriff zugriff;

    /** Alle Angaben freiwillig; {@code tags} gelten zusammen, mit {@code einTagGenuegt} reicht eines davon. */
    public record Filter(String spalte, List<String> tags, boolean einTagGenuegt, String label, String suche,
                         boolean mitDone) {
    }

    /** {@code treffer}: Karten der Spalte, die zum Filter passen, auch wenn die Spalte selbst nicht gelistet ist. */
    public record Spalte(long id, String titel, Integer wipLimit, int treffer) implements Serializable {
    }

    public record Karte(long id, String titel, String spalte, List<String> labels, List<String> tags,
                        String kurzstand) implements Serializable {
    }

    /** {@code gesamt} zaehlt ueber alle Seiten; {@code naechsteSeite} ist auf der letzten Seite null. */
    public record Liste(List<Spalte> spalten, int gesamt, List<Karte> karten, String naechsteSeite)
            implements Serializable {
    }

    /**
     * Platz einer Karte in der Liste. Die Seite merkt sich den Platz statt einer Anzahl: Kommt waehrend des Blaetterns
     * eine Karte dazu oder faellt eine weg, verschieben sich die uebrigen nicht.
     */
    private record Platz(int spalte, int sortIndex, long id) implements Comparable<Platz> {

        private static final Comparator<Platz> FOLGE = Comparator.comparingInt(Platz::spalte)
                .thenComparingInt(Platz::sortIndex).thenComparingLong(Platz::id);

        static Platz lesen(String seite) {
            try {
                String[] t = seite.trim().split(":", 3);
                return new Platz(Integer.parseInt(t[0]), Integer.parseInt(t[1]), Long.parseLong(t[2]));
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                throw new IllegalArgumentException("seite ungueltig: den Wert naechsteSeite der vorigen Antwort angeben");
            }
        }

        String text() {
            return spalte + ":" + sortIndex + ":" + id;
        }

        @Override
        public int compareTo(Platz o) {
            return FOLGE.compare(this, o);
        }
    }

    @Transactional(readOnly = true)
    public Liste liste(long boardId, Filter f, String seite, Integer limit, String mandat) {
        zugriff.board(boardId, mandat);
        List<BoardStack> spalten = stackRepository.findByBoardIdOrderBySortIndex(boardId);
        String nur = leer(f.spalte());
        if (!nur.isEmpty() && spalten.stream().noneMatch(s -> nur.equalsIgnoreCase(s.getTitle()))) {
            throw new IllegalArgumentException("Spalte '" + nur + "' gibt es nicht, vorhanden: "
                    + spalten.stream().map(BoardStack::getTitle).collect(Collectors.joining(", ")));
        }
        List<String> tags = f.tags() == null ? List.of()
                : f.tags().stream().map(t -> leer(t).toLowerCase(Locale.ROOT)).filter(t -> !t.isEmpty()).distinct().toList();
        Map<Long, List<BoardCardRepository.Zeile>> jeSpalte = cardRepository.findZeilen(boardId, muster(f.suche()),
                        leer(f.label()), tags, f.einTagGenuegt() ? Math.min(1, tags.size()) : tags.size())
                .stream().collect(Collectors.groupingBy(BoardCardRepository.Zeile::getStackId));

        List<Spalte> kopf = new ArrayList<>();
        List<Platz> plaetze = new ArrayList<>();
        for (int i = 0; i < spalten.size(); i++) {
            BoardStack s = spalten.get(i);
            List<BoardCardRepository.Zeile> treffer = jeSpalte.getOrDefault(s.getId(), List.of());
            kopf.add(new Spalte(s.getId(), s.getTitle(), s.getWipLimit(), treffer.size()));
            if (nur.isEmpty() ? f.mitDone() || !"done".equalsIgnoreCase(s.getTitle()) : nur.equalsIgnoreCase(s.getTitle())) {
                for (BoardCardRepository.Zeile z : treffer) {
                    plaetze.add(new Platz(i, z.getSortIndex(), z.getId()));
                }
            }
        }
        Platz nach = leer(seite).isEmpty() ? null : Platz.lesen(seite);
        int anzahl = limit == null ? LIMIT_VORGABE : Math.clamp(limit, 1, LIMIT_MAX);
        List<Platz> rest = plaetze.stream().sorted().filter(p -> nach == null || p.compareTo(nach) > 0).toList();
        List<Platz> dieseSeite = rest.stream().limit(anzahl).toList();
        return new Liste(kopf, plaetze.size(), karten(dieseSeite),
                rest.size() > anzahl ? dieseSeite.getLast().text() : null);
    }

    /** Erst hier kommen die Beschreibungen dazu, nur fuer die Karten dieser Seite. */
    private List<Karte> karten(List<Platz> seite) {
        Map<Long, BoardCard> geladen = cardRepository.findAllById(seite.stream().map(Platz::id).toList()).stream()
                .collect(Collectors.toMap(BoardCard::getId, Function.identity()));
        return seite.stream().map(p -> geladen.get(p.id())).filter(Objects::nonNull).map(k -> new Karte(k.getId(), k.getTitle(),
                k.getStack().getTitle(), k.getLabels().stream().map(BoardLabel::getTitle).toList(),
                k.getCardTags().stream().map(BoardTag::getTitle).toList(), kurzstand(k.getDescription()))).toList();
    }

    /** Stand der Karte = Anfang ihres letzten Abschnitts, denn Karten werden nur ergaenzt. Ohne Abschnitt der Anfang. */
    static String kurzstand(String beschreibung) {
        String text = "\n" + (beschreibung == null ? "" : beschreibung.strip());
        String[] teile = text.split("\n## ");
        String abschnitt = Stream.iterate(teile.length - 1, i -> i > 0, i -> i - 1).map(i -> teile[i])
                .filter(t -> !KEIN_STAND.matcher(t).matches()).findFirst().orElse(teile.length == 0 ? "" : teile[0]);
        String kurz = abschnitt.strip().replaceFirst("\\R+", ": ").replaceAll("\\s+", " ");
        if (kurz.length() <= KURZSTAND_MAX) {
            return kurz;
        }
        int ende = KURZSTAND_MAX - 1;
        return kurz.substring(0, Character.isHighSurrogate(kurz.charAt(ende - 1)) ? ende - 1 : ende) + "…";
    }

    /** Suchtext woertlich: Platzhalter von LIKE gelten nicht. */
    private static String muster(String suche) {
        return "%" + leer(suche).replaceAll("([!%_])", "!$1") + "%";
    }

    private static String leer(String s) {
        return s == null ? "" : s.trim();
    }
}
