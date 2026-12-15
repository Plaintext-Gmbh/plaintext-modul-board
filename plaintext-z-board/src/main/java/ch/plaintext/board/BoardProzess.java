/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.framework.SuperModel;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Ein Prozess am Board (Karte 2914): buendelt Regeln fuer den Spaltenwechsel, einzeln ein- und ausschaltbar. */
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class BoardProzess extends SuperModel {

    @ManyToOne
    private Board board;

    private String title;

    private boolean aktiv;
}
