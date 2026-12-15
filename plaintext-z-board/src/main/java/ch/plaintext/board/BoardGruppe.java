/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.framework.SuperModel;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Hauptgruppe einer Spalte in der Landkarte (Karte 2913). Nur die KI pflegt sie, getrennt von Themen und Labels. */
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class BoardGruppe extends SuperModel {

    @ManyToOne
    private Board board;

    @ManyToOne
    private BoardStack stack;

    private String title;

    private int sortIndex;
}
