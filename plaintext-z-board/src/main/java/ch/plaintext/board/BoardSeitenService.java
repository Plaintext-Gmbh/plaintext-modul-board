/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Karte 3406: Schreibwege der Seiten, die mehrere Schritte des {@link BoardDeckService} zusammen ausführen, alle oder keinen. Jede
 * Karte wird im Mandat geprüft; Speichern und Entscheiden halten ihre Zeile, damit zwischen Vergleich und Schreiben niemand ändert.
 */
@Service
@RequiredArgsConstructor
public class BoardSeitenService {

    /** Die Lane «Ohne Thema»; leer = Board ohne Lanes, dann bleibt das Thema. */
    static final String OHNE_THEMA = "0";
    private static final int TITEL_MAX = 255;
    private static final int NUMMER_MAX = 20; // eine neue Karte bekommt hinten ihre Nummer

    private final BoardDeckService deck;
    private final BoardFrageService fragen;
    private final BoardCardRepository karten;

    @Transactional
    public long anlegen(long board, long spalte, String lane, String titel, String text, LocalDate faellig, String mandat) {
        Long thema = thema(lane);
        long id = deck.createCard(board, spalte, titel(titel, TITEL_MAX - NUMMER_MAX), text == null || text.isBlank() ? null : text.strip(), null,
                faellig == null ? null : faellig.toString(), mandat).id;
        if (thema != null) {
            deck.setThemaId(id, thema, mandat);
        }
        return id;
    }

    /** @return ob inzwischen angehängte Abschnitte dazukamen; null bei einem Konflikt, dann ist nichts gespeichert */
    @Transactional
    public Boolean speichern(long karte, String titel, String text, String basis, LocalDate faellig, String mandat) {
        String neuerTitel = titel(titel, TITEL_MAX);
        BoardCard k = gehalten(karte, mandat);
        String aktuell = k.getDescription();
        String neu = BoardKartenText.zusammenfuehren(basis, text, aktuell);
        if (neu == null) {
            return null;
        }
        boolean ergaenzt = text != null && !BoardKartenText.stand(aktuell).equals(basis) && !BoardKartenText.stand(text).equals(basis);
        deck.updateCard(k.getBoard().getId(), k.getStack().getId(), karte, neuerTitel, neu, null, null, mandat);
        deck.setDueDate(karte, faellig == null ? null : faellig.toString(), mandat);
        return ergaenzt;
    }

    /** Legt die Karte vor {@code vor} (null = ans Ende) und gibt ihr das Thema der Ziel-Lane (Karte 2914). */
    @Transactional
    public void einreihen(long karte, long ziel, Long vor, String lane, String mandat) {
        String gewuenscht = lane == null ? "" : lane.strip();
        Long thema = thema(gewuenscht);
        deck.einreihen(karte, ziel, vor, mandat);
        themaAusLane(karte, gewuenscht, thema, mandat);
    }

    @Transactional
    public void einreihenMitAusnahme(long karte, long ziel, Long vor, String lane, String grund, String mandat) {
        String gewuenscht = lane == null ? "" : lane.strip();
        Long thema = thema(gewuenscht);
        deck.einreihenMitAusnahme(karte, ziel, vor, grund, mandat);
        themaAusLane(karte, gewuenscht, thema, mandat);
    }

    public record Platz(int platz, int von) {
    }

    /** Eine Position hoch (-1) oder runter (1) in der eigenen Spalte, {@code jeThema} in der eigenen Swimlane; am Rand bleibt sie stehen. */
    @Transactional
    public Platz schieben(long karte, int richtung, boolean jeThema, String mandat) {
        BoardCard k = gehalten(karte, mandat);
        Long thema = k.getThema() == null ? null : k.getThema().getId();
        List<Long> reihe = karten.findKurz(List.of(k.getStack().getId()), "%%").stream().filter(x -> !jeThema || Objects.equals(x.getThemaId(), thema))
                .map(BoardCardRepository.Kurz::getId).toList();
        int von = reihe.indexOf(karte);
        int nach = Math.clamp(von + (long) richtung, 0, reihe.size() - 1);
        if (nach < von) {
            deck.einreihen(karte, k.getStack().getId(), reihe.get(nach), mandat);
        } else if (nach > von) {
            deck.einreihen(karte, k.getStack().getId(), nach + 1 < reihe.size() ? reihe.get(nach + 1) : null, mandat);
        }
        return new Platz(nach + 1, reihe.size());
    }

    /** Beantwortet die gezeigte Rückfrage. {@code zeit} nennt sie: eine neuere derselben Karte bekommt nie die Antwort auf die alte (Karte 3173). */
    @Transactional
    public void entscheiden(long karte, String zeit, int option, String detail, String mandat) {
        BoardCard k = gehalten(karte, mandat);
        BoardFrageService.offeneFrage(k.getDescription()).filter(f -> BoardFrageService.ZEIT.format(f.zeit()).equals(zeit))
                .orElseThrow(() -> new IllegalArgumentException("Diese Rückfrage ist nicht mehr offen."));
        fragen.entscheiden(karte, option, detail, mandat);
    }

    private BoardCard gehalten(long karte, String mandat) {
        return karten.sperre(karte).filter(k -> mandat.equals(k.getBoard().getMandat()))
                .orElseThrow(() -> new NoSuchElementException("Karte " + karte + " nicht gefunden"));
    }

    private void themaAusLane(long karte, String lane, Long thema, String mandat) {
        if (lane.isEmpty()) {
            return;
        }
        BoardDeckJson.TagJson bisher = deck.card(karte, mandat).thema;
        if (!Objects.equals(bisher == null ? null : (Long) bisher.id, thema)) {
            deck.setThemaId(karte, thema, mandat);
        }
    }

    private static Long thema(String lane) {
        if (lane == null || lane.isBlank() || OHNE_THEMA.equals(lane.strip())) {
            return null;
        }
        if (!lane.strip().matches("\\d{1,18}")) {
            throw new NoSuchElementException("Swimlane");
        }
        return Long.valueOf(lane.strip());
    }

    private static String titel(String titel, int hoechstens) {
        String t = titel == null ? "" : titel.strip();
        if (t.isEmpty() || t.length() > hoechstens) {
            throw new IllegalArgumentException("Der Titel fehlt oder ist zu lang.");
        }
        return t;
    }
}
