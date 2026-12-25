/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.projekt.api.ProjektInfo;
import ch.plaintext.projekt.api.VorgangPaare;
import jakarta.faces.context.FacesContext;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;

/**
 * Karte 3197: Vorgänge zu einer Karte im Kartendialog. Eine eigene Bean, weil das Projektmodul fehlen kann, dann gibt es sie
 * nicht. Mandat und Rechte im Projekt prüft {@link VorgangPaare}.
 */
@Component("boardProjektBean")
@Scope("session")
@ConditionalOnClass(name = "ch.plaintext.projekt.api.VorgangPaare")
@SuppressWarnings("java:S6813") // Feldinjektion mit transient: Session-Bean muss serialisierbar bleiben
public class BoardProjektBean implements Serializable {

    private static final long serialVersionUID = 1L;

    @Autowired
    private transient ObjectProvider<VorgangPaare> paare;

    @Getter
    @Setter
    private Long projektId;

    public List<VorgangPaare.Paar> paare(Long karteId) {
        VorgangPaare p = paare.getIfAvailable();
        return p == null || karteId == null ? List.of() : p.zu(BoardProjektQuelle.QUELLE, String.valueOf(karteId));
    }

    public List<ProjektInfo> getProjekte() {
        VorgangPaare p = paare.getIfAvailable();
        return p == null ? List.of() : p.projekte();
    }

    public void einplanen(Long karteId) {
        if (!ZeilenSchluessel.ist(karteId)) {
            // Ein zweiter Tab hat inzwischen eine andere Karte geöffnet. Nur die Meldung kommt neu, sonst zeigte dieser Tab
            // die fremde Karte und der zweite Klick träfe sie.
            ZeilenSchluessel.fehltMeldung();
            Collection<String> neu = FacesContext.getCurrentInstance().getPartialViewContext().getRenderIds();
            neu.clear();
            neu.add("bf:detailMeldung");
            return;
        }
        VorgangPaare p = paare.getIfAvailable();
        if (p == null || projektId == null) {
            FacesMessages.error("Bitte ein Projekt wählen");
            return;
        }
        try {
            p.einplanen(projektId, BoardProjektQuelle.QUELLE, String.valueOf(karteId));
            FacesMessages.info("Eingeplant");
        } catch (IllegalArgumentException | SecurityException e) {
            FacesMessages.error(FacesMessages.grund(e));
        }
    }
}
