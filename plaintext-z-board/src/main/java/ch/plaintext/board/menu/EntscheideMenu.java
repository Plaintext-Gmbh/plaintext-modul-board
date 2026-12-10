/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.menu;

import ch.plaintext.boot.menu.MenuAnnotation;

/**
 * Seite «Entscheide» (Karte 2824) als Untermenue unter «Board» (Karte 2837); die
 * @MenuAnnotation traegt zugleich die Zugriffsregel fuer entscheide.xhtml
 * (PageGuardZuordnungTest) — gleiche Rollen wie das Kanban-Board.
 */
@MenuAnnotation(
        title = "Entscheide",
        link = "entscheide.html",
        parent = "Board",
        order = 11,
        icon = "pi pi-check-square",
        roles = {"USER", "ADMIN", "ROOT"}
)
public class EntscheideMenu {
}
