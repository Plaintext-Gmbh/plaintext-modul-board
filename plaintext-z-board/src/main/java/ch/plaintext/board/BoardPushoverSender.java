/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.secrets.SecretResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * Kleiner Pushover-Sender des Board-Moduls (Karte 2824, Entscheid Daniel 07.12.2026: D2 Pushover).
 * App-Token und User-Key kommen zur Laufzeit aus dem Secret-Backend der App
 * ({@value #SECRET_APP_TOKEN} / {@value #SECRET_USER_KEY}, gesetzt per {@code set_secret}; die Werte
 * liegen im Vault und sind dieselben wie beim Werkzeug build-pushover). Werte werden NIE geloggt —
 * geloggt wird nur der HTTP-Status. Fehlende Secrets oder ein Fehler der API sind kein Abbruch:
 * der Sammler laeuft weiter und versucht es beim naechsten Mal wieder.
 */
@Component
@Slf4j
public class BoardPushoverSender {

    /** Name des App-Tokens im Secret-Backend (Root → Secrets). */
    public static final String SECRET_APP_TOKEN = "board.pushover.app-token";
    /** Name des User-Keys im Secret-Backend (Root → Secrets). */
    public static final String SECRET_USER_KEY = "board.pushover.user-key";

    private static final String API = "https://api.pushover.net/1/messages.json";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private SecretResolver secretResolver;
    private String apiUrl = API;

    /** Optional: ohne das Secrets-Modul (z.B. Modul-Tests) meldet der Sender nur «nicht gesendet». */
    @Autowired(required = false)
    void secretResolver(SecretResolver secretResolver) {
        this.secretResolver = secretResolver;
    }

    /** Test-Ziel (Fake-Endpunkt); PROD bleibt die Vorgabe. */
    void apiUrl(String apiUrl) {
        this.apiUrl = apiUrl;
    }

    /**
     * Sendet eine Nachricht mit Link. Rueckgabe true = von der API angenommen (HTTP 200);
     * false = nicht gesendet (Secrets fehlen, API-Fehler, Netz) — der Aufrufer entscheidet,
     * ob er es erneut versucht.
     */
    public boolean senden(String titel, String nachricht, String link) {
        if (secretResolver == null) {
            log.warn("Pushover nicht gesendet: kein Secret-Backend im Kontext");
            return false;
        }
        Optional<String> appToken = secretResolver.resolve(SECRET_APP_TOKEN);
        Optional<String> userKey = secretResolver.resolve(SECRET_USER_KEY);
        if (appToken.isEmpty() || userKey.isEmpty()) {
            log.warn("Pushover nicht gesendet: Secret {} oder {} fehlt (Root → Secrets, Werte aus dem Vault)",
                    SECRET_APP_TOKEN, SECRET_USER_KEY);
            return false;
        }
        String formular = "token=" + kodieren(appToken.get())
                + "&user=" + kodieren(userKey.get())
                + "&title=" + kodieren(titel)
                + "&message=" + kodieren(nachricht)
                + "&url=" + kodieren(link)
                + "&url_title=" + kodieren("Entscheide öffnen");
        try {
            HttpRequest anfrage = HttpRequest.newBuilder(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(formular, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> antwort = http.send(anfrage, HttpResponse.BodyHandlers.ofString());
            if (antwort.statusCode() != 200) {
                log.warn("Pushover antwortet HTTP {} — Nachricht nicht angenommen", antwort.statusCode());
                return false;
            }
            log.info("Pushover gesendet: {}", nachricht);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Pushover-Senden unterbrochen");
            return false;
        } catch (Exception e) {
            log.warn("Pushover-Senden fehlgeschlagen: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private static String kodieren(String wert) {
        return java.net.URLEncoder.encode(wert, StandardCharsets.UTF_8);
    }
}