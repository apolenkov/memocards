package org.apolenkov.application.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.QueryParameters;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.PracticeDirection;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.views.practice.components.PracticeCard;
import org.apolenkov.application.views.practice.components.PracticeUIStateManager;
import org.apolenkov.application.views.practice.constants.PracticeConstants;
import org.apolenkov.application.views.practice.pages.PracticeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationContext;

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
    void shouldStartDuePracticeWithApplicationClock() throws Exception {
        final Instant now = Instant.parse("2026-01-12T10:05:00Z");
        final Clock fixed = Clock.fixed(now, ZoneOffset.UTC);

        final Deck deck = new Deck(1L, 1L, "Deck 1", "");
        final DeckUseCase deckUseCase = mock(DeckUseCase.class);
        when(deckUseCase.getDeckById(1L)).thenReturn(Optional.of(deck));
        final CardUseCase cardUseCase = mock(CardUseCase.class);
        final StatsUseCase statsUseCase = mock(StatsUseCase.class);
        final PracticeSettingsService settingsService = mock(PracticeSettingsService.class);
        final PracticeSessionService sessionService = new PracticeSessionService(
                deckUseCase, cardUseCase, statsUseCase, settingsService, fixed, new Random(1));

        final List<Card> dueCards = List.of(
                new Card(3L, 1L, "Front 3", "Back 3", "Example 3"),
                new Card(1L, 1L, "Front 1", "Back 1", "Example 1"),
                new Card(2L, 1L, "Front 2", "Back 2", "Example 2"));

        final DueSessionService dueSessionService = mock(DueSessionService.class);
        when(dueSessionService.prepareDueCards(1L)).thenReturn(dueCards);

        final PracticeSessionManager sessionManager = mock(PracticeSessionManager.class);
        final AtomicReference<PracticeSession> started = new AtomicReference<>();
        when(sessionManager.isComplete(any(PracticeSession.class))).thenAnswer(invocation -> {
            started.set(invocation.getArgument(0));
            return true;
        });

        final PracticeUIStateManager uiStateManager = mock(PracticeUIStateManager.class);
        final ApplicationContext applicationContext = mock(ApplicationContext.class);
        final PracticeView view =
                new PracticeView(sessionService, sessionManager, uiStateManager, dueSessionService, applicationContext);
        final Method init = PracticeView.class.getDeclaredMethod("init");
        init.setAccessible(true);
        init.invoke(view);

        final BeforeEvent event = mock(BeforeEvent.class);
        final Location location = mock(Location.class);
        when(event.getLocation()).thenReturn(location);
        when(location.getQueryParameters()).thenReturn(QueryParameters.of("mode", "due"));

        view.setParameter(event, "1");

        assertThat(started.get()).isNotNull();
        assertThat(started.get().getSessionStart()).isEqualTo(now);
        assertThat(started.get().getCards()).isEqualTo(dueCards);
    }

    @Test
    @DisplayName("Should measure answer time from question display to reveal in the view")
    void shouldMeasureAnswerTimeFromQuestionDisplayToRevealInView() throws Exception {
        final Instant start = Instant.parse("2026-01-12T10:00:00Z");
        final AtomicReference<Instant> currentInstant = new AtomicReference<>(start);
        final Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(invocation -> currentInstant.get());

        final Deck deck = new Deck(1L, 1L, "Deck 1", "");
        final DeckUseCase deckUseCase = mock(DeckUseCase.class);
        when(deckUseCase.getDeckById(1L)).thenReturn(Optional.of(deck));

        final CardUseCase cardUseCase = mock(CardUseCase.class);
        final StatsUseCase statsUseCase = mock(StatsUseCase.class);
        final PracticeSettingsService settingsService = mock(PracticeSettingsService.class);
        when(settingsService.getDefaultDirection()).thenReturn(PracticeDirection.FRONT_TO_BACK);
        final PracticeSessionService sessionService = new PracticeSessionService(
                deckUseCase, cardUseCase, statsUseCase, settingsService, clock, new Random(1));
        final PracticeSessionManager sessionManager = new PracticeSessionManager(clock);

        final List<Card> dueCards = List.of(new Card(1L, 1L, "Front 1", "Back 1", "Example 1"));
        final DueSessionService dueSessionService = mock(DueSessionService.class);
        when(dueSessionService.prepareDueCards(1L)).thenReturn(dueCards);

        final PracticeUIStateManager uiStateManager = mock(PracticeUIStateManager.class);
        final ApplicationContext applicationContext = mock(ApplicationContext.class);
        final PracticeView view =
                new PracticeView(sessionService, sessionManager, uiStateManager, dueSessionService, applicationContext);
        final Method init = PracticeView.class.getDeclaredMethod("init");
        init.setAccessible(true);
        init.invoke(view);

        final PracticeCard practiceCard = mock(PracticeCard.class);
        final Field practiceCardField = PracticeView.class.getDeclaredField("practiceCard");
        practiceCardField.setAccessible(true);
        practiceCardField.set(view, practiceCard);

        final BeforeEvent event = mock(BeforeEvent.class);
        final Location location = mock(Location.class);
        when(event.getLocation()).thenReturn(location);
        when(location.getQueryParameters()).thenReturn(QueryParameters.of("mode", "due"));

        view.setParameter(event, "1");

        currentInstant.set(start.plusSeconds(10));

        final Method showAnswer = PracticeView.class.getDeclaredMethod("showAnswer");
        showAnswer.setAccessible(true);
        showAnswer.invoke(view);

        final Method markLabeled = PracticeView.class.getDeclaredMethod("markLabeled", String.class);
        markLabeled.setAccessible(true);
        markLabeled.invoke(view, PracticeConstants.KNOW_LABEL);

        final ArgumentCaptor<SessionStatsDto> statsCaptor = ArgumentCaptor.forClass(SessionStatsDto.class);
        verify(statsUseCase).recordSession(statsCaptor.capture());
        final SessionStatsDto stats = statsCaptor.getValue();
        assertThat(stats.viewed()).isEqualTo(1);
        assertThat(stats.correct()).isEqualTo(1);
        assertThat(stats.hard()).isZero();
        assertThat(stats.sessionDurationMs()).isEqualTo(10_000L);
        assertThat(stats.totalAnswerDelayMs()).isEqualTo(10_000L);

        verify(practiceCard).displayCompletion("Deck 1", 1, 1, 0, 1L, 10L);
    }

    @Test
    @DisplayName("Should truncate whole session minutes using exact instants")
    void shouldTruncateWholeSessionMinutesUsingExactInstants() {
        final Instant start = Instant.parse("2026-01-12T10:00:00.900Z");
        final AtomicReference<Instant> currentInstant = new AtomicReference<>(start);
        final Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(invocation -> currentInstant.get());

        final PracticeSessionService sessionService = new PracticeSessionService(
                mock(DeckUseCase.class),
                mock(CardUseCase.class),
                mock(StatsUseCase.class),
                mock(PracticeSettingsService.class),
                clock,
                new Random(1));
        final PracticeSession session =
                PracticeSession.create(1L, List.of(new Card(1L, 1L, "Front 1", "Back 1", "Example 1")), start);

        currentInstant.set(Instant.parse("2026-01-12T10:02:00.100Z"));

        final PracticeSessionService.SessionCompletionMetrics metrics =
                sessionService.calculateCompletionMetrics(session);

        assertThat(metrics.sessionMinutes()).isEqualTo(1L);
    }
}
