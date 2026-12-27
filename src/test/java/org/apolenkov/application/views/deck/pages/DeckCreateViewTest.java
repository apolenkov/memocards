package org.apolenkov.application.views.deck.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import org.apolenkov.application.domain.usecase.DeckUseCase;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.User;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("DeckCreateView form")
class DeckCreateViewTest {

    private static final long USER_ID = 7L;
    private static final long DECK_ID = 5L;

    private DeckUseCase deckUseCase;
    private UserUseCase userUseCase;
    private MockedStatic<NotificationHelper> notifications;
    private MockedStatic<NavigationHelper> navigation;
    private TextField title;
    private TextArea description;
    private Button save;

    @BeforeEach
    void setUp() {
        notifications = mockStatic(NotificationHelper.class);
        navigation = mockStatic(NavigationHelper.class);
        deckUseCase = mock(DeckUseCase.class);
        userUseCase = mock(UserUseCase.class);

        final DeckCreateView view = new DeckCreateView(deckUseCase, userUseCase);
        ReflectionTestUtils.invokeMethod(view, "init");

        title = ComponentTree.findAll(view, TextField.class).getFirst();
        description = ComponentTree.findAll(view, TextArea.class).getFirst();
        // Buttons in order: back, create, cancel
        save = ComponentTree.findAll(view, Button.class).get(1);
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        navigation.close();
    }

    @Test
    @DisplayName("The creation page enforces both deck limits before calling the service")
    void deckLimits() {
        assertThat(title.getMaxLength()).isEqualTo(120);
        assertThat(description.getMaxLength()).isEqualTo(500);
        title.setValue("A".repeat(121));
        ComponentTree.click(save);
        assertThat(title.isInvalid()).isTrue();
        assertThat(title.getErrorMessage()).isEqualTo(title.getTranslation("common.maxLength", 120));
        verifyNoInteractions(deckUseCase, userUseCase);
    }

    @Test
    @DisplayName("A blank title is marked and nothing is saved")
    void blankTitleIsRejected() {
        title.setValue("   ");

        ComponentTree.click(save);

        assertThat(title.isInvalid()).isTrue();
        verifyNoInteractions(deckUseCase, userUseCase);
    }

    @Test
    @DisplayName("A deck of the current user is saved and opened; a blank description is stored as absent")
    void validDeckIsSaved() {
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "user@example.com", "User"));
        when(deckUseCase.saveDeck(any())).thenReturn(new Deck(DECK_ID, USER_ID, "Verbs", null));
        title.setValue("  Verbs  ");
        description.setValue("  ");

        ComponentTree.click(save);
        ComponentTree.click(save);

        final ArgumentCaptor<Deck> saved = ArgumentCaptor.forClass(Deck.class);
        verify(deckUseCase).saveDeck(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getValue().getTitle()).isEqualTo("Verbs");
        assertThat(saved.getValue().getDescription()).isNullOrEmpty();
        navigation.verify(() -> NavigationHelper.navigateToDeck(DECK_ID));
    }

    @Test
    @DisplayName("A failed save shows an error and stays on the page")
    void failedSaveStays() {
        when(userUseCase.getCurrentUser()).thenReturn(new User(USER_ID, "user@example.com", "User"));
        when(deckUseCase.saveDeck(any()))
                .thenThrow(new IllegalStateException("database is down"))
                .thenReturn(new Deck(DECK_ID, USER_ID, "Verbs", null));
        title.setValue("Verbs");

        ComponentTree.click(save);

        notifications.verify(() -> NotificationHelper.showError(save.getTranslation("common.saveFailed")));
        navigation.verify(() -> NavigationHelper.navigateToDeck(DECK_ID), never());

        ComponentTree.click(save);
        ComponentTree.click(save);
        verify(deckUseCase, times(2)).saveDeck(any());
        navigation.verify(() -> NavigationHelper.navigateToDeck(DECK_ID));
    }
}
