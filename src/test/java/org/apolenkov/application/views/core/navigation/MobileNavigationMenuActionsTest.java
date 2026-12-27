package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.sidenav.SideNavItem;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Mobile menu")
class MobileNavigationMenuActionsTest {

    private TestUi screen;
    private AppLayout layout;
    private MobileNavigationMenu menu;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        final TopMenuAuthService authService = MenuRoles.authService();
        menu = new MobileNavigationMenu(
                authService,
                new TopMenuLogoutDialog(authService),
                new PracticeSettingsService(),
                new PracticeSettingsComponents());
        layout = new AppLayout();
        layout.addToDrawer(menu);
        layout.setDrawerOpened(true);
    }

    @AfterEach
    void tearDown() {
        MenuRoles.signOut();
        screen.close();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({CoreConstants.MAIN_LOGIN_KEY + ",/login", CoreConstants.MAIN_REGISTER_KEY + ",/register"})
    @DisplayName("A visitor can sign in or register, and the drawer closes")
    void visitorOpensScreen(final String button, final String route) {
        screen.show(layout);

        screen.click(menu, button);

        assertThat(screen.routes()).containsExactly(route);
        assertThat(layout.isDrawerOpened()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({CoreConstants.MAIN_DECKS_KEY + ",/decks", CoreConstants.MAIN_STATS_KEY + ",/stats"})
    @DisplayName("A learner opens the decks and the statistics, and the drawer closes")
    void learnerOpensScreen(final String button, final String route) {
        MenuRoles.signIn(MenuRoles.USER);
        screen.show(layout);

        screen.click(menu, button);

        assertThat(screen.routes()).containsExactly(route);
        assertThat(layout.isDrawerOpened()).isFalse();
    }

    @Test
    @DisplayName("A learner is greeted by name and sees no content link")
    void learnerIsGreeted() {
        MenuRoles.signIn(MenuRoles.USER);
        screen.show(layout);

        assertThat(ComponentTree.findAll(menu, Span.class))
                .extracting(Span::getText)
                .contains(screen.text(CoreConstants.MAIN_GREETING_KEY).replace("{0}", "Ann"));
        assertThat(ComponentTree.findAll(menu, SideNavItem.class)).isEmpty();
    }

    @Test
    @DisplayName("An administrator gets the content link and no learner buttons")
    void administratorSeesContentLink() {
        MenuRoles.signIn(MenuRoles.ADMIN);
        screen.show(layout);

        assertThat(ComponentTree.findAll(menu, SideNavItem.class))
                .extracting(SideNavItem::getPath)
                .containsExactly("admin/content");
        assertThat(buttons()).containsExactly("", screen.text(CoreConstants.MAIN_LOGOUT_KEY));
    }

    @Test
    @DisplayName("The settings and the logout buttons open their dialogs and close the drawer")
    void opensDialogs() {
        MenuRoles.signIn(MenuRoles.USER);
        screen.show(layout);

        screen.click(menu, CoreConstants.MAIN_SETTINGS_KEY);
        assertThat(screen.only(PracticeSettingsDialog.class).isOpened()).isTrue();
        assertThat(layout.isDrawerOpened()).isFalse();

        layout.setDrawerOpened(true);
        screen.click(menu, CoreConstants.MAIN_LOGOUT_KEY);
        assertThat(screen.all(Dialog.class)).hasSize(2).allMatch(Dialog::isOpened);
        assertThat(layout.isDrawerOpened()).isFalse();
    }

    @Test
    @DisplayName("The cross in the header closes the drawer")
    void crossClosesDrawer() {
        screen.show(layout);

        ComponentTree.click(ComponentTree.findAll(menu, Button.class).getFirst());

        assertThat(layout.isDrawerOpened()).isFalse();
        assertThat(screen.routes()).isEmpty();
    }

    @Test
    @DisplayName("The menu follows the sign-in state and the language, and stays empty until it is shown")
    void followsStateAndLanguage() {
        menu.localeChange(null);
        assertThat(menu.getChildren()).isEmpty();

        screen.show(layout);
        MenuRoles.signIn(MenuRoles.USER);
        menu.refreshMenuIfNeeded();
        final List<Button> afterSignIn = ComponentTree.findAll(menu, Button.class);
        assertLearnerButtons();
        menu.refreshMenuIfNeeded();
        assertThat(ComponentTree.findAll(menu, Button.class)).isEqualTo(afterSignIn);

        menu.localeChange(null);
        assertThat(ComponentTree.findAll(menu, Button.class))
                .hasSize(5)
                .doesNotContainAnyElementsOf(afterSignIn);
        assertLearnerButtons();
    }

    private void assertLearnerButtons() {
        assertThat(buttons())
                .containsExactly(
                        "",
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
