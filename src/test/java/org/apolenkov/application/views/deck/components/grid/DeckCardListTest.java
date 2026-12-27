package org.apolenkov.application.views.deck.components.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import java.util.List;
import java.util.Set;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.FilterOption;
import org.apolenkov.application.testsupport.ComponentTree;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

@DisplayName("Card list pagination and search")
class DeckCardListTest {

    private static final long DECK_ID = 5L;
    private static final int PAGE_SIZE = 2;
    private final CardUseCase cards = mock(CardUseCase.class);
    private final StatsUseCase stats = mock(StatsUseCase.class);
    private final DeckCardList list = new DeckCardList(stats, cards, PAGE_SIZE);

    @BeforeEach
    void setUp() {
        when(stats.getKnownCardIds(DECK_ID)).thenReturn(Set.of());
        when(cards.countCardsWithFilter(DECK_ID, null, FilterOption.UNKNOWN_ONLY))
                .thenReturn(3L);
        when(cards.getCardsWithFilter(DECK_ID, null, FilterOption.UNKNOWN_ONLY, PageRequest.of(0, PAGE_SIZE)))
                .thenReturn(List.of(card(1L, "Dog"), card(2L, "Cat")));
        when(cards.getCardsWithFilter(DECK_ID, null, FilterOption.UNKNOWN_ONLY, PageRequest.of(1, PAGE_SIZE)))
                .thenReturn(List.of(card(3L, "Bird")));
        list.setCurrentDeckId(DECK_ID);
        list.onAttach(mock(AttachEvent.class));
    }

    @Test
    @DisplayName("Both pagination controls navigate to the same page and disable the unavailable direction")
    void nextAndPreviousPage() {
        assertThat(fronts()).containsExactly("Dog", "Cat");
        assertThat(previous().isEnabled()).isFalse();
        assertThat(next().isEnabled()).isTrue();

        ComponentTree.click(next());

        assertThat(fronts()).containsExactly("Bird");
        assertThat(previous().isEnabled()).isTrue();
        assertThat(next().isEnabled()).isFalse();
        final DeckPaginationBar bottom =
                ComponentTree.findAll(list, DeckPaginationBar.class).getLast();
        ComponentTree.click(ComponentTree.findAll(bottom, Button.class).getFirst());
        assertThat(fronts()).containsExactly("Dog", "Cat");
    }

    @Test
    @DisplayName("Searching from page two returns to page one; no matching cards show one explanation")
    void searchResetsPageAndShowsNoResults() {
        ComponentTree.click(next());
        when(cards.countCardsWithFilter(DECK_ID, "Cat", FilterOption.ALL)).thenReturn(1L);
        when(cards.getCardsWithFilter(DECK_ID, "Cat", FilterOption.ALL, PageRequest.of(0, PAGE_SIZE)))
                .thenReturn(List.of(card(2L, "Cat")));

        list.updateFilter("Cat", FilterOption.ALL);

        assertThat(fronts()).containsExactly("Cat");
        assertThat(ComponentTree.findAll(list, DeckPaginationBar.class))
                .allSatisfy(bar -> assertThat(bar.isVisible()).isFalse());
        when(cards.countCardsWithFilter(DECK_ID, "Zebra", FilterOption.ALL)).thenReturn(0L);
        when(cards.getCardsWithFilter(DECK_ID, "Zebra", FilterOption.ALL, PageRequest.of(0, PAGE_SIZE)))
                .thenReturn(List.of());

        list.updateFilter("Zebra", FilterOption.ALL);

        assertThat(fronts()).isEmpty();
        assertThat(ComponentTree.findAll(list, Span.class))
                .filteredOn(span ->
                        span.isVisible() && span.getText().equals(list.getTranslation("deck.pagination.no-items")))
                .hasSize(1);
    }

    private List<String> fronts() {
        return ComponentTree.findAll(list, Span.class).stream()
                .filter(span -> span.hasClassName("card-front"))
                .map(Span::getText)
                .toList();
    }

    private Button previous() {
        return ComponentTree.findAll(
                        ComponentTree.findAll(list, DeckPaginationBar.class).getFirst(), Button.class)
                .getFirst();
    }

    private Button next() {
        return ComponentTree.findAll(
                        ComponentTree.findAll(list, DeckPaginationBar.class).getFirst(), Button.class)
                .getLast();
    }

    private static Card card(final long cardId, final String front) {
        return new Card(cardId, DECK_ID, front, "Answer", null);
    }
}
