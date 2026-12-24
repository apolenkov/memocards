package org.apolenkov.application.views.deck.components.dialogs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Deck deletion dialogs")
class DeckDeleteDialogTest {

    private static final long DECK_ID = 5L;

    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final Deck deck = new Deck(DECK_ID, 7L, "Verbs", null);
    private final AtomicBoolean deleted = new AtomicBoolean();
    private MockedStatic<NotificationHelper> notifications;
    private MockedStatic<NavigationHelper> navigation;

    @BeforeEach
    void setUp() {
        notifications = mockStatic(NotificationHelper.class);
        navigation = mockStatic(NavigationHelper.class);
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        navigation.close();
    }

    @Test
    @DisplayName("An empty deck gets the simple confirmation")
    void emptyDeckGetsSimpleDialog() {
        when(cardUseCase.countByDeckId(DECK_ID)).thenReturn(0L);

        try (MockedConstruction<DeckSimpleDeleteDialog> simple = mockConstruction(DeckSimpleDeleteDialog.class);
                MockedConstruction<DeckComplexDeleteDialog> complex = mockConstruction(DeckComplexDeleteDialog.class)) {
            new DeckDeleteDialog(deckUseCase, cardUseCase, deck, ignored -> {}).show();

            assertThat(simple.constructed()).hasSize(1);
            assertThat(complex.constructed()).isEmpty();
            verify(simple.constructed().getFirst()).show();
        }
    }

    @Test
    @DisplayName("A deck with cards asks to type its name")
    void deckWithCardsGetsComplexDialog() {
        when(cardUseCase.countByDeckId(DECK_ID)).thenReturn(3L);

        try (MockedConstruction<DeckSimpleDeleteDialog> simple = mockConstruction(DeckSimpleDeleteDialog.class);
                MockedConstruction<DeckComplexDeleteDialog> complex = mockConstruction(DeckComplexDeleteDialog.class)) {
            new DeckDeleteDialog(deckUseCase, cardUseCase, deck, ignored -> {}).show();

            assertThat(simple.constructed()).isEmpty();
            assertThat(complex.constructed()).hasSize(1);
            verify(complex.constructed().getFirst()).show();
        }
    }

    @Test
    @DisplayName("Without a deck nothing is read")
    void missingDeckDoesNothing() {
        new DeckDeleteDialog(deckUseCase, cardUseCase, null, ignored -> {}).show();

        verifyNoInteractions(deckUseCase, cardUseCase);
    }

    @Test
    @DisplayName("Deletion is enabled only by the exact deck name")
    void complexDialogRequiresExactName() {
        final DeckComplexDeleteDialog dialog =
                new DeckComplexDeleteDialog(deckUseCase, cardUseCase, deck, ignored -> deleted.set(true));
        final VerticalLayout layout = ReflectionTestUtils.invokeMethod(dialog, "createDialogLayout");
        final TextField input = ComponentTree.findAll(layout, TextField.class).getFirst();
        final Button confirm = ComponentTree.findAll(layout, Button.class).getFirst();

        assertThat(confirm.isEnabled()).isFalse();
        input.setValue("verbs");
        assertThat(confirm.isEnabled()).isFalse();
        input.setValue("Verbs");
        assertThat(confirm.isEnabled()).isTrue();
        verify(deckUseCase, never()).deleteDeck(DECK_ID);

        ComponentTree.click(confirm);

        verify(deckUseCase).deleteDeck(DECK_ID);
        assertThat(deleted).isTrue();
    }

    @Test
    @DisplayName("The simple confirmation deletes the deck, cancel does not")
    void simpleDialogDeletesOnConfirmOnly() {
        final List<Button> buttons = simpleDialogButtons();

        ComponentTree.click(buttons.get(1));
        verify(deckUseCase, never()).deleteDeck(DECK_ID);

        ComponentTree.click(buttons.get(0));
        verify(deckUseCase).deleteDeck(DECK_ID);
        assertThat(deleted).isTrue();
    }

    @Test
    @DisplayName("A refused deletion shows the error and reports no success")
    void refusedDeletionShowsError() {
        doThrow(new IllegalStateException("Access denied")).when(deckUseCase).deleteDeck(DECK_ID);

        ComponentTree.click(simpleDialogButtons().getFirst());

        notifications.verify(() -> NotificationHelper.showErrorLong(anyString()));
        assertThat(deleted).isFalse();
    }

    private List<Button> simpleDialogButtons() {
        final DeckSimpleDeleteDialog dialog =
                new DeckSimpleDeleteDialog(deckUseCase, deck, ignored -> deleted.set(true));
        final VerticalLayout layout = ReflectionTestUtils.invokeMethod(dialog, "createDialogLayout");
        return ComponentTree.findAll(layout, Button.class);
    }
}
