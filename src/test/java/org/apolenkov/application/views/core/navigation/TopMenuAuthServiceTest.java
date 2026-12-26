package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.dialog.Dialog;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.stream.Stream;
import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.User;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

@DisplayName("Sign-in state of the top menu")
class TopMenuAuthServiceTest {

    private static final String LOGIN = "ann@example.com";

    private final UserUseCase users = mock(UserUseCase.class);
    private final TopMenuAuthService service = new TopMenuAuthService(users);
    private final Authentication learner = new TestingAuthenticationToken(LOGIN, "", SecurityConstants.ROLE_USER);

    private TestUi screen;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        SecurityContextHolder.getContext().setAuthentication(learner);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        screen.close();
    }

    @Test
    @DisplayName("Only a signed-in reader counts as authenticated and has roles")
    void tellsVisitorsFromReaders() {
        final Authentication visitor = new AnonymousAuthenticationToken(
                "key", "anonymous", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

        assertThat(service.getCurrentAuthentication()).isSameAs(learner);
        assertThat(service.isAuthenticated(learner)).isTrue();
        assertThat(service.hasUserRole(learner)).isTrue();
        assertThat(service.hasAdminRole(learner)).isFalse();
        for (final Authentication other : new Authentication[] {visitor, null}) {
            assertThat(service.isAuthenticated(other)).isFalse();
            assertThat(service.hasUserRole(other)).isFalse();
            assertThat(service.hasAdminRole(other)).isFalse();
        }
    }

    @Test
    @DisplayName("The display name comes from the profile, and an empty one is replaced by the login")
    void displayName() {
        final User user = mock(User.class);
        when(users.getCurrentUser()).thenReturn(user);
        when(user.getName()).thenReturn("Ann", " ", null);

        assertThat(service.getUserDisplayName(learner)).isEqualTo("Ann");
        assertThat(service.getUserDisplayName(learner)).isEqualTo(LOGIN);
        assertThat(service.getUserDisplayName(learner)).isEqualTo(LOGIN);
    }

    @ParameterizedTest
    @MethodSource("profileFailures")
    @DisplayName("A profile that cannot be read leaves the login as the name")
    void displayNameSurvivesFailure(final RuntimeException failure) {
        when(users.getCurrentUser()).thenThrow(failure);

        assertThat(service.getUserDisplayName(learner)).isEqualTo(LOGIN);
    }

    static Stream<RuntimeException> profileFailures() {
        return Stream.of(
                new BadCredentialsException("expired"),
                new DataAccessResourceFailureException("no connection"),
                new IllegalStateException("broken"));
    }

    @Test
    @DisplayName("Confirming the logout dialog ends the session and clears the sign-in")
    void confirmedLogoutEndsSession() {
        final HttpSession session = mock(HttpSession.class);
        exchange(session);
        final Dialog dialog = logoutDialog();

        screen.click(dialog, CoreConstants.DIALOG_CONFIRM_KEY);

        verify(session).invalidate();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(dialog.isOpened()).isFalse();
    }

    @Test
    @DisplayName("Cancelling the logout dialog keeps the sign-in")
    void cancelledLogoutKeepsSession() {
        final Dialog dialog = logoutDialog();

        screen.click(dialog, CoreConstants.DIALOG_CANCEL_KEY);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(learner);
        assertThat(dialog.isOpened()).isFalse();
    }

    @Test
    @DisplayName("Without a current request the logout ends on the error screen")
    void logoutWithoutRequest() {
        service.performLogout();

        assertThat(screen.routes()).containsExactly("error-page?from");
    }

    @ParameterizedTest
    @MethodSource("profileFailures")
    @DisplayName("A failed logout ends on the error screen")
    void failedLogout(final RuntimeException failure) {
        final HttpSession session = mock(HttpSession.class);
        doThrow(failure).when(session).invalidate();
        exchange(session);

        service.performLogout();

        assertThat(screen.routes()).containsExactly("error-page?from");
    }

    private Dialog logoutDialog() {
        new TopMenuLogoutDialog(service).openLogoutDialog();
        return screen.only(Dialog.class);
    }

    private void exchange(final HttpSession session) {
        final HttpServletRequest httpRequest = mock(HttpServletRequest.class);
        when(httpRequest.getSession(false)).thenReturn(session);
        screen.serve(httpRequest, mock(HttpServletResponse.class));
    }
}
