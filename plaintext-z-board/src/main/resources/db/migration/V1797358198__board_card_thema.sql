-- Karte 2914: Thema der Karte (Swimlane) = eines ihrer Tags (board_tag). NULL = «Ohne Thema».
ALTER TABLE board_card ADD COLUMN IF NOT EXISTS THEMA_ID BIGINT;
