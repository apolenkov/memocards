package org.apolenkov.application.views.deck.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.AfterNavigationEvent;
import java.util.List;
import org.apolenkov.application.config.ui.UIConfig;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.business.DeckCardViewModel;
import org.apolenkov.application.views.deck.business.DeckListPresenter;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DecksView deck list")
class DecksViewTest {

    private final DeckListPresenter presenter = mock(DeckListPresenter.class);
    private final DecksView view = new DecksView(
            presenter,
            mock(DeckUseCase.class),
            mock(UserUseCase.class),
            new UIConfig(new UIConfig.Search(300), new UIConfig.Pagination(20)));

    @BeforeEach
    void setUp() {
        view.init();
    }

    @Test
    @DisplayName("Navigation loads the decks of the user as cards")
    void navigationLoadsDecks() {
        when(presenter.listDecksForCurrentUser(""))
                .thenReturn(List.of(new DeckCardViewModel(1L, "Verbs", null, 4, 1, 25)));

        view.afterNavigation(mock(AfterNavigationEvent.class));

        assertThat(ComponentTree.findAll(view, H3.class))
                .extracting(H3::getText)
                .containsExactly("Verbs (4)");
    }

    @Test
    @DisplayName("A user without decks sees a message instead of cards")
    void emptyListShowsMessage() {
        when(presenter.listDecksForCurrentUser("")).thenReturn(List.of());

        view.afterNavigation(mock(AfterNavigationEvent.class));

        assertThat(ComponentTree.findAll(view, Span.class))
                .anyMatch(span -> span.hasClassName(DeckConstants.DECKS_EMPTY_MESSAGE_CLASS));
        assertThat(ComponentTree.findAll(view, H3.class)).isEmpty();
    }

    @Test
    @DisplayName("Typing in the toolbar re-queries the decks with the search text")
    void searchRequeries() {
        when(presenter.listDecksForCurrentUser(any())).thenReturn(List.of());
        view.afterNavigation(mock(AfterNavigationEvent.class));

        ComponentTree.findAll(view, TextField.class).getFirst().setValue("verbs");

        verify(presenter).listDecksForCurrentUser("verbs");
    }

    @Test
    @DisplayName("A second navigation does not duplicate the search listener")
    void searchListenerIsRegisteredOnce() {
        when(presenter.listDecksForCurrentUser(any())).thenReturn(List.of());
        view.afterNavigation(mock(AfterNavigationEvent.class));
        view.afterNavigation(mock(AfterNavigationEvent.class));

        ComponentTree.findAll(view, TextField.class).getFirst().setValue("verbs");

        verify(presenter, times(1)).listDecksForCurrentUser("verbs");
    }

    @Test
    @DisplayName("A failing load surfaces the error instead of an empty page")
    void loadFailureIsNotSwallowed() {
        when(presenter.listDecksForCurrentUser("")).thenThrow(new IllegalStateException("database is down"));

        assertThatThrownBy(() -> view.afterNavigation(mock(AfterNavigationEvent.class)))
                .isInstanceOf(IllegalStateException.class);
    }
}
