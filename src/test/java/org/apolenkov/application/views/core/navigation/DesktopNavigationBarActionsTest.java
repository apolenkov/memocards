package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import java.util.List;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.practice.components.PracticeSettingsComponents;
import org.apolenkov.application.views.practice.components.PracticeSettingsDialog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Desktop menu")
class DesktopNavigationBarActionsTest {

    private TestUi screen;
    private DesktopNavigationBar menu;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        final TopMenuAuthService authService = MenuRoles.authService();
        menu = new DesktopNavigationBar(
                authService,
                new TopMenuLogoutDialog(authService),
                new PracticeSettingsService(),
                new PracticeSettingsComponents());
    }

    @AfterEach
    void tearDown() {
        MenuRoles.signOut();
        screen.close();
    }

    @Test
    @DisplayName("A visitor gets neither buttons nor a greeting")
    void anonymousMenuIsEmpty() {
        screen.show(menu);

        assertThat(buttons()).isEmpty();
        assertThat(ComponentTree.findAll(menu, Div.class)).isEmpty();
    }

    @Test
    @DisplayName("A learner is greeted by name and can open the decks and the statistics")
    void learnerMenuOpensScreens() {
        MenuRoles.signIn(MenuRoles.USER);
        screen.show(menu);

        assertLearnerButtons();
        assertThat(ComponentTree.findAll(menu, Div.class))
                .extracting(Div::getText)
                .containsExactly(screen.text(CoreConstants.MAIN_GREETING_KEY).replace("{0}", "Ann"));

        screen.click(menu, CoreConstants.MAIN_DECKS_KEY);
        screen.click(menu, CoreConstants.MAIN_STATS_KEY);

        assertThat(screen.routes()).containsExactly("/decks", "/stats");
    }

    @Test
    @DisplayName("An administrator sees the content button and no learner buttons")
    void administratorMenuOpensContent() {
        MenuRoles.signIn(MenuRoles.ADMIN);
        screen.show(menu);

        assertThat(buttons())
                .containsExactly(
                        screen.text(CoreConstants.ADMIN_CONTENT_TITLE_KEY), screen.text(CoreConstants.MAIN_LOGOUT_KEY));

        screen.click(menu, CoreConstants.ADMIN_CONTENT_TITLE_KEY);

        assertThat(screen.routes()).containsExactly("/admin/content");
    }

    @Test
    @DisplayName("The settings and the logout buttons open their dialogs")
    void opensDialogs() {
        MenuRoles.signIn(MenuRoles.USER);
        screen.show(menu);

        screen.click(menu, CoreConstants.MAIN_SETTINGS_KEY);
        assertThat(screen.only(PracticeSettingsDialog.class).isOpened()).isTrue();

        screen.click(menu, CoreConstants.MAIN_LOGOUT_KEY);
        assertThat(screen.all(Dialog.class)).hasSize(2).allMatch(Dialog::isOpened);
    }

    @Test
    @DisplayName("The menu follows the sign-in state and is not rebuilt without a change")
    void followsSignInState() {
        screen.show(menu);
        MenuRoles.signIn(MenuRoles.USER);

        menu.refreshMenuIfNeeded();
        final List<Button> afterSignIn = ComponentTree.findAll(menu, Button.class);
        menu.refreshMenuIfNeeded();

        assertThat(afterSignIn).hasSize(4);
        assertThat(ComponentTree.findAll(menu, Button.class)).isEqualTo(afterSignIn);
    }

    @Test
    @DisplayName("A language change rebuilds an open menu and leaves one that was never shown empty")
    void followsLanguage() {
        MenuRoles.signIn(MenuRoles.USER);

        menu.localeChange(null);
        assertThat(menu.getChildren()).isEmpty();

        screen.show(menu);
        final List<Button> before = ComponentTree.findAll(menu, Button.class);
        assertLearnerButtons();
        menu.localeChange(null);

        assertThat(ComponentTree.findAll(menu, Button.class)).hasSize(4).doesNotContainAnyElementsOf(before);
        assertLearnerButtons();
    }

    private void assertLearnerButtons() {
        assertThat(buttons())
                .containsExactly(
                        screen.text(CoreConstants.MAIN_DECKS_KEY),
                        screen.text(CoreConstants.MAIN_STATS_KEY),
                        screen.text(CoreConstants.MAIN_SETTINGS_KEY),
                        screen.text(CoreConstants.MAIN_LOGOUT_KEY));
    }

    private List<String> buttons() {
        return ComponentTree.findAll(menu, Button.class).stream()
                .map(Button::getText)
                .toList();
    }
}
