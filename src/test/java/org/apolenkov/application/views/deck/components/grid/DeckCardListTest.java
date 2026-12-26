package org.apolenkov.application.views.deck.components.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.FilterOption;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.Pageable;

@DisplayName("DeckCardList pages and messages")
class DeckCardListTest {

    private static final long DECK_ID = 5L;
    private static final int PAGE_SIZE = 2;

    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final StatsUseCase statsUseCase = mock(StatsUseCase.class);

    private TestUi screen;
    private DeckCardList list;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        list = new DeckCardList(statsUseCase, cardUseCase, PAGE_SIZE);
        when(statsUseCase.getKnownCardIds(DECK_ID)).thenReturn(Set.of());
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("Next and previous walk through the pages and stop at both ends")
    void walksThroughPages() {
        open(3);
        assertThat(shownCards()).containsExactly("Front 1", "Front 2");
        assertThat(button("deck.pagination.previous").isEnabled()).isFalse();

        screen.click(list, "deck.pagination.next");
        assertThat(shownCards()).containsExactly("Front 3");
        assertThat(button("deck.pagination.next").isEnabled()).isFalse();

        screen.click(list, "deck.pagination.next");
        assertThat(shownCards()).containsExactly("Front 3");

        screen.click(list, "deck.pagination.previous");
        assertThat(shownCards()).containsExactly("Front 1", "Front 2");
    }

    @Test
    @DisplayName("One page of cards needs no page buttons and no message")
    void hidesPaginationForOnePage() {
        open(PAGE_SIZE);

        assertThat(shownCards()).hasSize(PAGE_SIZE);
        assertThat(ComponentTree.findAll(list, DeckPaginationBar.class)).noneMatch(DeckPaginationBar::isVisible);
        assertThat(messages()).isEmpty();
    }

    @Test
    @DisplayName("When the last card of the last page is gone, the list shows the page before it")
    void fallsBackToLastPage() {
        open(3);
        screen.click(list, "deck.pagination.next");

        stubCards(2);
        list.refreshStatusForCards();

        assertThat(shownCards()).containsExactly("Front 1", "Front 2");
    }

    @Test
    @DisplayName("A new card brings the reader back to the first page")
    void newCardOpensFirstPage() {
        open(3);
        screen.click(list, "deck.pagination.next");

        stubCards(4);
        list.refreshDataAndResetPage();

        assertThat(shownCards()).containsExactly("Front 1", "Front 2");
    }

    @Test
    @DisplayName("Known cards are marked")
    void marksKnownCards() {
        when(statsUseCase.getKnownCardIds(DECK_ID)).thenReturn(Set.of(2L));
        open(2);

        assertThat(cardPanels())
                .extracting(card -> card.hasClassName("card-card--known"))
                .containsExactly(false, true);
    }

    @ParameterizedTest(name = "filter {0}, search \"{1}\", {2} cards in the deck")
    @CsvSource({
        "UNKNOWN_ONLY, '',   0, deck.pagination.no-items.all",
        "UNKNOWN_ONLY, '',   3, deck.pagination.no-items.unknown",
        "KNOWN_ONLY,   '',   3, deck.pagination.no-items.known",
        "ALL,          '',   3, deck.pagination.no-items",
        "UNKNOWN_ONLY, verb, 3, deck.pagination.no-items"
    })
    @DisplayName("An empty list says why it is empty")
    void explainsEmptyList(
            final FilterOption filter, final String search, final long cardsInDeck, final String messageKey) {
        when(cardUseCase.countByDeckId(DECK_ID)).thenReturn(cardsInDeck);
        open(0);

        list.updateFilter(search, filter);

        assertThat(shownCards()).isEmpty();
        assertThat(messages()).containsExactly(screen.text(messageKey));
    }

    private void open(final int cardCount) {
        stubCards(cardCount);
        list.setCurrentDeckId(DECK_ID);
        screen.show(list);
    }

    // Answers the queries of the list from the given number of cards, page by page
    private void stubCards(final int cardCount) {
        final List<Card> cards = IntStream.rangeClosed(1, cardCount)
                .mapToObj(id -> new Card((long) id, DECK_ID, "Front " + id, "Back " + id))
                .toList();
        when(cardUseCase.countCardsWithFilter(eq(DECK_ID), any(), any())).thenReturn((long) cardCount);
        when(cardUseCase.getCardsWithFilter(eq(DECK_ID), any(), any(), any())).thenAnswer(invocation -> {
            final Pageable page = invocation.getArgument(3);
            return cards.stream()
                    .skip(page.getOffset())
                    .limit(page.getPageSize())
                    .toList();
        });
    }

    private List<String> shownCards() {
        return ComponentTree.findAll(list, Span.class).stream()
                .filter(span -> span.hasClassName("card-front"))
                .map(Span::getText)
                .toList();
    }

    private List<Div> cardPanels() {
        return ComponentTree.findAll(list, Div.class).stream()
                .filter(div -> div.hasClassName("card-card"))
                .toList();
    }

    private List<String> messages() {
        return ComponentTree.findAll(list, Span.class).stream()
                .filter(span -> span.hasClassName("deck-pagination-info") && span.isVisible())
                .map(Span::getText)
                .toList();
    }

    private Button button(final String key) {
        return ComponentTree.findAll(list, Button.class).stream()
                .filter(button -> screen.text(key).equals(button.getText()))
                .findFirst()
                .orElseThrow();
    }
}
