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

/** Dokumentation eines Refinements zum Nachlesen (Karte 2913). */
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class BoardBriefing extends SuperModel {

    @ManyToOne
    private Board board;

    private String title;

    /** Markdown: Entscheide, neue, laufende und abgeschlossene Themen. */
    @Column(columnDefinition = "text")
    private String inhalt;

    private int besprochen;

    private int verschoben;

    private int neu;
}
