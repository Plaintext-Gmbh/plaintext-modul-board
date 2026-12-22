/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.board.BoardDeckJson.CardJson;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Entscheidungs-Fluss (Karte 2824, Phase 2 Schritt 3): ein Agent stellt Daniel ueber
 * {@code board_frage_stellen} eine Frage mit nummerierten Optionen und Empfehlung — als Abschnitt
 * {@code ## Rückfrage (<agent>, <zeit>)} in der Kartenbeschreibung plus Label «Entscheid offen».
 * Daniel antwortet auf der Seite {@code entscheide.html} (oder im Kartendialog) mit einem Tipp auf
 * eine Option plus optionalem Detail; die Antwort landet als Abschnitt
 * {@code ## Entscheid Daniel (<zeit>)} in der Karte, das Label wechselt auf «Entscheid gefallen».
 * <p>
 * Das Nachrichten-Versenden (Pushover) macht bewusst NICHT diese Klasse, sondern der
 * {@link BoardPushoverSammler} gesammelt (Entscheid Daniel 07.12.2026 23:32).
 * <p>
 * Das Abschnitts-Format ist maschinenlesbar (die Seite parst die letzte Rückfrage):
 * <pre>
 * ## Rückfrage (kimi-0261, 08.12.2026 19:45)
 *
 * &lt;Frage&gt;
 *
 * 1. &lt;Option eins&gt;
 * 2. &lt;Option zwei&gt;
 *
 * Empfehlung: 2
 * </pre>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BoardFrageService {

    /** Label-Titel und Farben des Entscheidungs-Flusses (E1, Entscheid Daniel 07.12.2026 23:31). */
    public static final String LABEL_OFFEN = "Entscheid offen";
    public static final String LABEL_GEFALLEN = "Entscheid gefallen";
    public static final String FARBE_OFFEN = "d32f2f";
    public static final String FARBE_GEFALLEN = "2e7d32";

    /** Alle Zeitstempel des Flusses in Europe/Zurich (Abschnitte, Ruhezeit des Sammlers). */
    public static final ZoneId ZONE = ZoneId.of("Europe/Zurich");
    static final DateTimeFormatter ZEIT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private static final Pattern KOPF = Pattern.compile(
            "^## Rückfrage \\((.+)\\, (\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2})\\)\\s*$");
    private static final Pattern BEZUG = Pattern.compile(
            "^Zur Rückfrage \\((.+?), (\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2})\\).*$");
    /** Nur Daniels Entscheid gilt ohne Bezug; «Entscheid im Auftrag Daniels» oder «Entscheid jumphost» nicht. */
    private static final Pattern ENTSCHEID_DANIEL = Pattern.compile("^## Entscheide? Daniel\\b.*$");
    private static final Pattern OPTION = Pattern.compile("^(\\d{1,2})\\.\\s+(.+)$");
    private static final Pattern EMPFEHLUNG = Pattern.compile("^[Ee]mpfehlung:\\s*(\\d{1,2})\\s*$");
    private static final int MAX_OPTIONEN = 9;

    private final BoardDeckService deckService;
    private final BoardCardRepository cardRepository;
    private final BoardZugriff zugriff;

    /** Eine geparste Rückfrage: Agent, Zeit, Fragetext, Optionen (1-basiert), empfohlene Option. */
    public record Frage(String agent, LocalDateTime zeit, String frage, List<String> optionen,
                        int empfehlung) implements java.io.Serializable {
        private static final long serialVersionUID = 1L;
    }

    /** Eine Karte mit offener Entscheidung fuer die Seite «Entscheide»; frage null, wenn unlesbar. */
    public record OffeneFrage(long karteId, String karteTitel, String stapelTitel, Frage frage)
            implements java.io.Serializable {
        private static final long serialVersionUID = 1L;
    }

    // ── Frage stellen (MCP board_frage_stellen) ────────────

    /**
     * Haengt die Rückfrage als Abschnitt an die Karte und setzt das Label «Entscheid offen».
     * Sendet nichts — die Nachricht baut der {@link BoardPushoverSammler} (Entscheid 23:32).
     */
    @Transactional
    public CardJson frageStellen(long cardId, String frage, List<String> optionen, Integer empfehlung,
                                 String agent, String mandat) {
        if (frage == null || frage.isBlank()) {
            throw new IllegalArgumentException("frage darf nicht leer sein");
        }
        if (agent == null || agent.isBlank()) {
            throw new IllegalArgumentException("agent darf nicht leer sein (Name des fragenden Agenten)");
        }
        if (optionen == null || optionen.size() < 2 || optionen.size() > MAX_OPTIONEN) {
            throw new IllegalArgumentException("optionen: 2 bis " + MAX_OPTIONEN + " Eintraege noetig");
        }
        for (String o : optionen) {
            if (o == null || o.isBlank()) {
                throw new IllegalArgumentException("optionen duerfen nicht leer sein");
            }
        }
        if (empfehlung == null || empfehlung < 1 || empfehlung > optionen.size()) {
            throw new IllegalArgumentException("empfehlung muss zwischen 1 und " + optionen.size() + " liegen");
        }
        BoardCard karte = karte(cardId, mandat);
        String abschnitt = frageAbschnitt(agent.trim(), LocalDateTime.now(ZONE), frage, optionen, empfehlung);
        String alt = karte.getDescription() == null ? "" : karte.getDescription();
        karte.setDescription(alt.isBlank() ? abschnitt : alt + "\n\n" + abschnitt);
        deckService.setLabel(cardId, LABEL_OFFEN, FARBE_OFFEN, mandat);
        log.info("Rückfrage an Karte {} gestellt von {} ({} Optionen)", cardId, agent, optionen.size());
        return CardJson.of(karte);
    }

    // ── Entscheid (Seite entscheide.html / Kartendialog) ───

    /**
     * Beantwortet die juengste offene Rückfrage der Karte ({@link #offeneFrage}): Abschnitt
     * «## Entscheid Daniel (<zeit>)» mit «Zur Rückfrage (<agent>, <zeit>)», «Option n: <Text>» und
     * optionalem Detail, Label «Entscheid gefallen». «Entscheid offen» faellt erst weg, wenn keine
     * Rückfrage der Karte mehr offen ist (Karte 2941).
     */
    @Transactional
    public CardJson entscheiden(long cardId, int option, String detail, String mandat) {
        BoardCard karte = karte(cardId, mandat);
        Frage f = offeneFrage(karte.getDescription())
                .orElseThrow(() -> new IllegalArgumentException("Karte " + cardId + " hat keine offene Rückfrage"));
        if (option < 1 || option > f.optionen().size()) {
            throw new IllegalArgumentException("Option muss zwischen 1 und " + f.optionen().size() + " liegen");
        }
        StringBuilder abschnitt = new StringBuilder("## Entscheid Daniel (")
                .append(ZEIT.format(LocalDateTime.now(ZONE))).append(")\n\n")
                .append("Zur Rückfrage (").append(f.agent()).append(", ").append(ZEIT.format(f.zeit()))
                .append(")\n\n")
                .append("Option ").append(option).append(": ").append(f.optionen().get(option - 1));
        if (detail != null && !detail.isBlank()) {
            abschnitt.append("\n\n").append(detail.trim());
        }
        String alt = karte.getDescription() == null ? "" : karte.getDescription();
        karte.setDescription(alt.isBlank() ? abschnitt.toString() : alt + "\n\n" + abschnitt);
        int nochOffen = offeneKoepfe(karte.getDescription()).size();
        if (nochOffen == 0) {
            deckService.removeLabelByTitel(cardId, LABEL_OFFEN, mandat);
        }
        deckService.setLabel(cardId, LABEL_GEFALLEN, FARBE_GEFALLEN, mandat);
        log.info("Entscheid Daniel an Karte {}: Option {}/{}, noch {} offen", cardId, option,
                f.optionen().size(), nochOffen);
        return CardJson.of(karte);
    }

    // ── Lesen (Seite und Sammler) ──────────────────────────

    /** Alle nicht archivierten Karten des Boards mit Label «Entscheid offen», aelteste zuerst. */
    @Transactional(readOnly = true)
    public List<BoardCard> offeneKarten(long boardId, String mandat) {
        zugriff.board(boardId, mandat);
        return cardRepository.findByBoardId(boardId).stream()
                .filter(k -> !k.isArchived())
                .filter(k -> k.getLabels().stream().anyMatch(l -> LABEL_OFFEN.equals(l.getTitle())))
                // Karte 2969: Label aus der Zeit vor dem Nachziehen, Rückfrage laengst beantwortet
                .filter(k -> !alleBeantwortet(k.getDescription()))
                .toList();
    }

    /** Die offenen Entscheide eines Boards fuer die Seite «Entscheide». */
    @Transactional(readOnly = true)
    public List<OffeneFrage> offeneFragen(long boardId, String mandat) {
        return offeneKarten(boardId, mandat).stream()
                .map(k -> new OffeneFrage(k.getId(), k.getTitle(),
                        k.getStack() == null ? "" : k.getStack().getTitle(),
                        offeneFrage(k.getDescription()).orElse(null)))
                .toList();
    }

    /**
     * Die offenen Entscheide ALLER Boards des Mandats (seit der Migration 08.12.2026 gibt es neben
     * dem Backlog das System-Board — Rückfragen koennen an Karten beider haengen).
     */
    @Transactional(readOnly = true)
    public List<OffeneFrage> offeneFragenAlleBoards(String mandat) {
        return deckService.boards(mandat).stream()
                .flatMap(b -> offeneFragen(b.id, mandat).stream())
                .toList();
    }

    /** Hat die Karte das Label «Entscheid offen»? (Kartendialog zeigt den Antwort-Block nur dann.) */
    public boolean istOffen(BoardDeckJson.CardJson karte) {
        return karte != null && karte.labels.stream().anyMatch(l -> LABEL_OFFEN.equals(l.title));
    }

    // ── Abschnitts-Format ──────────────────────────────────

    /** Baut den Rückfrage-Abschnitt (ohne fuehrende Leerzeilen). */
    static String frageAbschnitt(String agent, LocalDateTime zeit, String frage, List<String> optionen,
                                 int empfehlung) {
        StringBuilder sb = new StringBuilder("## Rückfrage (").append(agent).append(", ")
                .append(ZEIT.format(zeit)).append(")\n\n")
                .append(frage.trim()).append("\n\n");
        for (int i = 0; i < optionen.size(); i++) {
            sb.append(i + 1).append(". ").append(optionen.get(i).trim()).append("\n");
        }
        sb.append("\nEmpfehlung: ").append(empfehlung);
        return sb.toString();
    }

    /**
     * Parst die LETZTE Rückfrage einer Beschreibung (aeltere, beantwortete bleiben Geschichte).
     * Leer, wenn keine Rückfrage oder das Format nicht lesbar ist (dann zeigt die Seite nur
     * Titel und Link auf die Karte — sie raet nicht).
     * <p>
     * Karte 2909: Die Optionen sind die letzte zusammenhaengende nummerierte Liste VOR
     * «Empfehlung:». Der Fragetext darf selbst nummerierte Schritte enthalten — in Karte 2892
     * wurden Testschritte faelschlich als Optionen gelesen, weil die erste Liste genommen wurde.
     */
    static Optional<Frage> letzteFrage(String beschreibung) {
        if (beschreibung == null || beschreibung.isBlank()) {
            return Optional.empty();
        }
        String[] zeilen = beschreibung.split("\n");
        int start = -1;
        for (int i = 0; i < zeilen.length; i++) {
            if (KOPF.matcher(zeilen[i]).matches()) {
                start = i;
            }
        }
        return start < 0 ? Optional.empty() : frageAb(zeilen, start);
    }

    /**
     * Die juengste noch unbeantwortete Rückfrage (Karte 2941). Leer, wenn keine offen oder sie
     * unlesbar ist.
     */
    static Optional<Frage> offeneFrage(String beschreibung) {
        List<Integer> offen = offeneKoepfe(beschreibung);
        return offen.isEmpty() ? Optional.empty()
                : frageAb(beschreibung.split("\n"), offen.get(offen.size() - 1));
    }

    /**
     * Zeilennummern der unbeantworteten Rückfrage-Koepfe, aelteste zuerst (Karte 3015): Ein Abschnitt
     * «## Entscheid…» mit der Zeile «Zur Rückfrage (<agent>, <zeit>)» beantwortet genau diese
     * Rückfrage. Ohne Bezug beantwortet nur «## Entscheid Daniel» die juengste davor noch offene;
     * jeder andere Entscheid ist technisch und laesst Daniels Fragen stehen.
     */
    static List<Integer> offeneKoepfe(String beschreibung) {
        List<Integer> offen = new ArrayList<>();
        if (beschreibung == null) {
            return offen;
        }
        String[] zeilen = beschreibung.split("\n");
        for (int i = 0; i < zeilen.length; i++) {
            if (KOPF.matcher(zeilen[i]).matches()) {
                offen.add(i);
            } else if (zeilen[i].startsWith("## Entscheid")) {
                int beantwortet = beantworteteFrage(zeilen, i, offen);
                if (beantwortet >= 0) {
                    offen.remove(beantwortet);
                }
            }
        }
        return offen;
    }

    /** Index in {@code offen}, den der Entscheid ab Zeile {@code entscheid} beantwortet, sonst -1. */
    private static int beantworteteFrage(String[] zeilen, int entscheid, List<Integer> offen) {
        for (int i = entscheid + 1; i < zeilen.length && !zeilen[i].startsWith("## "); i++) {
            Matcher bezug = BEZUG.matcher(zeilen[i]);
            if (!bezug.matches()) {
                continue;
            }
            for (int j = offen.size() - 1; j >= 0; j--) {
                Matcher kopf = KOPF.matcher(zeilen[offen.get(j)]);
                if (kopf.matches() && kopf.group(1).trim().equals(bezug.group(1).trim())
                        && kopf.group(2).equals(bezug.group(2))) {
                    return j;
                }
            }
            return -1;
        }
        return ENTSCHEID_DANIEL.matcher(zeilen[entscheid]).matches() ? offen.size() - 1 : -1;
    }

    /**
     * Karte 2969: Die Beschreibung hat mindestens eine Rückfrage, und jede ist durch einen
     * Entscheid beantwortet ({@link #offeneKoepfe}) — auch wenn dieser nicht ueber die Seite kam
     * (Chat, Widget, deck append). Dann gehoert das Label «Entscheid gefallen» an die Karte.
     */
    static boolean alleBeantwortet(String beschreibung) {
        if (beschreibung == null || !offeneKoepfe(beschreibung).isEmpty()) {
            return false;
        }
        for (String z : beschreibung.split("\n")) {
            if (KOPF.matcher(z).matches()) {
                return true;
            }
        }
        return false;
    }

    private static Optional<Frage> frageAb(String[] zeilen, int start) {
        Matcher kopf = KOPF.matcher(zeilen[start]);
        kopf.matches();
        String agent = kopf.group(1).trim();
        LocalDateTime zeit;
        try {
            zeit = LocalDateTime.parse(kopf.group(2), ZEIT);
        } catch (java.time.format.DateTimeParseException e) {
            return Optional.empty();
        }
        int ende = zeilen.length;
        for (int i = start + 1; i < zeilen.length; i++) {
            if (zeilen[i].startsWith("## ")) {
                ende = i;
                break;
            }
        }
        int empfehlung = 0;
        int empIdx = -1;
        for (int i = start + 1; i < ende; i++) {
            Matcher emp = EMPFEHLUNG.matcher(zeilen[i]);
            if (emp.matches()) {
                empfehlung = Integer.parseInt(emp.group(1));
                empIdx = i;
                break;
            }
        }
        // zusammenhaengende nummerierte Bloecke im Abschnitt vor «Empfehlung:» — der letzte ist es
        int regionEnde = empIdx >= 0 ? empIdx : ende;
        List<String> optionen = new ArrayList<>();
        int optStart = -1;
        for (int i = start + 1; i < regionEnde; i++) {
            if (!OPTION.matcher(zeilen[i]).matches()) {
                continue;
            }
            List<String> block = new ArrayList<>();
            int j = i;
            while (j < regionEnde) {
                Matcher opt = OPTION.matcher(zeilen[j]);
                if (!opt.matches()) {
                    break;
                }
                block.add(opt.group(2).trim());
                j++;
            }
            optionen = block;
            optStart = i;
            i = j - 1;
        }
        if (optionen.size() < 2) {
            return Optional.empty();
        }
        if (empfehlung < 1 || empfehlung > optionen.size()) {
            empfehlung = 0;
        }
        StringBuilder frage = new StringBuilder();
        for (int i = start + 1; i < (optStart >= 0 ? optStart : regionEnde); i++) {
            frage.append(zeilen[i]).append("\n");
        }
        return Optional.of(new Frage(agent, zeit, frage.toString().trim(), List.copyOf(optionen), empfehlung));
    }

    // ── intern ─────────────────────────────────────────────

    private BoardCard karte(long cardId, String mandat) {
        BoardCard karte = zugriff.card(cardId);
        zugriff.board(karte.getBoard().getId(), mandat);
        return karte;
    }
}