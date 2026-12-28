package org.apolenkov.application.service.stats;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import org.apolenkov.application.domain.constants.BusinessConstants;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.domain.event.ProgressChangedEvent;
import org.apolenkov.application.domain.event.ProgressChangedEvent.ChangeType;
import org.apolenkov.application.domain.port.CardScheduleRepository;
import org.apolenkov.application.domain.port.StatsRepository;
import org.apolenkov.application.domain.schedule.CardSchedule;
import org.apolenkov.application.domain.schedule.Grade;
import org.apolenkov.application.domain.schedule.SpacedRepetitionScheduler;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.service.security.DeckAccessGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service implementation for statistics use cases and business operations.
 */
@Service
public class StatsService implements StatsUseCase {

    private static final Logger LOGGER = LoggerFactory.getLogger(StatsService.class);
    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");

    private final StatsRepository statsRepository;
    private final DeckAccessGuard accessGuard;
    private final KnownCardsCache knownCardsCache;
    private final ApplicationEventPublisher eventPublisher;
    private final CardScheduleRepository cardScheduleRepository;
    private final Clock clock;

    /**
     * Constructs StatsService with required dependencies.
     *
     * @param statsRepositoryValue repository for statistics operations
     * @param accessGuardValue guard that limits access to the owner of a deck
     * @param knownCardsCacheValue cache for known card IDs (used for read operations)
     * @param eventPublisherValue publisher for domain events
     * @param cardScheduleRepositoryValue repository for the review schedule of cards
     * @param clockValue clock that gives the date of a session
     */
    public StatsService(
            final StatsRepository statsRepositoryValue,
            final DeckAccessGuard accessGuardValue,
            @Lazy final KnownCardsCache knownCardsCacheValue,
            final ApplicationEventPublisher eventPublisherValue,
            final CardScheduleRepository cardScheduleRepositoryValue,
            final Clock clockValue) {
        this.statsRepository = statsRepositoryValue;
        this.accessGuard = accessGuardValue;
        this.knownCardsCache = knownCardsCacheValue;
        this.eventPublisher = eventPublisherValue;
        this.cardScheduleRepository = cardScheduleRepositoryValue;
        this.clock = clockValue;
    }

    /**
     * Records practice session and updates daily statistics.
     *
     * @param attempt session data containing all required parameters
     * @throws IllegalArgumentException if any parameter violates constraints
     */
    @Override
    @Transactional
    public void recordSession(final SessionStatsDto attempt) {
        accessGuard.requireOwnedDeck(attempt.deckId());
        final SessionStatsDto sessionData = retainExistingCards(attempt);
        if (sessionData == null) {
            return;
        }
        LOGGER.debug(
                "Recording session: deckId={}, viewed={}, correct={}, hard={}",
                sessionData.deckId(),
                sessionData.viewed(),
                sessionData.correct(),
                sessionData.hard());

        // Early return if no cards were viewed (including negative values)
        if (sessionData.viewed() <= 0) {
            LOGGER.warn("Skipped recording session with invalid viewed count: {}", sessionData.viewed());
            return;
        }

        final LocalDate today = LocalDate.now(clock.withZone(ZoneId.systemDefault()));
        // Order matters: counters first, then the schedule (placeholders, locked read, updates).
        statsRepository.appendSession(sessionData, today);
        applySchedule(sessionData, today);

        // Publish event for cache invalidation (event-driven approach)
        eventPublisher.publishEvent(new ProgressChangedEvent(this, sessionData.deckId()));

        LOGGER.info(
                "Session recorded: deckId={}, viewed={}, correct={}, hard={}, durationMs={}, knownDelta={}",
                sessionData.deckId(),
                sessionData.viewed(),
                sessionData.correct(),
                sessionData.hard(),
                sessionData.sessionDurationMs(),
                sessionData.knownCardIdsDelta() != null
                        ? sessionData.knownCardIdsDelta().size()
                        : 0);
    }

    /**
     * Calculates progress percentage for deck based on known cards (0-100%).
     *
     * @param deckId ID of deck to calculate progress for
     * @param deckSize total number of cards in deck
     * @return progress percentage (0-100), or 0 if deck size is invalid
     */
    @Override
    @Transactional(readOnly = true)
    public int getDeckProgressPercent(final long deckId, final int deckSize) {
        // Handle edge case: invalid deck size
        if (deckSize <= 0) {
            return 0;
        }

        accessGuard.requireOwnedDeck(deckId);
        // Calculate percentage of known cards
        final int known = statsRepository.getKnownCardIds(deckId).size();
        int percent = (int) Math.round(100.0 * known / deckSize);

        // Clamp percentage to valid range [0, PERCENTAGE_MAX]
        if (percent < 0) {
            percent = 0;
        }
        if (percent > BusinessConstants.PERCENTAGE_MAX) {
            percent = BusinessConstants.PERCENTAGE_MAX;
        }
        return percent;
    }

