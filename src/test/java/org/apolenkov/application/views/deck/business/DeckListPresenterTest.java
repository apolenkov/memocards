package org.apolenkov.application.views.deck.business;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.apolenkov.application.views.deck.cache.UserDecksCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DeckListPresenter")
class DeckListPresenterTest {

    private static final long USER_ID = 7L;

    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final StatsUseCase statsUseCase = mock(StatsUseCase.class);
    private final UserDecksCache cache = mock(UserDecksCache.class);
    private DeckListPresenter presenter;

    @BeforeEach
    void setUp() {
        final UserUseCase userUseCase = mock(UserUseCase.class);
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "user@example.com", "User"));
        presenter = new DeckListPresenter(deckUseCase, cardUseCase, statsUseCase, userUseCase, cache);
    }

    @Test
    @DisplayName("Decks are sorted by title and show progress; an empty deck is at zero percent")
    void listsSortedDecksWithProgress() {
        when(cache.getDecks(eq(USER_ID), any())).thenAnswer(invocation -> {
            final Supplier<List<Deck>> loader = invocation.getArgument(1);
            return loader.get();
        });
        when(deckUseCase.getDecksByUserId(USER_ID))
                .thenReturn(List.of(new Deck(1L, USER_ID, "verbs", null), new Deck(2L, USER_ID, "Nouns", null)));
        when(cardUseCase.countByDeckIds(List.of(2L, 1L))).thenReturn(Map.of(1L, 3L));
        when(statsUseCase.getKnownCardIdsBatch(List.of(2L, 1L))).thenReturn(Map.of(1L, Set.of(10L, 11L)));

        final List<DeckCardViewModel> models = presenter.listDecksForCurrentUser("  ");

        assertThat(models)
                .extracting(
                        DeckCardViewModel::title,
                        DeckCardViewModel::deckSize,
                        DeckCardViewModel::knownCount,
                        DeckCardViewModel::progressPercent)
                .containsExactly(tuple("Nouns", 0, 0, 0), tuple("verbs", 3, 2, 67));
    }

    @Test
    @DisplayName("A search goes to the database with the trimmed query, not to the cache")
    void searchSkipsTheCache() {
        when(deckUseCase.searchDecksByUserId(USER_ID, "verb")).thenReturn(List.of());

        assertThat(presenter.listDecksForCurrentUser(" verb ")).isEmpty();

        verify(deckUseCase).searchDecksByUserId(USER_ID, "verb");
        verify(cache, never()).getDecks(eq(USER_ID), any());
    }
}
