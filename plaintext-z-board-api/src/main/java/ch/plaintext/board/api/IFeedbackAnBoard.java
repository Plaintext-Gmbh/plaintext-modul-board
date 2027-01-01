/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board.api;

import ch.plaintext.modules.ModulApi;

import java.util.List;

/**
 * What a module in the same application sends to the board on the event bus, scope {@code APPLICATION} (Karte 3456). The board can only
 * turn it into a feedback card; tenant, column and label are fixed there. It answers each message with {@link FeedbackErgebnis}.
 * No answer means that no board listens.
 */
@ModulApi(art = ModulApi.Art.DTO)
public sealed interface IFeedbackAnBoard {

    /** A UUID that comes back in the answer. The same one never creates a second card, so sending again is always allowed. */
    String kennung();

    /**
     * A feedback that becomes a card.
     *
     * @param kennung      see {@link IFeedbackAnBoard#kennung()}
     * @param art          {@code FEHLER}, {@code VERBESSERUNG}, {@code FRAGE} or {@code IDEE}
     * @param titel        one line, at most 150 characters
     * @param beschreibung at most 10000 characters
     * @param modul        module id
     * @param version      version of the module, may be {@code null}
     * @param seite        page without parameters
     * @param autor        the real account
     * @param angesehenAls the invented person the account was acting as, may be {@code null}
     * @param fenster      {@code <width>x<height>}, may be {@code null}
     * @param darstellung  {@code hell} or {@code dunkel}, may be {@code null}
     * @param bilder       at most three, PNG or JPEG, at most 5 MB each
     */
    record Meldung(String kennung, String art, String titel, String beschreibung, String modul, String version, String seite, String autor,
                   String angesehenAls, String fenster, String darstellung, List<byte[]> bilder) implements IFeedbackAnBoard {
    }

    /**
     * Asks whether a card could be created, without creating one.
     *
     * @param kennung see {@link IFeedbackAnBoard#kennung()}
     */
    record Probe(String kennung) implements IFeedbackAnBoard {
    }
}
