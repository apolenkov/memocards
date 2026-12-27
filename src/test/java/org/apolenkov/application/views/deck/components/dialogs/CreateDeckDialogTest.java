package org.apolenkov.application.views.deck.components.dialogs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("New deck dialog")
class CreateDeckDialogTest {

    private static final long USER_ID = 7L;

    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final UserUseCase userUseCase = mock(UserUseCase.class);
    private final List<Deck> created = new ArrayList<>();

    private TestUi screen;
    private CreateDeckDialog dialog;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "user@example.com", "User"));
        new CreateDeckDialog(deckUseCase, userUseCase, created::add).open();
        dialog = screen.only(CreateDeckDialog.class);
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("The deck is saved for the current user and opened")
    void createsDeck() {
        final Deck saved = new Deck(5L, USER_ID, "Verbs", "Irregular");
        when(deckUseCase.saveDeck(any())).thenAnswer(invocation -> {
            final Deck deck = invocation.getArgument(0);
            assertThat(deck.getUserId()).isEqualTo(USER_ID);
            assertThat(deck.getTitle()).isEqualTo("Verbs");
            assertThat(deck.getDescription()).isEqualTo("Irregular");
            return saved;
        });
        title().setValue(" Verbs ");
        ComponentTree.findAll(dialog, TextArea.class).getFirst().setValue("Irregular");

        screen.click(dialog, DeckConstants.DIALOG_CREATE);

        assertThat(created).containsExactly(saved);
        assertThat(dialog.isOpened()).isFalse();
        assertThat(screen.routes()).containsExactly("deck/5");
        assertThat(screen.notifications()).containsExactly(screen.text(DeckConstants.HOME_DECK_CREATED));
    }

    @Test
    @DisplayName("A deck without a title is not saved")
    void refusesEmptyTitle() {
        title().setValue("  ");

        screen.click(dialog, DeckConstants.DIALOG_CREATE);

        assertThat(title().isInvalid()).isTrue();
        assertThat(dialog.isOpened()).isTrue();
        verify(deckUseCase, never()).saveDeck(any());
    }

    @Test
    @DisplayName("A failed save shows a retry message and opens nothing")
    void showsSaveError() {
        when(deckUseCase.saveDeck(any())).thenThrow(new IllegalStateException("No connection"));
        title().setValue("Verbs");

        screen.click(dialog, DeckConstants.DIALOG_CREATE);

        verify(deckUseCase).saveDeck(any());
        assertThat(screen.notifications()).containsExactly(screen.text("common.saveFailed"));
        assertThat(dialog.isOpened()).isTrue();
        assertThat(screen.routes()).isEmpty();
        assertThat(created).isEmpty();
    }

    @Test
    @DisplayName("Cancel closes the dialog without saving")
    void cancelSavesNothing() {
        screen.click(dialog, DeckConstants.COMMON_CANCEL);

        assertThat(dialog.isOpened()).isFalse();
        verify(deckUseCase, never()).saveDeck(any());
    }

    private TextField title() {
        return ComponentTree.findAll(dialog, TextField.class).getFirst();
    }
}
