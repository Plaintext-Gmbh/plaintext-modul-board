/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.deeplink.DeepLinkService;
import ch.plaintext.boot.menu.ModuleRoleProperties;
import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.security.ModulRolle;
import ch.plaintext.verbindung.AenderungAbgelehnt;
import ch.plaintext.verbindung.ElementAenderung;
import ch.plaintext.verbindung.VerbindungsAngebot;
import ch.plaintext.verbindung.VerbindungsKontext;
import ch.plaintext.verbindung.VerbindungsQuelle;
import ch.plaintext.verbindung.VerbundenesElement;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Veröffentlicht Karten mit Fälligkeit für andere Module, zum Beispiel den Kalender (Karte 3196, Vertrag
 * {@code docs/CONNECTIONS.md} in root): ein ganzes Board, eine Spalte oder ein Label. Nichts wird kopiert.
 *
 * <p>{@link #elemente} läuft ohne Anmeldung (CalDAV, iCal) und nimmt das Mandat nur aus dem Kontext. Stufe, Mitgliedschaft
 * und Modulrolle prüft plaintext-modul-freigabe vor jedem Lesen. Hinaus gehen Titel und Kurzstand, nie die ganze
 * Beschreibung.</p>
 *
 * <p>Zurück kommen Titel, Tag und «erledigt» ({@link #aendere}). Erledigt heisst dort nur das Label {@link #TEIL_ERLEDIGT}:
 * die Karte bleibt in ihrer Spalte (Entscheid zu Karte 3196). Neue Karten nimmt {@link #anlegen}.</p>
 */
@Component
@RequiredArgsConstructor
public class BoardVerbindungsQuelle implements VerbindungsQuelle {

    static final String TYP = "board";
    private static final String SPALTE = ":spalte:";
    private static final String LABEL = ":label:";
    static final String TEIL_ERLEDIGT = "Teil erledigt";
    private static final String TEIL_ERLEDIGT_FARBE = "31cc7c";
    private static final Set<String> NIE_NEU = Set.of("todo", "inprogress", "done");
    private static final int TITEL_MAX = 255;
    private static final DateTimeFormatter TAG = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    /** So lange nach der Fälligkeit bleibt eine erledigte Karte noch sichtbar, sonst wächst der Kalender ohne Ende. */
    static final int ERLEDIGT_TAGE = 90;

    private final BoardRepository boards;
    private final BoardStackRepository spalten;
    private final BoardLabelRepository labels;
    private final BoardCardRepository karten;
    private final BoardDeckService service;
    private final EntityManager em;
    private final ModulRolle modulRolle;
    private final DeepLinkService links;
    private final ObjectProvider<ModuleRoleProperties> modulRollen;

    @Override
    public String typ() {
        return TYP;
    }

    @Override
    public String bezeichnung() {
        return "Board";
    }

    /** Gleiche Regel wie {@link ModulRolle#darf}, hier als Rollennamen: ohne Zuordnung in der Instanz ist das Modul frei. */
    @Override
    public Set<String> rollen() {
        ModuleRoleProperties p = modulRollen.getIfAvailable();
        String rolle = p == null ? null : p.canonicalModuleRoles().get(TYP);
        if (rolle == null) {
            return Set.of();
        }
        return p.canonicalOhneAdminUmgehung().contains(TYP) ? Set.of(rolle)
                : Stream.of(rolle, "ADMIN").collect(Collectors.toSet());
    }

    @Override
    public List<VerbindungsAngebot> angebote(String mandat, String person) {
        List<VerbindungsAngebot> l = new ArrayList<>();
        if (!modulRolle.darf(TYP)) {
            return l;
        }
        for (Board b : boards.findByMandat(mandat)) {
            String ganzes = String.valueOf(b.getId());
            l.add(angebot(ganzes, b.getTitle(), null));
            spalten.findByBoardIdOrderBySortIndex(b.getId())
                    .forEach(s -> l.add(angebot(b.getId() + SPALTE + s.getId(), b.getTitle() + ", Spalte " + s.getTitle(), ganzes)));
            labels.findByBoardId(b.getId())
                    .forEach(x -> l.add(angebot(b.getId() + LABEL + x.getId(), b.getTitle() + ", Label " + x.getTitle(), ganzes)));
        }
        return l;
    }

    private static VerbindungsAngebot angebot(String ref, String name, String gehoertZu) {
        return new VerbindungsAngebot(ref, name, FreigabeScope.MANDAT, gehoertZu);
    }

    @Override
    public List<VerbundenesElement> elemente(String ref, VerbindungsKontext kontext) {
        Board board = board(ref, kontext.mandat());
        if (board == null) {
            return List.of();
        }
        LocalDate grenze = LocalDate.now(BoardFrageService.ZONE).minusDays(ERLEDIGT_TAGE);
        return karten.findMitFaelligkeit(board.getId()).stream().filter(k -> gewaehlt(k, ref, board))
                .filter(k -> !erledigt(k) || !tag(k).isBefore(grenze)).map(k -> element(k, kontext)).toList();
    }

    @Override
    public boolean aenderbar() {
        return true;
    }

    /** Ganz oder gar nicht; jede Änderung steht als Kommentar mit altem und neuem Wert an der Karte. */
    @Override
    @Transactional
    public void aendere(String ref, String elementRef, ElementAenderung neu, String erwarteterStand, VerbindungsKontext kontext) {
        String mandat = kontext.mandat();
        VerbundenesElement alt = elemente(ref, kontext).stream().filter(e -> e.ref().equals(elementRef)).findFirst()
                .orElseThrow(() -> new AenderungAbgelehnt("Karte nicht im Angebot"));
        long id = Long.parseLong(alt.ref());
        BoardCard k = karten.sperre(id).orElseThrow(() -> new AenderungAbgelehnt("Karte nicht im Angebot"));
        em.refresh(k); // die Sitzung kann die Karte schon vor der Sperre gelesen haben
        if (k.getDueDate() == null || !element(k, kontext).stand().equals(erwarteterStand)) {
            throw new AenderungAbgelehnt("Karte inzwischen geändert");
        }
        List<String> was = new ArrayList<>();
        String titel = neuerTitel(k, neu.titel());
        if (titel != null) {
            was.add("Titel «" + k.getTitle() + "» → «" + titel + "»");
        }
        LocalDate tag = neuerTag(tag(k), neu);
        if (tag != null) {
            was.add("Fälligkeit " + TAG.format(tag(k)) + " → " + TAG.format(tag));
        }
        Boolean erledigt = neu.erledigt() == null || neu.erledigt() == erledigt(k) ? null : neu.erledigt();
        if (Boolean.FALSE.equals(erledigt) && fertig(k)) {
            throw new AenderungAbgelehnt("Karte liegt in done oder im Archiv");
        }
        if (erledigt != null) {
            was.add(erledigt ? "als erledigt abgehakt, Label «" + TEIL_ERLEDIGT + "» gesetzt"
                    : "wieder offen, Label «" + TEIL_ERLEDIGT + "» entfernt");
        }
        if (was.isEmpty()) {
            return;
        }
        service.updateCard(id, titel, tag == null ? null : tag.toString(), mandat);
        if (Boolean.TRUE.equals(erledigt)) {
            service.setLabel(id, TEIL_ERLEDIGT, TEIL_ERLEDIGT_FARBE, mandat);
        } else if (erledigt != null) {
            service.removeLabelByTitel(id, TEIL_ERLEDIGT, mandat);
        }
        service.addComment(id, "Über eine Verbindung geändert (z. B. im Kalender): " + String.join(", ", was) + ".",
                kontext.leserPerson(), kontext.leserPerson(), mandat);
    }

    /**
     * Spalten für neue Karten: «backlog». Fehlt sie, jede andere ausser todo, inprogress und done, damit kein Agent eine Karte
     * ungeprüft beginnt (Entscheid zu Karte 3196). Ein Angebot über eine einzelne Spalte nimmt nur diese.
     */
    @Override
    public List<Ort> orteFuerNeue(String ref, String mandat) {
        Board board = board(ref, mandat);
        if (board == null) {
            return List.of();
        }
        List<BoardStack> erlaubt = spalten.findByBoardIdOrderBySortIndex(board.getId()).stream()
                .filter(s -> !NIE_NEU.contains(name(s))).toList();
        List<BoardStack> backlog = erlaubt.stream().filter(s -> "backlog".equals(name(s))).toList();
        return (backlog.isEmpty() ? erlaubt : backlog).stream()
                .filter(s -> !ref.contains(SPALTE) || ref.equals(board.getId() + SPALTE + s.getId()))
                .map(s -> new Ort(String.valueOf(s.getId()), s.getTitle())).toList();
    }

    /** «In Progress», «in-progress» und «inprogress» sind dieselbe Spalte. */
    private static String name(BoardStack s) {
        return Objects.requireNonNullElse(s.getTitle(), "").toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }

    /** Derselbe Eintrag ergibt je Board eine einzige Karte, auch wenn sie inzwischen verschoben oder archiviert ist. */
    @Override
    @Transactional
    public String anlegen(String ref, String ort, ElementAenderung neu, String schluessel, VerbindungsKontext kontext) {
        String mandat = kontext.mandat();
        Board board = board(ref, mandat);
        if (board == null || orteFuerNeue(ref, mandat).stream().noneMatch(o -> o.ref().equals(ort))) {
            throw new AenderungAbgelehnt("Diese Spalte nimmt keine neuen Karten an.");
        }
        long spalte = Long.parseLong(ort);
        spalten.findMitSperre(spalte); // zwei gleiche Anfragen nacheinander, nicht zugleich
        Optional<BoardCard> schon = karten.findByBoardIdAndExternKey(board.getId(), schluessel);
        if (schon.isPresent()) {
            return String.valueOf(schon.get().getId());
        }
        String titel = neu.titel() == null ? "" : neu.titel().strip();
        LocalDate tag = neuerTag(null, neu);
        if (titel.isEmpty() || titel.length() > TITEL_MAX - 20) { // Platz für die Kartennummer
            throw new AenderungAbgelehnt("Der Titel fehlt oder ist zu lang.");
        }
        if (tag == null) {
            throw new AenderungAbgelehnt("Der Eintrag braucht ein Datum.");
        }
        long id = service.createCard(board.getId(), spalte, titel, "", null, tag.toString(), mandat).id;
        karten.findById(id).orElseThrow().setExternKey(schluessel);
        if (ref.contains(LABEL)) { // sonst gehörte die Karte nicht zum Angebot und verschwände im Kalender
            labels.findByBoardId(board.getId()).stream().filter(l -> ref.equals(board.getId() + LABEL + l.getId())).findFirst()
                    .ifPresentOrElse(l -> service.setLabel(id, l.getTitle(), null, mandat), () -> {
                        throw new AenderungAbgelehnt("Dieses Label gibt es nicht mehr.");
                    });
        }
        if (Boolean.TRUE.equals(neu.erledigt())) {
            service.setLabel(id, TEIL_ERLEDIGT, TEIL_ERLEDIGT_FARBE, mandat);
        }
        service.addComment(id, "Über eine Verbindung angelegt (z. B. im Kalender).", kontext.leserPerson(), kontext.leserPerson(), mandat);
        return String.valueOf(id);
    }

    private Board board(String ref, String mandat) {
        return boards.findByMandat(mandat).stream()
                .filter(b -> ref.equals(String.valueOf(b.getId())) || ref.startsWith(b.getId() + ":")).findFirst().orElse(null);
    }

    /** {@code null} = unverändert. Die Kartennummer bleibt immer im Titel. */
    private static String neuerTitel(BoardCard k, String titel) {
        if (titel == null || titel.strip().equals(Objects.requireNonNullElse(k.getTitle(), "Karte " + k.getId()))) {
            return null;
        }
        String neu = BoardDeckService.mitNummer(titel.strip(), k.getId());
        if (titel.isBlank() || neu.length() > TITEL_MAX) {
            throw new AenderungAbgelehnt("Titel leer oder zu lang");
        }
        return neu;
    }

    /** {@code null} = unverändert. Eine Karte hat einen einzigen Tag, ein Zeitraum passt nicht. */
    private static LocalDate neuerTag(LocalDate alt, ElementAenderung neu) {
        LocalDate ende = neu.ende() == null ? null : neu.ende().minusSeconds(1).atZone(BoardFrageService.ZONE).toLocalDate();
        LocalDate tag = neu.start() != null ? neu.start().atZone(BoardFrageService.ZONE).toLocalDate() : ende;
        if (ende != null && !ende.equals(tag)) {
            throw new AenderungAbgelehnt("Eine Karte hat nur einen Tag.");
        }
        return tag == null || tag.equals(alt) ? null : tag;
    }

    /** Eine Spalte oder ein Label, das es nicht mehr gibt, trifft keine Karte. */
    private static boolean gewaehlt(BoardCard k, String ref, Board board) {
        String b = String.valueOf(board.getId());
        return ref.equals(b) || ref.equals(b + SPALTE + k.getStack().getId())
                || k.getLabels().stream().anyMatch(l -> ref.equals(b + LABEL + l.getId()));
    }

    /** Liest ein anderes Mandat mit, fehlen Mandat und Link: beide verraten den Namen, der Link führt dort nirgends hin. */
    private VerbundenesElement element(BoardCard k, VerbindungsKontext kontext) {
        String mandat = kontext.mandat();
        boolean eigenes = mandat.equalsIgnoreCase(kontext.leserMandat());
        String titel = Objects.requireNonNullElse(k.getTitle(), "Karte " + k.getId());
        String namen = k.getLabels().stream().map(BoardLabel::getTitle).sorted().collect(Collectors.joining(", "));
        String stand = BoardListeService.kurzstand(k.getDescription());
        String text = Stream.of("Board: " + k.getBoard().getTitle(), "Spalte: " + k.getStack().getTitle(),
                        namen.isEmpty() ? null : "Labels: " + namen,
                        stand.isEmpty() ? null : "Stand: " + stand,
                        eigenes ? "Mandat: " + mandat : null)
                .filter(Objects::nonNull).collect(Collectors.joining("\n"));
        LocalDate tag = tag(k);
        boolean erledigt = erledigt(k);
        return new VerbundenesElement(String.valueOf(k.getId()), titel, mitternacht(tag), mitternacht(tag.plusDays(1)), true,
                erledigt, text,
                eigenes ? links.buildRelativeLink(KarteDeepLinkTarget.TYP, mandat, String.valueOf(k.getId())) : null,
                Integer.toHexString(Objects.hash(titel, tag, erledigt, text)));
    }

    /** Fertig oder im Kalender abgehakt; beides erinnert nicht mehr. */
    private static boolean erledigt(BoardCard k) {
        return fertig(k) || k.getLabels().stream().anyMatch(l -> TEIL_ERLEDIGT.equalsIgnoreCase(l.getTitle()));
    }

    /** «done» wie in {@link BoardListeService} und auf der Landkarte: am Namen der Spalte. */
    private static boolean fertig(BoardCard k) {
        return k.isArchived() || "done".equalsIgnoreCase(k.getStack().getTitle());
    }

    private static LocalDate tag(BoardCard k) {
        return Instant.ofEpochMilli(k.getDueDate().getTime()).atZone(BoardFrageService.ZONE).toLocalDate();
    }

    private static Instant mitternacht(LocalDate tag) {
        return tag.atStartOfDay(BoardFrageService.ZONE).toInstant();
    }
}
