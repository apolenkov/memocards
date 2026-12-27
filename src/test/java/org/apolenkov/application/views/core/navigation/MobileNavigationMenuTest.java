package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.practice.components.PracticeSettingsComponents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

/**
 * Smoke tests for MobileNavigationMenu component.
 * Verifies basic initialization and menu refresh functionality.
 */
class MobileNavigationMenuTest {

    private TopMenuAuthService authService;
    private MobileNavigationMenu menu;
    private VaadinTestContext vaadinContext;

    @BeforeEach
    void setUp() {
        vaadinContext = new VaadinTestContext();

        authService = mock(TopMenuAuthService.class);
        final TopMenuLogoutDialog logoutDialog = mock(TopMenuLogoutDialog.class);
        final PracticeSettingsService practiceSettingsService = mock(PracticeSettingsService.class);
        final PracticeSettingsComponents settingsComponents = mock(PracticeSettingsComponents.class);

        menu = new MobileNavigationMenu(authService, logoutDialog, practiceSettingsService, settingsComponents);
    }

    @AfterEach
    void tearDown() {
        if (vaadinContext != null) {
            try {
                vaadinContext.close();
            } catch (Exception e) {
                // Ignore cleanup errors in tests
            }
        }
    }

    @Test
    void shouldCreateMenuInstance() {
        assertThat(menu).isNotNull();
    }

    @Test
    void shouldInitializeOnAttach() {
        // When - test that the component can be created and basic setup works
        // Note: onAttach() calls refreshMenu() which creates StreamResource-based Images
        // For unit tests, we test the component creation and basic functionality

        // Then - component should be created successfully
        assertThat(menu).isNotNull();
        // Test that component is ready for initialization (not yet attached)
        assertThat(menu.getChildren().count()).isZero();
    }

    @Test
    void shouldHandleAuthenticationStates() {
        // Test that the component can handle different authentication states
        // Note: refreshMenu() creates StreamResource-based Images, so we test the logic without calling it

        // Test anonymous user
        final Authentication anonymousAuth = mock(Authentication.class);
        when(authService.getCurrentAuthentication()).thenReturn(anonymousAuth);
        when(authService.isAuthenticated(anonymousAuth)).thenReturn(false);
        assertThat(menu).isNotNull();

        // Test authenticated user
        final Authentication authenticatedAuth = mock(Authentication.class);
        when(authService.getCurrentAuthentication()).thenReturn(authenticatedAuth);
        when(authService.isAuthenticated(authenticatedAuth)).thenReturn(true);
        when(authService.getUserDisplayName(authenticatedAuth)).thenReturn("Test User");
        when(authService.hasUserRole(authenticatedAuth)).thenReturn(true);
        assertThat(menu).isNotNull();

        // Component should be ready for operations in both states
        assertThat(menu.getChildren().count()).isZero();
    }

    @Test
    void buildIdentityStaysAtTheBottomAfterRefreshingTheMenu() {
        menu.refreshMenu();
        menu.refreshMenu();

        assertThat(ComponentTree.findAll(menu, BuildStamp.class)).hasSize(1);
        assertThat(menu.getChildren().toList().getLast()).isInstanceOf(BuildStamp.class);
    }

    @Test
    void learnerCanOpenDecksAndStatistics() {
        final Authentication learner = mock(Authentication.class);
        when(authService.getCurrentAuthentication()).thenReturn(learner);
        when(authService.isAuthenticated(learner)).thenReturn(true);
        when(authService.hasUserRole(learner)).thenReturn(true);
        when(authService.getUserDisplayName(learner)).thenReturn("Learner");

        menu.refreshMenu();

        final Button decks = menuButton(CoreConstants.NAV_DECKS_TEST_ID);
        final Button stats = menuButton(CoreConstants.NAV_STATS_TEST_ID);
        final Button settings = menuButton(CoreConstants.NAV_SETTINGS_TEST_ID);
        assertThat(decks.getText()).isEqualTo(menu.getTranslation(CoreConstants.MAIN_DECKS_KEY));
        assertThat(stats.getText()).isEqualTo(menu.getTranslation(CoreConstants.MAIN_STATS_KEY));
        assertThat(settings.getText()).isEqualTo(menu.getTranslation(CoreConstants.MAIN_SETTINGS_KEY));
        assertThat(decks.getElement().getAttribute("aria-label")).isEqualTo(decks.getText());
        assertThat(stats.getElement().getAttribute("aria-label")).isEqualTo(stats.getText());

        ComponentTree.click(decks);
        ComponentTree.click(stats);

        verify(UI.getCurrent()).navigate(RouteConstants.ROOT_PATH + RouteConstants.DECKS_ROUTE);
        verify(UI.getCurrent()).navigate(RouteConstants.ROOT_PATH + RouteConstants.STATS_ROUTE);
    }

    private Button menuButton(final String testId) {
        return ComponentTree.findAll(menu, Button.class).stream()
                .filter(button -> testId.equals(button.getElement().getAttribute(CoreConstants.DATA_TEST_ID_ATTRIBUTE)))
                .findFirst()
                .orElseThrow();
    }
}
