/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import java.util.List;

/** Ein aktiver Prozess sperrt den Spaltenwechsel (Karte 2914); die Meldung nennt alles, was fehlt. */
public class BoardRegelVerletzung extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final List<String> gruende;
    private final String spalte;

    public BoardRegelVerletzung(String spalte, List<String> gruende) {
        super("Wechsel nach «" + spalte + "» gesperrt: " + String.join("; ", gruende)
                + ". Eine Ausnahme macht nur Daniel auf der Board-Seite.");
        this.spalte = spalte;
        this.gruende = List.copyOf(gruende);
    }

    public List<String> getGruende() {
        return gruende;
    }

    public String getSpalte() {
        return spalte;
    }
}
