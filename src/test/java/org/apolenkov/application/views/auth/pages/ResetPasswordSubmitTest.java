package org.apolenkov.application.views.auth.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.textfield.PasswordField;
import java.util.List;
import org.apolenkov.application.domain.usecase.PasswordResetUseCase;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.auth.constants.AuthConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Choosing a new password")
class ResetPasswordSubmitTest {

    private static final String LINK_VALUE = "from-the-mail";
    private static final String NEW_VALUE = "abcdefgh1";

    private final PasswordResetUseCase useCase = mock(PasswordResetUseCase.class);

    private TestUi screen;
    private ResetPasswordView view;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        when(useCase.isTokenValid(LINK_VALUE)).thenReturn(true);
        view = new ResetPasswordView(useCase);
        ReflectionTestUtils.invokeMethod(view, "init");
        screen.show(view);
        view.setParameter(null, LINK_VALUE);
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("A new password is saved and the reader is sent to the login")
    void savesPassword() {
        when(useCase.resetPassword(LINK_VALUE, NEW_VALUE)).thenReturn(true);

        submit(NEW_VALUE, NEW_VALUE);

        assertThat(screen.notifications()).containsExactly(screen.text(AuthConstants.AUTH_RESET_PASSWORD_SUCCESS_KEY));
        assertThat(screen.routes()).containsExactly("login");
    }

    @ParameterizedTest(name = "{2}")
    @CsvSource({
        "' ', ' ', " + AuthConstants.AUTH_RESET_PASSWORD_PASSWORD_REQUIRED_KEY,
        "abcdefgh1, abcdefgh2, " + AuthConstants.AUTH_RESET_PASSWORD_PASSWORD_MISMATCH_KEY,
        "abc1, abc1, " + AuthConstants.AUTH_RESET_PASSWORD_PASSWORD_TOO_SHORT_KEY
    })
    @DisplayName("An unsuitable password is refused with the reason")
    void refusesPassword(final String first, final String second, final String reason) {
        submit(first, second);

        assertThat(screen.notifications()).containsExactly(screen.text(reason));
        assertThat(screen.routes()).isEmpty();
        verify(useCase, never()).resetPassword(any(), any());
    }

    @Test
    @DisplayName("A used link and a failure are reported, and the reader stays on the screen")
    void reportsFailure() {
        when(useCase.resetPassword(LINK_VALUE, NEW_VALUE))
                .thenReturn(false)
                .thenThrow(new IllegalStateException("No connection"));

        submit(NEW_VALUE, NEW_VALUE);
        submit(NEW_VALUE, NEW_VALUE);

        assertThat(screen.notifications())
                .containsExactly(
                        screen.text(AuthConstants.AUTH_RESET_PASSWORD_FAILED_KEY),
                        screen.text(AuthConstants.AUTH_RESET_PASSWORD_ERROR_KEY));
        assertThat(screen.routes()).isEmpty();
    }

    @Test
    @DisplayName("The other buttons lead to the login and home")
    void leavesScreen() {
        screen.click(view, AuthConstants.AUTH_RESET_PASSWORD_BACK_TO_LOGIN_KEY);
        screen.click(view, AuthConstants.COMMON_BACK_TO_HOME_KEY);

        assertThat(screen.routes()).containsExactly("login", "");
    }

    private void submit(final String first, final String second) {
        final List<PasswordField> fields = ComponentTree.findAll(view, PasswordField.class);
        fields.get(0).setValue(first);
        fields.get(1).setValue(second);
        screen.click(view, AuthConstants.AUTH_RESET_PASSWORD_SUBMIT_KEY);
    }
}
