/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface BoardStackRepository extends JpaRepository<BoardStack, Long> {

    List<BoardStack> findByBoardIdOrderBySortIndex(Long boardId);

    List<BoardStack> findByBoardId(Long boardId);

    /** Karte 3190: sperrt den Stapel bis zum Ende der Transaktion, damit zwei gleichzeitige Starts nacheinander laufen. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from BoardStack s where s.id = ?1")
    Optional<BoardStack> findMitSperre(Long id);
}
