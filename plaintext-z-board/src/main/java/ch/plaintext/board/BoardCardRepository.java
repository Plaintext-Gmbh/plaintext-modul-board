/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface BoardCardRepository extends JpaRepository<BoardCard, Long> {

    /** Karte 2914: bei gleicher Prioritaet nach Id, sonst wechselt die Reihenfolge nach jeder Aenderung einer Karte. */
    @Query("select k from BoardCard k where k.stack.id = ?1 order by k.sortIndex, k.id")
    List<BoardCard> findByStackIdOrderBySortIndex(Long stackId);

    List<BoardCard> findByBoardId(Long boardId);
}
