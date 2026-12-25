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
import java.util.Objects;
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
 * die Karte bleibt in ihrer Spalte (Entscheid zu Karte 3196).</p>
 */
@Component
@RequiredArgsConstructor
public class BoardVerbindungsQuelle implements VerbindungsQuelle {

    static final String TYP = "board";
    private static final String SPALTE = ":spalte:";
    private static final String LABEL = ":label:";
    static final String TEIL_ERLEDIGT = "Teil erledigt";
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
            l.add(angebot(String.valueOf(b.getId()), b.getTitle()));
            spalten.findByBoardIdOrderBySortIndex(b.getId())
                    .forEach(s -> l.add(angebot(b.getId() + SPALTE + s.getId(), b.getTitle() + ", Spalte " + s.getTitle())));
            labels.findByBoardId(b.getId())
                    .forEach(x -> l.add(angebot(b.getId() + LABEL + x.getId(), b.getTitle() + ", Label " + x.getTitle())));
        }
        return l;
    }

    private static VerbindungsAngebot angebot(String ref, String name) {
        return new VerbindungsAngebot(ref, name, FreigabeScope.MANDAT);
    }

    @Override
    public List<VerbundenesElement> elemente(String ref, VerbindungsKontext kontext) {
        Board board = boards.findByMandat(kontext.mandat()).stream()
                .filter(b -> ref.equals(String.valueOf(b.getId())) || ref.startsWith(b.getId() + ":"))
                .findFirst().orElse(null);
        if (board == null) {
            return List.of();
        }
        LocalDate grenze = LocalDate.now(BoardFrageService.ZONE).minusDays(ERLEDIGT_TAGE);
        return karten.findMitFaelligkeit(board.getId()).stream().filter(k -> gewaehlt(k, ref, board))
                .filter(k -> !erledigt(k) || !tag(k).isBefore(grenze)).map(k -> element(k, kontext.mandat())).toList();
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
        if (k.getDueDate() == null || !element(k, mandat).stand().equals(erwarteterStand)) {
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
            service.setLabel(id, TEIL_ERLEDIGT, "31cc7c", mandat);
        } else if (erledigt != null) {
            service.removeLabelByTitel(id, TEIL_ERLEDIGT, mandat);
        }
        service.addComment(id, "Über eine Verbindung geändert (z. B. im Kalender): " + String.join(", ", was) + ".",
                kontext.leserPerson(), kontext.leserPerson(), mandat);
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
            throw new AenderungAbgelehnt("Karte hat nur einen Tag");
        }
        return tag == null || tag.equals(alt) ? null : tag;
    }

    /** Eine Spalte oder ein Label, das es nicht mehr gibt, trifft keine Karte. */
    private static boolean gewaehlt(BoardCard k, String ref, Board board) {
        String b = String.valueOf(board.getId());
        return ref.equals(b) || ref.equals(b + SPALTE + k.getStack().getId())
                || k.getLabels().stream().anyMatch(l -> ref.equals(b + LABEL + l.getId()));
    }

    private VerbundenesElement element(BoardCard k, String mandat) {
        String titel = Objects.requireNonNullElse(k.getTitle(), "Karte " + k.getId());
        String namen = k.getLabels().stream().map(BoardLabel::getTitle).sorted().collect(Collectors.joining(", "));
        String stand = BoardListeService.kurzstand(k.getDescription());
        String text = Stream.of("Board: " + k.getBoard().getTitle(), "Spalte: " + k.getStack().getTitle(),
                        namen.isEmpty() ? null : "Labels: " + namen,
                        stand.isEmpty() ? null : "Stand: " + stand,
                        "Mandat: " + mandat)
                .filter(Objects::nonNull).collect(Collectors.joining("\n"));
        LocalDate tag = tag(k);
        boolean erledigt = erledigt(k);
        return new VerbundenesElement(String.valueOf(k.getId()), titel, mitternacht(tag), mitternacht(tag.plusDays(1)), true,
                erledigt, text, links.buildRelativeLink(KarteDeepLinkTarget.TYP, mandat, String.valueOf(k.getId())),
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
