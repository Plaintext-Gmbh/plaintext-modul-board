/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.framework.SuperModel;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.ManyToOne;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Regel eines Prozesses (Karte 2914): Eintrittsbedingung der Spalte {@link #stack}. Sie gilt fuer jeden Wechsel
 * vorwaerts in diese Spalte oder ueber sie hinweg, damit kein Umweg ueber eine andere Spalte an ihr vorbeifuehrt.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Entity
public class BoardProzessRegel extends SuperModel {

    @ManyToOne
    private BoardProzess prozess;

    @ManyToOne
    private BoardStack stack;

    @Enumerated(EnumType.STRING)
    private BoardKriterium kriterium;

    /** Abschnitt oder Label, je nach Kriterium; sonst leer. */
    private String wert;
}
