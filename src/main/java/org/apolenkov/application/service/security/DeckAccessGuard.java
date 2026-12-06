package org.apolenkov.application.service.security;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apolenkov.application.domain.port.CardRepository;
import org.apolenkov.application.domain.port.DeckRepository;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Lets only the owner work with a deck and its cards.
 *
 * <p>Deck ids reach the use cases from URLs such as {@code /deck/42}, so every use case that takes
 * a deck or card id asks this guard first. A deck of another user looks like a missing deck:
 * reads return nothing, writes fail with {@link AccessDeniedException}.</p>
 */
@Component
public class DeckAccessGuard {

    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");

    private final DeckRepository deckRepository;
    private final CardRepository cardRepository;
    private final UserUseCase userUseCase;

    /**
     * Creates the guard.
     *
     * @param deckRepositoryValue repository for deck lookups
     * @param cardRepositoryValue repository for card lookups
     * @param userUseCaseValue source of the authenticated user
     * @throws IllegalArgumentException if any parameter is null
     */
    public DeckAccessGuard(
            final DeckRepository deckRepositoryValue,
            final CardRepository cardRepositoryValue,
            final UserUseCase userUseCaseValue) {
        if (deckRepositoryValue == null) {
            throw new IllegalArgumentException("DeckRepository cannot be null");
        }
        if (cardRepositoryValue == null) {
            throw new IllegalArgumentException("CardRepository cannot be null");
        }
        if (userUseCaseValue == null) {
            throw new IllegalArgumentException("UserUseCase cannot be null");
        }
        this.deckRepository = deckRepositoryValue;
        this.cardRepository = cardRepositoryValue;
        this.userUseCase = userUseCaseValue;
    }

    /**
     * Returns the id of the authenticated user.
     *
     * @return current user id
     * @throws IllegalStateException if nobody is authenticated
     */
    public long currentUserId() {
        return userUseCase.getCurrentUser().getId();
    }

    /**
     * Finds a deck that belongs to the current user.
     *
     * @param deckId deck id
     * @return the deck, or empty if it does not exist or belongs to another user
     */
    public Optional<Deck> findOwnedDeck(final long deckId) {
        final long userId = currentUserId();
        return deckRepository.findById(deckId).filter(deck -> deck.getUserId() == userId);
    }

    /**
     * Returns a deck that belongs to the current user.
     *
     * @param deckId deck id
     * @return the deck
     * @throws AccessDeniedException if the deck does not exist or belongs to another user
     */
    public Deck requireOwnedDeck(final long deckId) {
        return findOwnedDeck(deckId).orElseThrow(() -> denied("deck", deckId));
    }

    /**
     * Checks that every deck in the collection belongs to the current user.
     *
     * @param deckIds deck ids; null or empty passes
     * @throws AccessDeniedException if any deck does not exist or belongs to another user
     */
    public void requireOwnedDecks(final Collection<Long> deckIds) {
        if (deckIds == null || deckIds.isEmpty()) {
            return;
        }
        final Set<Long> owned = deckRepository.findByUserId(currentUserId()).stream()
                .map(Deck::getId)
                .collect(Collectors.toSet());
        for (final Long deckId : deckIds) {
            if (!owned.contains(deckId)) {
                throw denied("deck", deckId);
            }
        }
    }

    /**
     * Returns a card whose deck belongs to the current user.
     *
     * @param cardId card id
     * @return the card
     * @throws AccessDeniedException if the card does not exist or its deck belongs to another user
     */
    public Card requireOwnedCard(final long cardId) {
        final Card card = cardRepository.findById(cardId).orElseThrow(() -> denied("card", cardId));
        requireOwnedDeck(card.getDeckId());
        return card;
    }

    /**
     * Checks that a card lies in the given deck and the deck belongs to the current user.
     *
     * @param deckId deck id
     * @param cardId card id
     * @throws AccessDeniedException if the card is missing, lies in another deck or the deck is foreign
     */
    public void requireCardInOwnedDeck(final long deckId, final long cardId) {
        final Card card = requireOwnedCard(cardId);
        if (card.getDeckId() != deckId) {
            throw denied("card", cardId);
        }
    }

    /**
     * Checks that the given user id is the authenticated user.
     *
     * @param userId user id passed by the caller
     * @throws AccessDeniedException if it is another user
     */
    public void requireCurrentUser(final long userId) {
        if (userId != currentUserId()) {
            throw denied("user", userId);
        }
    }

    private static AccessDeniedException denied(final String kind, final long id) {
        AUDIT_LOGGER.warn("Access denied: {} {} is missing or belongs to another user", kind, id);
        return new AccessDeniedException("Access denied");
    }
}
