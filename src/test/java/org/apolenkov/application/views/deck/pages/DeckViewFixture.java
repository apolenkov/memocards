package org.apolenkov.application.views.deck.pages;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.apolenkov.application.config.ui.UIConfig;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.FilterOption;
import org.apolenkov.application.testsupport.ViewTranslations;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.MockedStatic;
import org.springframework.data.domain.PageRequest;

abstract class DeckViewFixture {

    static final long DECK_ID = 5L;
    static final long CARD_ID = 2L;
    private final UI browserTab = new UI() {
        @Override
        public Future<Void> access(final Command command) {
            // Run list refreshes synchronously without a servlet or a push connection.
            command.execute();
            return CompletableFuture.completedFuture(null);
        }
    };
    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final StatsUseCase statsUseCase = mock(StatsUseCase.class);
    private final Deck deck = new Deck(DECK_ID, 7L, "Birds", "Vocabulary");
    private final Card card = new Card(CARD_ID, DECK_ID, "Bird", "Ave");
    private final DeckView view = new DeckView(
            deckUseCase, cardUseCase, statsUseCase, new UIConfig(new UIConfig.Search(200), new UIConfig.Pagination(2)));
    private MockedStatic<NotificationHelper> notifications;

    private ViewTranslations translations;

    @BeforeEach
    void setUp() {
        translations = new ViewTranslations();
        final VaadinSession session = mock(VaadinSession.class);
        final VaadinService service = mock(VaadinService.class);
        when(session.getService()).thenReturn(service);
        final DeploymentConfiguration configuration = mock(DeploymentConfiguration.class);
        when(session.getConfiguration()).thenReturn(configuration);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        browserTab.getInternals().setSession(session);
        UI.setCurrent(browserTab);
        notifications = mockStatic(NotificationHelper.class);
        when(deckUseCase.getDeckById(DECK_ID)).thenReturn(Optional.of(deck));
        showCards(List.of(card));
        when(statsUseCase.getKnownCardIds(DECK_ID)).thenReturn(Set.of());
    }

    void showCards(final List<Card> cards) {
        final long count = cards.size();
        when(cardUseCase.countByDeckId(DECK_ID)).thenReturn(count);
        when(cardUseCase.countCardsWithFilter(DECK_ID, null, FilterOption.UNKNOWN_ONLY))
                .thenReturn(count);
        when(cardUseCase.getCardsWithFilter(DECK_ID, null, FilterOption.UNKNOWN_ONLY, PageRequest.of(0, 2)))
                .thenReturn(cards);
    }

    @AfterEach
    void tearDown() {
        translations.close();
        notifications.close();
        UI.setCurrent(null);
    }

    void open() {
        view.init();
        navigate();
        browserTab.add(view);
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
