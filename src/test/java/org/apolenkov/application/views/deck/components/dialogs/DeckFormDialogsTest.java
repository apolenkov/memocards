package org.apolenkov.application.views.deck.components.dialogs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import java.util.ArrayList;
import java.util.List;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

@DisplayName("Deck form dialogs")
class DeckFormDialogsTest {

    private static final long USER_ID = 7L;
    private static final long DECK_ID = 5L;
    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final UserUseCase userUseCase = mock(UserUseCase.class);
    private final List<Deck> completed = new ArrayList<>();

    private TestUi screen;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("Create explains the title limit before writing")
    void oversizedTitle() {
        final CreateDeckDialog dialog = createDialog();
        title(dialog).setValue("A".repeat(121));
        ComponentTree.click(button(dialog, DeckConstants.DIALOG_CREATE));
        assertThat(title(dialog).getErrorMessage()).isEqualTo(dialog.getTranslation("common.maxLength", 120));
        verifyNoInteractions(deckUseCase, userUseCase);
    }

    @Test
    @DisplayName("Edit explains the description limit before writing")
    void oversizedDescription() {
        final DeckEditDialog dialog = editDialog(new Deck(DECK_ID, USER_ID, "Animals", "Vocabulary"));
        description(dialog).setValue("A".repeat(501));
        ComponentTree.click(button(dialog, DeckConstants.DECK_EDIT_SAVE));
        assertThat(description(dialog).getErrorMessage()).isEqualTo(dialog.getTranslation("common.maxLength", 500));
        verifyNoInteractions(deckUseCase);
    }

    @Test
    @DisplayName("The create dialog marks a missing title and does not save")
    void emptyTitleCannotCreate() {
        final CreateDeckDialog dialog = createDialog();

        title(dialog).setValue("  ");
        ComponentTree.click(button(dialog, DeckConstants.DIALOG_CREATE));

        assertThat(title(dialog).isInvalid()).isTrue();
        assertThat(title(dialog).getErrorMessage()).isEqualTo(dialog.getTranslation(DeckConstants.HOME_ENTER_TITLE));
        assertThat(completed).isEmpty();
        verifyNoInteractions(deckUseCase, userUseCase);
    }

