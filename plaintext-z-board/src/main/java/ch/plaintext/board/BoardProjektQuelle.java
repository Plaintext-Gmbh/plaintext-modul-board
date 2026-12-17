/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.bus.PlaintextBusEvent;
import ch.plaintext.bus.PlaintextBusSubscriber;
import ch.plaintext.modules.ModulApiUmsetzung;
import ch.plaintext.projekt.api.ExternesElement;
import ch.plaintext.projekt.api.ExterneVorgangQuelle;
import ch.plaintext.projekt.api.VorgangArt;
import ch.plaintext.projekt.api.VorgangTermineGeaendert;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

/**
 * Board-POC der Projektplanung (Karte 2926): bietet Karten (als Vorgang) und Themen (als Abschnitt) des Mandats zum
 * Einplanen an und schreibt geänderte Termine als Fälligkeit zurück in die Karte. Kopplung nur über
 * {@code plaintext-modul-projekt-api}; ohne sie im Klassenpfad entsteht die Bean nicht.
 *
 * <p>Rückfluss nur mit {@code plaintext.board.projekt-rueckfluss=true} (Vorgabe aus: Entscheid im Auftrag Daniels
 * 17.12.2026, auf PROD erst, wenn Daniel ihn einschaltet). Geschrieben wird das Ende als Fälligkeit, nur für Karten im
 * Mandat des Ereignisses.</p>
 */
@Slf4j
@Component
@ConditionalOnClass(name = "ch.plaintext.projekt.api.ExterneVorgangQuelle")
@ModulApiUmsetzung(
        beschreibung = "Offers the board cards (as task, with due date) and board themes (as section) of the tenant for project planning; optionally writes changed end dates back as due date.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.INTERN,
        hinweise = {
                "Only boards of the logged-in tenant; archived cards are left out; at most 50 elements per search.",
                "References: card id, or 'thema:<tag id>' for a theme.",
                "Writing back happens only with plaintext.board.projekt-rueckfluss=true and only for cards of the event's tenant."
        },
        beispiele = {"elemente(\"Gantt\")", "element(\"2926\")"})
public class BoardProjektQuelle implements ExterneVorgangQuelle, PlaintextBusSubscriber<VorgangTermineGeaendert> {

    static final String QUELLE = "board";
    static final String THEMA = "thema:";
    private static final int MAX = 50;

    private final BoardRepository boards;
    private final BoardCardRepository karten;
    private final BoardTagRepository tags;
    private final BoardZugriff zugriff;
    private final BoardDeckService deck;
    private final PlaintextSecurity security;
    private final boolean rueckfluss;

    public BoardProjektQuelle(BoardRepository boards, BoardCardRepository karten, BoardTagRepository tags,
                              BoardZugriff zugriff, BoardDeckService deck, PlaintextSecurity security,
                              @Value("${plaintext.board.projekt-rueckfluss:false}") boolean rueckfluss) {
        this.boards = boards;
        this.karten = karten;
        this.tags = tags;
        this.zugriff = zugriff;
        this.deck = deck;
        this.security = security;
        this.rueckfluss = rueckfluss;
    }

    @Override
    public String quelle() {
        return QUELLE;
    }

    @Override
    public List<ExternesElement> elemente(String suche) {
        String s = suche == null ? "" : suche.trim().toLowerCase(Locale.ROOT);
        List<ExternesElement> l = new ArrayList<>();
        for (Board b : boards.findByMandat(security.getMandat())) {
            tags.findByBoardId(b.getId()).stream().filter(t -> passt(t.getTitle(), s))
                    .forEach(t -> l.add(thema(t)));
            karten.findByBoardId(b.getId()).stream().filter(k -> !k.isArchived())
                    .filter(k -> passt(k.getTitle(), s) || String.valueOf(k.getId()).equals(s))
                    .forEach(k -> l.add(karte(k)));
        }
        return l.size() > MAX ? l.subList(0, MAX) : l;
    }

    @Override
    public ExternesElement element(String ref) {
        String mandat = security.getMandat();
        try {
            if (ref.startsWith(THEMA)) {
                BoardTag t = zugriff.tag(Long.parseLong(ref.substring(THEMA.length())));
                zugriff.board(t.getBoard().getId(), mandat);
                return thema(t);
            }
            BoardCard k = zugriff.card(Long.parseLong(ref));
            zugriff.board(k.getBoard().getId(), mandat);
            return karte(k);
        } catch (NoSuchElementException | NumberFormatException e) {
            return null;
        }
    }

    @Override
    public Class<VorgangTermineGeaendert> eventType() {
        return VorgangTermineGeaendert.class;
    }

    @Override
    public void onEvent(VorgangTermineGeaendert e, PlaintextBusEvent<VorgangTermineGeaendert> ctx) {
        if (!rueckfluss || !QUELLE.equals(e.quelle()) || e.quelleRef() == null || e.quelleRef().startsWith(THEMA)
                || ctx.mandant() == null) {
            return;
        }
        try {
            deck.setDueDate(Long.parseLong(e.quelleRef()), e.ende().toString(), ctx.mandant());
        } catch (NoSuchElementException | IllegalArgumentException ex) {
            log.warn("Projekt-Rückfluss: Karte {} nicht gesetzt: {}", e.quelleRef(), ex.getMessage());
        }
    }

    private static boolean passt(String titel, String s) {
        return s.isEmpty() || (titel != null && titel.toLowerCase(Locale.ROOT).contains(s));
    }

    private static ExternesElement karte(BoardCard k) {
        LocalDate faellig = k.getDueDate() == null ? null
                : java.time.Instant.ofEpochMilli(k.getDueDate().getTime()).atZone(BoardFrageService.ZONE).toLocalDate();
        return new ExternesElement(QUELLE, String.valueOf(k.getId()), k.getTitle(), VorgangArt.VORGANG, faellig);
    }

    private static ExternesElement thema(BoardTag t) {
        return new ExternesElement(QUELLE, THEMA + t.getId(), "Thema " + t.getTitle(), VorgangArt.ABSCHNITT, null);
    }
}
