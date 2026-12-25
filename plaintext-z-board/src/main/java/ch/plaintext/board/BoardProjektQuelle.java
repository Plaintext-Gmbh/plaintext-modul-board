/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.deeplink.DeepLinkService;
import ch.plaintext.bus.PlaintextBusEvent;
import ch.plaintext.bus.PlaintextBusSubscriber;
import ch.plaintext.modules.ModulApiUmsetzung;
import ch.plaintext.projekt.api.ExternesElement;
import ch.plaintext.projekt.api.ExterneVorgangQuelle;
import ch.plaintext.projekt.api.VorgangArt;
import ch.plaintext.projekt.api.VorgangTermineGeaendert;
import ch.plaintext.security.ModulRolle;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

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
@ConditionalOnClass(name = "ch.plaintext.projekt.api.ExterneVorgangQuelle$Ort") // fehlt in älteren projekt-api, dann ohne Projektplanung
@ModulApiUmsetzung(
        beschreibung = "Offers the board cards (as task, with due date) and board themes (as section) of the tenant for project planning; optionally writes changed end dates back as due date.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.INTERN,
        hinweise = {
                "Only boards of the logged-in tenant; archived cards are left out; at most 50 elements per search.",
                "References: card id, or 'thema:<tag id>' for a theme.",
                "New cards from a plan entry (card 3197) only go to the column backlog, once per plan entry, and need write access to the board.",
                "Writing back happens only with plaintext.board.projekt-rueckfluss=true and only for cards of the event's tenant."
        },
        beispiele = {"elemente(\"Gantt\")", "element(\"2926\")"})
public class BoardProjektQuelle implements ExterneVorgangQuelle, PlaintextBusSubscriber<VorgangTermineGeaendert> {

    static final String QUELLE = "board";
    static final String THEMA = "thema:";
    private static final int MAX = 50;
    /** 255 in der Datenbank, der Rest ist Platz für die Kartennummer. */
    private static final int TITEL_MAX = 235;

    private final BoardRepository boards;
    private final BoardCardRepository karten;
    private final BoardTagRepository tags;
    private final BoardZugriff zugriff;
    private final BoardDeckService deck;
    private final PlaintextSecurity security;
    private final BoardStackRepository spalten;
    private final ModulRolle modulRolle;
    private final DeepLinkService links;
    private final boolean rueckfluss;

    public BoardProjektQuelle(BoardRepository boards, BoardCardRepository karten, BoardTagRepository tags,
                              BoardZugriff zugriff, BoardDeckService deck, PlaintextSecurity security,
                              BoardStackRepository spalten, ModulRolle modulRolle, DeepLinkService links,
                              @Value("${plaintext.board.projekt-rueckfluss:false}") boolean rueckfluss) {
        this.boards = boards;
        this.karten = karten;
        this.tags = tags;
        this.zugriff = zugriff;
        this.deck = deck;
        this.security = security;
        this.spalten = spalten;
        this.modulRolle = modulRolle;
        this.links = links;
        this.rueckfluss = rueckfluss;
    }

    @Override
    public String quelle() {
        return QUELLE;
    }

    @Override
    public List<ExternesElement> elemente(String suche) {
        pruefeRolle();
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
        pruefeRolle();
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

    /** Mit Text statt leerer Liste, damit die Projektplanung den Grund nennen kann (Karte 3197). */
    private void pruefeRolle() {
        if (!modulRolle.darf(QUELLE)) {
            throw new SecurityException("Für Karten und Themen fehlt dir die Rolle für das Board");
        }
    }

    /** Nur die Spalte «backlog» jedes Boards (Entscheid zu Karte 3197), damit kein Agent eine Karte ungeprüft beginnt. */
    @Override
    public List<Ort> orteFuerNeue() {
        if (!modulRolle.darfBearbeiten(QUELLE)) {
            return List.of();
        }
        return boards.findByMandat(security.getMandat()).stream()
                .flatMap(b -> spalten.findByBoardIdOrderBySortIndex(b.getId()).stream()
                        .filter(s -> "backlog".equals(BoardVerbindungsQuelle.name(s)))
                        .map(s -> new Ort(String.valueOf(s.getId()), b.getTitle() + ", " + s.getTitle()))).toList();
    }

    /** Derselbe Vorgang ergibt je Board eine einzige Karte, auch wenn sie inzwischen verschoben oder archiviert ist. */
    @Override
    @Transactional
    public String anlegen(String ort, String titel, LocalDate faellig, String schluessel) {
        if (orteFuerNeue().stream().noneMatch(o -> o.ref().equals(ort))) {
            throw new IllegalArgumentException("Dieser Ort nimmt nichts Neues an");
        }
        long spalte = Long.parseLong(ort);
        spalten.findMitSperre(spalte); // zwei gleiche Anfragen nacheinander, nicht zugleich
        long boardId = spalten.findById(spalte).orElseThrow().getBoard().getId();
        return karten.findByBoardIdAndExternKey(boardId, schluessel).map(k -> String.valueOf(k.getId())).orElseGet(() -> {
            String mandat = security.getMandat();
            String kurz = titel.length() > TITEL_MAX ? titel.substring(0, TITEL_MAX - 1) + "…" : titel;
            long id = deck.createCard(boardId, spalte, kurz, "", null, faellig.toString(), mandat).id;
            karten.findById(id).orElseThrow().setExternKey(schluessel);
            deck.addComment(id, "Aus einem Vorgang im Projekt angelegt.", security.getUser(), security.getUser(), mandat);
            return String.valueOf(id);
        });
    }

    @Override
    public String link(String ref) {
        return ref.startsWith(THEMA) || !modulRolle.darf(QUELLE) || element(ref) == null ? null
                : links.buildRelativeLink(KarteDeepLinkTarget.TYP, security.getMandat(), ref);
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
