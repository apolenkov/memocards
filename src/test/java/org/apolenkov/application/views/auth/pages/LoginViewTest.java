package org.apolenkov.application.views.auth.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import org.apolenkov.application.service.auth.AuthService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("LoginView form checks")
class LoginViewTest {

    private static final String EMAIL = "user@example.com";
    private static final String PASSWORD = "secret123";

    private AuthService authService;
    private MockedStatic<NotificationHelper> notifications;
    private MockedStatic<NavigationHelper> navigation;
    private TextField email;
    private PasswordField password;
    private Button submit;

    @BeforeEach
    void setUp() {
        notifications = mockStatic(NotificationHelper.class);
        navigation = mockStatic(NavigationHelper.class);
        authService = mock(AuthService.class);

        final LoginView view = new LoginView(authService);
        ReflectionTestUtils.invokeMethod(view, "init");

        email = ComponentTree.findAll(view, TextField.class).getFirst();
        password = ComponentTree.findAll(view, PasswordField.class).getFirst();
        submit = ComponentTree.findAll(view, Button.class).getFirst();
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        navigation.close();
    }

    @Test
    @DisplayName("A blank email is marked and no sign-in is attempted")
    void blankEmailIsRejected() {
        email.setValue("   ");
        password.setValue(PASSWORD);

        ComponentTree.click(submit);

        assertThat(email.isInvalid()).isTrue();
        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("An empty password is marked and no sign-in is attempted")
    void emptyPasswordIsRejected() {
        email.setValue(EMAIL);

        ComponentTree.click(submit);

        assertThat(password.isInvalid()).isTrue();
        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("Valid credentials sign in and open the home page")
    void validCredentialsSignIn() {
        email.setValue(EMAIL);
        password.setValue(PASSWORD);

        ComponentTree.click(submit);

        verify(authService).authenticateAndPersist(EMAIL, PASSWORD);
        navigation.verify(NavigationHelper::navigateToHome);
    }

    @Test
    @DisplayName("Wrong credentials show one error and stay on the page")
    void wrongCredentialsStay() {
        doThrow(new BadCredentialsException("bad")).when(authService).authenticateAndPersist(EMAIL, PASSWORD);
        email.setValue(EMAIL);
        password.setValue(PASSWORD);

        ComponentTree.click(submit);

        notifications.verify(() -> NotificationHelper.showError(anyString()));
        navigation.verify(NavigationHelper::navigateToHome, never());
    }
}
