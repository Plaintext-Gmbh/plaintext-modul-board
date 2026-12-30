/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;

import static ch.plaintext.board.BoardKartenText.stand;
import static ch.plaintext.board.BoardKartenText.zusammenfuehren;
import static org.assertj.core.api.Assertions.assertThat;

/** Karte 2840, 2920, 3343: Konfliktregel, Fälligkeit in Zürcher Zeit und der Anfang für Claude. */
class BoardKartenTextTest {

    @Test
    void konfliktregel() {
        String basis = stand("alt");
        assertThat(zusammenfuehren(basis, "alt", "alt\nAgent")).as("nichts geändert: Anhang bleibt").isEqualTo("alt\nAgent");
        assertThat(zusammenfuehren(basis, "neu", "alt")).isEqualTo("neu");
        assertThat(zusammenfuehren(basis, "neu", "alt\nAgent")).isEqualTo("neu\nAgent");
        assertThat(zusammenfuehren(stand("alt\n"), "neu", "alt\nAgent")).isEqualTo("neu\nAgent");
        assertThat(zusammenfuehren(basis, "neu", "alter Text")).as("Zeile geändert, nicht angehängt").isNull();
        assertThat(zusammenfuehren(basis, "neu", "ganz anders")).as("Konflikt").isNull();
        assertThat(zusammenfuehren(basis, "gleich", "gleich")).as("beide gleich geändert").isEqualTo("gleich");
        assertThat(zusammenfuehren(stand(null), "neu", null)).isEqualTo("neu");
        assertThat(zusammenfuehren(stand(null), "", null)).isEmpty();
    }

    @Test
    void zeilenendenGeltenNieAlsAenderung() {
        assertThat(zusammenfuehren(stand("a\r\nb"), "a\r\nb", "a\r\nb")).isEqualTo("a\r\nb");
        assertThat(zusammenfuehren(stand("a\r\nb"), "a\nb neu", "a\r\nb\r\nAgent")).isEqualTo("a\nb neu\nAgent");
    }

    @Test
    void fehlendeOderErfundeneBasisIstEinKonflikt() {
        for (String basis : new String[]{null, "", "3", "3-00", "999999999999-ff", "-1-ab", "x"}) {
            assertThat(zusammenfuehren(basis, "neu", "alt")).as(String.valueOf(basis)).isNull();
        }
    }

    @Test
    void faelligkeitInZuerich() {
        assertThat(BoardKartenText.tag(Date.from(Instant.parse("2026-12-24T23:30:00Z")))).isEqualTo("25.12.2026");
        assertThat(BoardKartenText.tag(null)).isEmpty();
    }

    @Test
    void anfangFuerClaude() {
        assertThat(BoardKartenText.fuerClaude(7, "Board:  neu\nbauen-7")).isEqualTo("Zu Karte 7 («Board: neu bauen»): ");
        assertThat(BoardKartenText.fuerClaude(7, null)).isEqualTo("Zu Karte 7: ");
        assertThat(BoardKartenText.fuerClaude(7, "😀".repeat(100))).isEqualTo("Zu Karte 7 («" + "😀".repeat(80) + "…»): ");
    }
}