    @Test
    @DisplayName("A valid create dialog saves trimmed values and opens the new deck")
    void createDeck() {
        final Deck saved = new Deck(DECK_ID, USER_ID, "Animals", "Vocabulary");
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "learner@example.com", "Learner"));
        when(deckUseCase.saveDeck(any())).thenReturn(saved);
        final CreateDeckDialog dialog = createDialog();
        title(dialog).setValue(" Animals ");
        description(dialog).setValue(" Vocabulary ");

        try (MockedStatic<NotificationHelper> notifications = mockStatic(NotificationHelper.class);
                MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            ComponentTree.click(button(dialog, DeckConstants.DIALOG_CREATE));
            ComponentTree.click(button(dialog, DeckConstants.DIALOG_CREATE));

            final ArgumentCaptor<Deck> argument = ArgumentCaptor.forClass(Deck.class);
            verify(deckUseCase).saveDeck(argument.capture());
            assertThat(argument.getValue().getTitle()).isEqualTo("Animals");
            assertThat(argument.getValue().getDescription()).isEqualTo("Vocabulary");
            assertThat(completed).containsExactly(saved);
            notifications.verify(
                    () -> NotificationHelper.showSuccessBottom(dialog.getTranslation(DeckConstants.HOME_DECK_CREATED)));
            navigation.verify(() -> NavigationHelper.navigateToDeck(DECK_ID));
        }
    }

    @Test
    @DisplayName("A failed create shows a safe message and does not navigate")
    void failedCreateDoesNotNavigate() {
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "learner@example.com", "Learner"));
        when(deckUseCase.saveDeck(any())).thenThrow(new IllegalStateException("No connection"));
        final CreateDeckDialog dialog = createDialog();
        title(dialog).setValue("Animals");

        try (MockedStatic<NotificationHelper> notifications = mockStatic(NotificationHelper.class);
                MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            ComponentTree.click(button(dialog, DeckConstants.DIALOG_CREATE));

            verify(deckUseCase).saveDeck(any());
            notifications.verify(() -> NotificationHelper.showError(dialog.getTranslation("common.saveFailed")));
            notifications.verifyNoMoreInteractions();
            navigation.verifyNoInteractions();
            assertThat(completed).isEmpty();
        }
    }

    @Test
    @DisplayName("Edit preloads both fields and cancel discards typed changes")
    void cancelEditDoesNotSave() {
        final Deck deck = new Deck(DECK_ID, USER_ID, "Animals", "Vocabulary");
        final DeckEditDialog dialog = editDialog(deck);

        assertThat(title(dialog).getValue()).isEqualTo("Animals");
        assertThat(description(dialog).getValue()).isEqualTo("Vocabulary");
        title(dialog).setValue("Different title");
        ComponentTree.click(button(dialog, DeckConstants.COMMON_CANCEL));

        assertThat(deck.getTitle()).isEqualTo("Animals");
        assertThat(completed).isEmpty();
        verifyNoInteractions(deckUseCase);
    }

    @Test
    @DisplayName("Saving an edited title reports success and preserves the deck identity")
    void saveEdit() {
        final Deck deck = new Deck(DECK_ID, USER_ID, "Animals", "Vocabulary");
        final DeckEditDialog dialog = editDialog(deck);
        when(deckUseCase.saveDeck(deck)).thenReturn(deck);
        title(dialog).setValue(" Birds ");
        description(dialog).setValue(" Calls ");

        try (MockedStatic<NotificationHelper> notifications = mockStatic(NotificationHelper.class)) {
            ComponentTree.click(button(dialog, DeckConstants.DECK_EDIT_SAVE));
            ComponentTree.click(button(dialog, DeckConstants.DECK_EDIT_SAVE));

            final ArgumentCaptor<Deck> draft = ArgumentCaptor.forClass(Deck.class);
            verify(deckUseCase).saveDeck(draft.capture());
            assertThat(draft.getValue())
                    .isNotSameAs(deck)
                    .usingRecursiveComparison()
                    .isEqualTo(deck);
            assertThat(completed).containsExactly(deck);
            assertThat(deck.getId()).isEqualTo(DECK_ID);
            assertThat(deck.getTitle()).isEqualTo("Birds");
            assertThat(deck.getDescription()).isEqualTo("Calls");
            notifications.verify(
                    () -> NotificationHelper.showSuccessBottom(dialog.getTranslation(DeckConstants.DECK_EDIT_SUCCESS)));
        }
    }

    @Test
    @DisplayName("A rejected edit leaves the original deck intact after cancel")
    void rejectedEdit() {
        final Deck deck = new Deck(DECK_ID, USER_ID, "Animals", "Vocabulary");
        final DeckEditDialog dialog = editDialog(deck);
        when(deckUseCase.saveDeck(any())).thenThrow(new IllegalStateException());
        title(dialog).setValue("Birds");
        description(dialog).setValue("Calls");

        try (MockedStatic<NotificationHelper> notifications = mockStatic(NotificationHelper.class)) {
            ComponentTree.click(button(dialog, DeckConstants.DECK_EDIT_SAVE));
            ComponentTree.click(button(dialog, DeckConstants.COMMON_CANCEL));
            assertThat(deck.getTitle()).isEqualTo("Animals");
            assertThat(deck.getDescription()).isEqualTo("Vocabulary");
            assertThat(completed).isEmpty();
            notifications.verify(() -> NotificationHelper.showError(dialog.getTranslation("common.saveFailed")));
        }
    }

    @Test
    @DisplayName("A refresh failure after a deck edit only asks for a reload")
    void savedBeforeRefresh() {
        final Deck deck = new Deck(DECK_ID, USER_ID, "Animals", "Vocabulary");
        final DeckEditDialog dialog = new DeckEditDialog(deckUseCase, deck, saved -> {
            throw new IllegalStateException();
        });
        dialog.open();
        assertThat(screen.only(Dialog.class)).isSameAs(dialog);
        when(deckUseCase.saveDeck(any())).thenReturn(deck);

        try (MockedStatic<NotificationHelper> notifications = mockStatic(NotificationHelper.class)) {
            ComponentTree.click(button(dialog, DeckConstants.DECK_EDIT_SAVE));
            verify(deckUseCase).saveDeck(any());
            notifications.verify(() -> NotificationHelper.showInfo(dialog.getTranslation("common.savedReload")));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A saved deck remains saved when the list fails to refresh")
    void createdBeforeRefresh() {
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "learner@example.com", "Learner"));
        when(deckUseCase.saveDeck(any())).thenReturn(new Deck(DECK_ID, USER_ID, "Animals", null));
        final CreateDeckDialog dialog = new CreateDeckDialog(deckUseCase, userUseCase, saved -> {
            throw new IllegalStateException();
        });
        dialog.open();
        assertThat(screen.only(Dialog.class)).isSameAs(dialog);
        title(dialog).setValue("Animals");
        try (MockedStatic<NotificationHelper> notifications = mockStatic(NotificationHelper.class)) {
            ComponentTree.click(button(dialog, DeckConstants.DIALOG_CREATE));
            verify(deckUseCase).saveDeck(any());
            notifications.verify(() -> NotificationHelper.showInfo(dialog.getTranslation("common.savedReload")));
            notifications.verifyNoMoreInteractions();
        }
    }

    private CreateDeckDialog createDialog() {
        final CreateDeckDialog dialog = new CreateDeckDialog(deckUseCase, userUseCase, completed::add);
        dialog.open();
        assertThat(screen.only(Dialog.class)).isSameAs(dialog);
        return dialog;
    }

    private DeckEditDialog editDialog(final Deck deck) {
        final DeckEditDialog dialog = new DeckEditDialog(deckUseCase, deck, completed::add);
        dialog.open();
        assertThat(screen.only(Dialog.class)).isSameAs(dialog);
        return dialog;
    }

    private static TextField title(final Dialog dialog) {
        return ComponentTree.findAll(dialog, TextField.class).getFirst();
    }

    private static TextArea description(final Dialog dialog) {
        return ComponentTree.findAll(dialog, TextArea.class).getFirst();
    }

    private static Button button(final Dialog dialog, final String key) {
        return ComponentTree.findAll(dialog, Button.class).stream()
                .filter(candidate -> dialog.getTranslation(key).equals(candidate.getText()))
                .findFirst()
                .orElseThrow();
    }
}
