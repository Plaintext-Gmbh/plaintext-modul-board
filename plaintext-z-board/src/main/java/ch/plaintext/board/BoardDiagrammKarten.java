/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.api.IBoardDiagrammKarten;
import ch.plaintext.modules.ModulApiUmsetzung;
import ch.plaintext.security.ModulRolle;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Karten mit Diagramm für die Seite «Projekt im Raum» des Diagramm-Moduls (Karte 3079), nur lesend. */
@Service
@RequiredArgsConstructor
@ModulApiUmsetzung(
        beschreibung = "Lists the boards of the tenant with the cards that show given draw.io diagrams, and the board columns with their number of cards.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.KEINE,
        hinweise = {
                "Empty without access to the board page (roles USER, ADMIN or ROOT, and the module role).",
                "Archived cards are left out; references to other diagrams are not reported."
        },
        beispiele = {"zuDiagrammen(Set.of(66L, 8L))"})
public class BoardDiagrammKarten implements IBoardDiagrammKarten {

    private final BoardRepository boards;
    private final BoardStackRepository spalten;
    private final BoardCardRepository karten;
    private final PlaintextSecurity security;
    private final ModulRolle modulRolle;

    @Override
    @Transactional(readOnly = true)
    public List<Ausschnitt> zuDiagrammen(Set<Long> diagramme) {
        if (diagramme.isEmpty() || !darf()) {
            return List.of();
        }
        List<Ausschnitt> ergebnis = new ArrayList<>();
        for (Board b : boards.findByMandat(security.getMandat())) {
            List<Karte> treffer = karten.findMitDiagramm(b.getId()).stream()
                    .map(k -> new Karte(k.getId(), BoardLandkarteService.name(k.getId(), k.getKurzname(), k.getTitle()),
                            k.getStackId(), verweise(k.getDescription(), diagramme)))
                    .filter(k -> !k.diagramme().isEmpty()).toList();
            if (!treffer.isEmpty()) {
                ergebnis.add(new Ausschnitt(b.getId(), b.getTitle(), spalten.findByBoardIdOrderBySortIndex(b.getId()).stream()
                        .map(s -> new Spalte(s.getId(), s.getTitle(), karten.countByStackIdAndArchivedFalse(s.getId())))
                        .toList(), treffer));
            }
        }
        return ergebnis;
    }

    /** Wie die Seite board.xhtml: Rollen aus {@code BoardMenu} und die Modulrolle der Instanz. */
    private boolean darf() {
        return (security.ifGranted("USER") || security.ifGranted("ADMIN") || security.ifGranted("ROOT"))
                && modulRolle.darf("board");
    }

    private static List<Long> verweise(String text, Set<Long> erlaubt) {
        return BoardMarkdownService.DRAWIO.matcher(text).results().map(m -> Long.valueOf(m.group(1)))
                .distinct().filter(erlaubt::contains).toList();
    }
}
