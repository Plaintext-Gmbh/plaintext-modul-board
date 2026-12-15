/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.menu;

import ch.plaintext.boot.menu.MenuAnnotation;

/** Seite «Briefings» (Karte 2913) unter «Board»; traegt zugleich die Zugriffsregel fuer briefings.xhtml. */
@MenuAnnotation(
        title = "Briefings",
        link = "briefings.html",
        parent = "Board",
        order = 12,
        icon = "pi pi-book",
        roles = {"USER", "ADMIN", "ROOT"}
)
public class BriefingMenu {
}
