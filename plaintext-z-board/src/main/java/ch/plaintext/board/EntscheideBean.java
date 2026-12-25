/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardFrageService.Frage;
import ch.plaintext.board.BoardFrageService.OffeneFrage;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import jakarta.faces.model.SelectItem;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Backing Bean der Seite «Entscheide» (Karte 2824, mobil-erst): listet alle Karten mit dem Label
 * «Entscheid offen» des Boards des Mandats. Je Karte Frage, die nummerierten Optionen als grosse
 * Tippflaechen (Empfehlung vorgewaehlt und markiert), ein optionales Detailfeld und «Entscheid
 * senden». Der Pushover-Link traegt {@code ?karte=<id>} — diese Karte wird zuerst gezeigt.
 * Session-scoped wie {@link BoardBean}; alles laeuft ueber den {@link BoardFrageService}.
 */
@Component("entscheideBean")
@Scope("session")
public class EntscheideBean implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Feldinjektion mit transient (KEIN final): nach Session-Deserialisierung setzt Spring nach. */
    @Autowired
    private transient BoardFrageService frageService;
    @Autowired
    private transient BoardDeckService deckService;
    @Autowired
    private transient PlaintextSecurity security;

    /** Fokus aus dem Pushover-Link (?karte=<id>): diese Karte zuerst. */
    @Getter @Setter
    private Long karte;

    @Getter
    private String boardTitel;

    @Getter
    private List<Eintrag> eintraege = List.of();

    public EntscheideBean() {
    }

    /** Laedt alle offenen Entscheide des Mandats (alle Boards); die Fokus-Karte (?karte=) zuerst. */
    public void laden() {
        String mandat = security.getMandat();
        if (deckService.boards(mandat).isEmpty()) {
            boardTitel = null;
            eintraege = List.of();
            return;
        }
        boardTitel = "Entscheide";
        List<Eintrag> liste = new ArrayList<>();
        for (OffeneFrage o : frageService.offeneFragenAlleBoards(mandat)) {
            liste.add(new Eintrag(o));
        }
        if (karte != null) {
            liste.sort((a, z) -> Boolean.compare(z.getKarteId() == karte, a.getKarteId() == karte));
        }
        eintraege = liste;
    }

    /** Ein Tipp auf «Entscheid senden»: Abschnitt in die Karte, Label wechselt, Liste neu. */
    public void senden(Eintrag eintrag) {
        if (eintrag.getOption() < 1) {
            return;
        }
        frageService.entscheiden(eintrag.getKarteId(), eintrag.getOption(), eintrag.getDetail(),
                security.getMandat());
        laden();
    }

    /**
     * Karte 3173: Option und Detail landen über die Zeilennummer im Eintrag. Nur wenn an dieser Stelle noch die Karte
     * des Knopfs steht, gehört die Antwort dazu. Sonst nichts senden und neu laden, das verwirft die verrutschte Wahl.
     */
    public void sendenBySchluessel(Eintrag eintragDerZeile) {
        if (ZeilenSchluessel.ist(eintragDerZeile.getSchluessel())) {
            senden(eintragDerZeile);
            return;
        }
        laden();
        ZeilenSchluessel.fehltMeldung();
    }

    /**
     * Ein offener Entscheid auf der Seite. Alle Anzeigefelder sind Bean-Getter (kein EL-Zugriff
     * auf das {@link Frage}-Record — Record-Accessoren sind nicht ueberall als EL-Properties lesbar).
     */
    public static class Eintrag implements Serializable {

        private static final long serialVersionUID = 1L;

        private final OffeneFrage offen;
        /** Gewaehlte Option (1-basiert); Vorgabe ist die Empfehlung, sonst 0 = nichts gewaehlt. */
        @Getter @Setter
        private int option;
        @Getter @Setter
        private String detail;

        Eintrag(OffeneFrage o) {
            this.offen = o;
            this.option = o.frage() == null ? 0 : o.frage().empfehlung();
        }

        public long getKarteId() {
            return offen.karteId();
        }

        /** Mit Zeit: Eine neue Frage auf derselben Karte bekommt keine Antwort aus einem alten Tab. */
        public String getSchluessel() {
            return offen.karteId() + "|" + getZeitText();
        }

        public String getKarteTitel() {
            return offen.karteTitel();
        }

        public String getStapelTitel() {
            return offen.stapelTitel();
        }

        /** true, wenn die letzte Rückfrage lesbar war (sonst Hinweis statt Antwort-Block). */
        public boolean isHatFrage() {
            return offen.frage() != null;
        }

        public String getFrageText() {
            return offen.frage() == null ? "" : offen.frage().frage();
        }

        public String getAgent() {
            return offen.frage() == null ? "" : offen.frage().agent();
        }

        public String getZeitText() {
            return offen.frage() == null ? "" : BoardFrageService.ZEIT.format(offen.frage().zeit());
        }

        public int getEmpfehlung() {
            return offen.frage() == null ? 0 : offen.frage().empfehlung();
        }

        /** Nummerierte Optionen als Radio-Items («1. Text»); die Empfehlung ist vorgewaehlt. */
        public List<SelectItem> getOptionenAlsItems() {
            List<SelectItem> items = new ArrayList<>();
            if (offen.frage() != null) {
                for (int i = 0; i < offen.frage().optionen().size(); i++) {
                    items.add(new SelectItem(i + 1, (i + 1) + ". " + offen.frage().optionen().get(i)));
                }
            }
            return items;
        }
    }
}