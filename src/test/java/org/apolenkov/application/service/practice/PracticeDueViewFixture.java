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
    private final StatsUseCase statsUseCase;
    private final PracticeView view;
    private final PracticeCard practiceCard;
    private PracticeSession startedSession;

    PracticeDueViewFixture(final Instant start, final List<Card> dueCards) {
        currentInstant = new AtomicReference<>(start);
        final Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(invocation -> currentInstant.get());

        final Deck deck = new Deck(DECK_ID, 1L, "Deck 1", "");
        final DeckUseCase deckUseCase = mock(DeckUseCase.class);
        when(deckUseCase.getDeckById(DECK_ID)).thenReturn(Optional.of(deck));

        statsUseCase = mock(StatsUseCase.class);
        final PracticeSettingsService settingsService = mock(PracticeSettingsService.class);
        when(settingsService.getDefaultDirection()).thenReturn(PracticeDirection.FRONT_TO_BACK);
        final PracticeSessionService sessionService = new PracticeSessionService(
                deckUseCase, mock(CardUseCase.class), statsUseCase, settingsService, clock, new java.util.Random(1));

        final PracticeSessionManager sessionManager = spy(new PracticeSessionManager(clock));
        doAnswer(invocation -> {
                    startedSession = invocation.getArgument(0);
                    return invocation.callRealMethod();
                })
                .when(sessionManager)
                .isComplete(any(PracticeSession.class));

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

    PracticeView getView() {
        return view;
    }

    StatsUseCase getStatsUseCase() {
        return statsUseCase;
    }

    PracticeCard getPracticeCard() {
        return practiceCard;
    }

    PracticeSession getStartedSession() {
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
