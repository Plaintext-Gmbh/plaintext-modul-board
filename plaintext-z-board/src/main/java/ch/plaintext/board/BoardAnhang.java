/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.framework.SuperModel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** Ein Bild an einer Karte (Karte 3451), immer aus {@link BoardBild}. Die Datenbank löscht es mit der Karte. */
@Getter
@Setter
@Entity
public class BoardAnhang extends SuperModel {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private BoardCard card;

    /** {@link BoardBild#PNG} oder {@link BoardBild#JPEG}. */
    @Column(nullable = false, length = 20)
    private String typ;

    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] daten;
}
