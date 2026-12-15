/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * JSON-Formate der Deck-kompatiblen REST-API (Karte 2193): Feldnamen und Struktur wie die
 * Nextcloud-Deck-API v1.0, damit {@code ~/scripts/deck} nur Basis-URL und Auth tauscht.
 * Oeffentliche Felder — Jackson serialisiert sie direkt, ohne Boilerplate.
 */
public final class BoardDeckJson {

    private BoardDeckJson() {
    }

    /** Ein Board ({@code GET /boards}). */
    @lombok.Getter
    public static class BoardJson implements Serializable {

        private static final long serialVersionUID = 1L;
        public long id;
        public String title;
        public List<LabelJson> labels = new ArrayList<>();
        public List<TagJson> tags = new ArrayList<>();

        public static BoardJson of(Board b) {
            BoardJson j = new BoardJson();
            j.id = b.getId();
            j.title = b.getTitle();
            return j;
        }
    }

    /** Ein Label ({@code labels} an der Karte). */
    @lombok.Getter
    public static class LabelJson implements Serializable {

        private static final long serialVersionUID = 1L;
        public long id;
        public String title;
        public String color;

        public static LabelJson of(BoardLabel l) {
            LabelJson j = new LabelJson();
            j.id = l.getId();
            j.title = l.getTitle();
            j.color = l.getColor();
            return j;
        }
    }

    /** Ein frei definierbares Tag ({@code tags} an der Karte, Karte 2881) — ohne Farbe. */
    @lombok.Getter
    public static class TagJson implements Serializable {

        private static final long serialVersionUID = 1L;
        public long id;
        public String title;

        public static TagJson of(BoardTag t) {
            TagJson j = new TagJson();
            j.id = t.getId();
            j.title = t.getTitle();
            return j;
        }
    }

    /** Eine Karte. {@code order} entspricht der Deck-Reihenfolge/Prioritaet. */
    @lombok.Getter
    public static class CardJson implements Serializable {

        private static final long serialVersionUID = 1L;
        public long id;
        public String title;
        public String description;
        public long stackId;
        public int order;
        public String duedate;
        public boolean archived;
        public long commentsCount;
        public List<LabelJson> labels = new ArrayList<>();
        public List<TagJson> tags = new ArrayList<>();
        /** Swimlane-Thema (Karte 2914), eines der Tags; null = ohne Thema. */
        public TagJson thema;
        /** Hauptgruppe der Landkarte (Karte 2913), nur wenn sie zur jetzigen Spalte gehoert. */
        public String gruppe;
        public String kurzname;

        public static CardJson of(BoardCard c) {
            CardJson j = new CardJson();
            j.id = c.getId();
            j.title = c.getTitle();
            j.description = c.getDescription() == null ? "" : c.getDescription();
            j.stackId = c.getStack().getId();
            j.order = c.getSortIndex();
            j.duedate = c.getDueDate() == null ? null : c.getDueDate().toInstant().toString();
            j.archived = c.isArchived();
            c.getLabels().forEach(l -> j.labels.add(LabelJson.of(l)));
            c.getCardTags().forEach(t -> j.tags.add(TagJson.of(t)));
            j.thema = c.getThema() == null ? null : TagJson.of(c.getThema());
            j.gruppe = c.getGruppe() != null && c.getGruppe().getStack().getId().equals(j.stackId)
                    ? c.getGruppe().getTitle() : null;
            j.kurzname = c.getKurzname();
            return j;
        }
    }

    /** Ein Stapel; {@code cards} liegt eingebettet wie im Deck ({@code GET /boards/{bid}/stacks}). */
    @lombok.Getter
    public static class StackJson implements Serializable {

        private static final long serialVersionUID = 1L;
        public long id;
        public String title;
        public int order;
        public Integer wipLimit;
        public List<CardJson> cards = new ArrayList<>();

        public static StackJson of(BoardStack s, List<BoardCard> karten) {
            StackJson j = new StackJson();
            j.id = s.getId();
            j.title = s.getTitle();
            j.order = s.getSortIndex();
            j.wipLimit = s.getWipLimit();
            karten.forEach(k -> j.cards.add(CardJson.of(k)));
            return j;
        }
    }

    /** Ein Kommentar ({@code actorId}/{@code actorDisplayName}/{@code creationDateTime} wie im Deck). */
    @lombok.Getter
    public static class CommentJson implements Serializable {

        private static final long serialVersionUID = 1L;
        public long id;
        public String message;
        public String actorId;
        public String actorDisplayName;
        public String creationDateTime;

        public static CommentJson of(BoardComment c) {
            CommentJson j = new CommentJson();
            j.id = c.getId();
            j.message = c.getMessage();
            j.actorId = c.getActorId();
            j.actorDisplayName = c.getActorDisplayName();
            j.creationDateTime = c.getCreatedDate() == null ? Instant.EPOCH.toString()
                    : c.getCreatedDate().toInstant().toString();
            return j;
        }
    }

    /** Label-Referenz im Import: Titel (Schluessel) plus Farbe beim Neuanlegen. */
    public static class LabelRefJson {
        public String title;
        public String color;
    }

    /** Kommentar im Import: ohne Id (neue Ids), mit urspruenglichem Zeitstempel. */
    public static class CommentImportJson {
        public String message;
        public String actorId;
        public String actorDisplayName;
        public String createdDate;
    }

    /** Eine Karte im Import aus dem Nextcloud-Deck: feste Id, Labels je Titel, Kommentare. */
    public static class CardImportJson {
        public long id;
        public long stackId;
        public String title;
        public String description;
        public int order;
        public String duedate;
        public boolean archived;
        public String createdDate;
        public List<LabelRefJson> labels = new ArrayList<>();
        public List<CommentImportJson> comments = new ArrayList<>();
    }
}
