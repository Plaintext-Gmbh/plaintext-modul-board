/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.NoSuchElementException;

/**
 * Einzelzugriffe per Id auf Board-Entitaeten — Karte 1533 (AR1): findById liegt NUR hier (die
 * Klasse endet auf {@code Zugriff} und ist vom Archtest ausgenommen), mit Sichtbarkeitspruefung
 * auf Mandat (Board) bzw. Board-Zugehoerigkeit (Stapel/Karte). Alles andere holt Datensaetze
 * ueber diese Klasse, nicht direkt aus den Repositories.
 */
@Component
@RequiredArgsConstructor
public class BoardZugriff {

    private final BoardRepository boardRepository;
    private final BoardStackRepository stackRepository;
    private final BoardCardRepository cardRepository;
    private final BoardLabelRepository labelRepository;
    private final BoardTagRepository tagRepository;
    private final BoardCommentRepository commentRepository;
    private final BoardProzessRepository prozessRepository;
    private final BoardProzessRegelRepository regelRepository;
    private final BoardAnhangRepository anhangRepository;

    /** Board nur sichtbar im eigenen Mandat. */
    public Board board(long boardId, String mandat) {
        return boardRepository.findById(boardId)
                .filter(b -> mandat.equals(b.getMandat()))
                .orElseThrow(() -> new NoSuchElementException("Board " + boardId + " nicht im Mandat " + mandat));
    }

    public BoardStack stack(long stackId) {
        return stackRepository.findById(stackId)
                .orElseThrow(() -> new NoSuchElementException("Stapel " + stackId + " nicht gefunden"));
    }

    /** Stapel, aber nur auf dem genannten Board. */
    public BoardStack stack(long boardId, long stackId) {
        BoardStack s = stack(stackId);
        if (!s.getBoard().getId().equals(boardId)) {
            throw new NoSuchElementException("Stapel " + stackId + " nicht auf Board " + boardId);
        }
        return s;
    }

    public BoardCard card(long cardId) {
        return cardRepository.findById(cardId)
                .orElseThrow(() -> new NoSuchElementException("Karte " + cardId + " nicht gefunden"));
    }

    /** Karte, aber nur auf dem genannten Board (Deck ignoriert die Stack-Id im Pfad — Schutz = Board). */
    public BoardCard cardAufBoard(long boardId, long cardId) {
        BoardCard karte = card(cardId);
        if (!karte.getBoard().getId().equals(boardId)) {
            throw new NoSuchElementException("Karte " + cardId + " nicht auf Board " + boardId);
        }
        return karte;
    }

    public BoardLabel label(long labelId) {
        return labelRepository.findById(labelId)
                .orElseThrow(() -> new NoSuchElementException("Label " + labelId + " nicht gefunden"));
    }

    /** Einzelzugriff per Id nur hier (AR1): Tag, anschliessend Board-Zugehoerigkeit pruefen. */
    public BoardTag tag(long tagId) {
        return tagRepository.findById(tagId)
                .orElseThrow(() -> new NoSuchElementException("Tag " + tagId + " nicht gefunden"));
    }

    /** Prozess per Id; der Aufrufer prueft das Board im Mandat (Karte 2914). */
    public BoardProzess prozess(long prozessId) {
        return prozessRepository.findById(prozessId)
                .orElseThrow(() -> new NoSuchElementException("Prozess " + prozessId + " nicht gefunden"));
    }

    public BoardProzessRegel regel(long regelId) {
        return regelRepository.findById(regelId)
                .orElseThrow(() -> new NoSuchElementException("Regel " + regelId + " nicht gefunden"));
    }

    /** Karte, falls es sie gibt (Import mit fester Id). */
    public java.util.Optional<BoardCard> cardWennVorhanden(long cardId) {
        return cardRepository.findById(cardId);
    }

    /** Bild per Id; der Aufrufer prüft das Board der Karte im Mandat (Karte 3451). */
    public BoardAnhang anhang(long anhangId) {
        return anhangRepository.findById(anhangId)
                .orElseThrow(() -> new NoSuchElementException("Anhang " + anhangId + " nicht gefunden"));
    }

    public BoardComment comment(long commentId) {
        return commentRepository.findById(commentId)
                .orElseThrow(() -> new NoSuchElementException("Kommentar " + commentId + " nicht gefunden"));
    }
}
