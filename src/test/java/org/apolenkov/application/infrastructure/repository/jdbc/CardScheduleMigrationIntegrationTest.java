package org.apolenkov.application.infrastructure.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.config.CustomPostgreSQLContainer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Runs the schedule migration on data written before it.
 * A separate empty database in the same container is migrated to V9 first, filled, then migrated to the latest version.
 */
@DisplayName("Card schedule migration integration tests")
class CardScheduleMigrationIntegrationTest extends BaseIntegrationTest {

    private static final String LAST_VERSION_BEFORE = "9";
    private static final int KNOWN_CARDS_IN_DECK = 10;
    private static final int UNKNOWN_CARDS = 3;

    private CustomPostgreSQLContainer container;
    private String databaseName;
    private JdbcTemplate jdbc;
    private DriverManagerDataSource dataSource;

    @BeforeEach
    void createDatabase() throws SQLException {
        container = CustomPostgreSQLContainer.getInstance();
        databaseName = "migration_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(
                        container.getJdbcUrl(), container.getUsername(), container.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + databaseName);
        }
        dataSource = new DriverManagerDataSource(
                container.getJdbcUrl().replace("/" + container.getDatabaseName(), "/" + databaseName),
                container.getUsername(),
                container.getPassword());
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void dropDatabase() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                        container.getJdbcUrl(), container.getUsername(), container.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + databaseName + " WITH (FORCE)");
        }
    }

    @Test
    @DisplayName("Known cards are taken over in box 2 with spread due dates, one row per card, no row for other cards")
    void migrationTakesOverKnownCards() {
        migrate(LAST_VERSION_BEFORE);
        assertThat(tableExists("card_schedules")).isFalse();

        final long userId = insertUser();
        final long deckA = insertDeck(userId, "A");
        final long deckB = insertDeck(userId, "B");
        final List<Long> knownInA = insertCards(deckA, KNOWN_CARDS_IN_DECK);
        final List<Long> unknown = insertCards(deckA, UNKNOWN_CARDS);
        // A card that was moved from deck A to deck B has known_cards rows for both decks.
        final long moved = insertCards(deckB, 1).get(0);
        knownInA.forEach(cardId -> insertKnown(deckA, cardId));
        insertKnown(deckA, moved);
        insertKnown(deckB, moved);
        final int knownCardCount = KNOWN_CARDS_IN_DECK + 1;
        assertThat(count("SELECT COUNT(*) FROM known_cards")).isEqualTo(knownCardCount + 1);

        migrate(null);

        // One row per known card; the moved card with two known_cards rows has exactly one.
        assertThat(count("SELECT COUNT(*) FROM card_schedules")).isEqualTo(knownCardCount);
        assertThat(count("SELECT COUNT(*) FROM card_schedules WHERE card_id = " + moved))
                .isEqualTo(1);
        assertThat(count("SELECT COUNT(DISTINCT card_id) FROM card_schedules")).isEqualTo(knownCardCount);

        // Cards outside known_cards have no row.
        for (final long cardId : unknown) {
            assertThat(count("SELECT COUNT(*) FROM card_schedules WHERE card_id = " + cardId))
                    .isZero();
        }

        // Box 2 for everyone; the review fields are empty.
        assertThat(count("SELECT COUNT(*) FROM card_schedules WHERE box = 2")).isEqualTo(knownCardCount);
        assertThat(count("SELECT COUNT(*) FROM card_schedules WHERE lapses = 0 AND reviews = 0"))
                .isEqualTo(knownCardCount);
        assertThat(count("SELECT COUNT(*) FROM card_schedules"
                        + " WHERE introduced_on IS NULL AND last_reviewed_on IS NULL"))
                .isEqualTo(knownCardCount);

        // Due date is today + 3 + card id modulo 5: between 3 and 7 days ahead, spread over all five days.
        assertThat(count("SELECT COUNT(*) FROM card_schedules"
                        + " WHERE due_date <> CURRENT_DATE + 3 + (card_id % 5)::int"))
                .isZero();
        assertThat(jdbc.queryForList(
                        "SELECT DISTINCT due_date - CURRENT_DATE FROM card_schedules ORDER BY 1", Integer.class))
                .containsExactly(3, 4, 5, 6, 7);
    }

    @Test
    @DisplayName("The table has no deck column, the due date index and the box check")
    void tableShape() {
        migrate(null);

        assertThat(jdbc.queryForList(
                        "SELECT column_name FROM information_schema.columns"
                                + " WHERE table_name = 'card_schedules' ORDER BY ordinal_position",
                        String.class))
                .containsExactly(
                        "card_id", "box", "due_date", "lapses", "reviews", "introduced_on", "last_reviewed_on");
        assertThat(count("SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'card_schedules'"
                        + " AND indexdef LIKE '%(due_date)%'"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("The migration on a database without known cards creates an empty table")
    void emptyKnownCards() {
        migrate(null);

        assertThat(count("SELECT COUNT(*) FROM card_schedules")).isZero();
    }

    private void migrate(final String target) {
        final var configuration = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
        if (target != null) {
            configuration.target(target);
        }
        configuration.load().migrate();
    }

    private boolean tableExists(final String table) {
        return count("SELECT COUNT(*) FROM information_schema.tables WHERE table_name = '" + table + "'") > 0;
    }

    private int count(final String sql) {
        final Integer value = jdbc.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }

    private long insertUser() {
        final Long userId = jdbc.queryForObject(
                "INSERT INTO users (email, password_hash, name) VALUES (?, 'hash', 'migration') RETURNING id",
                Long.class,
                "migration-" + UUID.randomUUID() + "@example.com");
        return userId == null ? 0L : userId;
    }

    private long insertDeck(final long userId, final String title) {
        final Long deckId = jdbc.queryForObject(
                "INSERT INTO decks (user_id, title) VALUES (?, ?) RETURNING id", Long.class, userId, title);
        return deckId == null ? 0L : deckId;
    }

    private List<Long> insertCards(final long deckId, final int number) {
        final List<Long> ids = new java.util.ArrayList<>();
        for (int index = 0; index < number; index++) {
            ids.add(jdbc.queryForObject(
                    "INSERT INTO cards (deck_id, front_text, back_text) VALUES (?, ?, 'back') RETURNING id",
                    Long.class,
                    deckId,
                    "front " + index));
        }
        return ids;
    }

    private void insertKnown(final long deckId, final long cardId) {
        jdbc.update("INSERT INTO known_cards (deck_id, card_id) VALUES (?, ?)", deckId, cardId);
    }
}
