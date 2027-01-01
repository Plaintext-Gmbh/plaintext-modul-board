-- Karte 3456: Feedback-Zugänge, je Quelle ein Token. Gespeichert ist nur sein SHA-256. Spalten wie SuperModel, nur ergänzend. PostgreSQL.
CREATE TABLE IF NOT EXISTS board_feedback_zugang (
  ID BIGSERIAL,
  CREATED_BY VARCHAR(255),
  CREATED_DATE TIMESTAMP,
  DELETED BOOLEAN,
  LAST_MODIFIED_BY VARCHAR(255),
  LAST_MODIFIED_DATE TIMESTAMP,
  MANDAT VARCHAR(255) NOT NULL,
  TAGS VARCHAR(5000),
  NAME VARCHAR(60) NOT NULL,
  BOARD_ID BIGINT NOT NULL REFERENCES board (ID) ON DELETE CASCADE,
  PRUEFWERT VARCHAR(64) NOT NULL UNIQUE,
  ERSTELLT TIMESTAMP NOT NULL,
  ZULETZT TIMESTAMP,
  WIDERRUFEN TIMESTAMP,
  PRIMARY KEY (ID)
);
CREATE INDEX IF NOT EXISTS ix_board_feedback_zugang_board ON board_feedback_zugang (BOARD_ID);

-- Aus welcher Quelle eine Feedback-Karte kam. Leer: aus dem Zugang der Umgebung oder von vor dieser Fassung.
ALTER TABLE board_card ADD COLUMN IF NOT EXISTS extern_quelle VARCHAR(80);
CREATE INDEX IF NOT EXISTS ix_board_card_extern_key ON board_card (extern_key) WHERE extern_key IS NOT NULL;
