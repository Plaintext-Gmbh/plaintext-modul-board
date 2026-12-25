/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.BaseIntegrationTest;
import ch.plaintext.security.ModulRolle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** Karte 3197: Karte aus einem Vorgang gegen die Datenbank, der Schlüssel bleibt gespeichert und das Mandat gilt. */
class BoardProjektQuelleDbTest extends BaseIntegrationTest {

    private static final LocalDate TAG = LocalDate.of(2027, 3, 4);

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BoardDeckService service;
    @Autowired
    BoardProjektQuelle quelle;
    @MockitoBean
    PlaintextSecurity security;
    @MockitoBean
    ModulRolle modulRolle;

    private String backlog;

    @BeforeEach
    void setup() {
        leeren();
        when(security.getMandat()).thenReturn("test");
        when(security.getUser()).thenReturn("anna");
        when(modulRolle.darfBearbeiten("board")).thenReturn(true);
        backlog = String.valueOf(service.createStack(service.createBoard("Werkstatt", "test").id, "backlog", "test").id);
    }

    @AfterEach
    void leeren() {
        BoardTestDaten.leeren(jdbc);
    }

    private int karten() {
        return jdbc.queryForObject("SELECT count(*) FROM board_card", Integer.class);
    }

    @Test
    void zweimalAnlegenErgibtEineKarte() {
        String ref = quelle.anlegen(backlog, "Vermessen", TAG, "projekt-vorgang:5");
        assertThat(quelle.anlegen(backlog, "Vermessen", TAG, "projekt-vorgang:5")).isEqualTo(ref);
        assertThat(karten()).isEqualTo(1);
        assertThat(quelle.element(ref).faellig()).isEqualTo(TAG);
        assertThat(quelle.anlegen(backlog, "Bauen", TAG, "projekt-vorgang:6")).isNotEqualTo(ref);
    }

    @Test
    void einAnderesMandatLegtNichtsAnUndSiehtNichts() {
        String ref = quelle.anlegen(backlog, "Vermessen", TAG, "projekt-vorgang:5");
        when(security.getMandat()).thenReturn("fremd");
        when(modulRolle.darf("board")).thenReturn(true);
        assertThat(quelle.orteFuerNeue()).isEmpty();
        assertThatThrownBy(() -> quelle.anlegen(backlog, "X", TAG, "projekt-vorgang:7")).isInstanceOf(IllegalArgumentException.class);
        assertThat(quelle.link(ref)).isNull();
        assertThat(karten()).isEqualTo(1);
    }
}
