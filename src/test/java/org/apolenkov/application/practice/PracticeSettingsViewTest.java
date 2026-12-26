package org.apolenkov.application.practice;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaadin.flow.component.HasValue;
import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.component.select.Select;
import java.util.List;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Practice settings screen")
class PracticeSettingsViewTest {

    private final PracticeSettingsService settings = new PracticeSettingsService();

    private TestUi screen;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        settings.setDefaultCount(15);
        settings.setDefaultRandomOrder(false);
        settings.setDefaultDirection(PracticeDirection.BACK_TO_FRONT);
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("The screen shows the current settings")
    void showsCurrentSettings() {
        final PracticeSettingsView view = open();

        assertThat(count(view).getValue()).isEqualTo(15);
        assertThat(choices(view))
                .extracting(field -> (Object) field.getValue())
                .containsExactly(
                        screen.text(PracticeConstants.SETTINGS_MODE_SEQUENTIAL_KEY),
                        screen.text(PracticeConstants.SETTINGS_DIRECTION_B2F_KEY));
        assertThat(view.getPageTitle()).isEqualTo(screen.text(PracticeConstants.SETTINGS_TITLE_KEY));
    }

    @Test
    @DisplayName("Save applies the choice, confirms it, and the next visit shows it")
    void savesChoice() {
        final PracticeSettingsView view = open();
        ComponentTree.setValue(count(view), 30);
        ComponentTree.setValue(choices(view).get(0), screen.text(PracticeConstants.SETTINGS_MODE_RANDOM_KEY));
        ComponentTree.setValue(choices(view).get(1), screen.text(PracticeConstants.SETTINGS_DIRECTION_F2B_KEY));

        screen.click(view, PracticeConstants.SETTINGS_SAVE_KEY);

        assertThat(settings.getDefaultCount()).isEqualTo(30);
        assertThat(settings.isDefaultRandomOrder()).isTrue();
        assertThat(settings.getDefaultDirection()).isEqualTo(PracticeDirection.FRONT_TO_BACK);
        assertThat(screen.notifications()).containsExactly(screen.text(PracticeConstants.SETTINGS_SAVED_KEY));
        assertThat(choices(open()))
                .extracting(field -> (Object) field.getValue())
                .containsExactly(
                        screen.text(PracticeConstants.SETTINGS_MODE_RANDOM_KEY),
                        screen.text(PracticeConstants.SETTINGS_DIRECTION_F2B_KEY));
    }

    @Test
    @DisplayName("Cancel opens the decks and changes nothing")
    void cancelsChoice() {
        final PracticeSettingsView view = open();
        ComponentTree.setValue(count(view), 30);

        screen.click(view, PracticeConstants.COMMON_CANCEL_KEY);

        assertThat(settings.getDefaultCount()).isEqualTo(15);
        assertThat(screen.routes()).containsExactly("decks");
    }

    private PracticeSettingsView open() {
        final PracticeSettingsView view = new PracticeSettingsView(settings, new PracticeSettingsComponents());
        ReflectionTestUtils.invokeMethod(view, "init");
        return screen.show(view);
    }

    private static HasValue<?, ?> count(final PracticeSettingsView view) {
        return ComponentTree.findAll(view, Select.class).getFirst();
    }

    private static List<HasValue<?, ?>> choices(final PracticeSettingsView view) {
        return ComponentTree.findAll(view, RadioButtonGroup.class).stream()
                .<HasValue<?, ?>>map(group -> group)
                .toList();
    }
}
