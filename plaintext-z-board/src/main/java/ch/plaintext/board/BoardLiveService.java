/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.Serializable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Live-Briefing (Karte 2913): merkt je Board, was die KI gerade zeigt. Offene Board-Seiten mit «Briefing live»
 * fragen danach. ponytail: nur im Speicher dieser Instanz, ein Neustart vergisst es; reicht fuer einen aktiven Slot.
 */
@Service
@RequiredArgsConstructor
public class BoardLiveService {

    private final BoardZugriff zugriff;
    private final Map<Long, Zeige> stand = new ConcurrentHashMap<>();

    /** {@code nr} steigt mit jedem Zeigen, daran erkennt die Seite etwas Neues. */
    public record Zeige(long nr, String spalte, String gruppe, Long karte, boolean oeffnen, String element)
            implements Serializable {
    }

    public Zeige zeigen(long boardId, String spalte, String gruppe, Long karte, boolean oeffnen, String element,
                        String mandat) {
        zugriff.board(boardId, mandat);
        if (karte != null) {
            zugriff.cardAufBoard(boardId, karte);
        } else if (oeffnen || element != null) {
            throw new IllegalArgumentException("oeffnen und element brauchen eine karteId");
        }
        return stand.merge(boardId, new Zeige(1, spalte, gruppe, karte, oeffnen || element != null, element),
                (alt, neu) -> new Zeige(alt.nr() + 1, neu.spalte(), neu.gruppe(), neu.karte(), neu.oeffnen(),
                        neu.element()));
    }

    /** Was zuletzt gezeigt wurde, oder null. Der Aufrufer hat das Board bereits im Mandat geladen. */
    public Zeige stand(Long boardId) {
        return boardId == null ? null : stand.get(boardId);
    }
}
