package org.apolenkov.application.views.deck.pages;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.server.VaadinSession;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apolenkov.application.config.ui.UIConfig;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.FilterOption;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.components.grid.DeckCardList;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.MockedStatic;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

abstract class DeckViewFixture {

    static final long DECK_ID = 5L;
    static final long CARD_ID = 2L;
    private final UI browserTab = new UI();
    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final StatsUseCase statsUseCase = mock(StatsUseCase.class);
    private final Deck deck = new Deck(DECK_ID, 7L, "Birds", "Vocabulary");
    private final Card card = new Card(CARD_ID, DECK_ID, "Bird", "Ave");
    private final DeckView view = new DeckView(
            deckUseCase, cardUseCase, statsUseCase, new UIConfig(new UIConfig.Search(200), new UIConfig.Pagination(2)));
    private MockedStatic<NotificationHelper> notifications;

    @BeforeEach
    void setUp() {
        browserTab.getInternals().setSession(mock(VaadinSession.class));
        UI.setCurrent(browserTab);
        notifications = mockStatic(NotificationHelper.class);
        when(deckUseCase.getDeckById(DECK_ID)).thenReturn(Optional.of(deck));
        when(cardUseCase.countByDeckId(DECK_ID)).thenReturn(1L);
        when(cardUseCase.countCardsWithFilter(DECK_ID, null, FilterOption.UNKNOWN_ONLY))
                .thenReturn(1L);
        when(cardUseCase.getCardsWithFilter(DECK_ID, null, FilterOption.UNKNOWN_ONLY, PageRequest.of(0, 2)))
                .thenReturn(List.of(card));
        when(statsUseCase.getKnownCardIds(DECK_ID)).thenReturn(Set.of());
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        UI.setCurrent(null);
    }

    void open() {
        view.init();
        navigate();
        // Render the synthetic cards without requiring a live Vaadin session for asynchronous UI.access.
        final DeckCardList list =
                ComponentTree.findAll(view, DeckCardList.class).getFirst();
        ReflectionTestUtils.invokeMethod(list, "onAttach", mock(AttachEvent.class));
    }

    void navigate() {
        view.setParameter(null, String.valueOf(DECK_ID));
        view.afterNavigation(mock(AfterNavigationEvent.class));
    }

    UI getBrowserTab() {
        return browserTab;
    }

    DeckUseCase getDeckUseCase() {
        return deckUseCase;
    }

    CardUseCase getCardUseCase() {
        return cardUseCase;
    }

    StatsUseCase getStatsUseCase() {
        return statsUseCase;
    }

    Deck getDeck() {
        return deck;
    }

    Card getCard() {
        return card;
    }

    DeckView getView() {
        return view;
    }

    MockedStatic<NotificationHelper> getNotifications() {
        return notifications;
    }
}
