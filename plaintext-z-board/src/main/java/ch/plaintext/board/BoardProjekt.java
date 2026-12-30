/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.projekt.api.VorgangPaare;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Karte 3197: Vorgänge der Projektplanung zu einer Karte. Fehlt der Vertrag des Projektmoduls, fehlt diese Bean. */
@Component
@ConditionalOnClass(name = "ch.plaintext.projekt.api.VorgangPaare")
@RequiredArgsConstructor
class BoardProjekt {

    private final ObjectProvider<VorgangPaare> paare;

    /** {paare: [{link, titel}], projekte: [{id, name}]} oder null, wenn es weder das eine noch das andere gibt. */
    Map<String, Object> zu(long karte) {
        VorgangPaare p = paare.getIfAvailable();
        if (p == null) {
            return null;
        }
        List<Map<String, Object>> verbunden = p.zu(BoardProjektQuelle.QUELLE, String.valueOf(karte)).stream()
                .map(x -> Map.<String, Object>of("link", String.valueOf(x.link()), "titel", x.projekt() + ": " + x.titel())).toList();
        List<Map<String, Object>> projekte = p.projekte().stream().map(x -> Map.<String, Object>of("id", x.id(), "name", x.name())).toList();
        return verbunden.isEmpty() && projekte.isEmpty() ? null : Map.of("paare", verbunden, "projekte", projekte);
    }

    void einplanen(Long projekt, long karte) {
        VorgangPaare p = paare.getIfAvailable();
        if (p == null || projekt == null) {
            throw new IllegalArgumentException("Bitte ein Projekt wählen");
        }
        p.einplanen(projekt, BoardProjektQuelle.QUELLE, String.valueOf(karte));
    }
}
