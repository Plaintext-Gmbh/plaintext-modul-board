/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface BoardAnhangRepository extends JpaRepository<BoardAnhang, Long> {

    /** Ohne die Bilddaten: Liste im Kartendialog und für deck. */
    @Query("select a.id as id, a.typ as typ from BoardAnhang a where a.card.id = ?1 order by a.id")
    List<Kopf> findKoepfe(Long cardId);

    interface Kopf {
        Long getId();

        String getTyp();
    }
}
