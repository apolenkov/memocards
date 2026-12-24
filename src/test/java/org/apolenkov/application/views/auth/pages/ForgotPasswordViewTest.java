package org.apolenkov.application.views.auth.pages;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.BeforeEnterEvent;
import java.util.List;
import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.domain.usecase.PasswordResetUseCase;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("ForgotPasswordView request")
class ForgotPasswordViewTest {

    private static final String EMAIL = "user@example.com";

    private PasswordResetUseCase passwordReset;
    private MockedStatic<NotificationHelper> notifications;
    private MockedStatic<NavigationHelper> navigation;
    private ForgotPasswordView view;
    private TextField email;
    private Button submit;

    @BeforeEach
    void setUp() {
        notifications = mockStatic(NotificationHelper.class);
        navigation = mockStatic(NavigationHelper.class);
        passwordReset = mock(PasswordResetUseCase.class);

        view = new ForgotPasswordView(passwordReset);
        ReflectionTestUtils.invokeMethod(view, "init");

        email = ComponentTree.findAll(view, TextField.class).getFirst();
        submit = ComponentTree.findAll(view, Button.class).getFirst();
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        navigation.close();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("A blank address shows an error and asks nobody for a reset")
    void blankEmailAsksNobody() {
        email.setValue("  ");

        ComponentTree.click(submit);

        notifications.verify(() -> NotificationHelper.showError(anyString()));
        verifyNoInteractions(passwordReset);
    }

    @Test
    @DisplayName("The trimmed address is requested once and the accepted notice is shown")
    void trimmedAddressIsRequested() {
        email.setValue("  " + EMAIL + "  ");

        ComponentTree.click(submit);

        verify(passwordReset).requestPasswordReset(EMAIL);
        notifications.verify(() -> NotificationHelper.showInfo(anyString()));
    }

    @Test
    @DisplayName("A failing request shows an error and keeps the visitor on the page")
    void failedRequestStays() {
        doThrow(new IllegalStateException("mail server is down"))
                .when(passwordReset)
                .requestPasswordReset(EMAIL);
        email.setValue(EMAIL);

        ComponentTree.click(submit);

        notifications.verify(() -> NotificationHelper.showError(anyString()));
        navigation.verifyNoInteractions();
    }

    @Test
    @DisplayName("An already signed-in visitor is forwarded to the home page")
    void signedInVisitorIsForwarded() {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        EMAIL, "unused", List.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_USER))));
        final BeforeEnterEvent event = mock(BeforeEnterEvent.class);

        view.beforeEnter(event);

        navigation.verify(() -> NavigationHelper.forwardToHome(event));
        verifyNoInteractions(passwordReset);
    }
}
