package org.apolenkov.application.views.practice.pages;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.PracticeDirection;
import org.apolenkov.application.service.practice.PracticeSession;
import org.apolenkov.application.service.practice.PracticeSessionService;

/** A practice service for screen tests: one deck, its cards in a fixed order, no database. */
final class PracticeSessionServiceStub {

    private PracticeSessionServiceStub() {
        throw new UnsupportedOperationException("Utility class");
    }

    static PracticeSessionService over(final Deck deck, final List<Card> cards) {
        final long deckId = deck.getId();
        final PracticeSessionService sessionService = mock(PracticeSessionService.class);
        when(sessionService.loadDeck(deckId)).thenReturn(Optional.of(deck));
        when(sessionService.defaultDirection()).thenReturn(PracticeDirection.FRONT_TO_BACK);
        when(sessionService.getNotKnownCards(deckId)).thenReturn(cards);
        when(sessionService.resolveDefaultCount(cards)).thenReturn(cards.size());
        when(sessionService.isRandom()).thenReturn(false);
        when(sessionService.startSessionWithCards(deckId, cards, cards.size(), false))
                .thenAnswer(invocation -> PracticeSession.create(deckId, cards, Instant.now()));
        when(sessionService.calculateCompletionMetrics(any(PracticeSession.class)))
                .thenReturn(new PracticeSessionService.SessionCompletionMetrics(cards.size(), 1L, 1L));
        when(sessionService.getFailedCards(eq(deckId), anyList())).thenAnswer(invocation -> {
            final List<Long> failedIds = invocation.getArgument(1);
            return cards.stream()
                    .filter(card -> failedIds.contains(card.getId()))
                    .toList();
        });
        return sessionService;
    }

    static void repeat(final PracticeSessionService service, final long deckId, final List<Card> cards) {
        when(service.startRepeatSession(deckId, cards))
                .thenReturn(PracticeSession.create(deckId, cards, Instant.now()));
    }
}
