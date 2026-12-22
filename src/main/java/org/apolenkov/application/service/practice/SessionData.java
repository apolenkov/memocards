package org.apolenkov.application.service.practice;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.apolenkov.application.model.Card;

/**
 * Immutable session data record.
 * Contains the core session data that doesn't change during practice.
 *
 * @param deckId the deck ID
 * @param cards the list of cards
 * @param sessionStart when the session started
 * @param knownCardIdsDelta card IDs that became known
 * @param failedCardIds card IDs that failed
 */
public record SessionData(
        long deckId, List<Card> cards, Instant sessionStart, List<Long> knownCardIdsDelta, List<Long> failedCardIds) {

    /**
     * Creates initial session data.
     *
     * @param deckIdValue the deck ID
     * @param cardsValue the list of cards
     * @param sessionStart the session start time
     * @return initial session data
     * @throws IllegalArgumentException if deckId is invalid or cards is null/empty
     */
    public static SessionData create(final long deckIdValue, final List<Card> cardsValue, final Instant sessionStart) {
        if (deckIdValue <= 0) {
            throw new IllegalArgumentException("Deck ID must be positive");
        }
        if (cardsValue == null) {
            throw new IllegalArgumentException("Cards list cannot be null");
        }
        if (cardsValue.isEmpty()) {
            throw new IllegalArgumentException("Cards list cannot be empty");
        }
        if (sessionStart == null) {
            throw new IllegalArgumentException("Session start time cannot be null");
        }
        return new SessionData(deckIdValue, cardsValue, sessionStart, new ArrayList<>(), new ArrayList<>());
    }

    /**
     * Adds a known card ID.
     *
     * @param cardId the card ID to add
     * @return updated session data
     */
    public SessionData addKnownCard(final long cardId) {
        final List<Long> newKnown = new ArrayList<>(knownCardIdsDelta);
        newKnown.add(cardId);
        return new SessionData(deckId, cards, sessionStart, newKnown, failedCardIds);
    }

    /**
     * Adds a failed card ID.
     *
     * @param cardId the card ID to add
     * @return updated session data
     */
    public SessionData addFailedCard(final long cardId) {
        final List<Long> newFailed = new ArrayList<>(failedCardIds);
        newFailed.add(cardId);
        return new SessionData(deckId, cards, sessionStart, knownCardIdsDelta, newFailed);
    }
}
