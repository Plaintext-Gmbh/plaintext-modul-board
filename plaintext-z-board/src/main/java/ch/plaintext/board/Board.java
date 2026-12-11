/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.framework.SuperModel;
import jakarta.persistence.Entity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Ein Kanban-Board eines Mandanten (Karte 2193). Ein Mandat kann mehrere haben (Karte 2841:
 * Auswahl und «Board anlegen» im UI); die Deck-API haengt pfadweise daran.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class Board extends SuperModel {

    private String title;
}
