package org.apolenkov.application.infrastructure.repository.jdbc.adapter;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apolenkov.application.domain.port.CardScheduleRepository;
import org.apolenkov.application.domain.schedule.CardSchedule;
import org.apolenkov.application.infrastructure.repository.jdbc.sql.CardScheduleSqlQueries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

/**
 * JDBC implementation of CardScheduleRepository.
 * Handles persistence and retrieval of card schedules using direct JDBC operations.
 */
@Repository
@Profile({"dev", "prod", "test"})
public class CardScheduleJdbcAdapter implements CardScheduleRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(CardScheduleJdbcAdapter.class);

    // ==================== Fields ====================

    private final JdbcTemplate jdbcTemplate;

    // ==================== Constructor ====================

    /**
     * Creates CardScheduleJdbcAdapter with JDBC template.
     *
     * @param jdbcTemplateParam JDBC template for database operations
     */
    public CardScheduleJdbcAdapter(final JdbcTemplate jdbcTemplateParam) {
        this.jdbcTemplate = jdbcTemplateParam;
    }

    // ==================== Public API ====================

    /**
     * Inserts placeholder rows for cards without one, one statement per card in ascending id order.
     *
     * @param cardIdsAscending card ids in ascending order
     * @param today day of the due date of the placeholders
     * @return ids of the cards for which a row was inserted
     */
    @Override
    public Set<Long> insertPlaceholders(final Collection<Long> cardIdsAscending, final LocalDate today) {
        final Set<Long> inserted = new LinkedHashSet<>();
        if (cardIdsAscending == null || cardIdsAscending.isEmpty()) {
            return inserted;
        }
        // The statements run one by one in id order, so two transactions queue on shared cards in the same order.
        for (final Long cardId : new TreeSet<>(cardIdsAscending)) {
            inserted.addAll(
                    jdbcTemplate.queryForList(CardScheduleSqlQueries.INSERT_PLACEHOLDER, Long.class, cardId, today));
        }
        LOGGER.debug("Placeholders inserted: {} of {} cards", inserted.size(), cardIdsAscending.size());
        return inserted;
    }

    /**
     * Reads and locks the rows of the given cards in ascending card id order.
     *
     * @param cardIdsAscending card ids in ascending order
     * @return rows by card id in ascending card id order
     */
    @Override
    public Map<Long, CardSchedule> findForUpdate(final Collection<Long> cardIdsAscending) {
        final Map<Long, CardSchedule> result = new LinkedHashMap<>();
        if (cardIdsAscending == null || cardIdsAscending.isEmpty()) {
            return result;
        }
        final Set<Long> ids = new TreeSet<>(cardIdsAscending);
        final String sql = buildInClauseSql(CardScheduleSqlQueries.SELECT_FOR_UPDATE_TEMPLATE, ids.size());
        jdbcTemplate.query(
                sql,
                ps -> {
                    int index = 1;
                    for (final Long id : ids) {
                        ps.setLong(index, id);
                        index++;
                    }
                },
                (RowCallbackHandler) rs -> result.put(rs.getLong("card_id"), mapSchedule(rs)));
        return result;
    }

    /**
     * Writes the state of a card.
     *
     * @param cardId card identifier
     * @param schedule new state
     */
    @Override
    public void update(final long cardId, final CardSchedule schedule) {
        jdbcTemplate.update(CardScheduleSqlQueries.UPDATE, ps -> {
            ps.setInt(1, schedule.box());
            ps.setObject(2, schedule.dueDate());
            ps.setInt(3, schedule.lapses());
            ps.setInt(4, schedule.reviews());
            setNullableDate(ps, 5, schedule.introducedOn());
            setNullableDate(ps, 6, schedule.lastReviewedOn());
            ps.setLong(7, cardId);
        });
    }

    /**
     * Finds the due cards of a deck in the order due date, box, card id.
     *
     * @param deckId deck identifier
     * @param today last day included
     * @param limit maximum number of ids
     * @return card ids in order
     */
    @Override
    public List<Long> findDueCardIds(final long deckId, final LocalDate today, final int limit) {
        return jdbcTemplate.queryForList(CardScheduleSqlQueries.SELECT_DUE_CARD_IDS, Long.class, deckId, today, limit);
    }

    /**
     * Finds the cards of a deck that have no schedule row, in card id order.
     *
     * @param deckId deck identifier
     * @param limit maximum number of ids
     * @return card ids in ascending order
     */
    @Override
    public List<Long> findNewCardIds(final long deckId, final int limit) {
        return jdbcTemplate.queryForList(CardScheduleSqlQueries.SELECT_NEW_CARD_IDS, Long.class, deckId, limit);
    }

    /**
     * Counts the cards of a deck introduced on a day.
     *
     * @param deckId deck identifier
     * @param date the day
     * @return number of cards
     */
    @Override
    public int countIntroducedOn(final long deckId, final LocalDate date) {
        final Integer count =
                jdbcTemplate.queryForObject(CardScheduleSqlQueries.COUNT_INTRODUCED_ON, Integer.class, deckId, date);
        return count == null ? 0 : count;
    }

    /**
     * Deletes the rows of all cards of a deck.
     *
     * @param deckId deck identifier
     */
    @Override
    public void deleteByDeck(final long deckId) {
        final int deleted = jdbcTemplate.update(CardScheduleSqlQueries.DELETE_BY_DECK, deckId);
        LOGGER.debug("Schedule rows deleted for deck {}: {}", deckId, deleted);
    }

    // ==================== Private helpers ====================

    private static String placeholders(final int count) {
        return "?,".repeat(Math.max(0, count - 1)) + "?";
    }

    private static String buildInClauseSql(final String sqlTemplate, final int paramCount) {
        return String.format(sqlTemplate, placeholders(paramCount));
    }

    private static void setNullableDate(final PreparedStatement ps, final int index, final LocalDate value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.DATE);
        } else {
            ps.setObject(index, value);
        }
    }

    private static CardSchedule mapSchedule(final ResultSet rs) throws SQLException {
        return new CardSchedule(
                rs.getInt("box"),
                rs.getObject("due_date", LocalDate.class),
                rs.getInt("lapses"),
                rs.getInt("reviews"),
                rs.getObject("introduced_on", LocalDate.class),
                rs.getObject("last_reviewed_on", LocalDate.class));
    }
}
