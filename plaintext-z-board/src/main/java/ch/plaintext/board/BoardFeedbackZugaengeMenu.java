/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.menu.MenuAnnotation;

/** «Support-Zugänge», nur ROOT (Karten 3456 und 3464). Kein Skript: Ein Token soll nie durch ein änderbares Skript und dessen Protokoll laufen. */
@MenuAnnotation(
        title = "Support-Zugänge",
        link = "board-feedback-zugaenge.html",
        parent = "Board",
        order = 90,
        icon = "pi pi-key",
        moduleId = "board",
        menuId = "board-feedback-zugaenge",
        roles = {"ROOT"}
)
public class BoardFeedbackZugaengeMenu {
}
