/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.board.BoardDeckJson.BoardJson;
import ch.plaintext.board.BoardFrageService.Frage;
import ch.plaintext.board.BoardFrageService.OffeneFrage;
import ch.plaintext.settings.ISettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pushover-Sammler (Karte 2824, Entscheid Daniel 07.12.2026 23:32) mit gestellter Uhr:
 * Intervall eingehalten, Ruhezeit stumm, um 07:00 eine Sammelnachricht, kein Doppelversand
 * nach Neustart (Zeitpunkt der letzten Nachricht in den Einstellungen). Einstellungen kommen
 * aus einer Map-Attrappe des {@link ISettingsService}.
 */
@ExtendWith(MockitoExtension.class)
class BoardPushoverSammlerTest {

    private static final ZoneId ZONE = BoardFrageService.ZONE;

    @Mock private BoardFrageService frageService;
    @Mock private BoardDeckService deckService;
    @Mock private BoardPushoverSender sender;

    private MapSettings settings;
    private BoardPushoverSammler sammler;

    /** Einfache Map-Attrappe: liest und schreibt wie der echte Settings-Dienst. */
    static class MapSettings implements ISettingsService {
        final Map<String, String> werte = new HashMap<>();

        @Override
        public String getString(String key, String mandat) {
            return werte.get(key);
        }

        @Override
        public String getString(String key) {
            return getString(key, "m1");
        }

        @Override
        public Integer getInt(String key, String mandat) {
            String w = werte.get(key);
            return w == null ? null : Integer.valueOf(w);
        }

        @Override
        public Integer getInt(String key) {
            return getInt(key, "m1");
        }

        @Override
        public Boolean getBoolean(String key, String mandat) {
            String w = werte.get(key);
            return w == null ? null : Boolean.valueOf(w);
        }

        @Override
        public Boolean getBoolean(String key) {
            return getBoolean(key, "m1");
        }

        @Override
        public LocalDateTime getDate(String key, String mandat) {
            String w = werte.get(key);
            return w == null ? null : LocalDateTime.parse(w);
        }

        @Override
        public LocalDateTime getDate(String key) {
            return getDate(key, "m1");
        }

        @Override
        public List<String> getList(String key, String mandat) {
            return List.of();
        }

        @Override
        public List<String> getList(String key) {
            return List.of();
        }

        @Override
        public void setSetting(String key, String mandat, String value, String valueType,
                               String description) {
            werte.put(key, value);
        }

        @Override
        public void setSetting(String key, String value, String valueType, String description) {
            setSetting(key, "m1", value, valueType, description);
        }

        @Override
        public void deleteSetting(String key, String mandat) {
            werte.remove(key);
        }

        @Override
        public boolean exists(String key, String mandat) {
            return werte.containsKey(key);
        }

        @Override
        public List<String> getAllKeys(String mandat) {
            return List.copyOf(werte.keySet());
        }

        @Override
        public List<String> getChildKeys(String parentKey, String mandat) {
            return List.of();
        }
    }

    @BeforeEach
    void setUp() {
        settings = new MapSettings();
        sammler = new BoardPushoverSammler(frageService, deckService, sender);
        ReflectionTestUtils.setField(sammler, "settings", settings);
        BoardJson board = new BoardJson();
        board.id = 1;
        board.title = "Backlog";
        lenient().when(deckService.boards("m1")).thenReturn(List.of(board));
    }

    /** Stellt die Uhr des Sammlers auf das Datum/die Zeit in Zurich. */
    private void uhrAuf(int tag, int stunde, int minute) {
        uhrAuf(sammler, tag, stunde, minute);
    }

    private void uhrAuf(BoardPushoverSammler s, int tag, int stunde, int minute) {
        s.uhr(Clock.fixed(LocalDateTime.of(2026, 12, tag, stunde, minute)
                .atZone(ZONE).toInstant(), ZONE));
    }

    private OffeneFrage offeneFrage(long karteId, LocalDateTime rueckfrageZeit) {
        return new OffeneFrage(karteId, "Karte " + karteId, "todo",
                new Frage("kimi-0261", rueckfrageZeit, "Frage?", List.of("a", "b"), 1));
    }

