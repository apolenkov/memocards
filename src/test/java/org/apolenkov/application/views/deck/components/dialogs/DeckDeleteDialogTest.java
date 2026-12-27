package org.apolenkov.application.views.deck.components.dialogs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.TextField;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

@DisplayName("Deck deletion dialogs")
class DeckDeleteDialogTest {

    private static final long DECK_ID = 5L;

    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final Deck deck = new Deck(DECK_ID, 7L, "Verbs", null);
    private final AtomicBoolean deleted = new AtomicBoolean();
    private TestUi screen;
    private MockedStatic<NotificationHelper> notifications;
    private MockedStatic<NavigationHelper> navigation;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        notifications = mockStatic(NotificationHelper.class);
        navigation = mockStatic(NavigationHelper.class);
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        navigation.close();
        screen.close();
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
        dialog.show();
        final TextField input = ComponentTree.findAll(dialog, TextField.class).getFirst();
        final Button confirm = ComponentTree.findAll(dialog, Button.class).getFirst();

        assertThat(confirm.isEnabled()).isFalse();
        input.setValue("verbs");
        assertThat(confirm.isEnabled()).isFalse();
        input.setValue("Verbs");
        assertThat(confirm.isEnabled()).isTrue();
        verify(deckUseCase, never()).deleteDeck(DECK_ID);

        ComponentTree.click(confirm);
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

        final Button confirm = simpleDialogButtons().getFirst();
        ComponentTree.click(confirm);
        ComponentTree.click(confirm);
        verify(deckUseCase).deleteDeck(DECK_ID);
        assertThat(deleted).isTrue();
    }

    @Test
    @DisplayName("A refused deletion shows the error and reports no success")
    void refusedDeletionShowsError() {
        doThrow(new IllegalStateException("Access denied")).when(deckUseCase).deleteDeck(DECK_ID);

        final Button confirm = simpleDialogButtons().getFirst();
        ComponentTree.click(confirm);

        notifications.verify(() -> NotificationHelper.showErrorLong(confirm.getTranslation("common.deleteFailed")));
        assertThat(deleted).isFalse();
    }

    @Test
    @DisplayName("Both deck confirmations distinguish navigation failure from deletion failure")
    void deletedBeforeNavigation() {
        navigation.when(NavigationHelper::navigateToDecks).thenThrow(new IllegalStateException());
        ComponentTree.click(simpleDialogButtons().getFirst());
        final DeckComplexDeleteDialog dialog =
                new DeckComplexDeleteDialog(deckUseCase, cardUseCase, deck, ignored -> deleted.set(true));
        dialog.show();
        ComponentTree.findAll(dialog, TextField.class).getFirst().setValue("Verbs");
        ComponentTree.click(ComponentTree.findAll(dialog, Button.class).getFirst());
        assertThat(dialog.isOpened()).isFalse();
        verify(deckUseCase, times(2)).deleteDeck(DECK_ID);
        notifications.verify(() -> NotificationHelper.showInfo(screen.text("common.deletedReload")), times(2));
        notifications.verifyNoMoreInteractions();
    }

    @Test
    @DisplayName("A failed deletion with name confirmation can be retried safely")
    void retryComplexDeletion() {
        doThrow(new IllegalStateException()).doNothing().when(deckUseCase).deleteDeck(DECK_ID);
        final DeckComplexDeleteDialog dialog =
                new DeckComplexDeleteDialog(deckUseCase, cardUseCase, deck, ignored -> deleted.set(true));
        dialog.show();
        ComponentTree.findAll(dialog, TextField.class).getFirst().setValue("Verbs");
        final Button confirm = ComponentTree.findAll(dialog, Button.class).getFirst();
        ComponentTree.click(confirm);
        assertThat(dialog.isOpened()).isTrue();
        notifications.verify(() -> NotificationHelper.showErrorLong(screen.text("common.deleteFailed")));
        ComponentTree.click(confirm);
        assertThat(dialog.isOpened()).isFalse();
        verify(deckUseCase, times(2)).deleteDeck(DECK_ID);
        assertThat(deleted).isTrue();
    }

    private List<Button> simpleDialogButtons() {
        final DeckSimpleDeleteDialog dialog =
                new DeckSimpleDeleteDialog(deckUseCase, deck, ignored -> deleted.set(true));
        dialog.show();
        return ComponentTree.findAll(dialog, Button.class);
    }
}
