package org.apolenkov.application.views.deck.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.assertArg;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.TextField;
import java.util.List;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.deck.components.dialogs.DeckCardDeleteDialog;
import org.apolenkov.application.views.deck.components.dialogs.DeckCardDialog;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DeckView actions on the cards")
class DeckViewCardsTest {

    private TestUi screen;
    private DeckViewFixture fixture;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        fixture = DeckViewFixture.open(screen);
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("A new card is saved into this deck without outer spaces, and the list is read again")
    void addsCard() {
        final DeckCardDialog dialog = openNewCard();
        fill(dialog, " New front ", "New back");
        screen.click(dialog, DeckConstants.DIALOG_SAVE);

        verify(fixture.cards()).saveCard(assertArg(card -> {
            assertThat(card.getDeckId()).isEqualTo(DeckViewFixture.DECK_ID);
            assertThat(card.getFrontText()).isEqualTo("New front");
            assertThat(card.getBackText()).isEqualTo("New back");
        }));
        // Once when the deck opens, once after the change
        verify(fixture.cards(), times(2)).getCardsWithFilter(anyLong(), any(), any(), any());
        assertThat(dialog.isOpened()).isFalse();
        assertThat(screen.notifications()).containsExactly(screen.text(DeckConstants.DECK_CARD_ADDED));
    }

    @Test
    @DisplayName("A card without a front or a back text is not saved and the dialog stays open")
    void refusesIncompleteCard() {
        final DeckCardDialog dialog = openNewCard();

        fill(dialog, " ", "Back only");
        screen.click(dialog, DeckConstants.DIALOG_SAVE);
        fill(dialog, "Front only", "");
        screen.click(dialog, DeckConstants.DIALOG_SAVE);

        verify(fixture.cards(), never()).saveCard(any());
        assertThat(dialog.isOpened()).isTrue();
        assertThat(ComponentTree.findAll(dialog, TextField.class))
                .filteredOn(TextField::isInvalid)
                .isNotEmpty();
    }

    @Test
    @DisplayName("A failed save shows the reason and keeps the dialog open")
    void showsSaveError() {
        doThrow(new IllegalStateException("No connection"))
                .when(fixture.cards())
                .saveCard(any());
        final DeckCardDialog dialog = openNewCard();
        fill(dialog, "Front", "Back");
        screen.click(dialog, DeckConstants.DIALOG_SAVE);

        assertThat(dialog.isOpened()).isTrue();
        assertThat(screen.notifications()).containsExactly("No connection");
    }

    @Test
    @DisplayName("Edit opens the texts of the card and saves the same card")
    void editsCard() {
        ComponentTree.click(cardButton(DeckConstants.CARD_MENU_EDIT));
        final DeckCardDialog dialog = screen.only(DeckCardDialog.class);

        assertThat(ComponentTree.findAll(dialog, TextField.class))
                .extracting(TextField::getValue)
                .containsExactly("Front", "Back", "");
        screen.click(dialog, DeckConstants.DIALOG_SAVE);

        verify(fixture.cards()).saveCard(DeckViewFixture.CARD);
        assertThat(screen.notifications()).containsExactly(screen.text(DeckConstants.DECK_CARD_UPDATED));
    }

    @Test
    @DisplayName("The check button switches the known state of the card")
    void switchesKnownState() {
        ComponentTree.click(cardButton(DeckConstants.CARD_MENU_TOGGLE));

        verify(fixture.stats()).toggleCardKnown(DeckViewFixture.DECK_ID, DeckViewFixture.CARD.getId());
    }

    @Test
    @DisplayName("A card is deleted only after the confirmation")
    void deletesCardAfterConfirmation() {
        ComponentTree.click(cardButton(DeckConstants.CARD_MENU_DELETE));
        final DeckCardDeleteDialog dialog = screen.only(DeckCardDeleteDialog.class);
        verify(fixture.cards(), never()).deleteCard(anyLong());

        screen.click(dialog, DeckConstants.DECK_CARD_DELETE_CONFIRM);

        verify(fixture.cards()).deleteCard(DeckViewFixture.CARD.getId());
        assertThat(dialog.isOpened()).isFalse();
        assertThat(screen.notifications()).containsExactly(screen.text(DeckConstants.DECK_CARD_DELETED));
    }

    @Test
    @DisplayName("A failed delete shows the reason and keeps the dialog open")
    void showsDeleteError() {
        doThrow(new IllegalStateException("No connection"))
                .when(fixture.cards())
                .deleteCard(anyLong());
        ComponentTree.click(cardButton(DeckConstants.CARD_MENU_DELETE));
        final DeckCardDeleteDialog dialog = screen.only(DeckCardDeleteDialog.class);

        screen.click(dialog, DeckConstants.DECK_CARD_DELETE_CONFIRM);

        assertThat(dialog.isOpened()).isTrue();
        assertThat(screen.notifications()).containsExactly("No connection");
    }

    private DeckCardDialog openNewCard() {
        screen.click(fixture.view(), DeckConstants.DECK_ADD_CARD);
        return screen.only(DeckCardDialog.class);
    }

    private static void fill(final DeckCardDialog dialog, final String front, final String back) {
        final List<TextField> fields = ComponentTree.findAll(dialog, TextField.class);
        fields.getFirst().setValue(front);
        fields.get(1).setValue(back);
    }

    private Button cardButton(final String key) {
        final String title = screen.text(key);
        return ComponentTree.findAll(fixture.view(), Button.class).stream()
                .filter(button -> title.equals(button.getElement().getProperty(DeckConstants.TITLE_PROPERTY)))
                .findFirst()
                .orElseThrow();
    }
}
