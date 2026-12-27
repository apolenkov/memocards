package org.apolenkov.application.views.deck.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.AfterNavigationEvent;
import java.util.List;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.components.dialogs.DeckCardDeleteDialog;
import org.apolenkov.application.views.deck.components.dialogs.DeckCardDialog;
import org.apolenkov.application.views.deck.components.dialogs.DeckComplexDeleteDialog;
import org.apolenkov.application.views.deck.components.dialogs.DeckEditDialog;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

@DisplayName("Deck detail learner actions")
class DeckViewActionsTest extends DeckViewFixture {

    private final Card firstCard = new Card(1L, DECK_ID, "Duck", "Pato");

    @Test
    @DisplayName("Loading is replaced by the selected deck title, description and count")
    void loadsDeck() {
        getView().init();
        assertThat(ComponentTree.findAll(getView(), H2.class))
                .extracting(H2::getText)
                .containsExactly(getView().getTranslation(DeckConstants.DECK_LOADING_STATE));

        navigate();
        assertThat(ComponentTree.findAll(getView(), H2.class))
                .extracting(H2::getText)
                .containsExactly("Birds");
        assertThat(ComponentTree.findAll(getView(), Span.class))
                .extracting(Span::getText)
                .contains("(Vocabulary) 1 cards");
        getDeck().setDescription("");
        getView().afterNavigation(mock(AfterNavigationEvent.class));
        assertThat(ComponentTree.findAll(getView(), Span.class))
                .extracting(Span::getText)
                .contains("(1 cards)");
    }

