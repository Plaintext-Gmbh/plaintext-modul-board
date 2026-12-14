/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.framework.SuperModel;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Ein frei definierbares Tag (Karte 2881): eigener Gruppierungs-Identifier ohne Farbe und ohne
 * feste Semantik — z. B. «Rizenbach». Tags sind bewusst von den {@link BoardLabel}-Statuslabels
 * getrennt: Labels sind farbige, vordefinierte Markierungen (Entscheid offen, Blockiert, ...),
 * Tags entstehen on the fly beim Setzen und dienen rein der Gruppierung.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class BoardTag extends SuperModel {

    @ManyToOne
    private Board board;

    private String title;
}