    @Test
    void zweiNeueFragen_eineSammelnachricht() {
        uhrAuf(8, 10, 30);
        when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 8, 10, 1)),
                offeneFrage(11, LocalDateTime.of(2026, 12, 8, 10, 2))));
        when(sender.senden(anyString(), anyString(), anyString())).thenReturn(true);

        sammler.run("m1");

        verify(sender).senden("Plaintext Board", "2 offene Entscheide",
                BoardPushoverSammler.LINK_DEFAULT);
        assertEquals(LocalDateTime.of(2026, 12, 8, 10, 30).toString(),
                settings.werte.get(BoardPushoverSammler.SETTING_LETZTE));
    }

    @Test
    void intervallNichtUm_keinVersand() {
        uhrAuf(8, 10, 30);
        settings.werte.put(BoardPushoverSammler.SETTING_LETZTE,
                LocalDateTime.of(2026, 12, 8, 10, 15).toString());
        // wird nie erreicht: das Intervall stoppt den Lauf vorher
        lenient().when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 8, 10, 20))));

        sammler.run("m1");

        verify(sender, never()).senden(anyString(), anyString(), anyString());
    }

    @Test
    void ruhezeitStumm_auchMitNeuenFragen() {
        uhrAuf(8, 23, 15);
        // wird nie erreicht: die Ruhezeit stoppt den Lauf vorher
        lenient().when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 8, 23, 10))));

        sammler.run("m1");

        verify(sender, never()).senden(anyString(), anyString(), anyString());
        assertTrue(settings.werte.isEmpty());
    }

    @Test
    void nachtsAufgelaufenes_kommtUmSiebenAlsEineNachricht() {
        // letzte Nachricht gestern 21:45, zwei Fragen ueber Nacht hereingekommen
        settings.werte.put(BoardPushoverSammler.SETTING_LETZTE,
                LocalDateTime.of(2026, 12, 7, 21, 45).toString());
        when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 7, 23, 10)),
                offeneFrage(11, LocalDateTime.of(2026, 12, 8, 2, 40))));
        when(sender.senden(anyString(), anyString(), anyString())).thenReturn(true);

        uhrAuf(8, 6, 59);
        sammler.run("m1");
        verify(sender, never()).senden(anyString(), anyString(), anyString());

        uhrAuf(8, 7, 0);
        sammler.run("m1");
        verify(sender).senden("Plaintext Board", "2 offene Entscheide",
                BoardPushoverSammler.LINK_DEFAULT);
    }

    @Test
    void keinDoppelversandNachNeustart() {
        uhrAuf(8, 7, 0);
        when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 7, 23, 10))));
        when(sender.senden(anyString(), anyString(), anyString())).thenReturn(true);

        sammler.run("m1");
        verify(sender).senden(anyString(), anyString(), anyString());

        // «Neustart»: neue Sammler-Instanz, gleiche Einstellungen — nichts Neues, Intervall laeuft.
        BoardPushoverSammler nachNeustart = new BoardPushoverSammler(frageService, deckService, sender);
        ReflectionTestUtils.setField(nachNeustart, "settings", settings);
        uhrAuf(nachNeustart, 8, 7, 1);
        nachNeustart.run("m1");

        verify(sender).senden(anyString(), anyString(), anyString());
    }

    @Test
    void nichtsNeues_keinVersand_obwohlIntervallUm() {
        uhrAuf(8, 12, 0);
        settings.werte.put(BoardPushoverSammler.SETTING_LETZTE,
                LocalDateTime.of(2026, 12, 8, 10, 0).toString());
        // offene Frage von 09:00 — aelter als die letzte Nachricht, nichts Neues
        when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 8, 9, 0))));

        sammler.run("m1");

        verify(sender, never()).senden(anyString(), anyString(), anyString());
    }

    @Test
    void inaktivSchaltetAb() {
        uhrAuf(8, 10, 30);
        settings.werte.put(BoardPushoverSammler.SETTING_AKTIV, "false");
        // wird nie erreicht: der Schalter stoppt den Lauf vorher
        lenient().when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 8, 10, 0))));

        sammler.run("m1");

        verify(sender, never()).senden(anyString(), anyString(), anyString());
    }

    @Test
    void eigenesIntervallAusDenEinstellungen() {
        uhrAuf(8, 10, 30);
        settings.werte.put(BoardPushoverSammler.SETTING_INTERVALL, "5");
        settings.werte.put(BoardPushoverSammler.SETTING_LETZTE,
                LocalDateTime.of(2026, 12, 8, 10, 20).toString());
        when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 8, 10, 25))));
        when(sender.senden(anyString(), anyString(), anyString())).thenReturn(true);

        sammler.run("m1");

        verify(sender).senden(anyString(), eq("1 offener Entscheid"), anyString());
    }

    @Test
    void sendefehler_merktSichNichts_versuchtErneut() {
        uhrAuf(8, 10, 30);
        when(frageService.offeneFragen(1L, "m1")).thenReturn(List.of(
                offeneFrage(10, LocalDateTime.of(2026, 12, 8, 10, 0))));
        when(sender.senden(anyString(), anyString(), anyString())).thenReturn(false);

        sammler.run("m1");

        assertFalse(settings.werte.containsKey(BoardPushoverSammler.SETTING_LETZTE));
    }

    @Test
    void ruhezeitGrenzen() {
        LocalTime von = LocalTime.of(22, 0);
        LocalTime bis = LocalTime.of(7, 0);
        assertTrue(BoardPushoverSammler.inRuhezeit(LocalTime.of(22, 0), von, bis));
        assertTrue(BoardPushoverSammler.inRuhezeit(LocalTime.of(3, 30), von, bis));
        assertFalse(BoardPushoverSammler.inRuhezeit(LocalTime.of(7, 0), von, bis));
        assertFalse(BoardPushoverSammler.inRuhezeit(LocalTime.of(12, 0), von, bis));
        assertFalse(BoardPushoverSammler.inRuhezeit(LocalTime.of(21, 59), von, bis));
        // Fenster am selben Tag
        assertTrue(BoardPushoverSammler.inRuhezeit(LocalTime.of(13, 0),
                LocalTime.of(12, 0), LocalTime.of(14, 0)));
        assertFalse(BoardPushoverSammler.inRuhezeit(LocalTime.of(15, 0),
                LocalTime.of(12, 0), LocalTime.of(14, 0)));
    }
}