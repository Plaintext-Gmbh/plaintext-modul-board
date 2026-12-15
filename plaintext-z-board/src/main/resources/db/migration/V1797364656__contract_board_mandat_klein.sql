-- contract: nach 1.3.0 (reiner Daten-Nachzug: der alte Slot zeigt das Board damit im richtigen Mandat an)
-- Karte 2914: POST /api/deck/v1/boards uebernahm das Mandat eines Tokens in Grossschreibung (PLAINTEXT);
-- das Board (Testboard Prozesse) war darum im Mandat plaintext nicht sichtbar.
UPDATE board SET MANDAT = LOWER(MANDAT) WHERE MANDAT = 'PLAINTEXT';
