package org.apolenkov.application.domain.usecase;

import java.util.List;
import java.util.Optional;
import org.apolenkov.application.model.Deck;

/**
 * Core business operations for managing card decks.
 */
public interface DeckUseCase {
    /**
     * Returns decks belonging to specific user.
     *
     * @param userId ID of user whose decks to retrieve
     * @return list of decks owned by specified user
     */
    List<Deck> getDecksByUserId(long userId);

    /**
     * Searches decks belonging to specific user by search query.
     * Performs case-insensitive search in title and description fields.
     *
     * @param userId ID of user whose decks to search
     * @param searchQuery search query (case-insensitive)
     * @return list of decks matching search criteria
     */
    List<Deck> searchDecksByUserId(long userId, String searchQuery);

    /**
     * Returns a deck of the current user by ID.
     *
     * @param id unique identifier of deck
     * @return Optional containing the deck, empty if it does not exist or belongs to another user
     */
    Optional<Deck> getDeckById(long id);

    /**
     * Saves deck to system (creates new or updates existing).
     *
     * @param deck deck to save
     * @return saved deck with generated ID if it was new
     */
    Deck saveDeck(Deck deck);

    /**
     * Deletes deck and all associated data.
     *
     * @param id ID of deck to delete
     */
    void deleteDeck(long id);
}