    /**
     * Checks if specific card is marked as known in deck.
     *
     * @param deckId ID of deck containing the card
     * @param cardId ID of card to check
     * @return true if card is marked as known
     */
    @Override
    @Transactional(readOnly = true)
    public boolean isCardKnown(final long deckId, final long cardId) {
        accessGuard.requireOwnedDeck(deckId);
        return statsRepository.getKnownCardIds(deckId).contains(cardId);
    }

    /**
     * Retrieves all card IDs marked as known in specific deck.
     * Uses UI-scoped cache to avoid repeated database queries during navigation.
     *
     * @param deckId ID of deck to retrieve known cards for
     * @return set of card IDs marked as known
     */
    @Override
    @Transactional(readOnly = true)
    public Set<Long> getKnownCardIds(final long deckId) {
        accessGuard.requireOwnedDeck(deckId);
        return knownCardsCache.getKnownCards(deckId, () -> statsRepository.getKnownCardIds(deckId));
    }

    /**
     * Retrieves known card IDs for multiple decks in single database query.
     * Uses UI-scoped cache to avoid repeated queries, loads missing decks in batch.
     *
     * @param deckIds collection of deck IDs to retrieve known cards for
     * @return map of deck ID to set of known card IDs (empty map if deckIds is empty)
     */
    @Override
    @Transactional(readOnly = true)
    public Map<Long, Set<Long>> getKnownCardIdsBatch(final Collection<Long> deckIds) {
        if (deckIds == null || deckIds.isEmpty()) {
            LOGGER.debug("getKnownCardIdsBatch called with empty collection, returning empty map");
            return Map.of();
        }

        accessGuard.requireOwnedDecks(deckIds);
        LOGGER.debug("Batch retrieving known cards for {} decks", deckIds.size());

        // Use cache with batch loader for missing entries
        final Map<Long, Set<Long>> result =
                knownCardsCache.getKnownCardsBatch(Set.copyOf(deckIds), statsRepository::getKnownCardIdsBatch);

        LOGGER.debug("Batch retrieval completed: {} decks have known cards", result.size());

        return result;
    }

    /**
     * Sets knowledge status of specific card in deck.
     * Updates knowledge status of card, marking it as either known or unknown
     * based on user's performance and feedback.
     * Publishes ProgressChangedEvent for cache invalidation (event-driven approach).
     *
     * @param deckId ID of deck containing the card
     * @param cardId ID of card to update
     * @param known true to mark card as known, false to mark as unknown
     */
    @Override
    @Transactional
    public void setCardKnown(final long deckId, final long cardId, final boolean known) {
        accessGuard.requireCardInOwnedDeck(deckId, cardId);
        LOGGER.debug("Setting card {} as {} for deck {}", cardId, known ? "KNOWN" : "UNKNOWN", deckId);

        statsRepository.setCardKnown(deckId, cardId, known);

        // Publish event for cache invalidation (event-driven approach, decouples service from cache)
        eventPublisher.publishEvent(new ProgressChangedEvent(this, deckId));

        LOGGER.info("Card marked as {} in deck {}: cardId={}", known ? "known" : "unknown", deckId, cardId);
    }

    /**
     * Toggles knowledge status of specific card in deck.
     * More efficient than isCardKnown() + setCardKnown() as it checks and updates in one operation.
     * Uses isCardKnownDirect() for optimal single-card check (EXISTS query instead of loading all cards).
     * Publishes ProgressChangedEvent for cache invalidation (event-driven approach).
     *
     * @param deckId ID of deck containing the card
     * @param cardId ID of card to toggle
     */
    @Override
    @Transactional
    public void toggleCardKnown(final long deckId, final long cardId) {
        accessGuard.requireCardInOwnedDeck(deckId, cardId);
        // Use direct check instead of loading all known cards (optimized for single card check)
        final boolean currentlyKnown = statsRepository.isCardKnownDirect(deckId, cardId);
        final boolean newStatus = !currentlyKnown;

        LOGGER.debug("Toggling card {} in deck {}: {} -> {}", cardId, deckId, currentlyKnown, newStatus);

        statsRepository.setCardKnown(deckId, cardId, newStatus);

        // Publish event for cache invalidation (event-driven approach, decouples service from cache)
        eventPublisher.publishEvent(new ProgressChangedEvent(this, deckId));

        LOGGER.info("Card toggled to {} in deck {}: cardId={}", newStatus ? "known" : "unknown", deckId, cardId);
    }

    /**
     * Resets all progress for specific deck.
     * Removes all known card associations and resets daily statistics.
     * Logs detailed audit information including deck details and cards cleared.
     * Publishes ProgressChangedEvent for cache invalidation (event-driven approach).
     *
     * @param deckId ID of deck to reset progress for
     */
    @Override
    @Transactional
    public void resetDeckProgress(final long deckId) {
        LOGGER.debug("Resetting progress for deck: {}", deckId);

        final Deck deck = accessGuard.requireOwnedDeck(deckId);

        final int knownCardsBefore = statsRepository.getKnownCardIds(deckId).size();

        statsRepository.resetDeckProgress(deckId);
        cardScheduleRepository.deleteByDeck(deckId);

        // Publish event for cache invalidation (event-driven approach, decouples service from cache)
        eventPublisher.publishEvent(new ProgressChangedEvent(this, deckId, ChangeType.DECK_RESET));

        // Audit log with deck context
        AUDIT_LOGGER.warn(
                "Deck progress reset: deckId={}, userId={}, clearedCards={}",
                deckId,
                deck.getUserId(),
                knownCardsBefore);
        LOGGER.info("Deck progress reset successfully: deckId={}, cleared {} known cards", deckId, knownCardsBefore);
    }

