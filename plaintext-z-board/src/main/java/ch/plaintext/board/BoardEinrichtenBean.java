/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.StackJson;
import ch.plaintext.board.BoardProzessService.ProzessInfo;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.List;

/** Dialog «Board einrichten» (Karte 2914): Spalten und Prozesse. Rechte prueft {@link BoardProzessService}. */
@Component("boardEinrichtenBean")
@Scope("session")
public class BoardEinrichtenBean implements Serializable {

    private static final long serialVersionUID = 1L;

    @Autowired
    private transient BoardProzessService dienst;
    @Autowired
    private transient PlaintextSecurity security;
    @Autowired
    private transient BoardBean board;

    /** Zeile der Spaltenliste. */
    @Getter
    @Setter
    public static class Spalte implements Serializable {

        private static final long serialVersionUID = 1L;
        private long id;
        private String titel;
        private Integer wip;
        private int karten;
    }

    @Getter
    private List<Spalte> spalten = List.of();
    @Getter
    private List<ProzessInfo> prozesse = List.of();
    @Getter @Setter
    private String neueSpalte;
    @Getter @Setter
    private String neuerProzess;
    @Getter @Setter
    private Long regelProzess;
    @Getter @Setter
    private Long regelSpalte;
    @Getter @Setter
    private BoardKriterium regelKriterium = BoardKriterium.ABSCHNITT;
    @Getter @Setter
    private String regelWert;

    public boolean isErlaubt() {
        return dienst.darfEinrichten();
    }

    public BoardKriterium[] getKriterien() {
        return BoardKriterium.values();
    }

    public void oeffnen() {
        board.laden();
        spalten = board.getStapel().stream().map(this::zeile).toList();
        prozesse = dienst.prozesse(board.getBoardId(), security.getMandat());
        neueSpalte = null;
        neuerProzess = null;
        regelWert = null;
    }

    private Spalte zeile(StackJson s) {
        Spalte z = new Spalte();
        z.id = s.id;
        z.titel = s.title;
        z.wip = s.wipLimit;
        z.karten = board.anzahlGesamt(s.id);
        return z;
    }

    public void spalteAnlegen() {
        tun(() -> dienst.spalteAnlegen(board.getBoardId(), neueSpalte, security.getMandat()));
    }

    /** Titel und WIP-Limit aller Zeilen. */
    public void spaltenSpeichern() {
        tun(() -> spalten.forEach(s ->
                dienst.spalteAendern(board.getBoardId(), s.id, s.titel, s.wip, security.getMandat())));
    }

    public void spalteSchieben(long id, int richtung) {
        tun(() -> dienst.spalteSchieben(board.getBoardId(), id, richtung, security.getMandat()));
    }

    public void spalteLoeschen(long id) {
        tun(() -> dienst.spalteLoeschen(board.getBoardId(), id, security.getMandat()));
    }

    public void alsVorgabe() {
        tun(() -> {
            dienst.alsVorgabeMerken(board.getBoardId(), security.getMandat());
            FacesMessages.info("Neue Boards dieses Mandats bekommen ab jetzt diese Spalten.");
        });
    }

    public void prozessAnlegen() {
        tun(() -> regelProzess = dienst.prozessAnlegen(board.getBoardId(), neuerProzess, List.of(), false,
                security.getMandat()).id());
    }

    public void prozessSchalten(long id, boolean aktiv) {
        tun(() -> dienst.prozessSchalten(id, aktiv, security.getMandat()));
    }

    public void prozessLoeschen(long id) {
        tun(() -> dienst.prozessLoeschen(id, security.getMandat()));
    }

    public void regelAnlegen() {
        if (regelProzess == null || regelSpalte == null || regelKriterium == null) {
            FacesMessages.error("Prozess, Spalte und Kriterium wählen.");
            return;
        }
        tun(() -> dienst.regelAnlegen(regelProzess, regelSpalte, regelKriterium, regelWert, security.getMandat()));
    }

    public void regelLoeschen(long id) {
        tun(() -> dienst.regelLoeschen(id, security.getMandat()));
    }

    /** Fuehrt aus und liest neu; bei einem Bedienfehler bleibt die Eingabe stehen und die Meldung erscheint. */
    private void tun(Runnable aktion) {
        try {
            aktion.run();
        } catch (IllegalArgumentException | IllegalStateException e) {
            FacesMessages.error(FacesMessages.grund(e));
            return;
        }
        oeffnen();
    }
}
