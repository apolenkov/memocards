package org.apolenkov.application.service.practice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.QueryParameters;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.PracticeDirection;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.views.practice.components.PracticeCard;
import org.apolenkov.application.views.practice.components.PracticeUIStateManager;
import org.apolenkov.application.views.practice.pages.PracticeView;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

final class PracticeDueViewFixture {
    private static final long DECK_ID = 1L;

    private final AtomicReference<Instant> currentInstant;
    private final Clock clock;
    private final StatsUseCase statsUseCase;
    private final PracticeSessionManager sessionManager;
    private final PracticeView view;
    private final PracticeCard practiceCard;
    private final List<Card> dueCards;
    private PracticeSession startedSession;

    PracticeDueViewFixture(final Instant start) {
        currentInstant = new AtomicReference<>(start);
        clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(invocation -> currentInstant.get());

        final Deck deck = new Deck(DECK_ID, 1L, "Deck 1", "");
        final DeckUseCase deckUseCase = mock(DeckUseCase.class);
        when(deckUseCase.getDeckById(DECK_ID)).thenReturn(Optional.of(deck));

        statsUseCase = mock(StatsUseCase.class);
        final PracticeSettingsService settingsService = mock(PracticeSettingsService.class);
        when(settingsService.getDefaultDirection()).thenReturn(PracticeDirection.FRONT_TO_BACK);
        final PracticeSessionService sessionService = new PracticeSessionService(
                deckUseCase, mock(CardUseCase.class), statsUseCase, settingsService, clock, new java.util.Random(1));

        sessionManager = spy(new PracticeSessionManager(clock));
        doAnswer(invocation -> {
                    startedSession = invocation.getArgument(0);
                    return invocation.callRealMethod();
                })
                .when(sessionManager)
                .isComplete(any(PracticeSession.class));

        dueCards = List.of(
                new Card(3L, 1L, "Front 3", "Back 3", "Example 3"),
                new Card(1L, 1L, "Front 1", "Back 1", "Example 1"),
                new Card(2L, 1L, "Front 2", "Back 2", "Example 2"));
        final DueSessionService dueSessionService = mock(DueSessionService.class);
        when(dueSessionService.prepareDueCards(DECK_ID)).thenReturn(dueCards);

        view = new PracticeView(
                sessionService,
                sessionManager,
                mock(PracticeUIStateManager.class),
                dueSessionService,
                mock(ApplicationContext.class));
        ReflectionTestUtils.invokeMethod(view, "init");
        practiceCard = mock(PracticeCard.class);
        ReflectionTestUtils.setField(view, "practiceCard", practiceCard);
    }

    PracticeView view() {
        return view;
    }

    StatsUseCase statsUseCase() {
        return statsUseCase;
    }

    PracticeCard practiceCard() {
        return practiceCard;
    }

    List<Card> dueCards() {
        return dueCards;
    }

    PracticeSession startedSession() {
        return startedSession;
    }

    void openDueRoute() {
        final BeforeEvent event = mock(BeforeEvent.class);
        final Location location = mock(Location.class);
        when(event.getLocation()).thenReturn(location);
        when(location.getQueryParameters()).thenReturn(QueryParameters.of("mode", "due"));

        view.setParameter(event, "1");
    }

    void advanceSeconds(final long seconds) {
        currentInstant.set(currentInstant.get().plusSeconds(seconds));
    }
}
