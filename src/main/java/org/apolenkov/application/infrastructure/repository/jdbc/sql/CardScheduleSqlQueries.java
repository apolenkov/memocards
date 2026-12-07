package org.apolenkov.application.infrastructure.repository.jdbc.sql;

/**
 * SQL queries for the card schedule.
 *
 * <p>Contains all SQL queries used by CardScheduleJdbcAdapter.
 * Uses parameterized queries to prevent SQL injection.</p>
 */
public final class CardScheduleSqlQueries {

    private CardScheduleSqlQueries() {
        // Utility class
    }

    /**
     * SQL query to insert a placeholder row for a card without one.
     * Returns the card id only when a row was inserted. If another transaction inserted the row first,
     * the statement waits for that transaction to end and returns nothing.
     */
    public static final String INSERT_PLACEHOLDER = """
            INSERT INTO card_schedules (card_id, box, due_date, lapses, reviews, introduced_on, last_reviewed_on)
            VALUES (?, 0, ?, 0, 0, NULL, NULL)
            ON CONFLICT (card_id) DO NOTHING
            RETURNING card_id
            """;

    /**
     * SQL query template to read and lock the rows of several cards in card id order.
     * Requires placeholders for card IDs to be formatted at runtime.
     */
    public static final String SELECT_FOR_UPDATE_TEMPLATE = """
            SELECT card_id, box, due_date, lapses, reviews, introduced_on, last_reviewed_on
            FROM card_schedules
            WHERE card_id IN (%s)
            ORDER BY card_id
            FOR UPDATE
            """;

    /**
     * SQL query to write the state of a card.
     */
    public static final String UPDATE = """
            UPDATE card_schedules
            SET box = ?, due_date = ?, lapses = ?, reviews = ?, introduced_on = ?, last_reviewed_on = ?
            WHERE card_id = ?
            """;

    /**
     * SQL query to select the due cards of a deck. The deck is read from cards.
     */
    public static final String SELECT_DUE_CARD_IDS = """
            SELECT cs.card_id
            FROM card_schedules cs
            JOIN cards c ON c.id = cs.card_id
            WHERE c.deck_id = ? AND cs.due_date <= ?
            ORDER BY cs.due_date, cs.box, cs.card_id
            LIMIT ?
            """;

    /**
     * SQL query to select the cards of a deck that have no schedule row.
     */
    public static final String SELECT_NEW_CARD_IDS = """
            SELECT c.id
            FROM cards c
            WHERE c.deck_id = ?
              AND NOT EXISTS (SELECT 1 FROM card_schedules cs WHERE cs.card_id = c.id)
            ORDER BY c.id
            LIMIT ?
            """;

    /**
     * SQL query to count the cards of a deck introduced on a day.
     */
    public static final String COUNT_INTRODUCED_ON = """
            SELECT COUNT(*)
            FROM card_schedules cs
            JOIN cards c ON c.id = cs.card_id
            WHERE c.deck_id = ? AND cs.introduced_on = ?
            """;

    /**
     * SQL query to delete the rows of all cards of a deck.
     */
    public static final String DELETE_BY_DECK = """
            DELETE FROM card_schedules
            WHERE card_id IN (SELECT id FROM cards WHERE deck_id = ?)
            """;
}
