package org.apolenkov.application.views.deck.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.textfield.TextField;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.deck.components.dialogs.DeckEditDialog;
import org.apolenkov.application.views.deck.components.dialogs.DeckSimpleDeleteDialog;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DeckView actions on the deck")
class DeckViewActionsTest {

    private TestUi screen;
    private DeckViewFixture fixture;
    private DeckView view;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        fixture = DeckViewFixture.open(screen);
        view = fixture.view();
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("Both practice buttons open the practice of this deck, the second one with the due cards")
    void practiceButtonsOpenPractice() {
        screen.click(view, DeckConstants.DECK_START_SESSION);
        screen.click(view, DeckConstants.DECK_START_DUE_SESSION);

        assertThat(screen.routes()).containsExactly("practice/5", "practice/5?mode=due");
    }

    @Test
    @DisplayName("Progress is reset only after the confirmation")
    void resetsProgressAfterConfirmation() {
        screen.click(view, DeckConstants.DECK_RESET_PROGRESS);
        final ConfirmDialog confirmation = screen.only(ConfirmDialog.class);
        verify(fixture.stats(), never()).resetDeckProgress(DeckViewFixture.DECK_ID);

        ComponentUtil.fireEvent(confirmation, new ConfirmDialog.ConfirmEvent(confirmation, false));

        verify(fixture.stats()).resetDeckProgress(DeckViewFixture.DECK_ID);
        assertThat(screen.notifications()).containsExactly(screen.text(DeckConstants.DECK_PROGRESS_RESET));
    }

    @Test
    @DisplayName("Edit opens the deck in a dialog and shows the new title")
    void editsDeck() {
        when(fixture.decks().saveDeck(any())).thenAnswer(invocation -> invocation.getArgument(0));
        assertThat(shownTitle()).isEqualTo(DeckViewFixture.DECK_TITLE);

        screen.click(view, DeckConstants.COMMON_EDIT);
        final DeckEditDialog dialog = screen.only(DeckEditDialog.class);
        ComponentTree.findAll(dialog, TextField.class).getFirst().setValue("Nouns");
        screen.click(dialog, DeckConstants.DECK_EDIT_SAVE);

        assertThat(shownTitle()).isEqualTo("Nouns");
    }

    @Test
    @DisplayName("Delete asks before it touches the deck")
    void deleteAsksFirst() {
        when(fixture.cards().countByDeckId(DeckViewFixture.DECK_ID)).thenReturn(0L);

        screen.click(view, DeckConstants.COMMON_DELETE);

        assertThat(screen.only(DeckSimpleDeleteDialog.class).isOpened()).isTrue();
        verify(fixture.decks(), never()).deleteDeck(DeckViewFixture.DECK_ID);
    }

    @Test
    @DisplayName("After the screen is left its buttons do nothing")
    void leavingRemovesListeners() {
        screen.hide(view);

        screen.click(view, DeckConstants.DECK_START_SESSION);
        screen.click(view, DeckConstants.DECK_RESET_PROGRESS);

        assertThat(screen.routes()).isEmpty();
        assertThat(screen.all(ConfirmDialog.class)).isEmpty();
    }

    private String shownTitle() {
        return ComponentTree.findAll(view, H2.class).getFirst().getText();
    }
}
