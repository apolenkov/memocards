package org.apolenkov.application.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PracticeSessionTimingTest {
    @Test
    @DisplayName("Should calculate completion metrics for session")
    void shouldCalculateCompletionMetrics() {
        final DeckUseCase deckUseCase = mock(DeckUseCase.class);
        final CardUseCase cardUseCase = mock(CardUseCase.class);
        final StatsUseCase statsService = mock(StatsUseCase.class);
        final PracticeSettingsService practiceSettingsService = mock(PracticeSettingsService.class);
        final Instant now = Instant.parse("2026-01-12T10:05:00Z");
        final Clock fixed = Clock.fixed(now, ZoneOffset.UTC);
        final PracticeSessionService sessionService = new PracticeSessionService(
                deckUseCase, cardUseCase, statsService, practiceSettingsService, fixed, new Random(1));
        final List<Card> testCards = List.of(
                new Card(1L, 1L, "Front 1", "Back 1", "Example 1"),
                new Card(2L, 1L, "Front 2", "Back 2", "Example 2"),
                new Card(3L, 1L, "Front 3", "Back 3", "Example 3"));

        when(cardUseCase.getCardsByDeckId(1L)).thenReturn(testCards);
        when(statsService.getKnownCardIds(1L)).thenReturn(Set.of());

        final PracticeSession started = sessionService.startSession(1L, 2, true);
        assertThat(started.getSessionStart()).isEqualTo(now);
        final List<Card> startedCards = started.getCards();
        final PracticeSessionService preloaded = new PracticeSessionService(
                deckUseCase, cardUseCase, statsService, practiceSettingsService, fixed, new Random(1));
        final PracticeSession preloadedSession = preloaded.startSessionWithCards(1L, testCards, 2, true);
        assertThat(preloadedSession.getSessionStart()).isEqualTo(now);
        assertThat(preloadedSession.getCards()).isEqualTo(startedCards);
        assertThat(startedCards).containsExactly(testCards.get(1), testCards.get(2));
        final PracticeSession session = PracticeSession.create(1L, testCards, now.minusSeconds(300));

        // When: Calculate metrics (session duration calculated from timestamps)
        final PracticeSessionService.SessionCompletionMetrics metrics =
                sessionService.calculateCompletionMetrics(session);

        // Then: Metrics calculated correctly
        assertThat(metrics.totalCards()).isEqualTo(3);
        assertThat(metrics.sessionMinutes()).isEqualTo(5);
        assertThat(metrics.avgSeconds()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("Should use the application clock when starting due practice from the view")
    void shouldStartDuePracticeWithApplicationClock() {
        final Instant now = Instant.parse("2026-01-12T10:05:00Z");
        final List<Card> dueCards = List.of(
                new Card(3L, 1L, "Front 3", "Back 3", "Example 3"),
                new Card(1L, 1L, "Front 1", "Back 1", "Example 1"),
                new Card(2L, 1L, "Front 2", "Back 2", "Example 2"));
        final PracticeDueViewFixture fixture = new PracticeDueViewFixture(now, dueCards);

        fixture.openDueRoute();

        final PracticeSession started = fixture.getStartedSession();
        assertThat(started).isNotNull();
        assertThat(started.getSessionStart()).isEqualTo(now);
        assertThat(started.getCards()).isEqualTo(dueCards);
    }

    @Test
    @DisplayName("Should truncate whole session minutes using exact instants")
    void shouldTruncateWholeSessionMinutesUsingExactInstants() {
        final Instant start = Instant.parse("2026-01-12T10:00:00.900Z");
        final Clock fixed = Clock.fixed(Instant.parse("2026-01-12T10:02:00.100Z"), ZoneOffset.UTC);
        final PracticeSessionService sessionService = new PracticeSessionService(
                mock(DeckUseCase.class),
                mock(CardUseCase.class),
                mock(StatsUseCase.class),
                mock(PracticeSettingsService.class),
                fixed,
                new Random(1));
        final PracticeSession session =
                PracticeSession.create(1L, List.of(new Card(1L, 1L, "Front 1", "Back 1", "Example 1")), start);

        final PracticeSessionService.SessionCompletionMetrics metrics =
                sessionService.calculateCompletionMetrics(session);

        assertThat(metrics.sessionMinutes()).isEqualTo(1L);
    }
}
