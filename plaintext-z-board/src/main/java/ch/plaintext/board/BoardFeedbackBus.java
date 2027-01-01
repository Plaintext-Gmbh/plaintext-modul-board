/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.board.api.FeedbackErgebnis;
import ch.plaintext.board.api.IFeedbackAnBoard;
import ch.plaintext.bus.ExecutionScope;
import ch.plaintext.bus.PlaintextBusEvent;
import ch.plaintext.bus.PlaintextBusSubscriber;
import ch.plaintext.bus.PlaintextEventBus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Karte 3456: Rückmeldungen aus derselben Anwendung über den Bus. Gleiche Prüfung und gleicher Dienst wie an der Annahmestelle
 * ({@link BoardFeedbackController}), nur ohne Schlüssel. Zu, solange {@code plaintext.board.feedback.board} fehlt.
 */
@Component
@Slf4j
public class BoardFeedbackBus implements PlaintextBusSubscriber<IFeedbackAnBoard> {

    private final BoardFeedbackService service;
    private final PlaintextEventBus bus;
    private final BoardFeedbackZugaenge.Quelle quelle;
    private final String adresse;

    public BoardFeedbackBus(BoardFeedbackService service, PlaintextEventBus bus, @Value("${plaintext.board.feedback.board:0}") long board,
                            @Value("${plaintext.baseurl:}") String adresse) {
        this.service = service;
        this.bus = bus;
        this.quelle = new BoardFeedbackZugaenge.Quelle("bus", board, null);
        this.adresse = adresse.replaceFirst("/+$", "");
    }

    @Override
    public Class<IFeedbackAnBoard> eventType() {
        return IFeedbackAnBoard.class;
    }

    @Override
    public ExecutionScope scope() {
        return ExecutionScope.APPLICATION;
    }

    @Override
    public void onEvent(IFeedbackAnBoard nachricht, PlaintextBusEvent<IFeedbackAnBoard> ctx) {
        bus.publish(antwort(nachricht), ExecutionScope.APPLICATION);
    }

    private FeedbackErgebnis antwort(IFeedbackAnBoard nachricht) {
        String kennung = nachricht.kennung();
        try {
            return switch (nachricht) {
                case IFeedbackAnBoard.Probe p -> {
                    service.pruefeBereit(quelle);
                    yield new FeedbackErgebnis(kennung, true, null, null, null);
                }
                case IFeedbackAnBoard.Meldung m -> {
                    BoardFeedback f = new BoardFeedback(m.kennung(), m.art(), m.titel(), m.beschreibung(), m.modul(), m.version(), m.seite(), m.autor(),
                            m.angesehenAls(), m.fenster(), m.darstellung(), m.bilder()).geprueft();
                    List<BoardBild> bilder = f.bilder() == null ? List.of() : f.bilder().stream().map(BoardBild::aus).toList();
                    long nummer = service.annehmen(quelle, f, bilder).nummer();
                    yield new FeedbackErgebnis(kennung, true, nummer, adresse + "/board.html?karte=" + nummer, null);
                }
            };
        } catch (IllegalArgumentException e) {
            return abgelehnt(kennung, e.getMessage());
        } catch (IllegalStateException e) {
            log.warn("Feedback nicht angenommen: {}", e.getMessage());
            return abgelehnt(kennung, "Das Board ist für Feedback nicht fertig eingerichtet.");
        } catch (RuntimeException e) { // der Absender soll es erfahren statt zu warten
            log.error("Feedback nicht gespeichert", e);
            return abgelehnt(kennung, "Das Board konnte das Feedback nicht speichern.");
        }
    }

    private static FeedbackErgebnis abgelehnt(String kennung, String grund) {
        return new FeedbackErgebnis(kennung, false, null, null, grund);
    }
}
