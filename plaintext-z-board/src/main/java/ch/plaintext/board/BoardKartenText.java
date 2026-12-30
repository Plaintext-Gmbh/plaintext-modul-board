/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Texte rund um eine Karte: Diagramme, Fälligkeit, Anfang für Claude und die Konfliktregel beim Speichern. */
final class BoardKartenText {

    static final DateTimeFormatter TAG = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final int CLAUDE_TITEL_MAX = 80;

    private BoardKartenText() {
    }

    /** Erkennung der Erledigt-Spalte wie im {@link BoardLandkarteService}. */
    static boolean istDone(String titel) {
        return "done".equalsIgnoreCase(titel);
    }

    /** Diagramm-Ids einer Beschreibung in Reihenfolge, ohne Doppel (Karte 2859). */
    static List<String> bildIds(String beschreibung) {
        return beschreibung == null ? List.of()
                : BoardMarkdownService.DRAWIO.matcher(beschreibung).results().map(m -> m.group(1)).distinct().toList();
    }

    /** Fälligkeit als TT.MM.JJJJ in Zürcher Zeit (Karte 2920: in UTC war es ein Tag zu früh). */
    static String tag(Date d) {
        return d == null ? "" : TAG.format(d.toInstant().atZone(BoardFrageService.ZONE));
    }

    /** Karte 3343: Anfang einer Nachricht an Claude zur Karte, geschrieben wird direkt dahinter weiter. */
    static String fuerClaude(long id, String kartentitel) {
        String titel = BoardLandkarteService.name(id, null, Objects.toString(kartentitel, "")).replaceAll("\\s+", " ").strip();
        if (titel.codePointCount(0, titel.length()) > CLAUDE_TITEL_MAX) {
            titel = titel.substring(0, titel.offsetByCodePoints(0, CLAUDE_TITEL_MAX)).strip() + "…";
        }
        return "Zu Karte " + id + (titel.isEmpty() ? ": " : " («" + titel + "»): ");
    }

    /** Kennung eines Standes der Beschreibung, «Länge-Prüfsumme». Die Seite trägt sie statt des ganzen alten Textes mit. */
    static String stand(String text) {
        String t = zeilen(text);
        try {
            byte[] summe = MessageDigest.getInstance("SHA-256").digest(t.getBytes(StandardCharsets.UTF_8));
            return t.length() + "-" + HexFormat.of().formatHex(summe, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Karte 2840, Konfliktregel beim Speichern: {@code basis} = {@link #stand} beim Öffnen, {@code bearbeitet} = Text im Formular (null = nicht mitgeschickt, unverändert),
     * {@code aktuell} = Stand in der Datenbank. Unverändert: aktuell (ein Agenten-Anhang bleibt). Datenbank unverändert: bearbeitet.
     * Datenbank nur hinten um ganze Zeilen ergänzt (Agenten hängen nur an): bearbeitet samt Anhang. Sonst {@code null}: echter Konflikt, nichts
     * speichern, ebenso bei fehlender oder erfundener {@code basis}.
     */
    static String zusammenfuehren(String basis, String bearbeitet, String aktuell) {
        if (bearbeitet == null) {
            return aktuell == null ? "" : aktuell;
        }
        String a = zeilen(aktuell);
        String e = zeilen(bearbeitet);
        if (e.equals(a) || stand(e).equals(basis)) {
            return aktuell == null ? "" : aktuell;
        }
        if (stand(a).equals(basis)) {
            return e;
        }
        String laenge = basis == null ? "" : basis.replaceFirst("-.*", "");
        int n = laenge.matches("\\d{1,9}") ? Integer.parseInt(laenge) : Integer.MAX_VALUE;
        if (n < a.length() && (n == 0 || a.charAt(n) == '\n' || a.charAt(n - 1) == '\n') && stand(a.substring(0, n)).equals(basis)) {
            String anhang = a.substring(n);
            return e.endsWith("\n") || anhang.startsWith("\n") ? e + anhang : e + "\n" + anhang;
        }
        return null;
    }

    /** Ein Textfeld kennt nur \n; ältere Beschreibungen enthalten \r\n und gälten sonst als geändert. */
    private static String zeilen(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
    }
}
