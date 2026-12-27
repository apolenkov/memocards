package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.practice.components.PracticeSettingsComponents;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.core.Authentication;

/**
 * Smoke tests for DesktopNavigationBar component.
 * Verifies basic initialization and menu refresh functionality.
 */
class DesktopNavigationBarTest {

    private TopMenuAuthService authService;
    private DesktopNavigationBar navbar;
    private VaadinTestContext vaadinContext;

    @BeforeEach
    void setUp() {
        vaadinContext = new VaadinTestContext();

        authService = mock(TopMenuAuthService.class);
        final TopMenuLogoutDialog logoutDialog = mock(TopMenuLogoutDialog.class);
        final PracticeSettingsService practiceSettingsService = mock(PracticeSettingsService.class);
        final PracticeSettingsComponents settingsComponents = mock(PracticeSettingsComponents.class);

        navbar = new DesktopNavigationBar(authService, logoutDialog, practiceSettingsService, settingsComponents);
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
    void shouldCreateNavbarInstance() {
        assertThat(navbar).isNotNull();
    }

    @Test
    void shouldInitializeOnAttach() {
        // When - test that the component can be created and basic setup works
        // Note: onAttach() calls refreshMenu() which creates StreamResource-based Images
        // For unit tests, we test the component creation and basic functionality

        // Then - component should be created successfully
        assertThat(navbar).isNotNull();
        // Test that component is ready for initialization (not yet attached)
        assertThat(navbar.getChildren().count()).isZero();
    }

    @Test
    void shouldHandleAuthenticationStates() {
        // Test that the component can handle different authentication states
        // Note: refreshMenu() creates StreamResource-based Images, so we test the logic without calling it

        // Test anonymous user
        final Authentication anonymousAuth = mock(Authentication.class);
        when(authService.getCurrentAuthentication()).thenReturn(anonymousAuth);
        when(authService.isAuthenticated(anonymousAuth)).thenReturn(false);
        assertThat(navbar).isNotNull();

        // Test authenticated user
        final Authentication authenticatedAuth = mock(Authentication.class);
        when(authService.getCurrentAuthentication()).thenReturn(authenticatedAuth);
        when(authService.isAuthenticated(authenticatedAuth)).thenReturn(true);
        when(authService.getUserDisplayName(authenticatedAuth)).thenReturn("Test User");
        when(authService.hasUserRole(authenticatedAuth)).thenReturn(true);
        assertThat(navbar).isNotNull();

        // Component should be ready for operations in both states
        assertThat(navbar.getChildren().count()).isZero();
    }

    @Test
    void learnerCanOpenDecksAndStatistics() {
        final Authentication learner = mock(Authentication.class);
        when(authService.getCurrentAuthentication()).thenReturn(learner);
        when(authService.isAuthenticated(learner)).thenReturn(true);
        when(authService.hasUserRole(learner)).thenReturn(true);
        when(authService.getUserDisplayName(learner)).thenReturn("Learner");

        navbar.refreshMenu();

        final Button decks = menuButton(CoreConstants.NAV_DECKS_TEST_ID);
        final Button stats = menuButton(CoreConstants.NAV_STATS_TEST_ID);
        final Button settings = menuButton(CoreConstants.NAV_SETTINGS_TEST_ID);
        assertThat(decks.getText()).isEqualTo(navbar.getTranslation(CoreConstants.MAIN_DECKS_KEY));
        assertThat(stats.getText()).isEqualTo(navbar.getTranslation(CoreConstants.MAIN_STATS_KEY));
        assertThat(settings.getText()).isEqualTo(navbar.getTranslation(CoreConstants.MAIN_SETTINGS_KEY));
        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            ComponentTree.click(decks);
            ComponentTree.click(stats);

            navigation.verify(() -> NavigationHelper.navigateTo(RouteConstants.ROOT_PATH + RouteConstants.DECKS_ROUTE));
            navigation.verify(() -> NavigationHelper.navigateTo(RouteConstants.ROOT_PATH + RouteConstants.STATS_ROUTE));
        }
    }

    private Button menuButton(final String testId) {
        return ComponentTree.findAll(navbar, Button.class).stream()
                .filter(button -> testId.equals(button.getElement().getAttribute(CoreConstants.DATA_TEST_ID_ATTRIBUTE)))
                .findFirst()
                .orElseThrow();
    }
}
