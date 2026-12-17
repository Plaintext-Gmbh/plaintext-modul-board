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

    /**
     * {@code nr} steigt mit jedem Zeigen, daran erkennt die Seite etwas Neues. Karte 2920: {@code lane} = Thema der
     * Swimlane, {@code nurDas} klappt alles andere zu, {@code vollbild}/{@code abschnitt}/{@code scrollen}
     * (Pixel je Sekunde, 0 = anhalten) wirken in der offenen Karte.
     */
    public record Zeige(long nr, String spalte, String gruppe, Long karte, boolean oeffnen, String element,
                        String lane, boolean nurDas, boolean vollbild, String abschnitt, Integer scrollen)
            implements Serializable {

        public Zeige(long nr, String spalte, String gruppe, Long karte, boolean oeffnen, String element) {
            this(nr, spalte, gruppe, karte, oeffnen, element, null, false, false, null, null);
        }
    }

    public Zeige zeigen(long boardId, String spalte, String gruppe, Long karte, boolean oeffnen, String element,
                        String mandat) {
        return zeigen(boardId, new Zeige(0, spalte, gruppe, karte, oeffnen, element), mandat);
    }

    /** Merkt den Wunsch als neuen Stand des Boards; {@code wunsch.nr()} zaehlt nicht. */
    public Zeige zeigen(long boardId, Zeige w, String mandat) {
        zugriff.board(boardId, mandat);
        boolean inKarte = w.element() != null || w.vollbild() || w.abschnitt() != null || w.scrollen() != null;
        if (w.karte() != null) {
            zugriff.cardAufBoard(boardId, w.karte());
        } else if (w.oeffnen() || inKarte) {
            throw new IllegalArgumentException("oeffnen, element, vollbild, abschnitt und scrollen brauchen eine karteId");
        }
        if (w.scrollen() != null && (w.scrollen() < 0 || w.scrollen() > 2000)) {
            throw new IllegalArgumentException("scrollen: 0 bis 2000 Pixel je Sekunde, 0 haelt an");
        }
        return stand.compute(boardId, (id, alt) -> new Zeige(alt == null ? 1 : alt.nr() + 1, w.spalte(), w.gruppe(),
                w.karte(), w.oeffnen() || inKarte, w.element(), w.lane(), w.nurDas(), w.vollbild(), w.abschnitt(),
                w.scrollen()));
    }

    /** Was zuletzt gezeigt wurde, oder null. Der Aufrufer hat das Board bereits im Mandat geladen. */
    public Zeige stand(Long boardId) {
        return boardId == null ? null : stand.get(boardId);
    }
}
