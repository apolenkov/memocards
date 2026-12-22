package org.apolenkov.application.views.practice.components;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.html.Div;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Tests for PracticeUIStateManager component lifecycle and state management.
 * Verifies proper @UIScope behavior and component registration.
 */
@ExtendWith(MockitoExtension.class)
class PracticeUIStateManagerTest {

    private PracticeUIStateManager stateManager;

    @Mock
    private PracticeActions practiceActions;

    @Mock
    private PracticeCard practiceCard;

    @Mock
    private PracticeDisplay practiceDisplay;

    @Mock
    private PracticeCongratulations practiceCongratulations;

    @BeforeEach
    void setUp() {
        stateManager = new PracticeUIStateManager();
    }

    @Test
    @DisplayName("Should show practice components and hide congratulations on reset")
    void shouldResetToPracticeState() {
        stateManager.registerComponent(practiceActions);
        stateManager.registerComponent(practiceCard);
        stateManager.registerComponent(practiceDisplay);
        stateManager.registerComponent(practiceCongratulations);

        stateManager.resetToPracticeState();

        verify(practiceActions).setVisible(true);
        verify(practiceCard).setVisible(true);
        verify(practiceDisplay).setVisible(true);
        verify(practiceDisplay).showProgress();
        verify(practiceCongratulations).setVisible(false);
    }

    @Test
    @DisplayName("Should register several components at once, skip a null one and show congratulations")
    void shouldSetToCongratulationsState() {
        stateManager.registerComponents(practiceActions, practiceCard, null, practiceDisplay, practiceCongratulations);

        stateManager.setToCongratulationsState();

        verify(practiceActions).setVisible(false);
        verify(practiceCard).setVisible(false);
        verify(practiceDisplay).setVisible(false);
        verify(practiceCongratulations).setVisible(true);
    }

    @Test
    @DisplayName("Should throw exception for unsupported component type")
    void shouldThrowExceptionForUnsupportedComponent() {
        // Given - use Div as an unsupported component type (not PracticeActions/Card/Display/Congratulations)
        final Component unsupportedComponent = new Div();

        // When & Then
        assertThatThrownBy(() -> stateManager.registerComponent(unsupportedComponent))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported component type");
    }

    @Test
    @DisplayName("Should change state without registered components")
    void shouldChangeStateWithoutComponents() {
        assertThatCode(stateManager::resetToPracticeState).doesNotThrowAnyException();
        assertThatCode(stateManager::setToCongratulationsState).doesNotThrowAnyException();
    }
}
