-- contract: nach 1.1.4 (reiner Daten-Nachzug: der alte Slot mit board 1.1.4 zeigt Titel nur an, laeuft mit den neuen Titeln unveraendert)
-- Karte 2859 (Entscheid Daniel 12.12.2026): jede Karte traegt ihre Nummer hinten im Titel («…-<id>»,
-- wie deck new). Einmaliger Nachzug: nur Titel, in denen die Id noch nicht als eigene Zahl steht.
-- Endet der Titel auf «-», kommt nur die Zahl dazu. Neue Karten setzt BoardDeckService#createCard.
UPDATE board_card
SET title = CASE WHEN title LIKE '%-' THEN title || id ELSE title || '-' || id END
WHERE title IS NOT NULL
  AND title !~ ('(^|[^0-9])' || id || '([^0-9]|$)')
  AND length(title) + length(id::text) + 1 <= 255;
