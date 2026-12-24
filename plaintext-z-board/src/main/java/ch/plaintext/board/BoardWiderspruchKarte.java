/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.bus.ExecutionScope;
import ch.plaintext.bus.PlaintextBusEvent;
import ch.plaintext.bus.PlaintextBusSubscriber;
import ch.plaintext.i18n.seeds.I18nSeedsRead;
import ch.plaintext.i18n.seeds.I18nSeedsRead.Contradiction;
import ch.plaintext.i18n.seeds.I18nSeedsRead.Source;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Karte 3190: Übersetzen zwei Module denselben deutschen Text verschieden, entsteht daraus eine Karte, statt dass es nur
 * im Log steht. root meldet nach jedem Start, was in den Übersetzungsdateien steht. Es gibt höchstens eine offene Karte,
 * neue Widersprüche kommen dort dazu. Nur mit {@code plaintext.board.widerspruch-stapel=<Stapel-Id>}, Vorgabe aus.
 *
 * <p>Das Gedächtnis ist die Karte selbst: Jeder Widerspruch trägt eine Kennung aus Text und Sprache. Steht sie auf der
 * offenen Karte, geschieht nichts; fehlt der Widerspruch bei einem späteren Start, kommt ein Vermerk dazu. Offen =
 * weder archiviert noch im Stapel «done».</p>
 *
 * <p>Die Meldung kann doppelt und gleichzeitig kommen (Kind-Kontexte, zwei Slots beim Umschalten). Darum sperrt jeder
 * Lauf zuerst den Stapel in der Datenbank: Der zweite wartet und findet dann die Karte des ersten.</p>
 */
@Slf4j
@Component
@ConditionalOnClass(name = "ch.plaintext.i18n.seeds.I18nSeedsRead")
public class BoardWiderspruchKarte implements PlaintextBusSubscriber<I18nSeedsRead> {

    static final String TITEL = "Übersetzungen mehrerer Module widersprechen sich";
    private static final String KENNUNG = "W-[0-9a-f]{10}";
    /** Gruppe 1: Widerspruch eingetragen, Gruppe 2: aufgelöst. Es gilt der letzte Eintrag auf der Karte. */
    private static final Pattern EINTRAG = Pattern.compile("`(" + KENNUNG + ")`|(" + KENNUNG + ") aufgelöst");
    private static final int GANZ_UNTEN = 999;

    private static final String AUFTRAG = """
            Automatisch angelegt beim Start der Anwendung (Karte 3190), tiefe Priorität.

            ## Worum es geht
            Der deutsche Text ist der Schlüssel, alle Module teilen sich eine Übersetzung je Sprache. Die Module unten \
            übersetzen denselben Text verschieden. Es gilt immer nur eine Fassung: zuerst `plaintext-root.csv`, danach der \
            Dateiname alphabetisch.

            ## Auftrag
            - [ ] Je Widerspruch entscheiden, welche Übersetzung stimmt, und in allen genannten Dateien gleich schreiben. \
            Die Datei liegt im Repo des Moduls unter `src/main/resources/i18n/<Datei>`.
            - [ ] Meint ein Modul wirklich etwas anderes, bekommt es einen eigenen, eindeutigen deutschen Text («Neu beginnen» \
            statt «Neu»), in der Seite und in der CSV-Datei. Keine Übersetzung je Modul bauen.
            - [ ] Wortwahl nach der Wortliste aus Karte 3151. Schweizer Schreibweise: kein ß, Schweizer Begriffe auch auf \
            Französisch und Italienisch.
            - [ ] Ein PR je Modul, Diff an den jumphost.

            Nach dem Rollout vermerkt der nächste Start hier von selbst, was aufgelöst ist.

            ## Widersprüche
            """;

    private final BoardDeckService deck;
    private final BoardCardRepository karten;
    private final BoardStackRepository stapel;
    private final TransactionTemplate transaktion;
    private final long stapelId;

    public BoardWiderspruchKarte(BoardDeckService deck, BoardCardRepository karten, BoardStackRepository stapel,
                                 PlatformTransactionManager transaktionen,
                                 @Value("${plaintext.board.widerspruch-stapel:0}") long stapelId) {
        this.deck = deck;
        this.karten = karten;
        this.stapel = stapel;
        this.transaktion = new TransactionTemplate(transaktionen);
        this.stapelId = stapelId;
    }

