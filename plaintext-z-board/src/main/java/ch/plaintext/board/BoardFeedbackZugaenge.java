/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Wer Feedback abgeben darf (Karte 3456): die Zugänge, die ROOT erzeugt, und weiterhin der eine aus der Umgebung ({@code plaintext.board.feedback.pruefwert}
 * und {@code .board}). Ein einfacher Prüfwert genügt, weil ein Token zufällig und 32 Byte lang ist.
 */
@Service
@Slf4j
public class BoardFeedbackZugaenge {

    private static final SecureRandom ZUFALL = new SecureRandom();

    private final BoardFeedbackZugangRepository zugaenge;
    private final BoardRepository boards;
    private final BoardFeedbackService feedback;
    private final byte[] umgebung;
    private final long umgebungBoard;

    public BoardFeedbackZugaenge(BoardFeedbackZugangRepository zugaenge, BoardRepository boards, BoardFeedbackService feedback,
                                 @Value("${plaintext.board.feedback.pruefwert:}") String pruefwert, @Value("${plaintext.board.feedback.board:0}") long board) {
        this.zugaenge = zugaenge;
        this.boards = boards;
        this.feedback = feedback;
        this.umgebung = pruefwert.strip().matches("[0-9a-fA-F]{64}") ? HexFormat.of().parseHex(pruefwert.strip()) : null;
        this.umgebungBoard = board;
        if (umgebung == null && !pruefwert.isBlank()) {
            log.warn("plaintext.board.feedback.pruefwert ist kein SHA-256 als Hex, dieser Zugang bleibt zu");
        }
    }

    /**
     * Woher eine Rückmeldung kommt und wohin sie geht.
     *
     * @param name   steht an der Karte; {@code null} ist der Zugang aus der Umgebung
     * @param mandat Mandat, für das der Zugang gilt; {@code null} nimmt das des Boards
     */
    record Quelle(String name, long board, String mandat) {
    }

    /** Vergleicht immer mit allen Zugängen und je Vergleich zeitgleich, damit die Dauer nichts über einen Treffer sagt. */
    @Transactional
    public Optional<Quelle> finde(String token) {
        byte[] hash = sha256(token == null ? "" : token);
        Quelle quelle = umgebung != null && MessageDigest.isEqual(umgebung, hash) ? new Quelle(null, umgebungBoard, null) : null;
        Long benutzt = null;
        for (BoardFeedbackZugang z : zugaenge.findByWiderrufenIsNull()) {
            if (MessageDigest.isEqual(HexFormat.of().parseHex(z.getPruefwert()), hash)) {
                quelle = new Quelle("zugang:" + z.getName(), z.getBoard().getId(), z.getMandat());
                benutzt = z.getId();
            }
        }
        if (benutzt != null) {
            zugaenge.benutzt(benutzt, LocalDateTime.now());
        }
        return Optional.ofNullable(quelle);
    }

    /** Ein Board zur Auswahl. Ohne Spalte «vorrat» ({@code bereit} falsch) lässt sich kein Token erzeugen. */
    public record Ziel(long id, String mandat, String titel, boolean bereit) {
    }

    @Transactional(readOnly = true)
    public List<Ziel> ziele() {
        return boards.findAll().stream().filter(b -> !Boolean.TRUE.equals(b.getDeleted()) && b.getMandat() != null)
                .map(b -> new Ziel(b.getId(), b.getMandat(), b.getTitle(), feedback.istBereit(b.getId())))
                .sorted(Comparator.comparing(Ziel::mandat, String.CASE_INSENSITIVE_ORDER).thenComparing(Ziel::titel, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    public record Zeile(long id, String name, String mandat, String board, LocalDateTime erstellt, LocalDateTime zuletzt, LocalDateTime widerrufen) {
    }

    /** Gültige zuerst, darin die neusten. */
    @Transactional(readOnly = true)
    public List<Zeile> liste() {
        return zugaenge.findAll().stream().sorted(Comparator.comparing((BoardFeedbackZugang z) -> z.getWiderrufen() != null)
                        .thenComparing(BoardFeedbackZugang::getErstellt, Comparator.reverseOrder()))
                .map(z -> new Zeile(z.getId(), z.getName(), z.getMandat(), z.getBoard().getTitle(), z.getErstellt(), z.getZuletzt(), z.getWiderrufen())).toList();
    }

    /** Ob es den Zugang aus der Umgebung gibt. */
    public boolean ausUmgebung() {
        return umgebung != null && umgebungBoard > 0;
    }

    /**
     * @return das Token. Nur hier und nur einmal, danach kennt es niemand mehr
     * @throws IllegalArgumentException mit einem Satz für die Seite
     */
    @Transactional
    public String erzeuge(String name, long boardId, String wer) {
        String quelle = name.strip();
        if (!quelle.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} ._-]{0,59}")) {
            throw new IllegalArgumentException("Der Name darf höchstens 60 Buchstaben, Ziffern, Leerzeichen, Punkte und Striche haben.");
        }
        Ziel ziel = ziele().stream().filter(z -> z.id() == boardId).findFirst().orElseThrow(() -> new IllegalArgumentException("Bitte ein Board wählen."));
        if (!ziel.bereit()) {
            throw new IllegalArgumentException("Diesem Board fehlt die Spalte «vorrat». Bitte zuerst anlegen.");
        }
        byte[] zufall = new byte[32];
        ZUFALL.nextBytes(zufall);
        String token = HexFormat.of().formatHex(zufall); // nur Ziffern und Buchstaben: ein Doppelklick markiert es ganz
        BoardFeedbackZugang z = new BoardFeedbackZugang();
        z.setName(quelle);
        z.setMandat(ziel.mandat());
        z.setBoard(boards.getReferenceById(boardId));
        z.setPruefwert(HexFormat.of().formatHex(sha256(token)));
        z.setErstellt(LocalDateTime.now());
        log.info("Feedback-Zugang {} «{}» für Board {} erzeugt von {}", zugaenge.save(z).getId(), quelle, boardId, wer);
        return token;
    }

    /** @throws NoSuchElementException wenn es ihn nicht gibt */
    @Transactional
    public void widerrufe(long id, String wer) {
        if (!zugaenge.existsById(id)) {
            throw new NoSuchElementException();
        }
        if (zugaenge.widerrufe(id, LocalDateTime.now()) == 1) {
            log.info("Feedback-Zugang {} widerrufen von {}", id, wer);
        }
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
