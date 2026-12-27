package org.apolenkov.application.views.deck.components.detail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.textfield.TextField;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.FilterOption;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.components.grid.DeckCardList;
import org.apolenkov.application.views.deck.components.grid.DeckToolbarFilter;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Deck cards and filter controls")
class DeckCardContainerTest {

    private static final long DECK_ID = 5L;
    private static final PageRequest FIRST_PAGE = PageRequest.of(0, 2);
    private final StatsUseCase stats = mock(StatsUseCase.class);
    private final CardUseCase cards = mock(CardUseCase.class);
    private final Card bird = new Card(1L, DECK_ID, "Bird", "Ave");
    private final Card cat = new Card(2L, DECK_ID, "Cat", "Gato");
    private final DeckCardContainer container = new DeckCardContainer(stats, cards, 200, 2);

    @BeforeEach
    void setUp() {
        when(stats.getKnownCardIds(DECK_ID)).thenReturn(Set.of(2L));
        matching(null, FilterOption.UNKNOWN_ONLY, List.of(bird));
    }

    @Test
    @DisplayName("Changing search and filter changes the actual cards; clearing restores the known set")
    void searchAndFilter() {
        open();
        assertThat(fronts()).containsExactly("Bird");
        matching("Cat", FilterOption.UNKNOWN_ONLY, List.of());
        matching("cat", FilterOption.KNOWN_ONLY, List.of(cat));
        matching(null, FilterOption.KNOWN_ONLY, List.of(cat));

        final TextField search =
                ComponentTree.findAll(container, TextField.class).getFirst();
        search.setValue("Cat");
        assertThat(fronts()).isEmpty();
        assertThat(ComponentTree.findAll(container, Span.class))
                .filteredOn(span ->
                        span.isVisible() && span.getText().equals(container.getTranslation("deck.pagination.no-items")))
                .hasSize(1);

        ComponentTree.findAll(container, DeckToolbarFilter.class)
                .getFirst()
                .getContent()
                .setValue(FilterOption.KNOWN_ONLY);
        assertThat(fronts()).containsExactly("Cat");
        search.clear();
        assertThat(fronts()).containsExactly("Cat");
    }

    @Test
    @DisplayName("Edit and delete card controls pass the selected card, and known is toggled")
    void cardActions() {
        open();
        final List<Card> edited = new ArrayList<>();
        final List<Card> deleted = new ArrayList<>();
        container.setEditCardCallback(edited::add);
        container.setDeleteCardCallback(deleted::add);

        ComponentTree.click(cardButton(DeckConstants.CARD_MENU_EDIT));
        ComponentTree.click(cardButton(DeckConstants.CARD_MENU_DELETE));
        ComponentTree.click(cardButton(DeckConstants.CARD_MENU_TOGGLE));

        assertThat(edited).containsExactly(bird);
        assertThat(deleted).containsExactly(bird);
        verify(stats).toggleCardKnown(DECK_ID, bird.getId());
    }

    @Test
    @DisplayName("Reset without a selected deck does nothing; selected deck gets one reset")
    void resetSelectedDeck() {
        container.resetProgress();
        verifyNoInteractions(stats);
        open();
        container.resetProgress();

        verify(stats).resetDeckProgress(DECK_ID);
    }

    private void open() {
        // Establish the server-side lifecycle without claiming an asynchronous UI push.
        final DeckCardList list =
                ComponentTree.findAll(container, DeckCardList.class).getFirst();
        container.setCurrentDeckId(DECK_ID);
        ReflectionTestUtils.invokeMethod(list, "onAttach", mock(AttachEvent.class));
    }

    private void matching(final String search, final FilterOption filter, final List<Card> result) {
        when(cards.countCardsWithFilter(DECK_ID, search, filter)).thenReturn((long) result.size());
        when(cards.getCardsWithFilter(DECK_ID, search, filter, FIRST_PAGE)).thenReturn(result);
    }

    private List<String> fronts() {
        return ComponentTree.findAll(container, Span.class).stream()
                .filter(span -> span.hasClassName("card-front"))
                .map(Span::getText)
                .toList();
    }

    private Button cardButton(final String key) {
        return ComponentTree.findAll(container, Button.class).stream()
                .filter(candidate -> container
                        .getTranslation(key)
                        .equals(candidate.getElement().getProperty(DeckConstants.TITLE_PROPERTY)))
                .findFirst()
                .orElseThrow();
    }
}
