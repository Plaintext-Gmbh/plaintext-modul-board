/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;

public interface BoardFeedbackZugangRepository extends JpaRepository<BoardFeedbackZugang, Long> {

    List<BoardFeedbackZugang> findByWiderrufenIsNull();

    /** Einzelne Spalte, damit ein gleichzeitiger Widerruf nie überschrieben wird. */
    @Modifying
    @Query("update BoardFeedbackZugang z set z.zuletzt = ?2 where z.id = ?1")
    void benutzt(Long id, LocalDateTime wann);

    @Modifying
    @Query("update BoardFeedbackZugang z set z.widerrufen = ?2 where z.id = ?1 and z.widerrufen is null")
    int widerrufe(Long id, LocalDateTime wann);
}
