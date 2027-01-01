-- Karte 3451: Bilder an Karten. Spalten wie SuperModel (Muster board_comment). Der Fremdschlüssel löscht das Bild mit der Karte,
-- auf jedem Weg, auch wenn beim Umschalten noch die alte Fassung löscht. PostgreSQL.
CREATE TABLE IF NOT EXISTS board_anhang (
  ID BIGSERIAL,
  CREATED_BY VARCHAR(255),
  CREATED_DATE TIMESTAMP,
  DELETED BOOLEAN,
  LAST_MODIFIED_BY VARCHAR(255),
  LAST_MODIFIED_DATE TIMESTAMP,
  MANDAT VARCHAR(255),
  TAGS VARCHAR(5000),
  CARD_ID BIGINT NOT NULL REFERENCES board_card (ID) ON DELETE CASCADE,
  TYP VARCHAR(20) NOT NULL,
  DATEN BYTEA NOT NULL,
  PRIMARY KEY (ID)
);
CREATE INDEX IF NOT EXISTS ix_board_anhang_card ON board_anhang (CARD_ID);
