package org.apolenkov.application.views.deck.components.dialogs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import java.util.ArrayList;
import java.util.List;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

@DisplayName("Card editor")
class DeckCardDialogTest {

    private static final long DECK_ID = 5L;
    private final UI browserTab = new UI();
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final Deck deck = new Deck(DECK_ID, 7L, "Birds", null);
    private final List<Card> saved = new ArrayList<>();
    private final DeckCardDialog dialog = new DeckCardDialog(cardUseCase, deck, saved::add);
    private MockedStatic<NotificationHelper> notifications;

    @BeforeEach
    void setUp() {
        UI.setCurrent(browserTab);
        notifications = mockStatic(NotificationHelper.class);
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        UI.setCurrent(null);
    }

    @Test
    @DisplayName("Both front and back are required before a new card can be saved")
    void requiredFields() {
        dialog.openForCreate();
        assertThat(ComponentTree.findAll(dialog, H3.class))
                .extracting(H3::getText)
                .containsExactly(dialog.getTranslation(DeckConstants.DECK_CARD_ADD_TITLE));
        assertThat(front().getValue()).isEmpty();
        assertThat(back().getValue()).isEmpty();
        assertThat(example().getValue()).isEmpty();
        assertThat(image().getValue()).isEmpty();

        ComponentTree.click(button(DeckConstants.DIALOG_SAVE));
        assertThat(front().isInvalid()).isTrue();
        front().setValue("Bird");
        ComponentTree.click(button(DeckConstants.DIALOG_SAVE));
        assertThat(back().isInvalid()).isTrue();
        assertThat(dialog.isOpened()).isTrue();
        assertThat(saved).isEmpty();
        verifyNoInteractions(cardUseCase);
    }

    @Test
    @DisplayName("Create trims text, includes optional values and returns the card to the deck")
    void createsCard() {
        dialog.openForCreate();
        front().setValue(" Bird ");
        back().setValue(" Ave ");
        example().setValue(" Example ");
        image().setValue(" https://example.invalid/bird.png ");

        ComponentTree.click(button(DeckConstants.DIALOG_SAVE));

        final ArgumentCaptor<Card> argument = ArgumentCaptor.forClass(Card.class);
        verify(cardUseCase).saveCard(argument.capture());
        final Card card = argument.getValue();
        assertThat(card.getDeckId()).isEqualTo(DECK_ID);
        assertThat(card.getFrontText()).isEqualTo("Bird");
        assertThat(card.getBackText()).isEqualTo("Ave");
        assertThat(card.getExample()).isEqualTo("Example");
        assertThat(card.getImageUrl()).isEqualTo("https://example.invalid/bird.png");
        assertThat(saved).containsExactly(card);
        assertThat(dialog.isOpened()).isFalse();
        notifications.verify(
                () -> NotificationHelper.showSuccessBottom(dialog.getTranslation(DeckConstants.DECK_CARD_ADDED)));
    }

    @Test
    @DisplayName("Edit preloads the card and can clear optional values without changing identity")
    void editsCard() {
        final Card card = exampleCard();
        dialog.openForEdit(card);
        assertThat(ComponentTree.findAll(dialog, H3.class))
                .extracting(H3::getText)
                .containsExactly(dialog.getTranslation(DeckConstants.DECK_CARD_EDIT_TITLE));
        assertThat(front().getValue()).isEqualTo("Bird");
        assertThat(back().getValue()).isEqualTo("Ave");
        assertThat(example().getValue()).isEqualTo("Example");
        assertThat(image().getValue()).isEqualTo("https://example.invalid/bird.png");
        front().setValue(" Owl ");
        back().setValue(" Buho ");
        example().setValue(" ");
        image().setValue(" ");

        ComponentTree.click(button(DeckConstants.DIALOG_SAVE));

        verify(cardUseCase).saveCard(card);
        assertThat(card.getId()).isEqualTo(2L);
        assertThat(card.getDeckId()).isEqualTo(DECK_ID);
        assertThat(card.getFrontText()).isEqualTo("Owl");
        assertThat(card.getBackText()).isEqualTo("Buho");
        assertThat(card.getExample()).isNullOrEmpty();
        assertThat(card.getImageUrl()).isNullOrEmpty();
        assertThat(saved).containsExactly(card);
        assertThat(dialog.isOpened()).isFalse();
        notifications.verify(
                () -> NotificationHelper.showSuccessBottom(dialog.getTranslation(DeckConstants.DECK_CARD_UPDATED)));
    }

    @Test
    @DisplayName("Cancel leaves the original card unchanged and reports no save")
    void cancelEdit() {
        final Card card = exampleCard();
        dialog.openForEdit(card);
        front().setValue("Unsaved");
        ComponentTree.click(button(DeckConstants.COMMON_CANCEL));

        assertThat(dialog.isOpened()).isFalse();
        assertThat(card.getFrontText()).isEqualTo("Bird");
        assertThat(saved).isEmpty();
        verifyNoInteractions(cardUseCase);
    }

    @Test
    @DisplayName("A rejected save leaves the form open with both answers and displays the error")
    void rejectedSave() {
        doThrow(new IllegalStateException("Save refused")).when(cardUseCase).saveCard(any());
        dialog.openForCreate();
        front().setValue("Bird");
        back().setValue("Ave");
        ComponentTree.click(button(DeckConstants.DIALOG_SAVE));

        assertThat(dialog.isOpened()).isTrue();
        assertThat(front().getValue()).isEqualTo("Bird");
        assertThat(back().getValue()).isEqualTo("Ave");
        assertThat(saved).isEmpty();
        notifications.verify(() -> NotificationHelper.showErrorLong("Save refused"));
    }

    private static Card exampleCard() {
        final Card card = new Card(2L, DECK_ID, "Bird", "Ave", "Example");
        card.setImageUrl("https://example.invalid/bird.png");
        return card;
    }

    private TextField front() {
        return field(DeckConstants.DECK_COL_FRONT);
    }

    private TextField back() {
        return field(DeckConstants.DECK_COL_BACK);
    }

    private TextField image() {
        return field(DeckConstants.DECK_IMAGE_URL_OPTIONAL);
    }

    private TextField field(final String key) {
        return ComponentTree.findAll(dialog, TextField.class).stream()
                .filter(candidate -> dialog.getTranslation(key).equals(candidate.getLabel()))
                .findFirst()
                .orElseThrow();
    }

    private TextArea example() {
        return ComponentTree.findAll(dialog, TextArea.class).getFirst();
    }

    private Button button(final String key) {
        return ComponentTree.findAll(dialog, Button.class).stream()
                .filter(candidate -> dialog.getTranslation(key).equals(candidate.getText()))
                .findFirst()
                .orElseThrow();
    }
}
