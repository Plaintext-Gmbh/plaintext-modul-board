/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.board.BoardDeckJson.StackJson;
import ch.plaintext.board.BoardProzessService.ProzessInfo;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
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

    /** Karte 3173: Board und Spalten in gezeigter Reihenfolge. Titel und Limit gehen nach Zeilennummer zurueck. */
    public String getSchluessel() {
        return board.getBoardId() + "|" + spalten.stream().map(s -> String.valueOf(s.id))
                .collect(java.util.stream.Collectors.joining(","));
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

    // Karte 3173: Der Knopf schickt seinen Eintrag mit, gesucht wird nur in den angezeigten Spalten, Prozessen und Regeln.

    /** Schlüssel «id|richtung». */
    public void spalteSchiebenBySchluessel() {
        spalten.stream().filter(s -> ZeilenSchluessel.ist(s.id + "|-1") || ZeilenSchluessel.ist(s.id + "|1")).findFirst()
                .ifPresentOrElse(s -> spalteSchieben(s.id, ZeilenSchluessel.ist(s.id + "|1") ? 1 : -1),
                        ZeilenSchluessel::fehltMeldung);
    }

    public void spalteLoeschenBySchluessel() {
        spalten.stream().filter(s -> ZeilenSchluessel.ist(s.id)).findFirst()
                .ifPresentOrElse(s -> spalteLoeschen(s.id), ZeilenSchluessel::fehltMeldung);
    }

    /** Schlüssel «id|ziel»: Der Knopf nennt den Zustand, den er setzt. */
    public void prozessSchaltenBySchluessel() {
        prozesse.stream().filter(p -> ZeilenSchluessel.ist(p.id() + "|true") || ZeilenSchluessel.ist(p.id() + "|false"))
                .findFirst().ifPresentOrElse(p -> prozessSchalten(p.id(), ZeilenSchluessel.ist(p.id() + "|true")),
                        ZeilenSchluessel::fehltMeldung);
    }

    public void prozessLoeschenBySchluessel() {
        prozesse.stream().filter(p -> ZeilenSchluessel.ist(p.id())).findFirst()
                .ifPresentOrElse(p -> prozessLoeschen(p.id()), ZeilenSchluessel::fehltMeldung);
    }

    public void regelLoeschenBySchluessel() {
        prozesse.stream().flatMap(p -> p.regeln().stream()).filter(r -> ZeilenSchluessel.ist(r.id())).findFirst()
                .ifPresentOrElse(r -> regelLoeschen(r.id()), ZeilenSchluessel::fehltMeldung);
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
