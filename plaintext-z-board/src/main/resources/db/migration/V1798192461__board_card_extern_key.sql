-- Karte 3196: Kennung des Eintrags, aus dem eine Karte über eine Verbindung entstand (z. B. UID im Kalender). Geräte schicken
-- denselben Eintrag mehrmals, je Board darf daraus nur eine Karte werden. PostgreSQL.
ALTER TABLE board_card ADD COLUMN IF NOT EXISTS extern_key VARCHAR(255);
CREATE UNIQUE INDEX IF NOT EXISTS ux_board_card_extern_key ON board_card (board_id, extern_key) WHERE extern_key IS NOT NULL;
