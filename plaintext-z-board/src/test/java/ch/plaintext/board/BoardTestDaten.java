/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import org.springframework.jdbc.core.JdbcTemplate;

/** Karte 3079: leert alle Board-Tabellen. Teil-Listen je Test liessen Reste stehen, die Reihenfolge entschied über Rot. */
public final class BoardTestDaten {

    private BoardTestDaten() {
    }

    public static void leeren(JdbcTemplate jdbc) {
        jdbc.execute("TRUNCATE board, board_stack, board_card, board_label, board_tag, board_comment, board_gruppe,"
                + " board_landkarte, board_briefing, board_prozess, board_prozess_regel CASCADE");
    }
}
