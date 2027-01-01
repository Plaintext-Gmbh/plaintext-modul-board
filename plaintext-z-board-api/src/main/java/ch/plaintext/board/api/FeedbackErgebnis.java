/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.api;

import ch.plaintext.modules.ModulApi;

/**
 * Answer of the board to an {@link IFeedbackAnBoard}, on the bus with scope {@code APPLICATION} (Karte 3456).
 *
 * @param kennung the one of the message
 * @param gut     card there, or for a probe: one could be created
 * @param nummer  number of the card, {@code null} without one
 * @param link    address of the card, {@code null} without one
 * @param grund   German sentence for the person if not {@code gut}, otherwise {@code null}
 */
@ModulApi(art = ModulApi.Art.DTO)
public record FeedbackErgebnis(String kennung, boolean gut, Long nummer, String link, String grund) {
}
