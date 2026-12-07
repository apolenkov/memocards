package org.apolenkov.application.infrastructure.repository.jdbc.adapter;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.infrastructure.repository.jdbc.dto.DeckDto;
import org.apolenkov.application.infrastructure.repository.jdbc.exception.DeckPersistenceException;
import org.apolenkov.application.infrastructure.repository.jdbc.exception.DeckRetrievalException;
import org.apolenkov.application.infrastructure.repository.jdbc.sql.DeckSqlQueries;
import org.apolenkov.application.infrastructure.repository.jdbc.sql.SqlLike;
import org.apolenkov.application.model.Deck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * JDBC adapter for deck repository operations.
 *
 * <p>Implements DeckRepository using direct JDBC operations.
 * Provides CRUD operations for card decks.
 * Active in JDBC profiles only.</p>
 */
@Profile({"dev", "prod", "test"})
@Repository
public class DeckJdbcAdapter implements DeckRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeckJdbcAdapter.class);

    // ==================== Row Mappers ====================

    /**
     * RowMapper for DeckDto.
     */
    private static final RowMapper<DeckDto> DECK_ROW_MAPPER = (rs, rowNum) -> {
        final Long id = rs.getLong("id");
        final long userId = rs.getLong("user_id");
        final String title = rs.getString("title");
        final String description = rs.getString("description");
        final LocalDateTime createdAt = rs.getObject("created_at", LocalDateTime.class);
        final LocalDateTime updatedAt = rs.getObject("updated_at", LocalDateTime.class);

        return DeckDto.forExistingDeck(id, userId, title, description, createdAt, updatedAt);
    };

    // ==================== Fields ====================

    private final JdbcTemplate jdbcTemplate;

    // ==================== Constructor ====================

    /**
     * Creates adapter with JdbcTemplate dependency.
     *
     * @param jdbcTemplateValue the JdbcTemplate for database operations
     * @throws IllegalArgumentException if jdbcTemplate is null
     */
    public DeckJdbcAdapter(final JdbcTemplate jdbcTemplateValue) {
        if (jdbcTemplateValue == null) {
            throw new IllegalArgumentException("JdbcTemplate cannot be null");
        }
        this.jdbcTemplate = jdbcTemplateValue;
    }

    // ==================== Private Methods ====================

    /**
     * Converts DeckDto to domain Deck model.
     *
     * @param deckDto DTO to convert
     * @return corresponding domain model
     */
    private static Deck toModel(final DeckDto deckDto) {
        final Deck deck = new Deck(deckDto.id(), deckDto.userId(), deckDto.title(), deckDto.description());
        deck.setCreatedAt(deckDto.createdAt());
        deck.setUpdatedAt(deckDto.updatedAt());
        return deck;
    }

    // ==================== Public API ====================

    /**
     * Retrieves all decks from database.
     *
     * @return list of all decks
     */
    @Override
    public List<Deck> findAll() {
        LOGGER.debug("Retrieving all decks");
        try {
            final List<DeckDto> deckDtos = jdbcTemplate.query(DeckSqlQueries.SELECT_ALL_DECKS, DECK_ROW_MAPPER);
            final List<Deck> decks =
                    deckDtos.stream().map(DeckJdbcAdapter::toModel).toList();
            LOGGER.debug("Retrieved {} decks from database", decks.size());
            return decks;
        } catch (DataAccessException e) {
            throw new DeckRetrievalException("Failed to retrieve all decks", e);
        }
    }

    /**
     * Retrieves all decks owned by specific user.
     *
     * @param userId ID of user whose decks to retrieve
     * @return list of decks owned by user
     * @throws IllegalArgumentException if userId is invalid
     */
    @Override
    public List<Deck> findByUserId(final long userId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive");
        }

        LOGGER.debug("Retrieving decks for user ID: {}", userId);
        try {
            final List<DeckDto> deckDtos =
                    jdbcTemplate.query(DeckSqlQueries.SELECT_DECKS_BY_USER_ID, DECK_ROW_MAPPER, userId);
            final List<Deck> decks =
                    deckDtos.stream().map(DeckJdbcAdapter::toModel).toList();
            LOGGER.debug("Retrieved {} decks for user ID: {}", decks.size(), userId);
            return decks;
        } catch (DataAccessException e) {
            throw new DeckRetrievalException("Failed to retrieve decks for user ID: " + userId, e);
        }
    }

    /**
     * Searches decks owned by specific user matching search query.
     * Performs case-insensitive search in title and description fields using ILIKE.
     *
     * @param userId ID of user whose decks to search
     * @param searchQuery search query (case-insensitive)
     * @return list of decks matching search criteria
     * @throws IllegalArgumentException if userId is invalid or searchQuery is null/blank
     */
    @Override
    public List<Deck> findByUserIdAndSearch(final long userId, final String searchQuery) {
        if (userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive");
        }
        if (searchQuery == null || searchQuery.isBlank()) {
            throw new IllegalArgumentException("Search query cannot be null or blank");
        }

        final String searchPattern = SqlLike.contains(searchQuery.trim());
        LOGGER.debug("Searching decks for user ID: {}", userId);

        try {
            final List<DeckDto> deckDtos = jdbcTemplate.query(
                    DeckSqlQueries.SELECT_DECKS_BY_USER_ID_AND_SEARCH,
                    DECK_ROW_MAPPER,
                    userId,
                    searchPattern,
                    searchPattern);
            final List<Deck> decks =
                    deckDtos.stream().map(DeckJdbcAdapter::toModel).toList();
            LOGGER.debug("Found {} decks for user ID: {}", decks.size(), userId);
            return decks;
        } catch (DataAccessException e) {
            throw new DeckRetrievalException("Failed to search decks for user ID: " + userId, e);
        }
    }

    /**
     * Retrieves deck by unique identifier.
     *
     * @param id unique identifier of deck
     * @return Optional containing deck if found
     */
    @Override
    public Optional<Deck> findById(final long id) {
        LOGGER.debug("Retrieving deck by ID: {}", id);
        try {
            final List<DeckDto> decks = jdbcTemplate.query(DeckSqlQueries.SELECT_DECK_BY_ID, DECK_ROW_MAPPER, id);
            if (decks.isEmpty()) {
                return Optional.empty();
            }

            return Optional.of(toModel(decks.getFirst()));
        } catch (DataAccessException e) {
            throw new DeckRetrievalException("Failed to retrieve deck by ID: " + id, e);
        }
    }

    /**
     * Retrieves deck by identifier only if it belongs to the user.
     *
     * @param deckId unique identifier of deck
     * @param userId ID of the user who must own the deck
     * @return Optional containing deck if it exists and belongs to the user
     */
    @Override
    public Optional<Deck> findByIdAndUserId(final long deckId, final long userId) {
        LOGGER.debug("Retrieving deck by ID: {} for user ID: {}", deckId, userId);
        try {
            final List<DeckDto> decks =
                    jdbcTemplate.query(DeckSqlQueries.SELECT_DECK_BY_ID_AND_USER_ID, DECK_ROW_MAPPER, deckId, userId);
            if (decks.isEmpty()) {
                return Optional.empty();
            }

            return Optional.of(toModel(decks.getFirst()));
        } catch (DataAccessException e) {
            throw new DeckRetrievalException("Failed to retrieve deck by ID: " + deckId + " for user ID: " + userId, e);
        }
    }

    /**
     * Retrieves the identifiers of the given decks that belong to the user, using one query.
     *
     * @param userId ID of the user who must own the decks
     * @param deckIds deck identifiers to check; null or empty gives an empty set
     * @return identifiers from the input that belong to the user
     * @throws IllegalArgumentException if userId is invalid
     */
    @Override
    public Set<Long> findOwnedIds(final long userId, final Collection<Long> deckIds) {
        if (userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive");
        }
        if (deckIds == null || deckIds.isEmpty()) {
            return Set.of();
        }

        final Set<Long> distinctIds = new LinkedHashSet<>(deckIds);
        LOGGER.debug("Checking ownership of {} decks for user ID: {}", distinctIds.size(), userId);
        try {
            final String sql = buildInClauseSql(distinctIds.size());
            final List<Object> params = new ArrayList<>(distinctIds.size() + 1);
            params.add(userId);
            params.addAll(distinctIds);
            return Set.copyOf(jdbcTemplate.queryForList(sql, Long.class, params.toArray()));
        } catch (DataAccessException e) {
            throw new DeckRetrievalException("Failed to check deck ownership for user ID: " + userId, e);
        }
    }

    /**
     * Saves deck to database.
     *
     * @param deck deck to save
     * @return saved deck with updated fields
     * @throws IllegalArgumentException if deck is null
     */
    @Override
    public Deck save(final Deck deck) {
        if (deck == null) {
            throw new IllegalArgumentException("Deck cannot be null");
        }

        final boolean isNew = deck.getId() == null;
        LOGGER.debug("Saving deck: id={}, isNew={}", deck.getId(), isNew);

        try {
            final Deck saved = isNew ? createDeck(deck) : updateDeck(deck);
            LOGGER.debug("Deck saved: id={}, isNew={}", saved.getId(), isNew);
            return saved;
        } catch (DataAccessException e) {
            throw new DeckPersistenceException("Failed to save deck", e);
        }
    }

    /**
     * Deletes deck by unique identifier.
     *
     * @param id unique identifier of deck to delete
     */
    @Override
    public void deleteById(final long id) {
        LOGGER.debug("Deleting deck by ID: {}", id);
        try {
            final int deleted = jdbcTemplate.update(DeckSqlQueries.DELETE_DECK, id);
            if (deleted == 0) {
                LOGGER.warn("No deck found with ID: {}", id);
            } else {
                LOGGER.debug("Deck deleted from database: id={}", id);
            }
        } catch (DataAccessException e) {
            throw new DeckPersistenceException("Failed to delete deck by ID: " + id, e);
        }
    }

    /**
     * Builds SQL with IN clause placeholders.
     *
     * @param paramCount number of deck IDs for IN clause
     * @return SQL with placeholders
     */
    private String buildInClauseSql(final int paramCount) {
        final String placeholders = "?,".repeat(Math.max(0, paramCount - 1)) + "?";
        return String.format(DeckSqlQueries.SELECT_OWNED_DECK_IDS_TEMPLATE, placeholders);
    }

    /**
     * Creates new deck in database.
     *
     * @param deck deck to create
     * @return created deck with generated ID
     */
    private Deck createDeck(final Deck deck) {
        final DeckDto deckDto = DeckDto.forNewDeck(deck.getUserId(), deck.getTitle(), deck.getDescription());

        final Long generatedId = jdbcTemplate.queryForObject(
                DeckSqlQueries.INSERT_DECK_RETURNING_ID,
                Long.class,
                deckDto.userId(),
                deckDto.title(),
                deckDto.description(),
                deckDto.createdAt(),
                deckDto.updatedAt());

        final DeckDto createdDto = DeckDto.forExistingDeck(
                generatedId,
                deckDto.userId(),
                deckDto.title(),
                deckDto.description(),
                deckDto.createdAt(),
                deckDto.updatedAt());

        return toModel(createdDto);
    }

    /**
     * Updates existing deck in database.
     *
     * @param deck deck to update
     * @return updated deck
     */
    private Deck updateDeck(final Deck deck) {
        jdbcTemplate.update(
                DeckSqlQueries.UPDATE_DECK,
                deck.getUserId(),
                deck.getTitle(),
                deck.getDescription(),
                LocalDateTime.now(ZoneId.systemDefault()),
                deck.getId());

        return deck;
    }
}
