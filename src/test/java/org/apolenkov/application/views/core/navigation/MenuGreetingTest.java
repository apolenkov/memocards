package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.Component;
import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.User;
import org.apolenkov.application.service.settings.PracticeSettingsService;
import org.apolenkov.application.testsupport.ViewTranslations;
import org.apolenkov.application.views.practice.components.PracticeSettingsComponents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@DisplayName("Greeting in the menus")
class MenuGreetingTest {

    private static final String EMAIL = "ann@example.com";

    private final UserUseCase users = mock(UserUseCase.class);
    private final TopMenuAuthService authService = new TopMenuAuthService(users);
    private final TopMenuLogoutDialog logoutDialog = mock(TopMenuLogoutDialog.class);
    private final PracticeSettingsService settings = mock(PracticeSettingsService.class);
    private final PracticeSettingsComponents settingsComponents = mock(PracticeSettingsComponents.class);

    private VaadinTestContext vaadinContext;
    private ViewTranslations translations;

    @BeforeEach
    void setUp() {
        vaadinContext = new VaadinTestContext();
        translations = new ViewTranslations();
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(EMAIL, "", SecurityConstants.ROLE_USER));
        when(users.getCurrentUser()).thenReturn(new User(7L, EMAIL, "<b>Ann</b>"));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        translations.close();
        vaadinContext.close();
    }

    @Test
    @DisplayName("The desktop menu shows the name of the account as plain text")
    void desktopGreeting() {
        final DesktopNavigationBar menu =
                new DesktopNavigationBar(authService, logoutDialog, settings, settingsComponents);

        menu.refreshMenu();

        assertGreeting(menu);
    }

    @Test
    @DisplayName("The mobile menu shows the name of the account as plain text")
    void mobileGreeting() {
        final MobileNavigationMenu menu =
                new MobileNavigationMenu(authService, logoutDialog, settings, settingsComponents);

        menu.refreshMenu();

        assertGreeting(menu);
    }

    private static void assertGreeting(final Component menu) {
        assertThat(menu.getElement().getOuterHTML())
                .contains("Hello, &lt;b&gt;Ann&lt;/b&gt;")
                .doesNotContain(EMAIL);
    }
}