    /**
     * Retrieves aggregated statistics for multiple decks.
     * Provides summary information for dashboard and progress tracking.
     *
     * @param deckIds list of deck IDs to aggregate statistics for
     * @return map of deck ID to aggregated statistics, never null
     */
    @Override
    @Transactional(readOnly = true)
    public Map<Long, StatsRepository.DeckAggregate> getDeckAggregates(final List<Long> deckIds) {
        if (deckIds == null || deckIds.isEmpty()) {
            return Map.of();
        }
        accessGuard.requireOwnedDecks(deckIds);
        return statsRepository.getAggregatesForDecks(deckIds, LocalDate.now(clock.withZone(ZoneId.systemDefault())));
    }

    private SessionStatsDto retainExistingCards(final SessionStatsDto attempt) {
        final Set<Long> ids = new LinkedHashSet<>(toSet(attempt.knownCardIdsDelta()));
        ids.addAll(toSet(attempt.hardCardIds()));
        if (ids.contains(null)) {
            throw new IllegalArgumentException("Card id cannot be null");
        }
        final Map<Long, Long> decks = statsRepository.findCardDeckIds(ids);
        for (final var card : decks.entrySet()) {
            if (card.getValue() != attempt.deckId()) {
                AUDIT_LOGGER.warn("Access denied: card {} belongs to another deck", card.getKey());
                throw new AccessDeniedException("Access denied");
            }
        }
        final Set<Long> missing = new LinkedHashSet<>(ids);
        missing.removeAll(decks.keySet());
        return missing.isEmpty() ? attempt : withoutMissingCards(attempt, missing);
    }

    private static List<Long> remainingIds(final Collection<Long> ids, final Set<Long> missing) {
        return ids == null ? List.of() : ids.stream().filter(id -> !missing.contains(id)).toList();
    }

    private static int removedCount(final Collection<Long> ids, final List<Long> remaining) {
        return ids == null ? 0 : ids.size() - remaining.size();
    }

    private static SessionStatsDto withoutMissingCards(final SessionStatsDto attempt, final Set<Long> missing) {
        final List<Long> known = remainingIds(attempt.knownCardIdsDelta(), missing);
        final List<Long> hard = remainingIds(attempt.hardCardIds(), missing);
        final int removedKnown = removedCount(attempt.knownCardIdsDelta(), known);
        final int removedHard = removedCount(attempt.hardCardIds(), hard);
        final int viewed = attempt.viewed() - removedKnown - removedHard;
        if (viewed <= 0) {
            return null;
        }
        return new SessionStatsDto(
                attempt.deckId(), viewed, Math.max(0, attempt.correct() - removedKnown),
                Math.max(0, attempt.hard() - removedHard), attempt.sessionDurationMs(),
                attempt.totalAnswerDelayMs(), known, hard);
    }

    /**
     * Moves the review schedule of every card of the session by its answer.
     * The steps and their order are fixed: placeholder rows for cards without one, then a locked read of all
     * the rows, then the updates, all in ascending card id order, so that two sessions that share cards wait
     * for each other in the same order and cannot deadlock. A card whose placeholder this call inserted is
     * new (no state); any other card keeps the state of its row. A know answer is applied first, then a hard
     * one, so a card in both lists ends as hard.
     *
     * @param sessionData session data with the known and the hard card ids (already checked against the deck)
     * @param today date of the session
     */
    private void applySchedule(final SessionStatsDto sessionData, final LocalDate today) {
        final Set<Long> known = toSet(sessionData.knownCardIdsDelta());
        final Set<Long> hard = toSet(sessionData.hardCardIds());
        final SortedSet<Long> ascending = new TreeSet<>(known);
        ascending.addAll(hard);
        if (ascending.isEmpty()) {
            return;
        }
        final List<Long> ids = new ArrayList<>(ascending);
        final Set<Long> inserted = cardScheduleRepository.insertPlaceholders(ids, today);
        final Map<Long, CardSchedule> rows = cardScheduleRepository.findForUpdate(ids);
        for (final Long cardId : ids) {
            final CardSchedule row = rows.get(cardId);
            if (row == null) {
                continue;
            }
            CardSchedule state = inserted.contains(cardId) ? null : row;
            if (known.contains(cardId)) {
                state = SpacedRepetitionScheduler.next(state, Grade.KNOW, today);
            }
            if (hard.contains(cardId)) {
                state = SpacedRepetitionScheduler.next(state, Grade.HARD, today);
            }
            if (!row.equals(state)) {
                cardScheduleRepository.update(cardId, state);
            }
        }
    }

    private static Set<Long> toSet(final Collection<Long> cardIds) {
        return cardIds == null ? Set.of() : new LinkedHashSet<>(cardIds);
    }
}
