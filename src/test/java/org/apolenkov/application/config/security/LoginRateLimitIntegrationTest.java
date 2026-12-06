package org.apolenkov.application.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.service.auth.AuthService;
import org.apolenkov.application.service.user.RegistrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Checks that an address which used up its failed sign-ins is refused, even with a correct password,
 * on both ways to sign in: a direct {@code POST /login} and the login page.
 */
@DisplayName("Sign-in rate limit integration tests")
class LoginRateLimitIntegrationTest extends BaseIntegrationTest {

    private static final String PASSWORD = "Passw0rd-limit";
    private static final String WRONG_PASSWORD = "wrong-password";

    // Documentation addresses (RFC 5737), one per test, so the counts of different tests do not mix
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String FORM_CLIENT = "198.51.100.31";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String PAGE_CLIENT = "198.51.100.32";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String COUNT_CLIENT = "198.51.100.33";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    private static final String OTHER_CLIENT = "203.0.113.31";

    @Value("${app.security.max-failed-attempts:5}")
    private int maxFailedAttempts;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private FailedLoginMonitor monitor;

    @Autowired
    private AuthService authService;

    @Autowired
    private RegistrationService registrationService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("A blocked address cannot sign in with a correct password, another address can")
    void blockedAddressIsRefusedOtherAddressIsNot() throws Exception {
        final String email = newUser();
        for (int attempt = 0; attempt < maxFailedAttempts; attempt++) {
            postLogin(FORM_CLIENT, email, WRONG_PASSWORD);
        }
        assertThat(monitor.isBlocked(FORM_CLIENT)).isTrue();

        mvc.perform(login(FORM_CLIENT, email, PASSWORD)).andExpect(unauthenticated());
        mvc.perform(login(OTHER_CLIENT, email, PASSWORD)).andExpect(authenticated());
    }

    @Test
    @DisplayName("An address below the limit still signs in")
    void addressBelowLimitStillSignsIn() throws Exception {
        final String email = newUser();
        for (int attempt = 0; attempt < maxFailedAttempts - 1; attempt++) {
            postLogin(COUNT_CLIENT, email, WRONG_PASSWORD);
        }
        assertThat(monitor.isBlocked(COUNT_CLIENT)).isFalse();

        mvc.perform(login(COUNT_CLIENT, email, PASSWORD)).andExpect(authenticated());
    }

    @Test
    @DisplayName("The login page refuses a blocked address too, and refused attempts are not counted")
    void loginPageRefusesBlockedAddress() {
        final String email = newUser();
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(PAGE_CLIENT);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        for (int attempt = 0; attempt < maxFailedAttempts; attempt++) {
            assertThatThrownBy(() -> authService.authenticateAndPersist(email, WRONG_PASSWORD))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        assertThatThrownBy(() -> authService.authenticateAndPersist(email, PASSWORD))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(monitor.failedAttemptsFrom(PAGE_CLIENT)).isEqualTo(maxFailedAttempts);
    }

    private String newUser() {
        final String email = "limit-" + UUID.randomUUID() + "@example.com";
        registrationService.register(email, "Limit user", PASSWORD);
        return email;
    }

    private void postLogin(final String address, final String email, final String password) {
        try {
            mvc.perform(login(address, email, password));
        } catch (Exception e) {
            throw new IllegalStateException("Login request failed", e);
        }
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login(
            final String address, final String email, final String password) {
        return post("/login")
                .param("username", email)
                .param("password", password)
                .with(csrf())
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                });
    }
}
