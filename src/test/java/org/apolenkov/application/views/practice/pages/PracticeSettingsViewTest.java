package org.apolenkov.application.views.practice.pages;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.component.select.Select;
import java.util.List;
import org.apolenkov.application.model.PracticeDirection;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.practice.components.PracticeSettingsComponents;
import org.apolenkov.application.views.practice.constants.PracticeConstants;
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
                .extracting(RadioButtonGroup::getValue)
                .containsExactly(
                        screen.text(PracticeConstants.SETTINGS_MODE_SEQUENTIAL_KEY),
                        screen.text(PracticeConstants.SETTINGS_DIRECTION_B2F_KEY));
        assertThat(view.getPageTitle()).isEqualTo(screen.text(PracticeConstants.SETTINGS_TITLE_KEY));
    }

    @Test
    @DisplayName("Save applies the choice, confirms it, and the next visit shows it")
    void savesChoice() {
        final PracticeSettingsView view = open();
        count(view).setValue(30);
        choices(view).get(0).setValue(screen.text(PracticeConstants.SETTINGS_MODE_RANDOM_KEY));
        choices(view).get(1).setValue(screen.text(PracticeConstants.SETTINGS_DIRECTION_F2B_KEY));

        screen.click(view, PracticeConstants.SETTINGS_SAVE_KEY);

        assertThat(settings.getDefaultCount()).isEqualTo(30);
        assertThat(settings.isDefaultRandomOrder()).isTrue();
        assertThat(settings.getDefaultDirection()).isEqualTo(PracticeDirection.FRONT_TO_BACK);
        assertThat(screen.notifications()).containsExactly(screen.text(PracticeConstants.SETTINGS_SAVED_KEY));
        assertThat(choices(open()))
                .extracting(RadioButtonGroup::getValue)
                .containsExactly(
                        screen.text(PracticeConstants.SETTINGS_MODE_RANDOM_KEY),
                        screen.text(PracticeConstants.SETTINGS_DIRECTION_F2B_KEY));
    }

    @Test
    @DisplayName("Cancel opens the decks and changes nothing")
    void cancelsChoice() {
        final PracticeSettingsView view = open();
        count(view).setValue(30);

        screen.click(view, PracticeConstants.COMMON_CANCEL_KEY);

        assertThat(settings.getDefaultCount()).isEqualTo(15);
        assertThat(screen.routes()).containsExactly("decks");
    }

    private PracticeSettingsView open() {
        final PracticeSettingsView view = new PracticeSettingsView(settings, new PracticeSettingsComponents());
        ReflectionTestUtils.invokeMethod(view, "init");
        return screen.show(view);
    }

    @SuppressWarnings("unchecked")
    private static Select<Integer> count(final PracticeSettingsView view) {
        return ComponentTree.findAll(view, Select.class).getFirst();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<RadioButtonGroup<String>> choices(final PracticeSettingsView view) {
        return (List) ComponentTree.findAll(view, RadioButtonGroup.class);
    }
}
