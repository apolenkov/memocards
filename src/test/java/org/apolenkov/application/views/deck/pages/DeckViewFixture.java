package org.apolenkov.application.views.deck.pages;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.apolenkov.application.config.ui.UIConfig;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.testsupport.TestUi;

/**
 * An open deck screen: one deck of the current user with one unknown card, no database.
 *
 * @param decks deck service of the screen
 * @param cards card service of the screen
 * @param stats statistics service of the screen
 * @param view the screen itself
 */
record DeckViewFixture(DeckUseCase decks, CardUseCase cards, StatsUseCase stats, DeckView view) {

    static final long DECK_ID = 5L;
    static final String DECK_TITLE = "Verbs";
    static final Card CARD = new Card(11L, DECK_ID, "Front", "Back", "Example");

    static DeckViewFixture open(final TestUi screen) {
        final DeckUseCase decks = mock(DeckUseCase.class);
        when(decks.getDeckById(DECK_ID)).thenReturn(Optional.of(new Deck(DECK_ID, 7L, DECK_TITLE, "Irregular")));
        final CardUseCase cards = mock(CardUseCase.class);
        when(cards.countByDeckId(DECK_ID)).thenReturn(1L);
        when(cards.countCardsWithFilter(anyLong(), any(), any())).thenReturn(1L);
        when(cards.getCardsWithFilter(anyLong(), any(), any(), any())).thenReturn(List.of(CARD));
        final StatsUseCase stats = mock(StatsUseCase.class);
        when(stats.getKnownCardIds(DECK_ID)).thenReturn(Set.of());

        final DeckView view =
                new DeckView(decks, cards, stats, new UIConfig(new UIConfig.Search(0), new UIConfig.Pagination(10)));
        view.init();
        screen.show(view);
        view.setParameter(null, String.valueOf(DECK_ID));
        view.afterNavigation(null);
        return new DeckViewFixture(decks, cards, stats, view);
    }
}
