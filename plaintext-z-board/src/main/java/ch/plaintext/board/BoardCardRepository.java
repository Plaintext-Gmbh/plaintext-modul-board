/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BoardCardRepository extends JpaRepository<BoardCard, Long> {

    /** Karte 2914: bei gleicher Prioritaet nach Id, sonst wechselt die Reihenfolge nach jeder Aenderung einer Karte. */
    @Query("select k from BoardCard k where k.stack.id = ?1 order by k.sortIndex, k.id")
    List<BoardCard> findByStackIdOrderBySortIndex(Long stackId);

    List<BoardCard> findByBoardId(Long boardId);

    /** Karte 3079: nur Karten mit Diagramm und nur diese Felder, nicht der ganze Bestand mit seinen langen Texten. */
    @Query("select k.id as id, k.title as title, k.kurzname as kurzname, k.stack.id as stackId, k.description as description "
            + "from BoardCard k where k.board.id = ?1 and k.archived = false and k.description like '%{drawio:%' order by k.id")
    List<MitDiagramm> findMitDiagramm(Long boardId);

    /** Karte 3190: offene Karten (nicht archiviert, nicht im Stapel «done»), deren Beschreibung zum LIKE-Muster passt. */
    @Query("select k from BoardCard k where k.board.id = ?1 and k.archived = false and lower(k.stack.title) <> 'done' "
            + "and k.description like ?2 order by k.id")
    List<BoardCard> findOffeneMitText(Long boardId, String muster);

    /** Karte 3406: wie {@link #findMitDiagramm}, aber mit archivierten, denn das Board zeigt sie. */
    @Query("select k.id as id, k.description as description from BoardCard k where k.board.id = ?1 and k.description like '%{drawio:%'")
    List<MitDiagramm> findMitBildverweis(Long boardId);

    /** Karte 3406: das Board ohne die langen Texte. {@code muster} fuer LIKE, maskiert mit «!». */
    @Query("select k.id as id, k.title as title, k.stack.id as stackId, k.dueDate as dueDate, k.thema.id as themaId, "
            + "g.title as gruppe, g.stack.id as gruppeStackId from BoardCard k left join k.gruppe g where k.stack.id in :spalten "
            + "and (:muster = '%%' or lower(coalesce(k.title, '')) like lower(:muster) escape '!' "
            + "or lower(coalesce(k.description, '')) like lower(:muster) escape '!') order by k.sortIndex, k.id")
    List<Kurz> findKurz(@Param("spalten") List<Long> spalten, @Param("muster") String muster);

    @Query("select k.id, l.id from BoardCard k join k.labels l where k.board.id = ?1 order by l.id")
    List<Object[]> labelsJeKarte(Long boardId);

    @Query("select k.id, t.id from BoardCard k join k.cardTags t where k.board.id = ?1 order by t.id")
    List<Object[]> tagsJeKarte(Long boardId);

    @Query("select k.stack.id, count(k) from BoardCard k where k.board.id = ?1 group by k.stack.id")
    List<Object[]> zaehleJeSpalte(Long boardId);

    interface Kurz {
        Long getId();

        String getTitle();

        Long getStackId();

        java.util.Date getDueDate();

        Long getThemaId();

        String getGruppe();

        Long getGruppeStackId();
    }

    long countByStackIdAndArchivedFalse(Long stackId);

    /** Karte 3196: Karten mit Fälligkeit, auch archivierte (sie gelten als erledigt). */
    @Query("select k from BoardCard k where k.board.id = ?1 and k.dueDate is not null order by k.id")
    List<BoardCard> findMitFaelligkeit(Long boardId);

    /** Karte 3196: hält die Zeile bis zum Ende der Transaktion, damit zwischen Vergleich und Schreiben niemand ändert. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select k from BoardCard k where k.id = ?1")
    Optional<BoardCard> sperre(Long id);

    /** Karte 3196: Karte, die aus diesem Eintrag eines Abonnenten entstand. */
    Optional<BoardCard> findByBoardIdAndExternKey(Long boardId, String externKey);

    /** Über alle Boards: Eine Karte kann verschoben, ein Zugang auf ein anderes Board ersetzt worden sein. */
    List<BoardCard> findByExternKeyOrderById(String externKey);

    interface MitDiagramm {
        Long getId();

        String getTitle();

        String getKurzname();

        Long getStackId();

        String getDescription();
    }

    /**
     * Karte 3082: Treffer der kompakten Liste, ohne die langen Texte zu laden. {@code muster} fuer LIKE, maskiert mit
     * «!»; {@code label} leer = alle; {@code tags} klein geschrieben, davon mindestens {@code noetig}.
     */
    @Query("select k.id as id, k.stack.id as stackId, k.sortIndex as sortIndex from BoardCard k "
            + "where k.board.id = :boardId and k.archived = false "
            + "and (lower(coalesce(k.title, '')) like lower(:muster) escape '!' "
            + "or lower(coalesce(k.description, '')) like lower(:muster) escape '!') "
            + "and (:label = '' or exists (select l.id from k.labels l where lower(l.title) = lower(:label))) "
            + "and (select count(distinct lower(t.title)) from k.cardTags t where lower(t.title) in :tags) >= :noetig")
    List<Zeile> findZeilen(@Param("boardId") Long boardId, @Param("muster") String muster, @Param("label") String label,
                           @Param("tags") List<String> tags, @Param("noetig") long noetig);

    interface Zeile {
        Long getId();

        Long getStackId();

        int getSortIndex();
    }
}
