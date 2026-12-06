package org.apolenkov.application.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apolenkov.application.model.Deck;

/**
 * Repository interface for managing deck entities.
 *
 * <p>Defines contract for deck data access operations following Clean Architecture principles.
 * Infrastructure adapters implement this interface to provide concrete data access mechanisms.</p>
 */
public interface DeckRepository {

    /**
     * Gets all decks from repository.
     *
     * @return list of all decks
     */
    List<Deck> findAll();

    /**
     * Gets all decks belonging to specific user.
     *
     * @param userId ID of user whose decks to retrieve
     * @return list of decks belonging to specified user
     */
    List<Deck> findByUserId(long userId);

    /**
     * Searches decks belonging to specific user by search query.
     * Performs case-insensitive search in title and description fields.
     *
     * @param userId ID of user whose decks to search
     * @param searchQuery search query (case-insensitive, searches in title and description)
     * @return list of decks matching search criteria
     */
    List<Deck> findByUserIdAndSearch(long userId, String searchQuery);

    /**
     * Gets deck by unique identifier.
     *
     * @param id unique identifier of deck
     * @return optional containing deck if found, empty otherwise
     */
    Optional<Deck> findById(long id);

    /**
     * Gets deck by identifier only if it belongs to the given user.
     * The owner check runs in the database query, so a deck of another user is never loaded.
     *
     * @param deckId unique identifier of deck
     * @param userId ID of the user who must own the deck
     * @return optional containing deck if it exists and belongs to the user, empty otherwise
     */
    Optional<Deck> findByIdAndUserId(long deckId, long userId);

    /**
     * Asks the database which of the given decks belong to the user.
     * Missing decks and decks of other users are left out of the result.
     *
     * @param userId ID of the user who must own the decks
     * @param deckIds deck identifiers to check; null or empty gives an empty set
     * @return identifiers from the input that belong to the user
     * @throws IllegalArgumentException if userId is invalid
     */
    Set<Long> findOwnedIds(long userId, Collection<Long> deckIds);

    /**
     * Saves deck to repository.
     *
     * @param deck deck to save
     * @return saved deck, potentially with updated fields
     */
    Deck save(Deck deck);

    /**
     * Deletes deck from repository by ID.
     *
     * @param id unique identifier of deck to delete
     */
    void deleteById(long id);
}
