package org.apolenkov.application.views.practice.pages;

import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.Location;
import java.time.Instant;
import java.util.List;
import org.apolenkov.application.domain.event.ProgressChangedEvent;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.service.practice.DueSessionService;
import org.apolenkov.application.service.practice.PracticeSession;
import org.apolenkov.application.service.practice.PracticeSessionManager;
import org.apolenkov.application.service.practice.PracticeSessionService;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.practice.components.PracticeUIStateManager;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.context.event.SimpleApplicationEventMulticaster;
import org.springframework.test.util.ReflectionTestUtils;

/** Opens the practice screen of one deck as its route does, with a schedule and progress events, no database. */
final class PracticeViewFixture {

    private final TestUi screen;
    private final Deck deck;
    private final DueSessionService dueService = mock(DueSessionService.class);
    private final ApplicationEventMulticaster events = new SimpleApplicationEventMulticaster();
    private PracticeSessionService sessionService;

    PracticeViewFixture(final TestUi openScreen, final Deck practisedDeck) {
        this.screen = openScreen;
        this.deck = practisedDeck;
    }

    PracticeView open(final List<Card> notKnownCards, final String address) {
        final List<Card> dueCards = dueService.prepareDueCards(deck.getId());
        sessionService = PracticeSessionServiceStub.over(deck, notKnownCards);
        doAnswer(invocation -> PracticeSession.create(deck.getId(), dueCards, Instant.now()))
                .when(sessionService)
                .startSessionWithCards(deck.getId(), dueCards, dueCards.size(), false);
        final ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(ApplicationEventMulticaster.class)).thenReturn(events);
        final PracticeView view = new PracticeView(
                sessionService, new PracticeSessionManager(), new PracticeUIStateManager(), dueService, context);
        ReflectionTestUtils.invokeMethod(view, "init");
        screen.show(view);
        view.setParameter(enter(address), String.valueOf(deck.getId()));
        return view;
    }

    void schedule(final List<Card> dueCards) {
        when(dueService.prepareDueCards(deck.getId())).thenReturn(dueCards);
    }

    void publishAllKnown() {
        when(sessionService.getNotKnownCards(deck.getId())).thenReturn(List.of());
        events.multicastEvent(new ProgressChangedEvent(this, deck.getId()));
    }

    PracticeSessionService service() {
        return sessionService;
    }

    static BeforeEvent enter(final String address) {
        final BeforeEvent event = mock(BeforeEvent.class);
        when(event.getLocation()).thenReturn(new Location(address));
        return event;
    }
}
