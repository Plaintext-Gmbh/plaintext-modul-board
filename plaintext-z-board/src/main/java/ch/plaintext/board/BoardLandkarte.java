/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.framework.SuperModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Abgelegter Stand der Landkarte (Karte 2913): was nach einer Aenderung galt und warum. */
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class BoardLandkarte extends SuperModel {

    @ManyToOne
    private Board board;

    private int versionNr;

    @Column(columnDefinition = "text")
    private String inhalt;

    @Column(columnDefinition = "text")
    private String grund;
}
