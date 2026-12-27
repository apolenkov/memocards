package org.apolenkov.application.views.practice.components;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.component.select.Select;
import java.util.List;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.practice.constants.PracticeConstants;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Practice settings dialog")
class PracticeSettingsDialogTest {

    private final UI browserTab = new UI();
    private final PracticeSettingsService service = mock(PracticeSettingsService.class);

    private PracticeSettingsComponents components;
    private Select<Integer> countSelect;
    private RadioButtonGroup<String> modeGroup;
    private RadioButtonGroup<String> directionGroup;
    private MockedStatic<NotificationHelper> notifications;

    @BeforeEach
    void setUp() {
        components = mock(PracticeSettingsComponents.class);

        countSelect = new Select<>();
        countSelect.setItems(5, 10);
        countSelect.setValue(10);

        modeGroup = new RadioButtonGroup<>();
        modeGroup.setItems("Random", "Sequential");
        modeGroup.setValue("Random");

        directionGroup = new RadioButtonGroup<>();
        directionGroup.setItems("Front to back", "Back to front");
        directionGroup.setValue("Front to back");

        when(components.createCountSelect(service)).thenReturn(countSelect);
        when(components.createModeGroup(service)).thenReturn(modeGroup);
        when(components.createDirectionGroup(service)).thenReturn(directionGroup);

        notifications = mockStatic(NotificationHelper.class);
        UI.setCurrent(browserTab);
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        UI.setCurrent(null);
    }

    @Test
    @DisplayName("The dialog asks for session defaults and shows the controls with both actions")
    void showsControlsBuiltFromDefaults() {
        final PracticeSettingsDialog dialog = opened();

        verify(components).createCountSelect(service);
        verify(components).createModeGroup(service);
        verify(components).createDirectionGroup(service);
        assertThat(ComponentTree.findAll(dialog, Select.class)).containsExactly(countSelect);
        assertThat(ComponentTree.findAll(dialog, RadioButtonGroup.class)).containsExactly(modeGroup, directionGroup);
        assertThat(ComponentTree.findAll(dialog, H3.class))
                .singleElement()
                .extracting(H3::getText)
                .isEqualTo(dialog.getTranslation(PracticeConstants.SETTINGS_TITLE_KEY));

        final List<Button> buttons = ComponentTree.findAll(dialog, Button.class);
        assertThat(buttons).hasSize(2);
        assertThat(buttons.getFirst().getText()).isEqualTo(dialog.getTranslation(PracticeConstants.SETTINGS_SAVE_KEY));
        assertThat(buttons.get(1).getText()).isEqualTo(dialog.getTranslation(PracticeConstants.COMMON_CANCEL_KEY));
    }

    @Test
    @DisplayName("Save hands the controls to the factory, confirms and closes the dialog")
    void saveDelegatesNotifiesAndCloses() {
        final PracticeSettingsDialog dialog = opened();

        ComponentTree.click(ComponentTree.findAll(dialog, Button.class).getFirst());

        verify(components).saveSettings(service, countSelect, modeGroup, directionGroup);
        notifications.verify(() -> NotificationHelper.showSuccessBottom(anyString()));
        assertThat(dialog.isOpened()).isFalse();
    }

    @Test
    @DisplayName("Cancel closes the dialog without touching the settings")
    void cancelClosesWithoutSaving() {
        final PracticeSettingsDialog dialog = opened();

        ComponentTree.click(ComponentTree.findAll(dialog, Button.class).get(1));

        verify(components, never()).saveSettings(any(), any(), any(), any());
        notifications.verifyNoInteractions();
        assertThat(dialog.isOpened()).isFalse();
    }

    private PracticeSettingsDialog opened() {
        final PracticeSettingsDialog dialog = new PracticeSettingsDialog(service, components);
        dialog.open();
        ReflectionTestUtils.invokeMethod(dialog, "setupDialog");
        return dialog;
    }
}
