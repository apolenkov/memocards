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
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Edit deck dialog")
class DeckEditDialogTest {

    private final DeckUseCase deckUseCase = mock(DeckUseCase.class);
    private final Deck deck = new Deck(5L, 7L, "Verbs", "Irregular");
    private final List<Deck> savedDecks = new ArrayList<>();

    private TestUi screen;
    private DeckEditDialog dialog;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        new DeckEditDialog(deckUseCase, deck, savedDecks::add).open();
        dialog = screen.only(DeckEditDialog.class);
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("The dialog starts with the stored texts and saves the changed ones")
    void savesChangedTexts() {
        when(deckUseCase.saveDeck(deck)).thenReturn(deck);
        assertThat(title().getValue()).isEqualTo("Verbs");
        assertThat(description().getValue()).isEqualTo("Irregular");

        title().setValue("Nouns");
        description().setValue("With articles");
        screen.click(dialog, DeckConstants.DECK_EDIT_SAVE);

        assertThat(savedDecks).containsExactly(deck);
        assertThat(deck.getTitle()).isEqualTo("Nouns");
        assertThat(deck.getDescription()).isEqualTo("With articles");
        assertThat(dialog.isOpened()).isFalse();
        assertThat(screen.notifications()).containsExactly(screen.text(DeckConstants.DECK_EDIT_SUCCESS));
    }

    @Test
    @DisplayName("An empty title is refused")
    void refusesEmptyTitle() {
        title().setValue("");

        screen.click(dialog, DeckConstants.DECK_EDIT_SAVE);

        assertThat(title().isInvalid()).isTrue();
        assertThat(dialog.isOpened()).isTrue();
        verify(deckUseCase, never()).saveDeck(any());
    }

    @Test
    @DisplayName("A failed save shows the reason and keeps the dialog open")
    void showsSaveError() {
        when(deckUseCase.saveDeck(deck)).thenThrow(new IllegalStateException("No connection"));

        screen.click(dialog, DeckConstants.DECK_EDIT_SAVE);

        assertThat(dialog.isOpened()).isTrue();
        assertThat(savedDecks).isEmpty();
        assertThat(screen.notifications()).containsExactly("No connection");
    }

    private TextField title() {
        return ComponentTree.findAll(dialog, TextField.class).getFirst();
    }

    private TextArea description() {
        return ComponentTree.findAll(dialog, TextArea.class).getFirst();
    }
}
