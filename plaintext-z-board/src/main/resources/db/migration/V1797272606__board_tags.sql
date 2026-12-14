-- Karte 2881: frei definierbare Tags zur Gruppierung von Karten, getrennt von den
-- Status-Labels (board_label). Tags haben keine Farbe und keine feste Semantik; je Board
-- ein eigener Namensraum wie bei den Labels. Spalten wie SuperModel (Muster board_label).
CREATE TABLE IF NOT EXISTS board_tag (
  ID BIGSERIAL,
  CREATED_BY VARCHAR(255),
  CREATED_DATE TIMESTAMP,
  DELETED BOOLEAN,
  LAST_MODIFIED_BY VARCHAR(255),
  LAST_MODIFIED_DATE TIMESTAMP,
  MANDAT VARCHAR(255),
  TAGS VARCHAR(5000),
  BOARD_ID BIGINT,
  TITLE VARCHAR(255),
  PRIMARY KEY (ID)
);

CREATE TABLE IF NOT EXISTS board_card_tags (
  BOARD_CARD_ID BIGINT NOT NULL,
  TAGS_ID BIGINT NOT NULL
);
