package org.apolenkov.application.views.stats.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.AfterNavigationEvent;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.apolenkov.application.domain.port.StatsRepository.DeckAggregate;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.cache.UserDecksCache;
import org.apolenkov.application.views.stats.constants.StatsConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("StatsView totals")
class StatsViewTest {

    private static final long USER_ID = 7L;

    @Test
    @DisplayName("Totals of today and of all time are summed over the decks")
    void sumsDecks() {
        final StatsView view = show(
                List.of(new Deck(1L, USER_ID, "Verbs", null), new Deck(2L, USER_ID, "Nouns", null)),
                Map.of(
                        1L, new DeckAggregate(10, 20, 30, 40, 1, 2, 3, 4),
                        2L, new DeckAggregate(100, 200, 300, 400, 5, 6, 7, 8)));

        // Today first, then all time: sessions, viewed, correct, hard
        assertThat(cardValues(view)).containsExactly("6", "8", "10", "12", "110", "220", "330", "440");
        assertThat(ComponentTree.findAll(view, H3.class))
                .extracting(H3::getText)
                .containsExactly("Verbs", "Nouns");
    }

    @Test
    @DisplayName("A user without decks sees zeros and a message instead of the list")
    void showsEmptyState() {
        final StatsView view = show(List.of(), Map.of());

        assertThat(cardValues(view)).hasSize(8).containsOnly("0");
        assertThat(ComponentTree.findAll(view, Span.class)).anyMatch(span -> span.hasClassName("stats-no-decks"));
        assertThat(ComponentTree.findAll(view, H3.class)).isEmpty();
    }

    private static StatsView show(final List<Deck> decks, final Map<Long, DeckAggregate> aggregates) {
        final DeckUseCase deckUseCase = mock(DeckUseCase.class);
        final UserUseCase userUseCase = mock(UserUseCase.class);
        final StatsUseCase statsUseCase = mock(StatsUseCase.class);
        final UserDecksCache cache = mock(UserDecksCache.class);
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "user@example.com", "User"));
        when(deckUseCase.getDecksByUserId(USER_ID)).thenReturn(decks);
        when(cache.getDecks(eq(USER_ID), any())).thenAnswer(invocation -> {
            final Supplier<List<Deck>> loader = invocation.getArgument(1);
            return loader.get();
        });
        when(statsUseCase.getDeckAggregates(decks.stream().map(Deck::getId).toList()))
                .thenReturn(aggregates);

        final StatsView view = new StatsView(deckUseCase, userUseCase, statsUseCase, cache);
        ReflectionTestUtils.invokeMethod(view, "initializeUI");
        view.afterNavigation(mock(AfterNavigationEvent.class));
        return view;
    }

    private static List<String> cardValues(final StatsView view) {
        return ComponentTree.findAll(view, Div.class).stream()
                .filter(div -> div.hasClassName(StatsConstants.STATS_CARD_VALUE_CLASS))
                .map(Div::getText)
                .toList();
    }
}
