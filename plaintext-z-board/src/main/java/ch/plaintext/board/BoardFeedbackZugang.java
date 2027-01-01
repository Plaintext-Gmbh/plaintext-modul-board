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

import java.time.LocalDateTime;

/** Zugang einer fremden Anwendung zur Annahmestelle (Karte 3456). Mandat und Board stehen hier fest, nie in der Anfrage. */
@Getter
@Setter
@Entity
public class BoardFeedbackZugang extends SuperModel {

    /** Name der Quelle. Zugänge mit gleichem Namen gelten als dieselbe Quelle, damit sich ein Token ersetzen lässt. */
    @Column(nullable = false, length = 60)
    private String name;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Board board;

    /** SHA-256 des Tokens als Hex. Das Token selbst steht nirgends. */
    @Column(nullable = false, length = 64)
    private String pruefwert;

    @Column(nullable = false)
    private LocalDateTime erstellt;

    private LocalDateTime zuletzt;

    private LocalDateTime widerrufen;
}
