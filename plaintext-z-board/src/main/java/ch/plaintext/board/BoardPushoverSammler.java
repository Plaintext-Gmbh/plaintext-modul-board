/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextCron;
import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardFrageService.OffeneFrage;
import ch.plaintext.settings.ISettingsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Controller;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Pushover-Sammler (Karte 2824, Entscheid Daniel 07.12.2026 23:32): NICHT sofort je Entscheid,
 * sondern gesammelt — hoechstens alle {@value #INTERVALL_DEFAULT} Minuten eine Nachricht
 * «n offene Entscheide» mit Link auf {@code entscheide.html}. Nachts gar nicht (Ruhezeit,
 * Vorgabe 22:00–07:00); was nachts auflaeuft, kommt als eine Nachricht um 07:00.
 * <p>
 * Takt: jede Minute ueber das PlaintextCron-Framework (Muster TagebuchCron aus dem Briefing-Modul);
 * ob wirklich gesendet wird, entscheiden die Einstellungen. Ruhezeit und Intervall sind
 * Einstellungen der App ({@code set_setting}/{@code get_setting}), keine Konstanten:
 * <ul>
 *   <li>{@value #SETTING_AKTIV} (BOOLEAN, Vorgabe true)</li>
 *   <li>{@value #SETTING_INTERVALL} (INT, Minuten, Vorgabe {@value #INTERVALL_DEFAULT})</li>
 *   <li>{@value #SETTING_RUHE_VON} / {@value #SETTING_RUHE_BIS} (HH:mm, Vorgabe 22:00 / 07:00)</li>
 *   <li>{@value #SETTING_LINK} (Ziel des Links, Vorgabe {@value #LINK_DEFAULT})</li>
 * </ul>
 * Zeitzone Europe/Zurich. Der Zeitpunkt der letzten Nachricht steht in
 * {@value #SETTING_LETZTE} — ein Neustart sendet nicht doppelt. Gesendet wird nur, wenn seit der
 * letzten Nachricht eine neue Rückfrage dazukam (sonst muesste Daniel alle 30 Minuten dieselbe
 * Zahl lesen); die Zahl in der Nachricht ist die Gesamtzahl offener Entscheide.
 */
@Controller
@Scope("prototype")
@Slf4j
@RequiredArgsConstructor
public class BoardPushoverSammler implements PlaintextCron {

    static final String SETTING_AKTIV = "board.pushover.aktiv";
    static final String SETTING_INTERVALL = "board.pushover.intervall_min";
    static final String SETTING_RUHE_VON = "board.pushover.ruhe_von";
    static final String SETTING_RUHE_BIS = "board.pushover.ruhe_bis";
    static final String SETTING_LETZTE = "board.pushover.letzte_nachricht";
    static final String SETTING_LINK = "board.pushover.link";

    static final int INTERVALL_DEFAULT = 30;
    static final String RUHE_VON_DEFAULT = "22:00";
    static final String RUHE_BIS_DEFAULT = "07:00";
    static final String LINK_DEFAULT = "https://app.plaintext.ch/entscheide.html";

    private final BoardFrageService frageService;
    private final BoardDeckService deckService;
    private final BoardPushoverSender sender;

    /** Optional: ohne das Settings-Modul (Modul-Tests) schweigt der Sammler. */
    @Autowired(required = false)
    private ISettingsService settings;

    /** Testuhr; PROD: Systemzeit. Auswertung immer in {@link BoardFrageService#ZONE}. */
    private Clock clock = Clock.system(BoardFrageService.ZONE);

    void uhr(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String getDisplayName() {
        return "Board: Pushover-Sammler offene Entscheide";
    }

    @Override
    public String getDefaultCronExpression() {
        return "* * * * *";
    }

    /** Ein Lauf beim Start koennte eine Doppelmeldung direkt nach dem Deploy senden. */
    @Override
    public Boolean isStartupByDefault() {
        return false;
    }

    /** Eingeschaltet: ohne offene Rückfragen tut der Lauf nichts. */
    @Override
    public Boolean isEnabledByDefault() {
        return true;
    }

    @Override
    public void run(String mandant) {
        if (settings == null) {
            return;
        }
        try {
            sammeln(mandant);
        } catch (Exception e) {
            log.warn("Pushover-Sammler Mandant '{}' fehlgeschlagen: {}", mandant, e.toString());
        }
    }

    private void sammeln(String mandant) {
        if (!einstellung(SETTING_AKTIV, mandant, true)) {
            return;
        }
        ZonedDateTime jetzt = ZonedDateTime.now(clock);
        LocalTime ruheVon = uhrzeit(SETTING_RUHE_VON, mandant, RUHE_VON_DEFAULT);
        LocalTime ruheBis = uhrzeit(SETTING_RUHE_BIS, mandant, RUHE_BIS_DEFAULT);
        if (inRuhezeit(jetzt.toLocalTime(), ruheVon, ruheBis)) {
            return;
        }
        int intervall = einstellung(SETTING_INTERVALL, mandant, INTERVALL_DEFAULT);
        LocalDateTime letzte = letzteNachricht(mandant);
        if (letzte != null && letzte.plusMinutes(intervall).isAfter(jetzt.toLocalDateTime())) {
            return;
        }
        List<BoardJson> boards = deckService.boards(mandant);
        if (boards.isEmpty()) {
            return;
        }
        List<OffeneFrage> offene = frageService.offeneFragen(boards.get(0).id, mandant);
        if (offene.isEmpty()) {
            return;
        }
        boolean neue = offene.stream().anyMatch(o -> o.frage() != null
                && (letzte == null || o.frage().zeit().isAfter(letzte)));
        if (!neue) {
            return;
        }
        String link = einstellung(SETTING_LINK, mandant, LINK_DEFAULT);
        boolean gesendet = sender.senden("Plaintext Board",
                offene.size() + (offene.size() == 1 ? " offener Entscheid" : " offene Entscheide"), link);
        if (gesendet) {
            settings.setSetting(SETTING_LETZTE, mandant, jetzt.toLocalDateTime().toString(), "STRING",
                    "Board: Zeitpunkt der letzten Pushover-Sammlernachricht (Karte 2824)");
            log.info("Pushover-Sammler Mandant '{}': {} offene Entscheide gemeldet", mandant, offene.size());
        }
    }

    /** Ruhezeit ueber Mitternacht (22:00–07:00) wie am selben Tag. */
    static boolean inRuhezeit(LocalTime t, LocalTime von, LocalTime bis) {
        if (von.equals(bis)) {
            return false;
        }
        return von.isBefore(bis) ? !t.isBefore(von) && t.isBefore(bis) : !t.isBefore(von) || t.isBefore(bis);
    }

    private LocalDateTime letzteNachricht(String mandant) {
        String wert = settings.getString(SETTING_LETZTE, mandant);
        if (wert == null || wert.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(wert.trim());
        } catch (DateTimeParseException e) {
            log.warn("Einstellung {} unlesbar ('{}') — wird als 'nie gesendet' behandelt", SETTING_LETZTE, wert);
            return null;
        }
    }

    private boolean einstellung(String schluessel, String mandant, boolean vorgabe) {
        Boolean wert = settings.getBoolean(schluessel, mandant);
        return wert == null ? vorgabe : wert;
    }

    private int einstellung(String schluessel, String mandant, int vorgabe) {
        Integer wert = settings.getInt(schluessel, mandant);
        return wert == null || wert < 1 ? vorgabe : wert;
    }

    private String einstellung(String schluessel, String mandant, String vorgabe) {
        String wert = settings.getString(schluessel, mandant);
        return wert == null || wert.isBlank() ? vorgabe : wert.trim();
    }

    private LocalTime uhrzeit(String schluessel, String mandant, String vorgabe) {
        String wert = einstellung(schluessel, mandant, vorgabe);
        try {
            return LocalTime.parse(wert);
        } catch (DateTimeParseException e) {
            log.warn("Einstellung {} unlesbar ('{}') — Vorgabe {} gilt", schluessel, wert, vorgabe);
            return LocalTime.parse(vorgabe);
        }
    }
}