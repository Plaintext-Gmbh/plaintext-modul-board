/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.menu;

import ch.plaintext.boot.menu.MenuAnnotation;

/**
 * Obermenue «Board» (Karte 2837). Der Titel ist der {@code parent} der Untermenues
 * {@link BoardMenu} («Kanban», board.html) und {@link EntscheideMenu} («Entscheide»,
 * entscheide.html) — Muster wie Modul-Ablage ({@code AblageRootMenu}). Der Eintrag traegt
 * bewusst keinen Link und keine Rollen: Als Container mit sichtbarem Kind gerendert, blendet
 * der MenuModelBuilder ihn aus, wenn kein Kind sichtbar ist. Ein Blatt mit gleichem Titel wie
 * der Container ist im Framework nicht darstellbar (deduplicateByTitle), darum heisst das
 * Kind zu board.html «Kanban» (Entscheid Daniel 10.12.2026, Option 1).
 */
@MenuAnnotation(
        title = "Board",
        order = 10,
        icon = "pi pi-th-large"
)
public class BoardRootMenu {
}
