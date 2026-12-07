-- V12: Spaced repetition schedule of cards
-- One row per card: the box of the ladder (0..7), the due date and the review history.
-- There is no deck column: the deck of a card is always read from cards.

CREATE TABLE card_schedules (
    card_id BIGINT PRIMARY KEY REFERENCES cards(id) ON DELETE CASCADE,
    box SMALLINT NOT NULL CHECK (box BETWEEN 0 AND 7),
    due_date DATE NOT NULL,
    lapses INT NOT NULL DEFAULT 0,
    reviews INT NOT NULL DEFAULT 0,
    introduced_on DATE NULL,
    last_reviewed_on DATE NULL
);

-- Supports the due query: WHERE due_date <= ? ORDER BY due_date, box, card_id
CREATE INDEX idx_card_schedules_due_date ON card_schedules (due_date);

COMMENT ON COLUMN card_schedules.introduced_on IS
'Day a new card got its first answer; NULL for cards taken over from known_cards';
COMMENT ON COLUMN card_schedules.last_reviewed_on IS
'Day of the last answer; NULL until the first answer';

-- Take over the cards already marked as known: box 2, due in 3 to 7 days (3 + card id modulo 5)
-- so that they do not all fall due on one day. The deck of a card comes from cards; a card that
-- has known_cards rows for more than one deck (it was moved) gets one schedule row.
INSERT INTO card_schedules (card_id, box, due_date, lapses, reviews, introduced_on, last_reviewed_on)
SELECT c.id, 2, CURRENT_DATE + 3 + (c.id % 5)::int, 0, 0, NULL, NULL
FROM known_cards kc
JOIN cards c ON c.id = kc.card_id
ON CONFLICT (card_id) DO NOTHING;