    @Test
    @DisplayName("Practice and due-practice buttons open the selected deck only once after repeat navigation")
    void practiceNavigation() {
        open();
        getView().afterNavigation(mock(AfterNavigationEvent.class));
        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            ComponentTree.click(button(DeckConstants.DECK_START_SESSION));
            ComponentTree.click(button(DeckConstants.DECK_START_DUE_SESSION));
            navigation.verify(() -> NavigationHelper.navigateToPractice(DECK_ID));
            navigation.verify(() -> NavigationHelper.navigateToDuePractice(DECK_ID));
        }
    }

    @Test
    @DisplayName("Adding a card from the header opens the editor and updates the displayed count after save")
    void addCard() {
        open();
        openDialog(button(DeckConstants.DECK_ADD_CARD));
        final DeckCardDialog dialog =
                ComponentTree.findAll(getBrowserTab(), DeckCardDialog.class).getFirst();
        assertThat(dialog.isOpened()).isTrue();
        final List<TextField> fields = ComponentTree.findAll(dialog, TextField.class);
        fields.getFirst().setValue("Owl");
        fields.get(1).setValue("Buho");
        when(getCardUseCase().countByDeckId(DECK_ID)).thenReturn(2L);

        ComponentTree.click(dialogButton(dialog, DeckConstants.DIALOG_SAVE));

        assertThat(dialog.isOpened()).isFalse();
        verify(getCardUseCase()).saveCard(any(Card.class));
        assertThat(ComponentTree.findAll(getView(), Span.class))
                .extracting(Span::getText)
                .contains("(Vocabulary) 2 cards");
    }

    @Test
    @DisplayName("Card edit opens a populated dialog and saves the selected card")
    void editCard() {
        openTwoCards();
        openDialog(secondCardButton(DeckConstants.CARD_MENU_EDIT));
        final DeckCardDialog dialog =
                ComponentTree.findAll(getBrowserTab(), DeckCardDialog.class).getFirst();
        final TextField front = ComponentTree.findAll(dialog, TextField.class).getFirst();
        assertThat(front.getValue()).isEqualTo("Bird");
        front.setValue("Owl");

        ComponentTree.click(dialogButton(dialog, DeckConstants.DIALOG_SAVE));

        assertThat(dialog.isOpened()).isFalse();
        assertThat(getCard().getFrontText()).isEqualTo("Owl");
        verify(getCardUseCase()).saveCard(getCard());
    }

    @Test
    @DisplayName("Deleting the selected card asks for confirmation and refreshes the count after acceptance")
    void deleteCard() {
        openTwoCards();
        ComponentTree.click(secondCardButton(DeckConstants.CARD_MENU_DELETE));
        final DeckCardDeleteDialog dialog = ComponentTree.findAll(getBrowserTab(), DeckCardDeleteDialog.class)
                .getFirst();
        assertThat(dialog.isOpened()).isTrue();
        showCards(List.of(firstCard));

        ComponentTree.click(dialogButton(dialog, DeckConstants.DECK_CARD_DELETE_CONFIRM));

        verify(getCardUseCase()).deleteCard(CARD_ID);
        assertThat(dialog.isOpened()).isFalse();
        assertThat(ComponentTree.findAll(getView(), Span.class))
                .extracting(Span::getText)
                .contains("(Vocabulary) 1 cards", "Duck")
                .doesNotContain("Bird");
    }

    @Test
    @DisplayName("Editing the deck opens a form for its title and description")
    void editDeck() {
        open();
        openDialog(button(DeckConstants.COMMON_EDIT));
        final DeckEditDialog dialog =
                ComponentTree.findAll(getBrowserTab(), DeckEditDialog.class).getFirst();
        assertThat(dialog.isOpened()).isTrue();
        // The real attach callback builds the editor just as on navigation.
        final TextField title = ComponentTree.findAll(dialog, TextField.class).getFirst();
        assertThat(title.getValue()).isEqualTo("Birds");
        title.setValue("Owls");
        when(getDeckUseCase().saveDeck(getDeck())).thenReturn(getDeck());

        ComponentTree.click(dialogButton(dialog, DeckConstants.DECK_EDIT_SAVE));

        assertThat(ComponentTree.findAll(getView(), H2.class))
                .extracting(H2::getText)
                .containsExactly("Owls");
    }

    @Test
    @DisplayName("Failed deck edits show a retry message and keep the editor open")
    void editDeckFailure() {
        open();
        openDialog(button(DeckConstants.COMMON_EDIT));
        final DeckEditDialog dialog =
                ComponentTree.findAll(getBrowserTab(), DeckEditDialog.class).getFirst();
        ComponentTree.findAll(dialog, TextField.class).getFirst().setValue("Owls");
        when(getDeckUseCase().saveDeck(getDeck())).thenThrow(new IllegalStateException("Duplicate title"));

        ComponentTree.click(dialogButton(dialog, DeckConstants.DECK_EDIT_SAVE));

        getNotifications().verify(() -> NotificationHelper.showError(dialog.getTranslation("common.saveFailed")));
        assertThat(dialog.isOpened()).isTrue();
        ComponentTree.click(dialogButton(dialog, DeckConstants.COMMON_CANCEL));
        assertThat(dialog.isOpened()).isFalse();
        openDialog(button(DeckConstants.DECK_ADD_CARD));
        final DeckCardDialog editor =
                ComponentTree.findAll(getBrowserTab(), DeckCardDialog.class).getFirst();
        final List<TextField> fields = ComponentTree.findAll(editor, TextField.class);
        fields.getFirst().setValue("Owl");
        fields.get(1).setValue("Buho");
        ComponentTree.click(dialogButton(editor, DeckConstants.DIALOG_SAVE));
        verify(getCardUseCase()).saveCard(any(Card.class));
        assertThat(ComponentTree.findAll(getView(), H2.class))
                .extracting(H2::getText)
                .containsExactly("Birds");
    }

    @Test
    @DisplayName("Deleting a nonempty deck opens confirmation before deleting anything")
    void deleteDeck() {
        open();
        openDialog(button(DeckConstants.COMMON_DELETE));

        assertThat(ComponentTree.findAll(getBrowserTab(), DeckComplexDeleteDialog.class))
                .singleElement()
                .matches(Dialog::isOpened);
        verify(getDeckUseCase(), never()).deleteDeck(DECK_ID);
    }

    @Test
    @DisplayName("Reset progress requires confirmation before changing a deck")
    void resetRequiresConfirmation() {
        open();
        openDialog(button(DeckConstants.DECK_RESET_PROGRESS));
        final ConfirmDialog cancel =
                ComponentTree.findAll(getBrowserTab(), ConfirmDialog.class).getFirst();
        assertThat(cancel.isOpened()).isTrue();
        verify(getStatsUseCase(), never()).resetDeckProgress(DECK_ID);

        ComponentUtil.fireEvent(cancel, new ConfirmDialog.CancelEvent(cancel, false));
        verify(getStatsUseCase(), never()).resetDeckProgress(DECK_ID);
        cancel.close();

        openDialog(button(DeckConstants.DECK_RESET_PROGRESS));
        final ConfirmDialog confirm = ComponentTree.findAll(getBrowserTab(), ConfirmDialog.class).stream()
                .filter(ConfirmDialog::isOpened)
                .findFirst()
                .orElseThrow();
        ComponentUtil.fireEvent(confirm, new ConfirmDialog.ConfirmEvent(confirm, false));

        verify(getStatsUseCase()).resetDeckProgress(DECK_ID);
        getNotifications()
                .verify(() -> NotificationHelper.showSuccessBottom(
                        getView().getTranslation(DeckConstants.DECK_PROGRESS_RESET)));
    }

    private void openDialog(final Button trigger) {
        ComponentTree.click(trigger);
        // Vaadin attaches overlays opened by the click just before sending the response.
        getBrowserTab().getInternals().getStateTree().runExecutionsBeforeClientResponse();
    }

    private Button button(final String key) {
        return ComponentTree.findAll(getView(), Button.class).stream()
                .filter(candidate -> getView().getTranslation(key).equals(candidate.getText()))
                .findFirst()
                .orElseThrow();
    }

    private void openTwoCards() {
        showCards(List.of(firstCard, getCard()));
        open();
        assertThat(ComponentTree.findAll(getView(), Span.class))
                .extracting(Span::getText)
                .contains("Duck", "Bird", "(Vocabulary) 2 cards");
    }

    private Button secondCardButton(final String key) {
        final Div second = ComponentTree.findAll(getView(), Div.class).stream()
                .filter(row -> row.hasClassName("card-card"))
                .toList()
                .get(1);
        return ComponentTree.findAll(second, Button.class).stream()
                .filter(candidate -> getView()
                        .getTranslation(key)
                        .equals(candidate.getElement().getProperty(DeckConstants.TITLE_PROPERTY)))
                .findFirst()
                .orElseThrow();
    }

    private static Button dialogButton(final Dialog dialog, final String key) {
        return ComponentTree.findAll(dialog, Button.class).stream()
                .filter(candidate -> dialog.getTranslation(key).equals(candidate.getText()))
                .findFirst()
                .orElseThrow();
    }
}