    @Override
    public Class<I18nSeedsRead> eventType() {
        return I18nSeedsRead.class;
    }

    @Override
    public ExecutionScope scope() {
        return ExecutionScope.APPLICATION;
    }

    @Override
    public void onEvent(I18nSeedsRead gelesen, PlaintextBusEvent<I18nSeedsRead> ctx) {
        if (stapelId > 0) {
            transaktion.executeWithoutResult(t -> nachfuehren(gelesen));
        }
    }

    private void nachfuehren(I18nSeedsRead gelesen) {
        Board board = stapel.findMitSperre(stapelId)
                .orElseThrow(() -> new NoSuchElementException("Stapel " + stapelId + " nicht gefunden")).getBoard();
        Map<String, Contradiction> heute = new LinkedHashMap<>();
        gelesen.contradictions().forEach(w -> heute.put(kennung(w), w));

        BoardCard karte = karten.findOffeneMitText(board.getId(), "%`W-%").stream()
                .filter(k -> EINTRAG.matcher(k.getDescription()).find()).findFirst().orElse(null);
        if (karte == null) {
            if (!heute.isEmpty()) {
                long id = deck.createCard(stapelId, TITEL, AUFTRAG + zeilen(heute), GANZ_UNTEN, null, board.getMandat()).id;
                log.info("Karte {} angelegt: {} Widersprüche in Übersetzungen", id, heute.size());
            }
            return;
        }
        Set<String> eingetragen = eingetragen(karte.getDescription());
        Set<String> aufgeloest = new LinkedHashSet<>(eingetragen);
        aufgeloest.removeAll(heute.keySet());
        heute.keySet().removeAll(eingetragen);
        if (!aufgeloest.isEmpty()) {
            ergaenzen(karte, "Aufgelöst", aufgeloest.stream().map(k -> "- " + k + " aufgelöst").collect(Collectors.joining("\n")));
        }
        if (!heute.isEmpty()) {
            ergaenzen(karte, "Neue Widersprüche", zeilen(heute));
        }
    }

    private void ergaenzen(BoardCard karte, String titel, String text) {
        deck.appendDescription(karte.getId(), "## " + titel + " (automatisch beim Start, "
                + LocalDate.now(BoardFrageService.ZONE) + ")\n\n" + text, karte.getBoard().getMandat());
        log.info("Karte {} ergänzt: {}", karte.getId(), titel);
    }

    private static String zeilen(Map<String, Contradiction> widersprueche) {
        return widersprueche.entrySet().stream().map(e -> zeile(e.getKey(), e.getValue())).collect(Collectors.joining("\n"));
    }

    private static String zeile(String kennung, Contradiction w) {
        List<Source> quellen = w.sources();
        return "- `" + kennung + "` «" + einzeilig(w.label()) + "» (" + w.language() + ")\n"
                + "  - gilt heute: " + quelle(quellen.get(0)) + "\n"
                + quellen.stream().skip(1).map(q -> "  - auch in: " + quelle(q)).collect(Collectors.joining("\n"));
    }

    private static String quelle(Source q) {
        return "«" + einzeilig(q.text()) + "» aus `" + q.file() + "`" + (q.module().isEmpty() ? "" : ", Modul `" + q.module() + "`");
    }

    /** Text aus einer Datei: weder Zeilenumbruch noch Backtick, sonst zerfällt die Liste oder entsteht eine falsche Kennung. */
    private static String einzeilig(String text) {
        return text.replaceAll("\\s+", " ").replace('`', '\'');
    }

    /** Kennungen, deren letzter Eintrag nicht «aufgelöst» lautet. */
    private static Set<String> eingetragen(String text) {
        Set<String> l = new LinkedHashSet<>();
        Matcher m = EINTRAG.matcher(text);
        while (m.find()) {
            if (m.group(1) != null) {
                l.add(m.group(1));
            } else {
                l.remove(m.group(2));
            }
        }
        return l;
    }

    static String kennung(Contradiction w) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest((w.language() + "|" + w.label()).getBytes(StandardCharsets.UTF_8));
            return "W-" + HexFormat.of().formatHex(h, 0, 5);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
