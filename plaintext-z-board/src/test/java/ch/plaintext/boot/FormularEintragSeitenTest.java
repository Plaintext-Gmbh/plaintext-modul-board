package ch.plaintext.boot;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Karte 3173: Die Formulare nennen den Eintrag, den sie zeigen. Ohne das Tag schreibt ein zweiter Tab in den falschen. */
class FormularEintragSeitenTest {

    @Test
    void formulareNennenIhrenEintrag() throws IOException {
        zeigt("/META-INF/resources/board.xhtml", 1,
                "#{boardBean.detailSchluessel}");
        zeigt("/META-INF/resources/board/einrichten.xhtml", 1,
                "#{boardEinrichtenBean.schluessel}");
    }

    private void zeigt(String seite, int mal, String schluessel) throws IOException {
        try (var in = getClass().getResourceAsStream(seite)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(mal, text.split(java.util.regex.Pattern.quote("<pt:formularEintrag key=\"" + schluessel + "\"/>"), -1).length - 1,
                    seite + ": " + schluessel);
        }
    }
}
