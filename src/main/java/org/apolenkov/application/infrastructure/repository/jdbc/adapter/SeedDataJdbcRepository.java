package org.apolenkov.application.infrastructure.repository.jdbc.adapter;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import org.apolenkov.application.domain.port.SeedDataRepository;
import org.apolenkov.application.infrastructure.repository.jdbc.batch.CardBatchOperations;
import org.apolenkov.application.infrastructure.repository.jdbc.sql.DeckSqlQueries;
import org.apolenkov.application.infrastructure.repository.jdbc.sql.NewsSqlQueries;
import org.apolenkov.application.infrastructure.repository.jdbc.sql.UserSqlQueries;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.News;
import org.apolenkov.application.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.stereotype.Repository;

/**
 * JDBC adapter for batch data operations used exclusively for seed/test data generation.
 * Implements the {@link SeedDataRepository} port so that the seed generators in the
 * service layer do not depend on JDBC classes.
 *
 * <p>This adapter is only active in dev and test profiles and provides
 * optimized batch insert operations for initial data loading.
 */
@Repository
@Profile({"dev", "test"})
public class SeedDataJdbcRepository implements SeedDataRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(SeedDataJdbcRepository.class);

    private final JdbcTemplate jdbcTemplate;
    private final CardBatchOperations cardBatchOperations;

    /**
     * Creates repository with required dependencies.
     *
     * @param jdbcTemplateValue JDBC template for database operations
     * @param cardBatchOperationsValue helper for card batch operations
     */
    public SeedDataJdbcRepository(
            final JdbcTemplate jdbcTemplateValue, final CardBatchOperations cardBatchOperationsValue) {
        this.jdbcTemplate = jdbcTemplateValue;
        this.cardBatchOperations = cardBatchOperationsValue;
    }

    /**
     * Batch inserts users with ON CONFLICT handling for idempotent seed operations.
     *
     * @param users collection of users to insert
     * @return list of saved users with generated IDs
     */
    @Override
    public List<User> batchInsertUsers(final Collection<User> users) {
        if (users == null || users.isEmpty()) {
            return List.of();
        }

        LOGGER.debug("Batch inserting {} users", users.size());
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final List<User> result = new ArrayList<>(users.size());
        final List<Long> generatedIds = new ArrayList<>(users.size());

        // Insert users and collect generated IDs
        jdbcTemplate.execute(UserSqlQueries.INSERT_USER_ON_CONFLICT_RETURNING_ID, (PreparedStatementCallback<Void>)
                ps -> {
                    for (final User user : users) {
                        ps.setString(1, user.getEmail());
                        ps.setString(2, user.getPasswordHash());
                        ps.setString(3, user.getName());
                        ps.setTimestamp(4, Timestamp.valueOf(now));
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                throw new IllegalStateException("Missing ID after inserting user");
                            }
                            generatedIds.add(rs.getLong(1));
                        }
                    }
                    return null;
                });

        // Batch insert roles for all users
        final List<Object[]> roleBatchArgs = new ArrayList<>();
        final List<User> userList = new ArrayList<>(users);

        for (int i = 0; i < userList.size(); i++) {
            final User user = userList.get(i);
            final Long userId = generatedIds.get(i);

            for (final String role : user.getRoles()) {
                roleBatchArgs.add(new Object[] {userId, role});
            }
        }

        if (!roleBatchArgs.isEmpty()) {
            jdbcTemplate.batchUpdate(UserSqlQueries.INSERT_USER_ROLE_ON_CONFLICT, roleBatchArgs);
        }

        // Build result users with generated IDs
        for (int i = 0; i < userList.size(); i++) {
            final User user = userList.get(i);
            final Long generatedId = generatedIds.get(i);

            final User savedUser = new User();
            savedUser.setId(generatedId);
            savedUser.setEmail(user.getEmail());
            savedUser.setName(user.getName());
            savedUser.setPasswordHash(user.getPasswordHash());
            savedUser.setRoles(new HashSet<>(user.getRoles()));

            result.add(savedUser);
        }

        LOGGER.debug("Batch inserted {} users successfully", result.size());
        return result;
    }

    /**
     * Batch inserts decks for seed operations.
     *
     * @param decks collection of decks to insert
     * @return list of saved decks with generated IDs
     */
    @Override
    public List<Deck> batchInsertDecks(final Collection<Deck> decks) {
        if (decks == null || decks.isEmpty()) {
            return List.of();
        }

        LOGGER.debug("Batch inserting {} decks", decks.size());
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final List<Deck> result = new ArrayList<>(decks.size());

        jdbcTemplate.execute(DeckSqlQueries.INSERT_DECK_RETURNING_ID, (PreparedStatementCallback<Void>) ps -> {
            for (final Deck deck : decks) {
                ps.setLong(1, deck.getUserId());
                ps.setString(2, deck.getTitle());
                ps.setString(3, deck.getDescription());
                ps.setTimestamp(4, Timestamp.valueOf(now));
                ps.setTimestamp(5, Timestamp.valueOf(now));
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalStateException("Missing ID after inserting deck");
                    }
                    result.add(new Deck(rs.getLong(1), deck.getUserId(), deck.getTitle(), deck.getDescription()));
                }
            }
            return null;
        });

        LOGGER.debug("Batch inserted {} decks successfully", result.size());
        return result;
    }

    /**
     * Batch inserts cards for seed operations.
     *
     * @param cards collection of cards to insert
     */
    @Override
    public void batchInsertCards(final Collection<Card> cards) {
        if (cards == null || cards.isEmpty()) {
            return;
        }

        LOGGER.debug("Batch inserting {} cards", cards.size());
        cardBatchOperations.saveAll(jdbcTemplate, cards);
        LOGGER.debug("Batch inserted cards successfully");
    }

    /**
     * Batch inserts news articles for seed operations.
     *
     * @param items collection of news items to insert
     */
    @Override
    public void batchInsertNews(final Collection<News> items) {
        if (items == null || items.isEmpty()) {
            return;
        }

        LOGGER.debug("Batch inserting {} news items", items.size());
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());

        final List<Object[]> batchArgs = new ArrayList<>(items.size());
        for (final News news : items) {
            batchArgs.add(new Object[] {news.getTitle(), news.getContent(), news.getAuthor(), Timestamp.valueOf(now)});
        }

        jdbcTemplate.batchUpdate(NewsSqlQueries.INSERT_NEWS, batchArgs);
        LOGGER.debug("Batch inserted {} news items successfully", items.size());
    }
}
