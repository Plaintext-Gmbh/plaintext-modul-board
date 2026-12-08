/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.secrets.SecretResolver;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pushover-Sender (Karte 2824) gegen einen Fake-Endpunkt (JDK-HttpServer): Formularfelder
 * kommen an, fehlende Secrets senden nicht, ein API-Fehler wird als false gemeldet.
 * Die Secret-Werte sind Testwerte und werden nie geloggt.
 */
class BoardPushoverSenderTest {

    private HttpServer server;
    private BoardPushoverSender sender;
    private final AtomicReference<String> koerper = new AtomicReference<>();
    private final AtomicReference<Integer> antwortCode = new AtomicReference<>(200);

    private static SecretResolver secrets(String appToken, String userKey) {
        return name -> switch (name) {
            case BoardPushoverSender.SECRET_APP_TOKEN -> Optional.ofNullable(appToken);
            case BoardPushoverSender.SECRET_USER_KEY -> Optional.ofNullable(userKey);
            default -> Optional.empty();
        };
    }

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/1/messages.json", tausch -> {
            koerper.set(new String(tausch.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] antwort = "{\"status\":1}".getBytes(StandardCharsets.UTF_8);
            tausch.sendResponseHeaders(antwortCode.get(), antwort.length);
            tausch.getResponseBody().write(antwort);
            tausch.close();
        });
        server.start();
        sender = new BoardPushoverSender();
        sender.apiUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/1/messages.json");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void sendetFormularMitTokenUserTitelNachrichtLink() {
        sender.secretResolver(secrets("test-app-token", "test-user-key"));

        boolean ok = sender.senden("Plaintext Board", "2 offene Entscheide",
                "https://app.plaintext.ch/entscheide.html");

        assertTrue(ok);
        String formular = koerper.get();
        assertTrue(formular.contains("token=test-app-token"), formular);
        assertTrue(formular.contains("user=test-user-key"), formular);
        assertTrue(formular.contains("title=Plaintext+Board"), formular);
        assertTrue(formular.contains("message=2+offene+Entscheide"), formular);
        assertTrue(formular.contains("url=https%3A%2F%2Fapp.plaintext.ch%2Fentscheide.html"), formular);
    }

    @Test
    void fehlendeSecrets_sendenNicht() {
        sender.secretResolver(secrets(null, null));

        boolean ok = sender.senden("Titel", "Nachricht", "https://example.test");

        assertFalse(ok);
        assertEquals(null, koerper.get());
    }

    @Test
    void ohneSecretBackend_sendenNicht() {
        boolean ok = sender.senden("Titel", "Nachricht", "https://example.test");

        assertFalse(ok);
        assertEquals(null, koerper.get());
    }

    @Test
    void apiFehler_istFalse() {
        antwortCode.set(500);
        sender.secretResolver(secrets("test-app-token", "test-user-key"));

        boolean ok = sender.senden("Titel", "Nachricht", "https://example.test");

        assertFalse(ok);
    }

    @Test
    void sonderzeichenWerdenKodiert() {
        sender.secretResolver(secrets("test-app-token", "test-user-key"));

        boolean ok = sender.senden("Titel & mehr", "Umlaute äöü + Prozent %", "https://example.test/?a=b&c=d");

        assertTrue(ok);
        String formular = koerper.get();
        assertTrue(formular.contains("title=Titel+%26+mehr"), formular);
        assertTrue(formular.contains("message=Umlaute+%C3%A4%C3%B6%C3%BC+%2B+Prozent+%25"), formular);
        assertTrue(formular.contains("url=https%3A%2F%2Fexample.test%2F%3Fa%3Db%26c%3Dd"), formular);
    }
}