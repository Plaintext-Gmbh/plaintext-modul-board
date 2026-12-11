/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.board.BoardDeckJson.CommentJson;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verlauf einer Karte als Zeitleiste (Karte 2840): Quelle sind die Abschnittsueberschriften
 * {@code ## <Titel> (<wer>, <TT.MM.JJJJ[ hh:mm]>)} der Beschreibung, Listenzeilen
 * {@code - <TT.MM.JJJJ hh:mm> Entscheid …: …} und die Kommentare. Ueberschriften ohne Datum
 * bleiben draussen. Sortiert nach Zeit, gleiche Zeit in Textreihenfolge.
 */
public final class BoardVerlauf {

    /** Ein Eintrag; {@code art} steuert Farbe/Symbol (Entscheid, Rückfrage, Auftrag, Fertig, Kommentar, Abschnitt). */
    public record Eintrag(LocalDateTime zeit, String zeitText, String art, String titel, String wer) {
    }

    private static final Pattern UEBERSCHRIFT = Pattern.compile("^#{2,3}\\s+(.+?)\\s*\\(([^()]*)\\)\\s*$");
    private static final Pattern DATUM = Pattern.compile("(\\d{1,2}\\.\\d{1,2}\\.\\d{4})(?:\\s+(\\d{1,2}:\\d{2}))?");
    private static final Pattern ENTSCHEID_ZEILE = Pattern.compile(
            "^-\\s+(\\d{1,2}\\.\\d{1,2}\\.\\d{4})\\s+(\\d{1,2}:\\d{2})\\s+(Entscheid[^:]*):\\s*(.*)$");
    private static final DateTimeFormatter TAG = DateTimeFormatter.ofPattern("d.M.uuuu");
    private static final DateTimeFormatter ANZEIGE = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm");

    private BoardVerlauf() {
    }

    public static List<Eintrag> aus(String beschreibung, List<CommentJson> kommentare) {
        List<Eintrag> liste = new ArrayList<>();
        if (beschreibung != null) {
            for (String zeile : beschreibung.split("\\R")) {
                Matcher u = UEBERSCHRIFT.matcher(zeile.strip());
                Matcher e = ENTSCHEID_ZEILE.matcher(zeile.strip());
                if (u.matches()) {
                    ueberschrift(u.group(1), u.group(2), liste);
                } else if (e.matches()) {
                    LocalDateTime zeit = zeit(e.group(1), e.group(2));
                    if (zeit != null) {
                        liste.add(new Eintrag(zeit, e.group(1) + " " + e.group(2), "Entscheid",
                                e.group(3) + ": " + kurz(e.group(4)), ""));
                    }
                }
            }
        }
        for (CommentJson k : kommentare == null ? List.<CommentJson>of() : kommentare) {
            try {
                LocalDateTime zeit = LocalDateTime.ofInstant(Instant.parse(k.creationDateTime), BoardFrageService.ZONE);
                liste.add(new Eintrag(zeit, zeit.format(ANZEIGE), "Kommentar", kurz(k.message),
                        k.actorDisplayName == null ? "" : k.actorDisplayName));
            } catch (DateTimeParseException | NullPointerException ignoriert) {
                // Kommentar ohne lesbare Zeit: gehoert nicht in die Zeitleiste
            }
        }
        liste.sort(Comparator.comparing(Eintrag::zeit)); // stabil: gleiche Zeit bleibt in Textreihenfolge
        return liste;
    }

    private static void ueberschrift(String titel, String klammer, List<Eintrag> liste) {
        Matcher d = DATUM.matcher(klammer);
        if (!d.find()) {
            return;
        }
        LocalDateTime zeit = zeit(d.group(1), d.group(2));
        if (zeit == null) {
            return;
        }
        String wer = klammer.substring(0, d.start()).replaceAll("[,\\s]+$", "").strip();
        liste.add(new Eintrag(zeit, d.group(), art(titel), titel, wer));
    }

    static String art(String titel) {
        String t = titel.toLowerCase(Locale.ROOT);
        if (t.contains("entscheid")) {
            return "Entscheid";
        }
        if (t.contains("rückfrage") || t.contains("frage")) {
            return "Rückfrage";
        }
        if (t.contains("auftrag") || t.contains("ergänzung") || t.contains("vergabe")) {
            return "Auftrag";
        }
        if (t.contains("fertig") || t.contains("abschluss") || t.contains("beleg") || t.contains("live")) {
            return "Fertig";
        }
        return "Abschnitt";
    }

    private static LocalDateTime zeit(String tag, String uhr) {
        try {
            return LocalDate.parse(tag, TAG).atTime(uhr == null ? LocalTime.MIDNIGHT : LocalTime.parse(
                    uhr.length() == 4 ? "0" + uhr : uhr));
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static String kurz(String text) {
        String t = text == null ? "" : text.strip().replaceAll("\\s+", " ");
        return t.length() > 140 ? t.substring(0, 139) + "…" : t;
    }
}
