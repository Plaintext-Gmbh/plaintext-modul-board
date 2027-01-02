/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.plugins.security.SicherheitsEreignis;
import ch.plaintext.boot.plugins.security.ratelimit.RateLimiter;
import java.util.Optional;
import tools.jackson.databind.node.ObjectNode;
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
import java.util.List;
import java.util.Map;

/**
 * Annahmestelle für Rückmeldungen aus einer anderen Anwendung (Karte 3451). Sie kann nur eine Karte anlegen: nichts lesen, ändern oder
 * löschen. Geprüft wird der Reihe nach Token, Menge, Grösse, und erst dann wird der Inhalt gelesen.
 * Welche Token gelten und wohin sie führen, weiss {@link BoardFeedbackZugaenge}.
 */
@RestController
@Slf4j
public class BoardFeedbackController {

    static final String PFAD = "/api/board/v1/support";
    static final String KOPF = "X-Support-Schluessel";
    /** Bis 1.19.0 hiess die Annahmestelle so. Eingetragene Absender senden weiter hierhin, beide Namen gelten gleich (Karte 3464). */
    static final String ALTER_PFAD = "/api/board/v1/feedback";
    static final String ALTER_KOPF = "X-Feedback-Schluessel";
    static final int MAX_ANFRAGE = 11 * 1024 * 1024; // der Proxy davor schliesst bei 12 MB
    static final int JE_MINUTE = 10;
    /** Falsche Token je Adresse und Minute. */
    static final int FALSCHE_JE_MINUTE = 10;
    private static final ObjectNode PROBE = JsonMapper.shared().createObjectNode().put("probe", true);
    private static final ObjectReader LESER = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build().readerFor(BoardFeedback.class);

    private final BoardFeedbackService service;
    private final BoardFeedbackZugaenge zugaenge;
    private final String adresse;
    private RateLimiter menge;
    private RateLimiter falsche;

    public BoardFeedbackController(BoardFeedbackService service, BoardFeedbackZugaenge zugaenge, @Value("${plaintext.baseurl:}") String adresse) {
        this.service = service;
        this.zugaenge = zugaenge;
        this.adresse = adresse.replaceFirst("/+$", "");
        zaehlungNeu();
    }

    /** shortcut: zählt je laufender Instanz, bei mehreren gleichzeitig in der Datenbank zählen */
    final void zaehlungNeu() {
        menge = new RateLimiter(JE_MINUTE, 60_000);
        falsche = new RateLimiter(FALSCHE_JE_MINUTE, 60_000);
    }

    @PostMapping({PFAD, ALTER_PFAD})
    public ResponseEntity<Map<String, Object>> annehmen(@RequestHeader(value = KOPF, required = false) String neu,
                                                        @RequestHeader(value = ALTER_KOPF, required = false) String alt,
                                                        HttpServletRequest anfrage) throws IOException {
        // Die Adresse hat die Hülle vor dem Umschreiben der Proxy-Köpfe bestimmt, ein Absender kann sie nicht vortäuschen.
        String absender = anfrage.getAttribute(SicherheitsEreignis.IP_ATTRIBUT) instanceof String ip ? ip : String.valueOf(anfrage.getRemoteAddr());
        if (falsche.getRemainingRequests(absender) == 0) {
            return zuViele();
        }
        Optional<BoardFeedbackZugaenge.Quelle> gefunden = zugaenge.finde(neu == null ? alt : neu);
        if (gefunden.isEmpty()) {
            if (falsche.size() > 1000) {
                falsche.cleanup();
            }
            falsche.tryConsume(absender);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        BoardFeedbackZugaenge.Quelle quelle = gefunden.get();
        if (!menge.tryConsume(String.valueOf(quelle.name()))) {
            return zuViele();
        }
        if (anfrage.getContentLengthLong() > MAX_ANFRAGE) {
            return zuGross();
        }
        byte[] roh = anfrage.getInputStream().readNBytes(MAX_ANFRAGE + 1); // die Länge im Kopf kann fehlen
        if (roh.length > MAX_ANFRAGE) {
            return zuGross();
        }
        try {
            if (istProbe(roh)) {
                Board b = service.pruefeBereit(quelle);
                return ResponseEntity.ok(Map.of("app", adresse.replaceFirst("^https?://", ""), "mandat", b.getMandat(), "board", b.getTitle()));
            }
            BoardFeedback f = lesen(roh).geprueft();
            List<BoardBild> bilder = f.bilder() == null ? List.of() : f.bilder().stream().map(BoardBild::aus).toList();
            BoardFeedbackService.Ergebnis e = service.annehmen(quelle, f, bilder);
            return ResponseEntity.status(e.neu() ? HttpStatus.CREATED : HttpStatus.OK)
                    .body(Map.of("nummer", e.nummer(), "link", adresse + "/board.html?karte=" + e.nummer(), "neu", e.neu()));
        } catch (BoardFeedbackService.FremdeKennung e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", e.getMessage()));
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

    private static ResponseEntity<Map<String, Object>> zuViele() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "60")
                .body(Map.of("message", "Zu viele Rückmeldungen auf einmal. Bitte in einer Minute nochmals senden."));
    }

    /** Genau {@code {"probe": true}}: nennt dem Absender sein Ziel und legt nichts an. */
    private static boolean istProbe(byte[] roh) {
        try {
            return roh.length < 40 && PROBE.equals(JsonMapper.shared().readTree(roh));
        } catch (JacksonException e) {
            return false; // die Absage kommt beim Lesen der Meldung
        }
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
}
