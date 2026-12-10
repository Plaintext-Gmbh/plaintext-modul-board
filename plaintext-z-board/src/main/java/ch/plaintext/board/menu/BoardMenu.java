/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.menu;

import ch.plaintext.boot.menu.MenuAnnotation;

/**
 * Kanban-Board (board.xhtml) als Untermenue «Kanban» unter «Board» (Karte 2837); die
 * @MenuAnnotation traegt zugleich die Zugriffsregel fuer board.xhtml (PageGuardZuordnungTest).
 * Der Eintrag heisst nicht «Board», weil ein Blatt mit dem Titel seines Parent-Containers im
 * MenuModelBuilder verworfen wuerde (deduplicateByTitle) — Entscheid Daniel 10.12.2026.
 */
@MenuAnnotation(
        title = "Kanban",
        link = "board.html",
        parent = "Board",
        order = 10,
        icon = "pi pi-th-large",
        roles = {"USER", "ADMIN", "ROOT"}
)
public class BoardMenu {
}
