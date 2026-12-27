package org.apolenkov.application.views.auth.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.EmailField;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import org.apolenkov.application.domain.usecase.RegistrationUseCase;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.ViewTranslations;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("RegisterView form checks")
class RegisterViewTest {

    private static final String EMAIL = "user@example.com";
    private static final String PASSWORD = "secret123";

    private RegistrationUseCase registration;
    private MockedStatic<NotificationHelper> notifications;
    private MockedStatic<NavigationHelper> navigation;
    private ViewTranslations translations;
    private TextField name;
    private EmailField email;
    private PasswordField password;
    private PasswordField confirm;
    private Button submit;

    @BeforeEach
    void setUp() {
        translations = new ViewTranslations();
        notifications = mockStatic(NotificationHelper.class);
        navigation = mockStatic(NavigationHelper.class);
        registration = mock(RegistrationUseCase.class);

        final RegisterView view = new RegisterView(registration);
        ReflectionTestUtils.invokeMethod(view, "init");

        name = ComponentTree.findAll(view, TextField.class).getFirst();
        email = ComponentTree.findAll(view, EmailField.class).getFirst();
        password = ComponentTree.findAll(view, PasswordField.class).get(0);
        confirm = ComponentTree.findAll(view, PasswordField.class).get(1);
        submit = ComponentTree.findAll(view, Button.class).getFirst();
    }

    @AfterEach
    void tearDown() {
        notifications.close();
        navigation.close();
        translations.close();
    }

    @Test
    @DisplayName("An empty form marks the required fields and registers nobody")
    void emptyFormRegistersNobody() {
        ComponentTree.click(submit);

        assertThat(name.isInvalid()).isTrue();
        assertThat(email.isInvalid()).isTrue();
        assertThat(password.isInvalid()).isTrue();
        verifyNoInteractions(registration);
        notifications.verify(() -> NotificationHelper.showError(anyString()));
    }

    @ParameterizedTest(name = "sample {index}")
    @MethodSource("org.apolenkov.application.testsupport.NameSamples#refused")
    @DisplayName("A name that the account cannot keep is rejected with the reason")
    void badNameIsRejected(final String typed, final String message) {
        fill(typed, PASSWORD, PASSWORD);

        ComponentTree.click(submit);

        assertThat(name.isInvalid()).isTrue();
        assertThat(name.getErrorMessage()).isEqualTo(message);
        assertThat(email.isInvalid()).isFalse();
        verifyNoInteractions(registration);
    }

    @ParameterizedTest(name = "sample {index}")
    @MethodSource("org.apolenkov.application.testsupport.NameSamples#accepted")
    @DisplayName("Names of any script are sent without the invisible characters around them")
    void goodNameIsSent(final String typed, final String kept) {
        fill(typed, PASSWORD, PASSWORD);

        ComponentTree.click(submit);

        verify(registration).register(EMAIL, kept, PASSWORD);
    }

    @Test
    @DisplayName("A password without digits is rejected")
    void weakPasswordIsRejected() {
        fill("Ann", "onlyletters", "onlyletters");

        ComponentTree.click(submit);

        assertThat(password.isInvalid()).isTrue();
        verifyNoInteractions(registration);
    }

    @Test
    @DisplayName("A different confirmation is rejected")
    void differentConfirmationIsRejected() {
        fill("Ann", PASSWORD, "secret124");

        ComponentTree.click(submit);

        assertThat(confirm.isInvalid()).isTrue();
        assertThat(password.isInvalid()).isFalse();
        verifyNoInteractions(registration);
    }

    @Test
    @DisplayName("A valid form registers the user under the typed name and asks to log in")
    void validFormRegisters() {
        fill(" Ann Lee ", PASSWORD, PASSWORD);

        ComponentTree.click(submit);

        verify(registration).register(EMAIL, "Ann Lee", PASSWORD);
        notifications.verify(() -> NotificationHelper.showSuccess("Your account has been created. Please log in"));
        navigation.verify(NavigationHelper::navigateToLogin);
    }

    @Test
    @DisplayName("A failed registration stays on the page and does not tell the reason")
    void failedRegistrationStays() {
        doThrow(new IllegalArgumentException("User already exists"))
                .when(registration)
                .register(any(), any(), any());
        fill("Ann", PASSWORD, PASSWORD);

        ComponentTree.click(submit);

        notifications.verify(
                () -> NotificationHelper.showError("Registration failed. Check your details and try again"));
        notifications.verifyNoMoreInteractions();
        navigation.verify(NavigationHelper::navigateToLogin, never());
    }

    private void fill(final String nameValue, final String passwordValue, final String confirmValue) {
        name.setValue(nameValue);
        email.setValue(EMAIL);
        password.setValue(passwordValue);
        confirm.setValue(confirmValue);
    }
}
