/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.skripte.LangsameMaschine;
import ch.plaintext.skripte.SkriptVorlagen;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** Karte 3406: Jede mitgelieferte Datei besteht dieselbe Prüfung wie eine gespeicherte Änderung, sonst liesse sie sich nicht mehr speichern. */
class MitgelieferteSkripteTest {

    @Test
    void alleDateienSindGueltig() throws IOException {
        Resource[] dateien = new PathMatchingResourcePatternResolver().getResources("classpath*:META-INF/plaintext/skripte/board/*");
        assertThat(dateien).hasSizeGreaterThan(15);
        for (Resource d : dateien) {
            String name = d.getFilename();
            String inhalt = d.getContentAsString(StandardCharsets.UTF_8);
            assertThat(name).matches("[a-z0-9-]+\\.(js|html|css|browser\\.js)");
            if (name.endsWith(".html")) {
                assertThatCode(() -> new SkriptVorlagen().pruefe(name.replace(".html", ""), inhalt)).as(name).doesNotThrowAnyException();
            } else if (name.endsWith(".js")) {
                assertThatCode(() -> LangsameMaschine.laufzeit().pruefe(name, inhalt)).as(name).doesNotThrowAnyException();
            }
        }
    }
}
