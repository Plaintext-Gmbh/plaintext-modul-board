/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.board.BoardDeckJson.CommentJson;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Karte 2840: Verlauf aus Abschnittsueberschriften, Entscheid-Zeilen und Kommentaren. */
class BoardVerlaufTest {

    private static final String KARTE = """
            # app-board-karte-2840

            ## Auftrag Daniel (jumphost, 09.12.2026 14:38)
            text
            ## Ausgangslage (jumphost)
            ## Rückfrage (kimi-0267, 10.12.2026 13:50)
            ## Entscheid Daniel (10.12.2026 14:05)
            - 10.12.2026 21:53 Entscheid im Auftrag Daniels: zurückgestellt. Kimi-Monat 17.52 %
            ## kimi-0267 arbeitet daran (kimi-0267, 10.12.2026)
            ## Beleg live (clau-0290, 11.12.2026 23:10)
            """;

    @Test
    void ueberschriftenMitDatumInZeitlicherReihenfolge() {
        CommentJson k = new CommentJson();
        k.message = "Bitte noch\\nprüfen";
        k.actorDisplayName = "daniel";
        k.creationDateTime = "2026-12-10T12:00:00Z"; // 13:00 Zürich
        List<BoardVerlauf.Eintrag> v = BoardVerlauf.aus(KARTE, List.of(k));

        assertThat(v).extracting(BoardVerlauf.Eintrag::art).containsExactly(
                "Auftrag", "Abschnitt", "Kommentar", "Rückfrage", "Entscheid", "Entscheid", "Fertig");
        assertThat(v.get(0).wer()).isEqualTo("jumphost");
        assertThat(v.get(0).zeitText()).isEqualTo("09.12.2026 14:38");
        assertThat(v.get(1).titel()).isEqualTo("kimi-0267 arbeitet daran");
        assertThat(v.get(2).zeitText()).isEqualTo("10.12.2026 13:00");
        assertThat(v.get(4).wer()).isEmpty();
        assertThat(v.get(5).titel()).startsWith("Entscheid im Auftrag Daniels: zurückgestellt.");
        assertThat(v).noneMatch(e -> e.titel().startsWith("Ausgangslage"));
    }

    @Test
    void leerUndNullGebenLeer() {
        assertThat(BoardVerlauf.aus(null, null)).isEmpty();
        assertThat(BoardVerlauf.aus("## ohne Datum (x)", List.of())).isEmpty();
    }
}
