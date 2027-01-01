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

    /** @throws IllegalStateException wenn das eingestellte Board keine Spalte «vorrat» hat */
    @Transactional
    public Ergebnis annehmen(long boardId, BoardFeedback f, List<BoardBild> bilder) {
        BoardStack vorrat = vorrat(boardId);
        spalten.findMitSperre(vorrat.getId()); // derselbe Versand zweimal zugleich: der zweite wartet und findet die Karte des ersten
        Optional<BoardCard> schon = karten.findByBoardIdAndExternKey(boardId, f.schluessel());
        if (schon.isPresent()) {
            return new Ergebnis(schon.get().getId(), false);
        }
        String mandat = vorrat.getBoard().getMandat();
        long id = deck.createCard(boardId, vorrat.getId(), f.kartentitel(), f.text(), PRIO, null, mandat).id;
        deck.setLabel(id, LABEL, FARBE, mandat);
        BoardCard karte = zugriff.card(id);
        karte.setExternKey(f.schluessel());
        karte.setMandat(mandat);
        bilder.forEach(b -> anhaenge.anlegen(karte, b));
        log.info("Feedback angenommen: Karte {}, {} Bilder", id, bilder.size());
        return new Ergebnis(id, true);
    }

    /** @throws IllegalStateException wie bei {@link #annehmen} */
    @Transactional(readOnly = true)
    public void pruefeBereit(long boardId) {
        vorrat(boardId);
    }

    private BoardStack vorrat(long boardId) {
        return spalten.findByBoardId(boardId).stream().filter(s -> SPALTE.equals(s.getTitle())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Board " + boardId + " hat keine Spalte " + SPALTE));
    }
}
