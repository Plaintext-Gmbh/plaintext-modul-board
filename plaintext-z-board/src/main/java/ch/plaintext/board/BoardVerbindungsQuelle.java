/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.deeplink.DeepLinkService;
import ch.plaintext.boot.menu.ModuleRoleProperties;
import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.security.ModulRolle;
import ch.plaintext.verbindung.VerbindungsAngebot;
import ch.plaintext.verbindung.VerbindungsKontext;
import ch.plaintext.verbindung.VerbindungsQuelle;
import ch.plaintext.verbindung.VerbundenesElement;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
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
 */
@Component
@RequiredArgsConstructor
public class BoardVerbindungsQuelle implements VerbindungsQuelle {

    static final String TYP = "board";
    private static final String SPALTE = ":spalte:";
    private static final String LABEL = ":label:";
    /** So lange nach der Fälligkeit bleibt eine erledigte Karte noch sichtbar, sonst wächst der Kalender ohne Ende. */
    static final int ERLEDIGT_TAGE = 90;

    private final BoardRepository boards;
    private final BoardStackRepository spalten;
    private final BoardLabelRepository labels;
    private final BoardCardRepository karten;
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

    /** «done» wie in {@link BoardListeService} und auf der Landkarte: am Namen der Spalte. */
    private static boolean erledigt(BoardCard k) {
        return k.isArchived() || "done".equalsIgnoreCase(k.getStack().getTitle());
    }

    private static LocalDate tag(BoardCard k) {
        return Instant.ofEpochMilli(k.getDueDate().getTime()).atZone(BoardFrageService.ZONE).toLocalDate();
    }

    private static Instant mitternacht(LocalDate tag) {
        return tag.atStartOfDay(BoardFrageService.ZONE).toInstant();
    }
}
