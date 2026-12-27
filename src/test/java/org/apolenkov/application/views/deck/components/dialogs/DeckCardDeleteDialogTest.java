package org.apolenkov.application.views.deck.components.dialogs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import java.util.ArrayList;
import java.util.List;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

@DisplayName("Card deletion confirmation")
class DeckCardDeleteDialogTest {

    private static final long CARD_ID = 2L;
    private final UI browserTab = new UI();
    private final CardUseCase cardUseCase = mock(CardUseCase.class);
    private final List<Long> deleted = new ArrayList<>();
    private final Card card = new Card(CARD_ID, 5L, "Bird", "Ave");
    private final DeckCardDeleteDialog dialog = new DeckCardDeleteDialog(cardUseCase, card, deleted::add);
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
    @DisplayName("A broken list cannot turn a deleted card into a failed deletion")
    void deletedBeforeRefresh() {
        final DeckCardDeleteDialog broken = new DeckCardDeleteDialog(cardUseCase, card, ignored -> {
            throw new IllegalStateException();
        });
        broken.show();
        final Button confirm = ComponentTree.findAll(broken, Button.class).getFirst();
        ComponentTree.click(confirm);
        ComponentTree.click(confirm);
        verify(cardUseCase).deleteCard(CARD_ID);
        assertThat(broken.isOpened()).isFalse();
        notifications.verify(() -> NotificationHelper.showInfo(broken.getTranslation("common.deletedReload")));
        notifications.verifyNoMoreInteractions();
    }

    @Test
    @DisplayName("Cancel closes the confirmation without deleting the card")
    void cancel() {
        dialog.show();
        assertThat(ComponentTree.findAll(dialog, H3.class))
                .extracting(H3::getText)
                .containsExactly(dialog.getTranslation(DeckConstants.DECK_CARD_DELETE_TITLE));
        assertThat(ComponentTree.findAll(dialog, Span.class))
                .extracting(Span::getText)
                .contains(dialog.getTranslation(DeckConstants.DECK_CARD_DELETE_DESCRIPTION));

        ComponentTree.click(button(DeckConstants.COMMON_CANCEL));

        assertThat(dialog.isOpened()).isFalse();
        assertThat(deleted).isEmpty();
        verifyNoInteractions(cardUseCase);
    }

    @Test
    @DisplayName("Confirm deletes the chosen card and informs the list")
    void confirm() {
        dialog.show();
        ComponentTree.click(button(DeckConstants.DECK_CARD_DELETE_CONFIRM));
        ComponentTree.click(button(DeckConstants.DECK_CARD_DELETE_CONFIRM));

        verify(cardUseCase).deleteCard(CARD_ID);
        assertThat(deleted).containsExactly(CARD_ID);
        assertThat(dialog.isOpened()).isFalse();
        notifications.verify(
                () -> NotificationHelper.showSuccessBottom(dialog.getTranslation(DeckConstants.DECK_CARD_DELETED)));
    }

    @Test
    @DisplayName("A rejected deletion displays an error and keeps the confirmation open")
    void failure() {
        doThrow(new IllegalStateException("Delete refused")).when(cardUseCase).deleteCard(CARD_ID);
        dialog.show();
        ComponentTree.click(button(DeckConstants.DECK_CARD_DELETE_CONFIRM));

        assertThat(deleted).isEmpty();
        assertThat(dialog.isOpened()).isTrue();
        notifications.verify(() -> NotificationHelper.showErrorLong(dialog.getTranslation("common.deleteFailed")));
    }

    @Test
    @DisplayName("An absent card cannot open a deletion confirmation")
    void absent() {
        final DeckCardDeleteDialog empty = new DeckCardDeleteDialog(cardUseCase, null, deleted::add);
        empty.show();

        assertThat(empty.isOpened()).isFalse();
        assertThat(ComponentTree.findAll(empty, Button.class)).isEmpty();
        verifyNoInteractions(cardUseCase);
    }

    private Button button(final String key) {
        return ComponentTree.findAll(dialog, Button.class).stream()
                .filter(candidate -> dialog.getTranslation(key).equals(candidate.getText()))
                .findFirst()
                .orElseThrow();
    }
}
