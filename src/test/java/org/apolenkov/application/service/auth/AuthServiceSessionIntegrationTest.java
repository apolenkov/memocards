package org.apolenkov.application.service.auth;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.usecase.RegistrationUseCase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Checks that signing in through {@link AuthService} gives the session a new id
 * and stores the authenticated security context in it.
 */
@DisplayName("Sign-in session integration tests")
class AuthServiceSessionIntegrationTest extends BaseIntegrationTest {

    private static final String PASSWORD = "Session-passw0rd";

    @Autowired
    private AuthService authService;

    @Autowired
    private RegistrationUseCase registrationUseCase;

    private String email;

    @BeforeEach
    void setUp() {
        email = "session-" + UUID.randomUUID() + "@example.com";
        registrationUseCase.register(email, "Session user", PASSWORD);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Sign-in changes the id of an existing session")
    void signInChangesExistingSessionId() {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        final String idBefore = request.getSession(true).getId();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, new MockHttpServletResponse()));

        authService.authenticateAndPersist(email, PASSWORD);

        final HttpSession session = request.getSession(false);
        assertThat(session).isNotNull();
        assertThat(session.getId()).isNotEqualTo(idBefore);
        assertSignedIn(session);
    }

    @Test
    @DisplayName("Sign-in without a session creates one with the security context")
    void signInWithoutSessionCreatesOne() {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, new MockHttpServletResponse()));

        authService.authenticateAndPersist(email, PASSWORD);

        final HttpSession session = request.getSession(false);
        assertThat(session).isNotNull();
        assertSignedIn(session);
    }

    private void assertSignedIn(final HttpSession session) {
        final Object stored = session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertThat(stored).isInstanceOf(SecurityContext.class);
        final Authentication authentication = ((SecurityContext) stored).getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getName()).isEqualTo(email);
    }
}
