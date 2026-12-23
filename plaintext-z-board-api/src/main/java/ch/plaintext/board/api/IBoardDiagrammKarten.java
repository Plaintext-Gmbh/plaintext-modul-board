/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.api;

import ch.plaintext.modules.ModulApi;

import java.util.List;
import java.util.Set;

/**
 * Read access to the board cards that show Draw.io diagrams ({@code {drawio:<id>}} in the description), for the page
 * "Projekt im Raum" of the Draw.io module (card 3079).
 *
 * <p>The implementation checks the logged-in user: role and module access of the board page, and the tenant. All texts are
 * plain user input; the caller must output them as text, never as HTML.</p>
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE)
public interface IBoardDiagrammKarten {

    /**
     * A card that shows at least one of the requested diagrams.
     *
     * @param id        the card id
     * @param titel     short name of the card, otherwise its title
     * @param spalte    id of the column the card is in
     * @param diagramme the requested diagrams shown by the card, never any other id
     */
    record Karte(long id, String titel, long spalte, List<Long> diagramme) {
    }

    /**
     * A column of the board map.
     *
     * @param id     the column id
     * @param name   the column title
     * @param anzahl number of cards that are not archived
     */
    record Spalte(long id, String name, long anzahl) {
    }

    /**
     * A board with at least one matching card.
     *
     * @param id      the board id
     * @param titel   the board title
     * @param spalten all columns in board order
     * @param karten  the matching cards, ordered by id
     */
    record Ausschnitt(long id, String titel, List<Spalte> spalten, List<Karte> karten) {
    }

    /**
     * The boards of the current tenant with cards that show one of the given diagrams.
     *
     * @param diagramme ids of the diagrams the user may see; the caller has checked them
     * @return empty if the user may not open the board or no card matches
     */
    List<Ausschnitt> zuDiagrammen(Set<Long> diagramme);
}
