/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.deeplink.DeepLinkTarget;
import ch.plaintext.security.ModulRolle;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Direktlink auf eine Karte (Karte 3196), zum Beispiel aus einem Kalendereintrag. Er gewährt kein Recht. */
@Component
@RequiredArgsConstructor
public class KarteDeepLinkTarget implements DeepLinkTarget {

    static final String TYP = "boardkarte";
    static final String PARAMETER = "karte";

    private final BoardZugriff zugriff;
    private final ModulRolle modulRolle;

    @Override
    public String getType() {
        return TYP;
    }

    @Override
    public String getView() {
        return "board.html";
    }

    @Override
    public String getLabel() {
        return "Board-Karte";
    }

    @Override
    public String getParamName() {
        return PARAMETER;
    }

    @Override
    public boolean isAccessible(String mandat, String id) {
        try {
            return modulRolle.darf(BoardVerbindungsQuelle.TYP) && zugriff.cardWennVorhanden(Long.parseLong(id))
                    .filter(k -> k.getBoard().getMandat().equalsIgnoreCase(mandat)).isPresent();
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
