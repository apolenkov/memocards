package org.apolenkov.application.views.auth.pages;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.Location;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.service.auth.AuthService;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Covers the entry to the sign-in page after the browser form failed: Spring Security
 * redirects back to {@code /login?error} and the view must show the notice itself.
 * The form checks live in {@link LoginViewTest}.
 */
@DisplayName("LoginView entry after a failed browser sign-in")
class LoginViewEntryTest {

    private MockedStatic<NotificationHelper> notifications;
    private MockedStatic<NavigationHelper> navigation;
    private LoginView view;

    @BeforeEach
    void setUp() {
        notifications = mockStatic(NotificationHelper.class);
        navigation = mockStatic(NavigationHelper.class);
        SecurityContextHolder.clearContext();

        view = new LoginView(mock(AuthService.class));
        ReflectionTestUtils.invokeMethod(view, "init");
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        navigation.close();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("The failure notice shows one error and keeps the visitor on the page")
    void errorParameterShowsOneNotice() {
        final BeforeEnterEvent event = mock(BeforeEnterEvent.class);
        when(event.getLocation()).thenReturn(new Location(RouteConstants.LOGIN_ROUTE + "?error"));

        view.beforeEnter(event);

        notifications.verify(() -> NotificationHelper.showError(anyString()), times(1));
        navigation.verifyNoInteractions();
    }
}
