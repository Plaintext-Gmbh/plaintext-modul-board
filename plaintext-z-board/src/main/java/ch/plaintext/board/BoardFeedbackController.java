/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Annahmestelle für Rückmeldungen aus einer anderen Anwendung (Karte 3451). Sie kann nur eine Karte anlegen: nichts lesen, ändern oder
 * löschen. Geprüft wird der Reihe nach Schlüssel, Menge, Grösse, und erst dann wird der Inhalt gelesen.
 *
 * <p>Zu, solange {@code plaintext.board.feedback.pruefwert} (SHA-256 des Schlüssels als Hex) oder {@code plaintext.board.feedback.board}
 * fehlt. Der Schlüssel selbst steht nirgends in der Anwendung. Ein einfacher Prüfwert genügt, weil er zufällig und 32 Byte lang ist.</p>
 */
@RestController
@Slf4j
public class BoardFeedbackController {

    static final String PFAD = "/api/board/v1/feedback";
    static final String KOPF = "X-Feedback-Schluessel";
    static final int MAX_ANFRAGE = 11 * 1024 * 1024; // der Proxy davor schliesst bei 12 MB
    static final int JE_MINUTE = 10;
    private static final ObjectReader LESER = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build().readerFor(BoardFeedback.class);

    private final BoardFeedbackService service;
    private final byte[] pruefwert;
    private final long board;
    private final String adresse;
    private long minute;
    private int anzahl;

    public BoardFeedbackController(BoardFeedbackService service, @Value("${plaintext.board.feedback.pruefwert:}") String pruefwert,
                                   @Value("${plaintext.board.feedback.board:0}") long board, @Value("${plaintext.baseurl:}") String adresse) {
        this.service = service;
        this.pruefwert = pruefwert.strip().matches("[0-9a-fA-F]{64}") ? HexFormat.of().parseHex(pruefwert.strip()) : null;
        this.board = board;
        this.adresse = adresse.replaceFirst("/+$", "");
        if (this.pruefwert == null && !pruefwert.isBlank()) {
            log.warn("plaintext.board.feedback.pruefwert ist kein SHA-256 als Hex, die Annahmestelle bleibt zu");
        }
    }

    @PostMapping(PFAD)
    public ResponseEntity<Map<String, Object>> annehmen(@RequestHeader(value = KOPF, required = false) String schluessel,
                                                        HttpServletRequest anfrage) throws IOException {
        if (!stimmt(schluessel)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!frei(System.currentTimeMillis() / 60_000)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "60")
                    .body(Map.of("message", "Zu viele Rückmeldungen auf einmal. Bitte in einer Minute nochmals senden."));
        }
        if (anfrage.getContentLengthLong() > MAX_ANFRAGE) {
            return zuGross();
        }
        byte[] roh = anfrage.getInputStream().readNBytes(MAX_ANFRAGE + 1); // die Länge im Kopf kann fehlen
        if (roh.length > MAX_ANFRAGE) {
            return zuGross();
        }
        try {
            BoardFeedback f = lesen(roh).geprueft();
            List<BoardBild> bilder = f.bilder() == null ? List.of() : f.bilder().stream().map(BoardBild::aus).toList();
            BoardFeedbackService.Ergebnis e = service.annehmen(board, f, bilder);
            return ResponseEntity.status(e.neu() ? HttpStatus.CREATED : HttpStatus.OK)
                    .body(Map.of("nummer", e.nummer(), "link", adresse + "/board.html?karte=" + e.nummer(), "neu", e.neu()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (IllegalStateException e) {
            log.warn("Feedback nicht angenommen: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("message", "Die Annahmestelle ist nicht fertig eingerichtet."));
        }
    }

    private static ResponseEntity<Map<String, Object>> zuGross() {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(Map.of("message", "Die Bilder sind zusammen zu gross, höchstens etwa 8 MB."));
    }

    private static BoardFeedback lesen(byte[] roh) {
        try {
            BoardFeedback f = LESER.readValue(roh);
            if (f != null) {
                return f;
            }
        } catch (JacksonException e) { // die Meldung enthielte Teile der Eingabe
            log.debug("Feedback nicht lesbar: {}", e.getClass().getSimpleName());
        }
        throw new IllegalArgumentException("Die Anfrage ist nicht lesbar oder enthält ein unbekanntes Feld.");
    }

    private boolean stimmt(String schluessel) {
        if (pruefwert == null || schluessel == null) {
            return false;
        }
        try {
            return MessageDigest.isEqual(pruefwert, MessageDigest.getInstance("SHA-256").digest(schluessel.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** shortcut: zählt je laufender Instanz, bei mehreren gleichzeitig in der Datenbank zählen */
    synchronized boolean frei(long jetzt) {
        if (jetzt != minute) {
            minute = jetzt;
            anzahl = 0;
        }
        return ++anzahl <= JE_MINUTE;
    }
}
