/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Kriterien fuer den Spaltenwechsel (Karte 2914). {@link #fehlt} liefert den Grund oder null, wenn erfuellt. */
public enum BoardKriterium {

    ABSCHNITT("Abschnitt vorhanden", true) {
        @Override
        String fehlt(BoardCard karte, String wert) {
            return abschnitt(karte.getDescription(), wert).isBlank()
                    ? "Abschnitt «" + wert + "» fehlt oder ist leer" : null;
        }
    },
    CHECKLISTE("Checkliste vorhanden", false) {
        @Override
        String fehlt(BoardCard karte, String wert) {
            return punkte(karte, wert).isEmpty() ? "Checkliste" + in(wert) + " fehlt" : null;
        }
    },
    CHECKLISTE_ABGEHAKT("Checkliste abgehakt", false) {
        @Override
        String fehlt(BoardCard karte, String wert) {
            Map<String, Boolean> punkte = punkte(karte, wert);
            long offen = punkte.values().stream().filter(erledigt -> !erledigt).count();
            if (punkte.isEmpty()) {
                return "Checkliste" + in(wert) + " fehlt";
            }
            return offen == 0 ? null : "Checkliste" + in(wert) + ": " + offen + " von " + punkte.size() + " offen";
        }
    },
    BEARBEITER("Bearbeiter eingetragen", false) {
        @Override
        String fehlt(BoardCard karte, String wert) {
            boolean da = !karte.getAssignedUserIds().isEmpty()
                    || BEARBEITER_ABSCHNITT.matcher(ohneCode(karte.getDescription())).find();
            return da ? null : "Bearbeiter fehlt (Abschnitt «arbeitet daran: <Name>»)";
        }
    },
    LABEL("Label gesetzt", true) {
        @Override
        String fehlt(BoardCard karte, String wert) {
            return hatLabel(karte, wert) ? null : "Label «" + wert + "» fehlt";
        }
    },
    OHNE_LABEL("Label nicht gesetzt", true) {
        @Override
        String fehlt(BoardCard karte, String wert) {
            return hatLabel(karte, wert) ? "Label «" + wert + "» ist noch gesetzt" : null;
        }
    };

    private static final Pattern BEARBEITER_ABSCHNITT = Pattern.compile("(?im)^#{1,6}\\s.*arbeitet daran");
    private static final Pattern CODE = Pattern.compile("(?ms)^\\s*```.*?^\\s*```\\s*$");
    private static final Pattern TITEL = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern PUNKT = Pattern.compile("(?m)^\\s*[-*+]\\s+\\[([ xX])]\\s*(.*)$");

    private final String titel;
    private final boolean wertNoetig;

    BoardKriterium(String titel, boolean wertNoetig) {
        this.titel = titel;
        this.wertNoetig = wertNoetig;
    }

    abstract String fehlt(BoardCard karte, String wert);

    public String getTitel() {
        return titel;
    }

    public boolean isWertNoetig() {
        return wertNoetig;
    }

    static String namen() {
        return Arrays.stream(values()).map(Enum::name).collect(Collectors.joining(", "));
    }

    private static String in(String wert) {
        return wert == null || wert.isBlank() ? "" : " im Abschnitt «" + wert + "»";
    }

    private static boolean hatLabel(BoardCard karte, String wert) {
        return karte.getLabels().stream().anyMatch(l -> wert.equalsIgnoreCase(l.getTitle()));
    }

    private static String ohneCode(String text) {
        return text == null ? "" : CODE.matcher(text).replaceAll("");
    }

    /** Inhalt aller Abschnitte, in deren Ueberschrift ein Wort mit {@code wert} beginnt, samt Unterabschnitten. */
    static String abschnitt(String text, String wert) {
        Pattern gesucht = Pattern.compile("(?iu)(?<!\\p{L})" + Pattern.quote(wert.trim()));
        StringBuilder inhalt = new StringBuilder();
        int tiefe = 0; // Ebene des passenden Abschnitts, 0 = ausserhalb
        for (String zeile : ohneCode(text).split("\\R")) {
            Matcher m = TITEL.matcher(zeile);
            if (m.matches()) {
                int ebene = m.group(1).length();
                if (tiefe == 0 || ebene <= tiefe) {
                    tiefe = gesucht.matcher(m.group(2)).find() ? ebene : 0;
                }
            } else if (tiefe > 0) {
                inhalt.append(zeile).append('\n');
            }
        }
        return inhalt.toString();
    }

    /** Punkte der Checkliste; derselbe Text zaehlt einmal, der letzte Stand gilt (Agenten haengen nur an). */
    private static Map<String, Boolean> punkte(BoardCard karte, String wert) {
        String text = wert == null || wert.isBlank() ? ohneCode(karte.getDescription())
                : abschnitt(karte.getDescription(), wert);
        Map<String, Boolean> punkte = new LinkedHashMap<>();
        PUNKT.matcher(text).results().forEach(m -> punkte.put(m.group(2).trim(), !m.group(1).isBlank()));
        return punkte;
    }
}
