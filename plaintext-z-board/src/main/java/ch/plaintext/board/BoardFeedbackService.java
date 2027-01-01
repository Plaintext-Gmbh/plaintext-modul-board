/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** Macht aus einer geprüften Rückmeldung eine Karte (Karte 3451). Mandat, Spalte und Label stehen hier fest, nie in der Anfrage. */
@Service
@RequiredArgsConstructor
@Slf4j
public class BoardFeedbackService {

    static final String SPALTE = "vorrat";
    static final String LABEL = "Feedback";
    private static final String FARBE = "ad1457";
    private static final int PRIO = 500; // wie deck new

    private final BoardDeckService deck;
    private final BoardAnhangService anhaenge;
    private final BoardStackRepository spalten;
    private final BoardCardRepository karten;
    private final BoardZugriff zugriff;

    record Ergebnis(long nummer, boolean neu) {
    }

    /** Die Kennung gehört schon einer anderen Quelle. Mehr erfährt der Absender nicht. */
    static class FremdeKennung extends IllegalArgumentException {
        FremdeKennung() {
            super("Diese Meldung hat das Board schon aus einer anderen Quelle.");
        }
    }

    /**
     * shortcut: kommt dieselbe Kennung zugleich für zwei verschiedene Boards, entstehen zwei Karten; eine gemeinsame Sperre, falls das je vorkommt
     *
     * @throws IllegalStateException wenn das Board der Quelle fehlt, das Mandat gewechselt oder keine Spalte «vorrat» hat
     */
    @Transactional
    public Ergebnis annehmen(BoardFeedbackZugaenge.Quelle quelle, BoardFeedback f, List<BoardBild> bilder) {
        long boardId = quelle.board();
        BoardStack vorrat = vorrat(quelle);
        spalten.findMitSperre(vorrat.getId()); // derselbe Versand zweimal zugleich: der zweite wartet und findet die Karte des ersten
        List<BoardCard> schon = karten.findByExternKeyOrderById(f.schluessel());
        if (!schon.isEmpty()) {
            return new Ergebnis(schon.stream().filter(k -> gleich(k.getExternQuelle(), quelle.name())).findFirst().orElseThrow(FremdeKennung::new).getId(), false);
        }
        String mandat = vorrat.getBoard().getMandat();
        long id = deck.createCard(boardId, vorrat.getId(), f.kartentitel(), f.text(), PRIO, null, mandat).id;
        deck.setLabel(id, LABEL, FARBE, mandat);
        BoardCard karte = zugriff.card(id);
        karte.setExternKey(f.schluessel());
        karte.setExternQuelle(quelle.name());
        karte.setMandat(mandat);
        bilder.forEach(b -> anhaenge.anlegen(karte, b));
        log.info("Feedback angenommen: Karte {}, {} Bilder", id, bilder.size());
        return new Ergebnis(id, true);
    }

    /** @throws IllegalStateException wie bei {@link #annehmen} */
    @Transactional(readOnly = true)
    public Board pruefeBereit(BoardFeedbackZugaenge.Quelle quelle) {
        return vorrat(quelle).getBoard();
    }

    @Transactional(readOnly = true)
    public boolean istBereit(long boardId) {
        return spalte(boardId).isPresent();
    }

    private static boolean gleich(String a, String b) {
        return a == null ? b == null : a.equalsIgnoreCase(b);
    }

    private BoardStack vorrat(BoardFeedbackZugaenge.Quelle quelle) {
        BoardStack s = spalte(quelle.board()).orElseThrow(() -> new IllegalStateException("Board " + quelle.board() + " hat keine Spalte " + SPALTE));
        if (quelle.mandat() != null && !quelle.mandat().equals(s.getBoard().getMandat())) {
            throw new IllegalStateException("Board " + quelle.board() + " gehört nicht mehr zum Mandat des Zugangs");
        }
        return s;
    }

    private Optional<BoardStack> spalte(long boardId) {
        return spalten.findByBoardId(boardId).stream().filter(s -> SPALTE.equals(s.getTitle())).findFirst();
    }
}
