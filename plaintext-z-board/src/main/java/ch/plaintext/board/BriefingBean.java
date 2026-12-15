/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Seite «Briefings» (Karte 2913): Verlauf der Refinements aller Boards des Mandats, neueste oben. */
@Component("briefingBean")
@Scope("session")
public class BriefingBean implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter ZEIT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    @Autowired
    private transient BoardLandkarteService landkarteService;
    @Autowired
    private transient BoardDeckService deckService;
    @Autowired
    private transient BoardMarkdownService markdown;
    @Autowired
    private transient PlaintextSecurity security;

    /** {@code html} ist bereits bereinigt ({@link BoardMarkdownService}). */
    public record Eintrag(long id, String titel, String zeit, String html, int besprochen, int verschoben, int neu)
            implements Serializable {
    }

    @Getter
    private List<Eintrag> eintraege = List.of();

    public void laden() {
        String mandat = security.getMandat();
        List<Eintrag> alle = new ArrayList<>();
        deckService.boards(mandat).forEach(b -> landkarteService.briefings(b.id, mandat).forEach(x ->
                alle.add(new Eintrag(x.id(), x.titel(), x.datum() == null ? ""
                        : ZEIT.format(x.datum().toInstant().atZone(BoardFrageService.ZONE)),
                        markdown.render(x.inhalt()), x.besprochen(), x.verschoben(), x.neu()))));
        alle.sort(Comparator.comparingLong(Eintrag::id).reversed());
        eintraege = alle;
    }
}
