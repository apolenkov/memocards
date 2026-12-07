package org.apolenkov.application.service.practice;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apolenkov.application.domain.port.CardScheduleRepository;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.service.security.DeckAccessGuard;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Builds the list of cards of a due session: the cards of a deck that are due for review, followed by
 * a limited number of new cards.
 *
 * <p>The list does not use the known flag, the shuffle or the default session size of the ordinary
 * practice: it keeps the order of the schedule, so a deck whose cards are all marked known still
 * offers the cards that are due.</p>
 */
@Service
public class DueSessionService {

    private final CardScheduleRepository scheduleRepository;
    private final CardUseCase cardUseCase;
    private final DeckAccessGuard accessGuard;
    private final Clock clock;
    private final int maxDuePerSession;
    private final int newCardsPerDay;

    /**
     * Creates the service.
     *
     * @param scheduleRepositoryValue repository for the review schedule of cards
     * @param cardUseCaseValue use case that loads the cards of a deck
     * @param accessGuardValue guard that limits access to the owner of a deck
     * @param clockValue clock that gives the current day
     * @param maxDuePerSessionValue maximum number of due cards in one session
     * @param newCardsPerDayValue number of new cards allowed per deck and day
     */
    public DueSessionService(
            final CardScheduleRepository scheduleRepositoryValue,
            final CardUseCase cardUseCaseValue,
            final DeckAccessGuard accessGuardValue,
            final Clock clockValue,
            @Value("${app.practice.max-due-per-session:50}") final int maxDuePerSessionValue,
            @Value("${app.practice.new-cards-per-day:10}") final int newCardsPerDayValue) {
        this.scheduleRepository = scheduleRepositoryValue;
        this.cardUseCase = cardUseCaseValue;
        this.accessGuard = accessGuardValue;
        this.clock = clockValue;
        this.maxDuePerSession = maxDuePerSessionValue;
        this.newCardsPerDay = newCardsPerDayValue;
    }

    /**
     * Prepares the cards of a due session for a deck.
     *
     * <p>First the due cards in the order of the schedule (due date, box, card id), at most the
     * configured maximum; then the new cards in card id order, as many as the daily limit still allows
     * after the cards of this deck that got their first answer today. Due cards do not use up the limit.</p>
     *
     * @param deckId the deck to practice
     * @return the cards in the order above; empty when nothing is due and no new card is allowed
     * @throws org.springframework.security.access.AccessDeniedException if the deck is not owned by the current user
     */
    public List<Card> prepareDueCards(final long deckId) {
        accessGuard.requireOwnedDeck(deckId);
        final LocalDate today = LocalDate.now(clock.withZone(ZoneId.systemDefault()));

        final List<Long> dueIds = scheduleRepository.findDueCardIds(deckId, today, maxDuePerSession);
        final int newAllowed = Math.max(0, newCardsPerDay - scheduleRepository.countIntroducedOn(deckId, today));
        final List<Long> newIds = newAllowed == 0 ? List.of() : scheduleRepository.findNewCardIds(deckId, newAllowed);

        if (dueIds.isEmpty() && newIds.isEmpty()) {
            return List.of();
        }

        final Map<Long, Card> cardsById = new LinkedHashMap<>();
        for (final Card card : cardUseCase.getCardsByDeckId(deckId)) {
            cardsById.put(card.getId(), card);
        }

        final List<Card> result = new ArrayList<>(dueIds.size() + newIds.size());
        appendInOrder(result, dueIds, cardsById);
        appendInOrder(result, newIds, cardsById);
        return result;
    }

    private static void appendInOrder(final List<Card> target, final List<Long> ids, final Map<Long, Card> cardsById) {
        for (final Long id : ids) {
            final Card card = cardsById.get(id);
            if (card != null) {
                target.add(card);
            }
        }
    }
}
